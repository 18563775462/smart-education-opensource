import 'dart:async';
import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:yudao_smart_education_app/core/network/api_client.dart';
import 'package:yudao_smart_education_app/core/services/agent_v2_service.dart';
import 'package:yudao_smart_education_app/core/storage/session_storage.dart';

class _StreamingClient extends http.BaseClient {
  _StreamingClient(this.response);
  final Future<http.StreamedResponse> response;
  final request = Completer<http.AbortableRequest>();

  @override
  Future<http.StreamedResponse> send(http.BaseRequest outgoing) {
    request.complete(outgoing as http.AbortableRequest);
    return response;
  }
}

class ApprovalStorage extends SessionStorage {
  @override
  Future<String?> get streamToken async => 'token';

  @override
  Future<int?> get tenantId async => 3;
}

class ApprovalApi extends ApiClient {
  ApprovalApi(this.receipts);

  final List<Map<String, dynamic>> receipts;
  final calls = <(String, Object?)>[];

  @override
  Future<dynamic> post(
    String path, {
    Map<String, dynamic>? query,
    Object? body,
    bool authenticated = true,
    int? tenantId,
  }) async {
    calls.add((path, body));
    return receipts[calls.length - 1];
  }
}

void main() {
  test('SSE 等响应头超时，并中止底层请求', () async {
    final blocked = Completer<http.StreamedResponse>();
    final client = _StreamingClient(blocked.future);
    final service = AgentV2Service(
      storage: ApprovalStorage(),
      httpClient: client,
      connectTimeout: const Duration(milliseconds: 30),
    );
    final result = expectLater(
      service.chat(message: '问题'),
      emitsError(isA<TimeoutException>()),
    );
    final request = await client.request.future;
    await result;
    await request.abortTrigger!.timeout(const Duration(seconds: 1));
  });

  test('心跳延长 SSE 空闲期限，真实断流后释放连接', () async {
    final subscribed = Completer<void>();
    final body = StreamController<List<int>>(onListen: subscribed.complete);
    final client = _StreamingClient(
      Future.value(http.StreamedResponse(body.stream, 200)),
    );
    final service = AgentV2Service(
      storage: ApprovalStorage(),
      httpClient: client,
      idleTimeout: const Duration(milliseconds: 240),
    );
    final failed = Completer<Object>();
    final subscription = service
        .chat(message: '问题')
        .listen((_) {}, onError: failed.complete);
    await subscribed.future.timeout(const Duration(seconds: 1));
    await Future<void>.delayed(const Duration(milliseconds: 140));
    body.add(utf8.encode(': keep-alive\n\n'));
    await Future<void>.delayed(const Duration(milliseconds: 140));
    expect(failed.isCompleted, isFalse);
    expect(
      await failed.future.timeout(const Duration(seconds: 1)),
      isA<TimeoutException>(),
    );
    await subscription.cancel();
    await body.close();
  });

  test('审批先获取服务端编号，重复操作可直接读取原回执', () async {
    const id = '236f3cdf-44de-4797-a092-cf4ff73a224a';
    const base = '/ai/education-agent-v2/action/approval';
    final api = ApprovalApi(<Map<String, dynamic>>[
      {'approvalId': id, 'status': 'WAITING_APPROVAL'},
      {'approvalId': id, 'status': 'CANCELLED'},
      {'approvalId': id, 'status': 'CANCELLED'},
    ]);
    final service = AgentV2Service(apiClient: api);
    await service.decideAction(90, 12, false);
    await service.decideAction(90, 12, false);
    expect(api.calls.map((call) => call.$1), [
      '$base/start',
      '$base/$id/resume',
      '$base/start',
    ]);
    expect(api.calls[0].$2, {'actionId': 90, 'conversationId': 12});
    expect(api.calls[1].$2, {'approved': false});
  });

  test('SSE 在网络分块边界被拆分时仍可逐字解析', () async {
    final chunks = Stream<String>.fromIterable(<String>[
      'event: status\ndata: {"event":"status","agent":"super',
      'visor","data":{"conversationId":99}}\nid: 1\n\n',
      'event: token\ndata: {"event":"token","agent":"response_synthesizer","data":"你"}\n\n',
      'event: token\ndata: {"event":"token","agent":"response_synthesizer","data":"好"}\n\n',
      'event: done\ndata: {"event":"done","data":{"threadId":"99"}}\n\n',
    ]);

    final events = await AgentV2Service.decodeSse(chunks).toList();

    expect(events.map((event) => event.type), <String>[
      'status',
      'token',
      'token',
      'done',
    ]);
    expect((events.first.data as Map)['conversationId'], 99);
    expect(events.first.id, 1);
    expect(events[1].data, '你');
    expect(events[2].data, '好');
  });

  test('断线时丢弃尚未结束的 SSE 帧', () async {
    final events = await AgentV2Service.decodeSse(
      Stream.value(
        'event: token\ndata: {"data":"完整"}\nid: 1\n\n'
        'event: token\ndata: {"data":"未完成"}\nid: 2\n',
      ),
    ).toList();
    expect(events.map((event) => event.id), [1]);
  });

  test('后续分析使用已确认审批编号和当前会话凭据', () async {
    const approval = '236f3cdf-44de-4797-a092-cf4ff73a224a';
    final service = AgentV2Service(
      storage: ApprovalStorage(),
      agentBaseUrl: 'https://fixture.invalid/agent-v2-api',
      httpClient: MockClient((request) async {
        expect(request.method, 'POST');
        expect(
          request.url.path,
          '/agent-v2-api/api/v2/education-agent/approvals/$approval/continuation',
        );
        expect(request.headers['Authorization'], 'Bearer token');
        expect(request.headers['tenant-id'], '3');
        return http.Response(
          '{"continuation":{"status":"COMPLETED","messageId":9}}',
          200,
        );
      }),
    );
    expect((await service.continueApproval(approval))?.messageId, 9);
  });

  test('手动停止使用原始请求编号并独立于 SSE 连接', () async {
    final service = AgentV2Service(
      storage: ApprovalStorage(),
      agentBaseUrl: 'https://fixture.invalid/agent-v2-api',
      httpClient: MockClient((request) async {
        expect(request.method, 'POST');
        expect(
          request.url.path,
          '/agent-v2-api/api/v2/education-agent/chat-stream/stop',
        );
        expect(request.body, '{"requestId":"request-to-stop"}');
        expect(request.headers['tenant-id'], '3');
        return http.Response('{"status":"STOP_REQUESTED"}', 202);
      }),
    );
    await service.stopTurn('request-to-stop');
  });
}
