import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yudao_smart_education_app/core/services/mobile_portal_service.dart';
import 'package:yudao_smart_education_app/features/learning/screens/exam_practice_screen.dart';
import 'package:yudao_smart_education_app/features/messages/screens/message_center_screen.dart';

class _Messages extends MobilePortalService {
  _Messages({this.failRead = false, this.bizId = 23});
  final bool failRead;
  final int bizId;
  final readIds = <int>[];
  @override
  Future<MobilePage> messagesPage({
    bool? unread,
    int pageNo = 1,
    int pageSize = 30,
  }) async => MobilePage(
    items: <Map<String, dynamic>>[
      <String, dynamic>{
        'id': 7,
        'bizType': 'EXAM_PRACTICE',
        'bizId': bizId,
        'title': '新学习任务通知',
        'content': '消息内嵌的旧题干与答案不得作为作答依据',
        'questionStem': '不可信消息题干',
        'answer': '不可信消息答案',
      },
    ],
    total: 1,
  );
  @override
  Future<void> markRead(int id) async {
    readIds.add(id);
    if (failRead) throw StateError('网络失败');
  }
}

class _Practice extends ExamPracticeService {
  _Practice({this.denied = false, this.failuresRemaining = 0});
  final bool denied;
  int failuresRemaining;
  final getIds = <int>[];
  @override
  Future<ExamPractice> get(int id) async {
    getIds.add(id);
    if (denied || failuresRemaining > 0) {
      if (failuresRemaining > 0) failuresRemaining--;
      throw StateError('当前账号已无权访问');
    }
    return ExamPractice.fromJson(<String, dynamic>{
      'id': id,
      'title': '服务器核验后的本人练习',
      'state': 'PUBLISHED',
      'stage': 'PRACTICE',
      'deadline': DateTime.now()
          .add(const Duration(days: 1))
          .millisecondsSinceEpoch,
      'questions': <Map<String, dynamic>>[
        <String, dynamic>{
          'questionId': 91,
          'stem': '服务器最新授权冻结题干',
          'fullScore': 100,
        },
      ],
      'submissions': <Map<String, dynamic>>[],
      'feedback': <Map<String, dynamic>>[],
    });
  }
}

void main() {
  testWidgets('学生消息只传业务编号导航并重新get本人练习，不使用消息题干答案', (tester) async {
    final messages = _Messages();
    final practice = _Practice();
    await tester.pumpWidget(
      MaterialApp(
        home: MessageCenterScreen(service: messages, practiceService: practice),
      ),
    );
    await tester.pumpAndSettle();
    expect(practice.getIds, isEmpty);
    await tester.tap(find.text('新学习任务通知'));
    await tester.pumpAndSettle();
    expect(messages.readIds, <int>[7]);
    expect(practice.getIds, <int>[23]);
    expect(find.byType(ExamPracticeDetailScreen), findsOneWidget);
    expect(find.text('服务器核验后的本人练习'), findsOneWidget);
    expect(find.text('服务器最新授权冻结题干'), findsOneWidget);
    expect(find.textContaining('不可信消息'), findsNothing);
    expect(find.textContaining('消息内嵌'), findsNothing);
    expect(tester.takeException(), isNull);
  });

  for (final parentMode in <bool>[true, false]) {
    testWidgets('家长消息不开放练习详情，兼容孩子上下文($parentMode)', (tester) async {
      final practice = _Practice();
      await tester.pumpWidget(
        MaterialApp(
          home: MessageCenterScreen(
            parentMode: parentMode,
            childId: parentMode ? null : 992201,
            service: _Messages(),
            practiceService: practice,
          ),
        ),
      );
      await tester.pumpAndSettle();
      await tester.tap(find.text('新学习任务通知'));
      await tester.pumpAndSettle();
      expect(practice.getIds, isEmpty);
      expect(find.byType(ExamPracticeDetailScreen), findsNothing);
      expect(find.text('该学习任务仅限学生本人查看'), findsOneWidget);
    });
  }

  testWidgets('旧消息不绕过当前权限，服务端拒绝后不展示缓存题目且可重新鉴权', (tester) async {
    final practice = _Practice(denied: true);
    await tester.pumpWidget(
      MaterialApp(
        home: MessageCenterScreen(
          service: _Messages(),
          practiceService: practice,
        ),
      ),
    );
    await tester.pumpAndSettle();
    await tester.tap(find.text('新学习任务通知'));
    await tester.pumpAndSettle();
    expect(practice.getIds, <int>[23]);
    expect(find.text('加载失败，点击重试'), findsOneWidget);
    expect(find.textContaining('不可信消息'), findsNothing);
    expect(find.byType(TextField), findsNothing);
    await tester.tap(find.text('加载失败，点击重试'));
    await tester.pumpAndSettle();
    expect(practice.getIds, <int>[23, 23]);
    expect(tester.takeException(), isNull);
  });

  testWidgets('详情连续两次失败仍保持错误状态，第三次重试真实成功', (tester) async {
    final practice = _Practice(failuresRemaining: 2);
    await tester.pumpWidget(
      MaterialApp(
        home: MessageCenterScreen(
          service: _Messages(),
          practiceService: practice,
        ),
      ),
    );
    await tester.pumpAndSettle();
    await tester.tap(find.text('新学习任务通知'));
    await tester.pumpAndSettle();
    expect(find.text('加载失败，点击重试'), findsOneWidget);
    expect(find.text('服务器核验后的本人练习'), findsNothing);
    await tester.tap(find.text('加载失败，点击重试'));
    await tester.pumpAndSettle();
    expect(find.text('加载失败，点击重试'), findsOneWidget);
    expect(find.text('服务器核验后的本人练习'), findsNothing);
    expect(tester.takeException(), isNull);
    await tester.tap(find.text('加载失败，点击重试'));
    await tester.pumpAndSettle();
    expect(practice.getIds, <int>[23, 23, 23]);
    expect(find.text('加载失败，点击重试'), findsNothing);
    expect(find.text('服务器核验后的本人练习'), findsOneWidget);
    expect(find.text('服务器最新授权冻结题干'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });

  testWidgets('消息已读更新弱网失败有错误提示且不静默跳转', (tester) async {
    final practice = _Practice();
    await tester.pumpWidget(
      MaterialApp(
        home: MessageCenterScreen(
          service: _Messages(failRead: true),
          practiceService: practice,
        ),
      ),
    );
    await tester.pumpAndSettle();
    await tester.tap(find.text('新学习任务通知'));
    await tester.pumpAndSettle();
    expect(practice.getIds, isEmpty);
    expect(find.text('消息已读状态更新失败，请重试'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });

  testWidgets('无效业务编号不会请求学生详情', (tester) async {
    final practice = _Practice();
    await tester.pumpWidget(
      MaterialApp(
        home: MessageCenterScreen(
          service: _Messages(bizId: 0),
          practiceService: practice,
        ),
      ),
    );
    await tester.pumpAndSettle();
    await tester.tap(find.text('新学习任务通知'));
    await tester.pumpAndSettle();
    expect(practice.getIds, isEmpty);
    expect(find.byType(ExamPracticeDetailScreen), findsNothing);
  });
}
