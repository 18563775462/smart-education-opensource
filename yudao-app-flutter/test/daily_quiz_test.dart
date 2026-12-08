import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yudao_smart_education_app/core/services/mobile_portal_service.dart';
import 'package:yudao_smart_education_app/features/learning/models/daily_quiz.dart';
import 'package:yudao_smart_education_app/features/learning/screens/daily_quiz_screen.dart';

void main() {
  test('daily quiz model hides answers until answered', () {
    final quiz = DailyQuiz.fromJson(<String, dynamic>{
      'status': 'IN_PROGRESS',
      'quizId': 8,
      'questionCount': 1,
      'answeredCount': 0,
      'correctCount': 0,
      'streakDays': 2,
      'totalCompletedDays': 3,
      'items': <Map<String, dynamic>>[
        <String, dynamic>{
          'itemId': 9,
          'seqNo': 1,
          'sourceType': 2,
          'sourceLabel': '知识库',
          'subjectName': '数学',
          'questionType': 1,
          'questionTypeLabel': '单选题',
          'stem': '1 + 1 = ?',
          'optionsJson': '[{"key":"A","content":"2"}]',
          'answered': false,
        },
      ],
    });

    expect(quiz.status, DailyQuiz.inProgress);
    expect(quiz.items.single.answered, isFalse);
    expect(quiz.items.single.correctAnswer, isNull);

    final updated = quiz.markAnswered(
      itemId: 9,
      answer: 'A',
      correct: true,
      correctAnswer: 'A',
      analysis: '基础计算',
      answeredCount: 1,
      correctCount: 1,
      completed: true,
      streakDays: 3,
      totalCompletedDays: 4,
    );

    expect(updated.status, DailyQuiz.completed);
    expect(updated.items.single.answered, isTrue);
    expect(updated.items.single.isCorrect, isTrue);
    expect(updated.correctCount, 1);
  });

  testWidgets('daily quiz starts, submits and shows feedback', (tester) async {
    final service = _FakeDailyQuizService();
    await tester.pumpWidget(
      MaterialApp(home: DailyQuizScreen(service: service)),
    );
    await tester.pumpAndSettle();

    expect(find.text('每日刷题'), findsOneWidget);
    expect(find.text('开始今日挑战'), findsOneWidget);

    await tester.tap(find.text('开始今日挑战'));
    await tester.pumpAndSettle();

    expect(find.text('第 1 题'), findsWidgets);
    await tester.tap(find.text('选项一'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('确认答案'));
    await tester.pumpAndSettle();

    expect(find.text('回答正确'), findsOneWidget);
    expect(find.text('解析内容'), findsOneWidget);
  });
}

class _FakeDailyQuizService extends MobilePortalService {
  @override
  Future<Map<String, dynamic>> dailyQuizToday() async => <String, dynamic>{
    'status': 'NOT_STARTED',
    'questionCount': 5,
    'answeredCount': 0,
    'correctCount': 0,
    'streakDays': 0,
    'totalCompletedDays': 0,
    'items': <dynamic>[],
  };

  @override
  Future<Map<String, dynamic>> startDailyQuiz({bool online = true}) async =>
      <String, dynamic>{
        'status': 'IN_PROGRESS',
        'quizId': 8,
        'questionCount': 5,
        'answeredCount': 0,
        'correctCount': 0,
        'streakDays': 0,
        'totalCompletedDays': 0,
        'items': List<Map<String, dynamic>>.generate(5, (index) {
          return <String, dynamic>{
            'itemId': 9 + index,
            'seqNo': index + 1,
            'sourceType': 2,
            'sourceLabel': '知识库',
            'subjectName': '数学',
            'questionType': 1,
            'questionTypeLabel': '单选题',
            'stem': '第 ${index + 1} 题',
            'optionsJson':
                '[{"key":"A","content":"选项一"},{"key":"B","content":"选项二"}]',
            'answered': false,
          };
        }),
      };

  @override
  Future<Map<String, dynamic>> submitDailyQuizAnswer({
    required int quizId,
    required int itemId,
    required String answer,
    int durationSeconds = 0,
  }) async => <String, dynamic>{
    'itemId': itemId,
    'correctFlag': answer == 'A',
    'correctAnswer': 'A',
    'analysis': '解析内容',
    'answeredCount': 1,
    'correctCount': 1,
    'questionCount': 5,
    'completed': false,
    'streakDays': 0,
    'totalCompletedDays': 0,
    'nextItemId': 10,
  };
}
