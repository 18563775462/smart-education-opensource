library;

import 'package:flutter_test/flutter_test.dart';
import 'package:yudao_smart_education_app/core/utils/json_safe.dart';
import 'package:yudao_smart_education_app/features/learning/models/daily_quiz.dart';
import 'package:yudao_smart_education_app/features/learning/screens/exam_practice_screen.dart';

/// 模型解析容错回归测试。
///
/// 背景：P1-14 分批替换硬转型。本轮覆盖验证者按风险排序的前几项：
/// 1. `ExamPractice.fromJson` —— 5 处硬转型，任一失败**整页练习打不开**
/// 2. `homework_list_screen` 的 `submission as Map?` —— 在 `initState`
///    同步执行，失败**直接红屏**
/// 3. `DailyQuiz.fromJson` / `DailyQuizItem.fromJson` —— 首页卡片数据
///
/// 这些测试锁定"字段缺失/类型漂移时降级而非抛异常"的行为。
void main() {
  group('DailyQuiz 解析容错', () {
    test('完整字段正常解析', () {
      final quiz = DailyQuiz.fromJson(<String, dynamic>{
        'status': 'inProgress',
        'quizId': 7,
        'questionCount': 5,
        'answeredCount': 2,
        'correctCount': 1,
        'streakDays': 3,
        'totalCompletedDays': 10,
        'aiQuestionCount': 1,
        'items': <dynamic>[],
      });
      expect(quiz.quizId, 7);
      expect(quiz.questionCount, 5);
      expect(quiz.answeredCount, 2);
      expect(quiz.streakDays, 3);
    });

    test('字段全部缺失时使用默认值而不抛异常', () {
      expect(
        () => DailyQuiz.fromJson(<String, dynamic>{}),
        returnsNormally,
        reason: '后端漏发字段不应让首页崩溃',
      );
      final quiz = DailyQuiz.fromJson(<String, dynamic>{});
      expect(quiz.quizId, isNull);
      expect(quiz.questionCount, 5, reason: '默认 5 题');
      expect(quiz.answeredCount, 0);
    });

    test('字段类型从 int 漂移为 String 仍可解析', () {
      final quiz = DailyQuiz.fromJson(<String, dynamic>{
        'quizId': '7',
        'questionCount': '5',
        'answeredCount': '2',
      });
      expect(quiz.quizId, 7);
      expect(quiz.questionCount, 5);
      expect(quiz.answeredCount, 2);
    });

    test('字段类型漂移为 double 仍可解析', () {
      final quiz = DailyQuiz.fromJson(<String, dynamic>{
        'quizId': 7.0,
        'questionCount': 5.0,
      });
      expect(quiz.quizId, 7);
      expect(quiz.questionCount, 5);
    });

    test('items 非 List 时降级为空列表', () {
      final quiz = DailyQuiz.fromJson(<String, dynamic>{
        'items': 'not a list',
      });
      expect(quiz.items, isEmpty);
    });

    test('items 元素全部非 Map 时为空列表（有 debug 日志可观测）', () {
      // 后端若把 items 误发成 [[1,2],[3]]，会静默丢失全部题目——
      // 表现为"今日无题"，比崩溃更难排查。现在会打 debugPrint。
      final quiz = DailyQuiz.fromJson(<String, dynamic>{
        'items': <dynamic>[
          <dynamic>[1, 2],
          <dynamic>[3],
        ],
      });
      expect(quiz.items, isEmpty);
    });

    test('items 内含非 Map 元素时被过滤', () {
      final quiz = DailyQuiz.fromJson(<String, dynamic>{
        'items': <dynamic>[
          <String, dynamic>{'itemId': 1},
          'bad',
          42,
          null,
        ],
      });
      expect(quiz.items, hasLength(1));
      expect(quiz.items.first.itemId, 1);
    });
  });

  group('DailyQuizItem 解析容错', () {
    test('itemId 缺失降级为 0 而非抛异常', () {
      expect(
        () => DailyQuizItem.fromJson(<String, dynamic>{}),
        returnsNormally,
      );
      final item = DailyQuizItem.fromJson(<String, dynamic>{});
      expect(item.itemId, 0);
      expect(item.seqNo, 1, reason: '默认序号 1');
    });

    test('itemId 为 String 数字仍可解析', () {
      final item = DailyQuizItem.fromJson(<String, dynamic>{'itemId': '12'});
      expect(item.itemId, 12);
    });
  });

  group('homework submission 安全取值', () {
    test('submission 为 Map 时正常取值', () {
      final map = jsonAsMapOrNull(<String, dynamic>{'id': 1, 'status': 1});
      expect(map, isNotNull);
      expect(map!['id'], 1);
    });

    test('submission 缺失时返回 null（不抛异常）', () {
      expect(jsonAsMapOrNull(null), isNull);
      expect(jsonAsMap(null), isEmpty);
    });

    test('submission 被发成数组时降级为 null（原硬转会红屏）', () {
      // 后端若把 submission 发成 List（如 [])，`as Map?` 会抛 TypeError，
      // 而该转型在 initState 同步执行 → 页面直接红屏。
      expect(() => jsonAsMapOrNull(<dynamic>[]), returnsNormally);
      expect(jsonAsMapOrNull(<dynamic>[]), isNull);
    });

    test('submission 被发成字符串时降级为 null', () {
      expect(() => jsonAsMapOrNull('unexpected'), returnsNormally);
      expect(jsonAsMapOrNull('unexpected'), isNull);
    });
  });

  group('ExamPractice 真实解析容错', () {
    // 直接构造真实类，避免"验证 json_safe 而非目标类"的假阳性。
    Map<String, dynamic> base() => <String, dynamic>{
      'id': 1,
      'title': '巩固练习',
      'state': 'PUBLISHED',
      'stage': 'PRACTICE',
      'deadline': DateTime.now()
          .add(const Duration(days: 1))
          .millisecondsSinceEpoch,
      'questions': <dynamic>[
        <String, dynamic>{
          'questionId': 10,
          'stem': '题干',
          'fullScore': 5,
        },
      ],
      'submissions': <dynamic>[],
    };

    test('完整字段正常解析', () {
      final task = ExamPractice.fromJson(base());
      expect(task.id, 1);
      expect(task.title, '巩固练习');
      expect(task.questions, hasLength(1));
      expect(task.questions.first.stem, '题干');
    });

    test('title/state/stage 缺失降级为空串而非抛异常', () {
      final json = base()
        ..remove('title')
        ..remove('state')
        ..remove('stage');
      expect(() => ExamPractice.fromJson(json), returnsNormally);
      final task = ExamPractice.fromJson(json);
      expect(task.title, '');
      expect(task.state, '');
    });

    test('deadline 缺失时保持 null 且 canSubmit 允许提交', () {
      final json = base()..remove('deadline');
      final task = ExamPractice.fromJson(json);
      expect(task.deadline, isNull, reason: '缺失时必须是 null 而不是 1970');
      expect(
        task.canSubmit,
        isTrue,
        reason: '数据缺失不应封死提交通道（原 ?? 0 会让此值为 false）',
      );
    });

    test('deadline 已过期时 canSubmit 为 false', () {
      final json = base()
        ..['deadline'] = DateTime.now()
            .subtract(const Duration(days: 1))
            .millisecondsSinceEpoch;
      final task = ExamPractice.fromJson(json);
      expect(task.canSubmit, isFalse);
    });

    test('questions 缺失降级为空列表', () {
      final json = base()..remove('questions');
      final task = ExamPractice.fromJson(json);
      expect(task.questions, isEmpty);
    });

    test('单题缺 stem 时被跳过而非整页失败（回归 R2）', () {
      // 关键回归：PracticeQuestion.fromJson 若保留 `value['stem'] as String`，
      // 会抛 TypeError（属 Error，不被 jsonAsList 的 on Exception 捕获），
      // 导致整页练习打不开——外层"单题容错"形同虚设。
      final json = base()
        ..['questions'] = <dynamic>[
          <String, dynamic>{'questionId': 10, 'stem': '题干', 'fullScore': 5},
          <String, dynamic>{'questionId': 11, 'fullScore': 5}, // 缺 stem
          <String, dynamic>{'questionId': 12, 'stem': '题干2', 'fullScore': 5},
        ];
      expect(
        () => ExamPractice.fromJson(json),
        returnsNormally,
        reason: '单题字段缺失不应让整页解析失败',
      );
      final task = ExamPractice.fromJson(json);
      expect(task.questions, hasLength(3), reason: '安全取值后 3 题都能解析');
      expect(task.questions[1].stem, '', reason: '缺失字段降级为空串');
    });

    test('submissions 缺失时 submission 为 null（回归 R3）', () {
      final json = base()..remove('submissions');
      expect(() => ExamPractice.fromJson(json), returnsNormally);
      expect(ExamPractice.fromJson(json).submission, isNull);
    });

    test('submissions 为 null 时 submission 为 null（回归 R3）', () {
      final json = base()..['submissions'] = null;
      expect(() => ExamPractice.fromJson(json), returnsNormally);
      expect(ExamPractice.fromJson(json).submission, isNull);
    });

    test('submissions 有内容时取第一条', () {
      final json = base()
        ..['submissions'] = <dynamic>[
          <String, dynamic>{'state': 'SUBMITTED'},
        ];
      expect(ExamPractice.fromJson(json).submission?['state'], 'SUBMITTED');
    });
  });
}
