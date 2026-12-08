import 'package:flutter/foundation.dart';

import 'package:yudao_smart_education_app/core/utils/json_safe.dart';

class DailyQuiz {
  const DailyQuiz({
    required this.status,
    this.quizId,
    required this.questionCount,
    required this.answeredCount,
    required this.correctCount,
    required this.streakDays,
    required this.totalCompletedDays,
    required this.aiQuestionCount,
    required this.items,
  });

  static const notStarted = 'NOT_STARTED';
  static const inProgress = 'IN_PROGRESS';
  static const completed = 'COMPLETED';

  final String status;
  final int? quizId;
  final int questionCount;
  final int answeredCount;
  final int correctCount;
  final int streakDays;
  final int totalCompletedDays;
  final int aiQuestionCount;
  final List<DailyQuizItem> items;

  bool get isNotStarted => status == notStarted;
  bool get isCompleted => status == completed;

  factory DailyQuiz.fromJson(Map<String, dynamic> json) => DailyQuiz(
    status: json['status']?.toString() ?? notStarted,
    quizId: jsonAsIntOrNull(json['quizId']),
    questionCount: jsonAsInt(json['questionCount'], fallback: 5),
    answeredCount: jsonAsInt(json['answeredCount'], fallback: 0),
    correctCount: jsonAsInt(json['correctCount'], fallback: 0),
    streakDays: jsonAsInt(json['streakDays'], fallback: 0),
    totalCompletedDays: jsonAsInt(json['totalCompletedDays'], fallback: 0),
    aiQuestionCount: jsonAsInt(json['aiQuestionCount'], fallback: 0),
    items: _parseItems(json['items']),
  );

  /// 解析题目列表。
  ///
  /// 与直接 `jsonAsMapList` 的区别：若 `items` 是非空数组但**没有任何元素
  /// 能解析成 Map**（例如后端误发成 `[[1,2],[3]]`），说明是结构性数据异常，
  /// 此时打一条 debug 日志。否则"题目全部消失"会以"今日无题"的形式静默
  /// 呈现给用户，比崩溃更难排查。
  static List<DailyQuizItem> _parseItems(Object? raw) {
    final parsed = jsonAsMapList(raw)
        .whereType<Map>()
        .map((item) => DailyQuizItem.fromJson(Map<String, dynamic>.from(item)))
        .toList(growable: false);
    if (parsed.isEmpty && raw is List && raw.isNotEmpty) {
      debugPrint(
        '[DailyQuiz] items 有 ${raw.length} 个元素但全部解析失败，'
        '首元素类型=${raw.first.runtimeType}，请检查后端字段格式',
      );
    }
    return parsed;
  }

  DailyQuiz markAnswered({
    required int itemId,
    required String answer,
    required bool correct,
    required String? correctAnswer,
    required String? analysis,
    required int answeredCount,
    required int correctCount,
    required bool completed,
    required int streakDays,
    required int totalCompletedDays,
  }) {
    return DailyQuiz(
      status: completed ? DailyQuiz.completed : status,
      quizId: quizId,
      questionCount: questionCount,
      answeredCount: answeredCount,
      correctCount: correctCount,
      streakDays: streakDays,
      totalCompletedDays: totalCompletedDays,
      aiQuestionCount: aiQuestionCount,
      items: items
          .map(
            (item) => item.itemId == itemId
                ? item.markAnswered(
                    answer: answer,
                    correct: correct,
                    correctAnswer: correctAnswer,
                    analysis: analysis,
                  )
                : item,
          )
          .toList(growable: false),
    );
  }
}

class DailyQuizItem {
  const DailyQuizItem({
    required this.itemId,
    required this.seqNo,
    required this.sourceType,
    required this.sourceLabel,
    this.questionId,
    this.subjectId,
    required this.subjectName,
    required this.questionType,
    required this.questionTypeLabel,
    this.difficultyLevel,
    required this.stem,
    this.optionsJson,
    required this.knowledgePointNames,
    required this.answered,
    this.studentAnswer,
    this.correctFlag,
    this.correctAnswer,
    this.analysis,
  });

  final int itemId;
  final int seqNo;
  final int sourceType;
  final String sourceLabel;
  final int? questionId;
  final int? subjectId;
  final String subjectName;
  final int questionType;
  final String questionTypeLabel;
  final int? difficultyLevel;
  final String stem;
  final String? optionsJson;
  final List<String> knowledgePointNames;
  final bool answered;
  final String? studentAnswer;
  final bool? correctFlag;
  final String? correctAnswer;
  final String? analysis;

  bool get isCorrect => correctFlag == true;
  bool get isJudge => questionType == 3;
  bool get isMultiChoice => questionType == 2;

  factory DailyQuizItem.fromJson(Map<String, dynamic> json) => DailyQuizItem(
    // 用安全取值：后端漏发 itemId 时不再抛 TypeError 导致整页解析失败。
    itemId: jsonAsInt(json['itemId']),
    seqNo: jsonAsInt(json['seqNo'], fallback: 1),
    sourceType: jsonAsInt(json['sourceType'], fallback: 2),
    sourceLabel: json['sourceLabel']?.toString() ?? '知识库',
    questionId: jsonAsIntOrNull(json['questionId']),
    subjectId: jsonAsIntOrNull(json['subjectId']),
    subjectName: json['subjectName']?.toString() ?? '学科',
    questionType: jsonAsInt(json['questionType'], fallback: 1),
    questionTypeLabel: json['questionTypeLabel']?.toString() ?? '题目',
    difficultyLevel: jsonAsIntOrNull(json['difficultyLevel']),
    stem: json['stem']?.toString() ?? '',
    optionsJson: json['optionsJson']?.toString(),
    knowledgePointNames:
        jsonAsStringList(json['knowledgePointNames'])
            .map((item) => item.toString())
            .where((item) => item.isNotEmpty)
            .toList(growable: false),
    answered: json['answered'] == true,
    studentAnswer: json['studentAnswer']?.toString(),
    correctFlag: json['correctFlag'] == null
        ? null
        : jsonAsBool(json['correctFlag']),
    correctAnswer: json['correctAnswer']?.toString(),
    analysis: json['analysis']?.toString(),
  );

  DailyQuizItem markAnswered({
    required String answer,
    required bool correct,
    required String? correctAnswer,
    required String? analysis,
  }) => DailyQuizItem(
    itemId: itemId,
    seqNo: seqNo,
    sourceType: sourceType,
    sourceLabel: sourceLabel,
    questionId: questionId,
    subjectId: subjectId,
    subjectName: subjectName,
    questionType: questionType,
    questionTypeLabel: questionTypeLabel,
    difficultyLevel: difficultyLevel,
    stem: stem,
    optionsJson: optionsJson,
    knowledgePointNames: knowledgePointNames,
    answered: true,
    studentAnswer: answer,
    correctFlag: correct,
    correctAnswer: correctAnswer,
    analysis: analysis,
  );
}
