import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yudao_smart_education_app/core/services/mobile_portal_service.dart';
import 'package:yudao_smart_education_app/features/learning/models/wrong_question_snapshot.dart';
import 'package:yudao_smart_education_app/features/learning/screens/learning_hub_screen.dart';

void main() {
  test('仅核验快照可以显示正文，不回填当前题库兼容字段', () {
    final captured = WrongQuestionSnapshot.fromMap(<String, dynamic>{
      'snapshotStatus': 'CAPTURED',
      'questionStem': '原始题干',
      'questionContent': '当前题库新题干',
      'answer': '5',
      'analysis': '原始解析',
    });
    expect(captured.content, '原始题干');
    expect(captured.answer, '5');
    expect(captured.analysis, '原始解析');
    expect(captured.countLabel, '累计失分 — 次');
    final missingStem = WrongQuestionSnapshot.fromMap(<String, dynamic>{
      'snapshotStatus': 'CAPTURED',
      'questionContent': '当前题库新题干',
    });
    expect(missingStem.content, contains('题目内容缺失'));
    expect(missingStem.content, isNot(contains('当前题库新题干')));
  });

  for (final status in <String?>[
    'LEGACY_UNVERIFIED',
    'CORRUPT',
    null,
    'UNKNOWN',
  ]) {
    test('无核验快照($status)不展示当前题干、答案或解析', () {
      final snapshot = WrongQuestionSnapshot.fromMap(<String, dynamic>{
        'snapshotStatus': status,
        'questionStem': '不可信新题干',
        'questionContent': '不可信兼容题干',
        'answer': '9',
        'analysis': '不可信解析',
      });
      expect(snapshot.isVerified, false);
      expect(snapshot.content, isNot(contains('不可信')));
      expect(snapshot.answer, isNull);
      expect(snapshot.analysis, isNull);
    });
  }

  testWidgets('学生错题卡与详情注明最近失分快照及跨版本累计口径', (tester) async {
    await tester.pumpWidget(
      MaterialApp(
        home: LearningHubScreen(
          service: _ReviewService(snapshotStatus: 'CAPTURED'),
        ),
      ),
    );
    await tester.pumpAndSettle();
    expect(find.text('最近一次考试错题'), findsOneWidget);
    expect(find.text('计算题'), findsOneWidget);
    expect(find.text('累计失分 3 次'), findsOneWidget);
    expect(find.text(WrongQuestionSnapshot.countNote), findsOneWidget);
    await tester.ensureVisible(find.text('错题记录'));
    await tester.tap(find.text('错题记录'));
    await tester.pumpAndSettle();
    expect(find.text('错题详情'), findsOneWidget);
    expect(find.text('试卷题目编号：11'), findsOneWidget);
    expect(find.text('参考答案：5'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });

  for (final status in <String>['LEGACY_UNVERIFIED', 'CORRUPT']) {
    testWidgets('学生错题卡与详情隐藏无核验正文($status)', (tester) async {
      await tester.pumpWidget(
        MaterialApp(
          home: LearningHubScreen(
            service: _ReviewService(
              snapshotStatus: status,
              withEvidence: false,
            ),
          ),
        ),
      );
      await tester.pumpAndSettle();
      expect(find.text('计算题'), findsNothing);
      expect(find.textContaining('0%'), findsNothing);
      await tester.ensureVisible(find.text('错题记录'));
      await tester.tap(find.text('错题记录'));
      await tester.pumpAndSettle();
      expect(find.text('错题详情'), findsOneWidget);
      expect(find.text('计算题'), findsNothing);
      expect(find.text('参考答案：5'), findsNothing);
      expect(find.text('解析：原题解析'), findsNothing);
      expect(
        find.textContaining(status == 'CORRUPT' ? '暂时无法显示' : '无法还原'),
        findsWidgets,
      );
      expect(tester.takeException(), isNull);
    });
  }

  testWidgets('历史完成标记显示复练证据，不显示已掌握', (tester) async {
    await tester.pumpWidget(
      MaterialApp(home: LearningHubScreen(service: _ReviewService())),
    );
    await tester.pumpAndSettle();
    expect(find.text('已标记完成'), findsOneWidget);
    expect(find.textContaining('录入 1 次复练'), findsOneWidget);
    expect(find.text('已掌握'), findsNothing);
    expect(tester.takeException(), isNull);
  });

  testWidgets('旧响应缺证据时明确提示，不能推断掌握', (tester) async {
    await tester.pumpWidget(
      MaterialApp(
        home: LearningHubScreen(service: _ReviewService(withEvidence: false)),
      ),
    );
    await tester.pumpAndSettle();
    expect(find.text('还没有复习记录，做完复习题后会显示'), findsOneWidget);
    expect(find.text('已掌握'), findsNothing);
  });

  testWidgets('家长端仍无错题与学习计划，不请求两个接口', (tester) async {
    final service = _ReviewService();
    await tester.pumpWidget(
      MaterialApp(home: LearningHubScreen(childId: 1, service: service)),
    );
    await tester.pumpAndSettle();
    expect(service.wrongCalls, 0);
    expect(service.planCalls, 0);
    expect(find.textContaining('错题'), findsNothing);
    expect(find.textContaining('学习计划'), findsNothing);
  });
}

class _ReviewService extends MobilePortalService {
  _ReviewService({this.withEvidence = true, this.snapshotStatus});
  final bool withEvidence;
  final String? snapshotStatus;
  int wrongCalls = 0;
  int planCalls = 0;
  static const empty = MobilePage(items: <Map<String, dynamic>>[], total: 0);

  @override
  Future<MobilePage> wrongQuestionsPage({
    int? childId,
    int pageNo = 1,
    int pageSize = 20,
  }) async {
    wrongCalls++;
    return MobilePage(
      items: <Map<String, dynamic>>[
        <String, dynamic>{
          'id': 1,
          'masterStatus': 1,
          'subjectName': '数学',
          'snapshotStatus': snapshotStatus,
          'sourcePaperQuestionId': 11,
          'questionStem': '计算题',
          'questionContent': '不得回填的兼容题干',
          'wrongCount': 3,
          'answer': '5',
          'analysis': '原题解析',
          if (withEvidence)
            'reviewEvidence': <String, dynamic>{
              'description': '最近出错后录入 1 次复练，其中 1 次标记正确；不等于知识点掌握',
            },
        },
      ],
      total: 1,
    );
  }

  @override
  Future<MobilePage> learningPlansPage({
    int? childId,
    int pageNo = 1,
    int pageSize = 20,
  }) async {
    planCalls++;
    return empty;
  }

  @override
  Future<MobilePage> growthPage({
    int? childId,
    int pageNo = 1,
    int pageSize = 20,
  }) async => empty;

  @override
  Future<MobilePage> qualityPage({
    int? childId,
    int pageNo = 1,
    int pageSize = 20,
  }) async => empty;
}
