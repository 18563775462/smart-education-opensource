import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:yudao_smart_education_app/core/models/agent_v2_models.dart';
import 'package:yudao_smart_education_app/core/services/agent_v2_service.dart';
import 'package:yudao_smart_education_app/core/services/agent_v2_session_manager.dart';
import 'package:yudao_smart_education_app/core/storage/session_storage.dart';

class _CheckpointStorage extends SessionStorage {
  final records = <String, Map<String, dynamic>>{};

  @override
  Future<String?> agentStorageKey(String kind, String contextKey) async =>
      '7.$kind.$contextKey';

  @override
  Future<Map<String, dynamic>?> readAgentState(String key) async =>
      records[key];

  @override
  Future<void> saveAgentState(
    String key,
    Map<String, dynamic>? value, {
    String? expectedRequestId,
  }) async {
    if (expectedRequestId != null &&
        records[key]?['requestId'] != expectedRequestId) {
      return;
    }
    if (value == null) {
      records.remove(key);
    } else {
      records[key] = value;
    }
  }
}

class _FakeAgentV2Service extends AgentV2Service {
  @override
  Stream<AgentV2Event> chat({
    required String message,
    int? conversationId,
    int? selectedStudentId,
    String? requestId,
    List<int> attachmentIds = const <int>[],
  }) async* {
    yield AgentV2Event(
      type: 'status',
      data: <String, dynamic>{'conversationId': conversationId ?? 88},
    );
    yield const AgentV2Event(type: 'token', data: '逐字');
    yield const AgentV2Event(type: 'token', data: '回答');
    yield const AgentV2Event(type: 'result', data: '逐字回答');
    yield const AgentV2Event(type: 'done');
  }

  @override
  Future<List<Map<String, dynamic>>> getActions(int conversationId) async =>
      const <Map<String, dynamic>>[];

  @override
  Future<List<AgentMessage>> getMessages(
    int conversationId, {
    int? selectedStudentId,
    int? beforeId,
    List<int>? messageIds,
  }) async => <AgentMessage>[];

  @override
  Future<AgentApprovalRecoveryPage> recoverApprovals(
    int conversationId,
    int afterMessageId,
  ) async => const AgentApprovalRecoveryPage({}, null);
}

class _ControlledAgentV2Service extends _FakeAgentV2Service {
  final events = StreamController<AgentV2Event>();
  final replayEvents = StreamController<AgentV2Event>();
  final replayCalls = <(int, int, int)>[];
  final stops = <String>[];
  String? sentRequestId;
  int requests = 0;
  AgentTurnReceipt? receipt;
  final lookups = <String>[];
  List<AgentMessage> persisted = <AgentMessage>[];

  @override
  Future<List<AgentMessage>> getMessages(
    int conversationId, {
    int? selectedStudentId,
    int? beforeId,
    List<int>? messageIds,
  }) async => List<AgentMessage>.of(persisted);

  @override
  Stream<AgentV2Event> chat({
    required String message,
    int? conversationId,
    int? selectedStudentId,
    String? requestId,
    List<int> attachmentIds = const <int>[],
  }) {
    requests += 1;
    sentRequestId = requestId;
    return events.stream;
  }

  @override
  Future<void> stopTurn(String requestId) async => stops.add(requestId);

  @override
  Future<AgentTurnReceipt?> findTurn(
    String requestId, {
    int? selectedStudentId,
  }) async {
    lookups.add(requestId);
    return receipt;
  }

  @override
  Stream<AgentV2Event> replay({
    required int conversationId,
    required int assistantMessageId,
    required int after,
    int? selectedStudentId,
  }) {
    replayCalls.add((conversationId, assistantMessageId, after));
    return replayEvents.stream;
  }
}

class _ApprovalFollowupService extends _FakeAgentV2Service {
  int confirmed = 0;
  final polls = <String>[];

  @override
  Future<String> decideAction(int id, int conversationId, bool approved) async {
    expect((id, conversationId, approved), (17, 88, true));
    confirmed += 1;
    return 'approval-17';
  }

  @override
  Future<AgentApprovalContinuation?> continueApproval(String approvalId) async {
    polls.add(approvalId);
    if (polls.length == 1) {
      return const AgentApprovalContinuation(status: 'RUNNING');
    }
    return const AgentApprovalContinuation(status: 'COMPLETED', messageId: 99);
  }

  @override
  Future<List<AgentMessage>> getMessages(
    int conversationId, {
    int? selectedStudentId,
    int? beforeId,
    List<int>? messageIds,
  }) async => [
    const AgentMessage(id: 99, role: 'assistant', content: '审批后续分析'),
  ];
}

class _OtherDeviceApprovalService extends _FakeAgentV2Service {
  final discovery = <(int, int)>[];
  final polls = <String>[];
  bool complete = false;

  @override
  Future<AgentApprovalRecoveryPage> recoverApprovals(
    int conversationId,
    int afterMessageId,
  ) async {
    discovery.add((conversationId, afterMessageId));
    return afterMessageId == 0
        ? const AgentApprovalRecoveryPage({
            'server-approval': AgentApprovalContinuation(status: 'RUNNING'),
          }, 77)
        : const AgentApprovalRecoveryPage({}, null);
  }

  @override
  Future<AgentApprovalContinuation?> continueApproval(String approvalId) async {
    polls.add(approvalId);
    complete = true;
    return const AgentApprovalContinuation(status: 'COMPLETED', messageId: 99);
  }

  @override
  Future<List<AgentMessage>> getMessages(
    int conversationId, {
    int? selectedStudentId,
    int? beforeId,
    List<int>? messageIds,
  }) async => [
    const AgentMessage(id: 77, role: 'assistant', content: '原草案'),
    if (complete)
      const AgentMessage(
        id: 99,
        replyId: 77,
        role: 'assistant',
        content: '恢复分析',
      ),
  ];
}

void main() {
  testWidgets('进程恢复使用已保存的文本与游标，并保持孩子切换隔离', (tester) async {
    final storage = _CheckpointStorage();
    storage.records['7.turn.家长:33'] = {
      'requestId': 'existing-turn',
      'question': '问题',
      'createdAt': DateTime.now().millisecondsSinceEpoch,
      'cursor': 2,
      'answer': '已接收',
    };
    final service = _ControlledAgentV2Service()
      ..receipt = (conversationId: 88, assistantMessageId: 9);
    final manager = AgentV2SessionManager(service: service, storage: storage);
    await manager
        .resumeOrCreate(contextKey: '家长:34', selectedStudentId: 34)
        .restoreLatestTurn();
    expect(service.lookups, isEmpty);

    final session = manager.resumeOrCreate(
      contextKey: '家长:33',
      selectedStudentId: 33,
    );
    await session.restoreLatestTurn();
    expect(service.lookups, ['existing-turn']);
    expect(service.replayCalls, [(88, 9, 2)]);
    service.replayEvents.add(
      const AgentV2Event(type: 'result', id: 3, data: '已接收和续接'),
    );
    service.replayEvents.add(const AgentV2Event(type: 'done', id: 4));
    await tester.pump();
    expect(session.messages.last.content, '已接收和续接');
    expect(service.requests, 0);
    expect(storage.records, isEmpty);
    await manager.closeAll();
    unawaited(service.replayEvents.close());
  });
  testWidgets('无首帧时结束等待，并按原请求编号恢复而不重新提交', (tester) async {
    final service = _ControlledAgentV2Service()
      ..receipt = (conversationId: 88, assistantMessageId: 9);
    final session = AgentV2SessionState(
      service,
      answerTimeout: const Duration(seconds: 1),
    );
    await session.send('问题');
    await tester.pump(const Duration(seconds: 2));
    expect(session.sending, isFalse);
    expect(session.canRecover, isTrue);

    await session.recoverTurn();
    expect(service.lookups, [service.sentRequestId]);
    expect(service.replayCalls, [(88, 9, 0)]);
    service.replayEvents.add(
      const AgentV2Event(type: 'result', id: 1, data: '恢复的答案'),
    );
    service.replayEvents.add(const AgentV2Event(type: 'done', id: 2));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 150));
    expect(session.messages.last.content, '恢复的答案');
    expect(service.requests, 1);
    session.dispose();
    unawaited(service.events.close());
    unawaited(service.replayEvents.close());
  });
  test('SSE 生命周期属于会话，页面监听移除后仍完成打字机输出', () async {
    final session = AgentV2SessionState(_FakeAgentV2Service());
    void pageListener() {}
    session.addListener(pageListener);

    await session.send('请分析成绩');
    session.removeListener(pageListener); // 模拟页面切换，不停止会话。
    await Future<void>.delayed(const Duration(milliseconds: 150));

    expect(session.conversationId, 88);
    expect(session.messages.last.content, '逐字回答');
    expect(session.sending, isFalse);
    session.dispose();
  });

  test('家长切换孩子后使用相互独立的 Agent 会话上下文', () {
    final manager = AgentV2SessionManager.instance;
    final first = manager.resumeOrCreate(
      contextKey: '家长:101',
      selectedStudentId: 101,
    );
    final second = manager.resumeOrCreate(
      contextKey: '家长:102',
      selectedStudentId: 102,
    );

    expect(first, isNot(same(second)));
    expect(first.selectedStudentId, 101);
    expect(second.selectedStudentId, 102);
  });

  testWidgets('最终回答补齐未显示分片和诊断后缀，重复终态不重复全文', (tester) async {
    final service = _ControlledAgentV2Service();
    final session = AgentV2SessionState(service);
    await session.send('请检索');
    service.events
      ..add(const AgentV2Event(type: 'token', data: '你好🙂'))
      ..add(const AgentV2Event(type: 'result', data: '你好🙂\n检索提示：召回可能不完整。'))
      ..add(const AgentV2Event(type: 'result', data: '你好🙂\n检索提示：召回可能不完整。'))
      ..add(const AgentV2Event(type: 'done'));
    await service.events.close();
    await tester.pump(const Duration(seconds: 1));

    expect(session.messages.last.content, '你好🙂\n检索提示：召回可能不完整。');
    expect(session.sending, isFalse);
    expect(session.errorMessage, isNull);
    session.dispose();
  });

  testWidgets('服务端更正答案时清除旧队列，不让旧字符污染终态', (tester) async {
    final service = _ControlledAgentV2Service();
    final session = AgentV2SessionState(service);
    await session.send('查询');
    service.events.add(const AgentV2Event(type: 'token', data: '过时的候选回答'));
    await tester.pump(const Duration(milliseconds: 20));
    service.events
      ..add(const AgentV2Event(type: 'result', data: '经校验的回答🙂'))
      ..add(const AgentV2Event(type: 'done'));
    await service.events.close();
    await tester.pump(const Duration(seconds: 1));

    expect(session.messages.last.content, '经校验的回答🙂');
    expect(session.errorMessage, isNull);
    session.dispose();
  });

  testWidgets('已有分片后发生错误仍保留部分回答，done 不会把错误清除', (tester) async {
    final service = _ControlledAgentV2Service();
    service.persisted = const <AgentMessage>[
      AgentMessage(role: 'user', content: '查询', id: 3),
      AgentMessage(role: 'assistant', content: '', id: 4),
    ];
    final session = AgentV2SessionState(service);
    await session.send('查询');
    service.events
      ..add(
        const AgentV2Event(
          type: 'status',
          data: <String, int>{'conversationId': 88},
        ),
      )
      ..add(const AgentV2Event(type: 'token', data: '已经接收的部分🙂'))
      ..add(
        const AgentV2Event(
          type: 'error',
          data: <String, String>{'message': '上游中断'},
        ),
      )
      ..add(const AgentV2Event(type: 'result', data: '已经接收的部分🙂'))
      ..add(const AgentV2Event(type: 'done'));
    await service.events.close();
    await tester.pump(const Duration(seconds: 1));

    expect(session.messages.last.content, '已经接收的部分🙂');
    expect(session.sending, isFalse);
    expect(session.status, contains('上游中断'));
    expect(session.errorMessage, isNotNull);
    expect(session.messages.last.id, 4);
    session.dispose();
  });

  testWidgets('无终态的 EOF 和网络错误不自动重放可能已执行的工具', (tester) async {
    for (final networkError in [false, true]) {
      final service = _ControlledAgentV2Service();
      final session = AgentV2SessionState(service);
      await session.send('生成草案');
      service.events.add(const AgentV2Event(type: 'token', data: '部分内容'));
      if (networkError) service.events.addError(StateError('断线'));
      await service.events.close();
      await tester.pump(const Duration(seconds: 1));

      expect(service.requests, 1);
      expect(session.messages.last.content, '部分内容');
      expect(session.sending, isFalse);
      expect(session.errorMessage, contains('中断'));
      session.dispose();
    }
  });

  testWidgets('断线后按已收到的游标恢复同一轮，工具请求只提交一次', (tester) async {
    final service = _ControlledAgentV2Service();
    final session = AgentV2SessionState(service);
    await session.send('生成草案');
    service.events
      ..add(
        const AgentV2Event(
          type: 'status',
          id: 1,
          data: {'conversationId': 88, 'assistantMessageId': 99},
        ),
      )
      ..add(const AgentV2Event(type: 'token', id: 2, data: '已收到'));
    await service.events.close();
    expect(service.replayCalls, [(88, 99, 2)]);
    service.replayEvents
      ..add(const AgentV2Event(type: 'token', id: 2, data: '已收到'))
      ..add(const AgentV2Event(type: 'token', id: 3, data: '草案'))
      ..add(const AgentV2Event(type: 'result', id: 4, data: '已收到草案'))
      ..add(const AgentV2Event(type: 'done', id: 5));
    await service.replayEvents.close();
    await tester.pump(const Duration(seconds: 1));
    expect(service.requests, 1);
    expect(session.messages.last.content, '已收到草案');
    expect(session.errorMessage, isNull);
    expect(session.sending, isFalse);
    session.dispose();
  });

  testWidgets('确认一次后自动展示后续分析保存的消息', (tester) async {
    final service = _ApprovalFollowupService();
    final session = AgentV2SessionState(service, conversationId: 88);
    await session.handleAction(17, true);
    await tester.pump(const Duration(seconds: 2));
    expect(service.confirmed, 1);
    expect(service.polls, ['approval-17', 'approval-17']);
    expect(session.messages.single.id, 99);
    expect(session.approvalNotice, isEmpty);
    session.dispose();
  });

  testWidgets('新设备打开历史会话，从服务端发现并恢复待分析任务', (tester) async {
    final service = _OtherDeviceApprovalService();
    final manager = AgentV2SessionManager(service: service);
    final session = await manager.openConversation(88);
    expect(session.messages.single.id, 77);
    await tester.pump(const Duration(seconds: 2));
    expect(service.discovery, [(88, 0), (88, 77)]);
    expect(service.polls, ['server-approval']);
    expect(session.messages.map((item) => item.id), [77, 99]);
    await manager.closeAll();
  });

  test('手动停止保留已收到队列，不影响另一个后台会话', () async {
    final firstService = _ControlledAgentV2Service();
    final secondService = _ControlledAgentV2Service();
    final first = AgentV2SessionState(firstService);
    final second = AgentV2SessionState(secondService);
    await first.send('甲');
    await second.send('乙');
    firstService.events.add(
      const AgentV2Event(type: 'token', data: '停止前已收到🙂'),
    );
    secondService.events.add(const AgentV2Event(type: 'token', data: '后台继续'));
    await Future<void>.delayed(Duration.zero);
    await first.stop();
    secondService.events
      ..add(const AgentV2Event(type: 'result', data: '后台继续完成'))
      ..add(const AgentV2Event(type: 'done'));
    await secondService.events.close();
    await Future<void>.delayed(const Duration(milliseconds: 250));

    expect(first.messages.last.content, '停止前已收到🙂');
    expect(first.status, '已停止生成');
    expect(firstService.stops, [firstService.sentRequestId]);
    expect(secondService.stops, isEmpty);
    expect(second.messages.last.content, '后台继续完成');
    expect(second.errorMessage, isNull);
    unawaited(firstService.events.close());
    first.dispose();
    second.dispose();
  });
}
