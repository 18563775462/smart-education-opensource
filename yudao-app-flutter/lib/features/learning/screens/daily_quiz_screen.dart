import 'dart:async';
import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:yudao_smart_education_app/core/services/mobile_portal_service.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_dashboard_widgets.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_feedback.dart';
import 'package:yudao_smart_education_app/features/learning/models/daily_quiz.dart';
import 'package:yudao_smart_education_app/utils/formula_text.dart';

const _quizGradient = <Color>[Color(0xFF4D6BFE), Color(0xFF7A61F5)];
const _quizWarm = Color(0xFFFF9F43);

/// 首页每日刷题入口卡片。只读取今日状态，不会自动生成题目。
class DailyQuizEntryCard extends StatefulWidget {
  const DailyQuizEntryCard({super.key, this.service});

  final MobilePortalService? service;

  @override
  State<DailyQuizEntryCard> createState() => _DailyQuizEntryCardState();
}

class _DailyQuizEntryCardState extends State<DailyQuizEntryCard> {
  late final MobilePortalService _service =
      widget.service ?? MobilePortalService();
  DailyQuiz? _quiz;
  bool _loading = true;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    try {
      final data = await _service.dailyQuizToday();
      if (!mounted) return;
      setState(() {
        _quiz = DailyQuiz.fromJson(data);
        _loading = false;
      });
    } on Object {
      if (!mounted) return;
      setState(() => _loading = false);
    }
  }

  Future<void> _open() async {
    await Navigator.of(context).push<void>(
      MaterialPageRoute<void>(
        builder: (_) => DailyQuizScreen(service: _service),
      ),
    );
    if (mounted) _load();
  }

  @override
  Widget build(BuildContext context) {
    final quiz = _quiz;
    final total = quiz?.questionCount ?? 5;
    final answered = quiz?.answeredCount ?? 0;
    final streak = quiz?.streakDays ?? 0;
    final completed = quiz?.isCompleted ?? false;
    return Semantics(
      button: true,
      label: completed ? '每日刷题，今日已完成' : '每日刷题，每天五道题',
      child: Material(
        color: Colors.transparent,
        borderRadius: BorderRadius.circular(22),
        child: InkWell(
          borderRadius: BorderRadius.circular(22),
          onTap: _open,
          child: Ink(
            decoration: BoxDecoration(
              gradient: const LinearGradient(
                begin: Alignment.topLeft,
                end: Alignment.bottomRight,
                colors: _quizGradient,
              ),
              borderRadius: BorderRadius.circular(22),
              boxShadow: const <BoxShadow>[
                BoxShadow(
                  color: Color(0x334D6BFE),
                  blurRadius: 18,
                  offset: Offset(0, 8),
                ),
              ],
            ),
            child: ClipRRect(
              borderRadius: BorderRadius.circular(22),
              child: Stack(
                children: <Widget>[
                  const Positioned(
                    right: -28,
                    top: -34,
                    child: _GlowCircle(size: 120, opacity: 0.12),
                  ),
                  const Positioned(
                    right: 46,
                    bottom: -46,
                    child: _GlowCircle(size: 90, opacity: 0.08),
                  ),
                  Padding(
                    padding: const EdgeInsets.fromLTRB(18, 17, 16, 16),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: <Widget>[
                        Row(
                          children: <Widget>[
                            Container(
                              width: 34,
                              height: 34,
                              alignment: Alignment.center,
                              decoration: BoxDecoration(
                                color: Colors.white.withValues(alpha: 0.18),
                                borderRadius: BorderRadius.circular(11),
                              ),
                              child: const Icon(
                                Icons.bolt_rounded,
                                color: Colors.white,
                                size: 21,
                              ),
                            ),
                            const SizedBox(width: 10),
                            const Expanded(
                              child: Text(
                                '每日刷题',
                                style: TextStyle(
                                  color: Colors.white,
                                  fontSize: 19,
                                  fontWeight: FontWeight.w900,
                                ),
                              ),
                            ),
                            Container(
                              padding: const EdgeInsets.symmetric(
                                horizontal: 10,
                                vertical: 5,
                              ),
                              decoration: BoxDecoration(
                                color: Colors.white.withValues(alpha: 0.16),
                                borderRadius: BorderRadius.circular(99),
                              ),
                              child: Row(
                                mainAxisSize: MainAxisSize.min,
                                children: <Widget>[
                                  const Icon(
                                    Icons.local_fire_department_rounded,
                                    color: _quizWarm,
                                    size: 15,
                                  ),
                                  const SizedBox(width: 3),
                                  Text(
                                    streak > 0 ? '连续 $streak 天' : '开始打卡',
                                    style: const TextStyle(
                                      color: Colors.white,
                                      fontSize: 11,
                                      fontWeight: FontWeight.w700,
                                    ),
                                  ),
                                ],
                              ),
                            ),
                          ],
                        ),
                        const SizedBox(height: 9),
                        Text(
                          _loading
                              ? '正在读取今日进度…'
                              : completed
                              ? '今日已完成，明天继续保持'
                              : answered > 0
                              ? '已答 $answered 题 · 继续保持'
                              : '每天 5 道随机题 · 覆盖全部学科',
                          style: TextStyle(
                            color: Colors.white.withValues(alpha: 0.82),
                            fontSize: 12,
                          ),
                        ),
                        const SizedBox(height: 15),
                        Row(
                          children: <Widget>[
                            Expanded(
                              child: Row(
                                children: <Widget>[
                                  for (var index = 0; index < total; index++)
                                    Padding(
                                      padding: const EdgeInsets.only(right: 6),
                                      child: _EntryDot(
                                        filled: index < answered,
                                        completed: completed,
                                      ),
                                    ),
                                ],
                              ),
                            ),
                            Container(
                              padding: const EdgeInsets.symmetric(
                                horizontal: 13,
                                vertical: 8,
                              ),
                              decoration: BoxDecoration(
                                color: Colors.white,
                                borderRadius: BorderRadius.circular(99),
                              ),
                              child: Row(
                                mainAxisSize: MainAxisSize.min,
                                children: <Widget>[
                                  Text(
                                    completed
                                        ? '已完成'
                                        : answered > 0
                                        ? '$answered/$total'
                                        : '去挑战',
                                    style: const TextStyle(
                                      color: Color(0xFF4D6BFE),
                                      fontSize: 12,
                                      fontWeight: FontWeight.w800,
                                    ),
                                  ),
                                  const SizedBox(width: 2),
                                  Icon(
                                    completed
                                        ? Icons.check_circle_rounded
                                        : Icons.arrow_forward_rounded,
                                    color: const Color(0xFF4D6BFE),
                                    size: 16,
                                  ),
                                ],
                              ),
                            ),
                          ],
                        ),
                      ],
                    ),
                  ),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}

class _EntryDot extends StatelessWidget {
  const _EntryDot({required this.filled, required this.completed});

  final bool filled;
  final bool completed;

  @override
  Widget build(BuildContext context) => AnimatedContainer(
    duration: const Duration(milliseconds: 220),
    width: filled ? 18 : 8,
    height: 8,
    decoration: BoxDecoration(
      color: filled ? Colors.white : Colors.white.withValues(alpha: 0.35),
      borderRadius: BorderRadius.circular(99),
    ),
  );
}

class _GlowCircle extends StatelessWidget {
  const _GlowCircle({required this.size, required this.opacity});

  final double size;
  final double opacity;

  @override
  Widget build(BuildContext context) => Container(
    width: size,
    height: size,
    decoration: BoxDecoration(
      color: Colors.white.withValues(alpha: opacity),
      shape: BoxShape.circle,
    ),
  );
}

class DailyQuizScreen extends StatefulWidget {
  const DailyQuizScreen({super.key, this.service});

  final MobilePortalService? service;

  @override
  State<DailyQuizScreen> createState() => _DailyQuizScreenState();
}

class _DailyQuizScreenState extends State<DailyQuizScreen> {
  late final MobilePortalService _service =
      widget.service ?? MobilePortalService();
  DailyQuiz? _quiz;
  bool _loading = true;
  bool _starting = false;
  bool _submitting = false;
  String? _error;
  bool _online = true;
  bool _showResult = false;
  bool _reviewMode = false;
  int _currentIndex = 0;
  String? _singleAnswer;
  final Set<String> _multiAnswers = <String>{};
  DateTime _questionStartedAt = DateTime.now();

  @override
  void initState() {
    super.initState();
    _loadToday();
  }

  Future<void> _loadToday() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final data = await _service.dailyQuizToday();
      if (!mounted) return;
      final quiz = DailyQuiz.fromJson(data);
      setState(() {
        _quiz = quiz;
        _loading = false;
        _showResult = quiz.isCompleted;
        _reviewMode = false;
        _currentIndex = quiz.isCompleted
            ? 0
            : _firstUnansweredIndex(quiz.items);
        _loadSelectionFromItem();
      });
    } on Object catch (error) {
      if (!mounted) return;
      setState(() {
        _loading = false;
        _error = error.toString();
      });
    }
  }

  Future<void> _start() async {
    if (_starting) return;
    setState(() => _starting = true);
    try {
      final data = await _service.startDailyQuiz(online: _online);
      if (!mounted) return;
      final quiz = DailyQuiz.fromJson(data);
      if (quiz.items.isEmpty) {
        throw const FormatException('今日暂无可练习题目');
      }
      setState(() {
        _quiz = quiz;
        _starting = false;
        _showResult = false;
        _reviewMode = false;
        _currentIndex = _firstUnansweredIndex(quiz.items);
        _loadSelectionFromItem();
      });
    } on Object catch (error) {
      if (!mounted) return;
      setState(() => _starting = false);
      MobileFeedback.showSnackBar(
        context,
        SnackBar(
          content: Text(
            error.toString().contains('暂无可练习题目')
                ? '今日暂无可练习题目，请联系老师补充题库'
                : '开始挑战失败，请稍后重试',
          ),
        ),
      );
    }
  }

  int _firstUnansweredIndex(List<DailyQuizItem> items) {
    final index = items.indexWhere((item) => !item.answered);
    return index < 0 ? 0 : index;
  }

  void _loadSelectionFromItem() {
    final item = _currentItem;
    _singleAnswer = null;
    _multiAnswers.clear();
    _questionStartedAt = DateTime.now();
    if (item == null || !item.answered) return;
    if (item.isMultiChoice) {
      _multiAnswers.addAll(_parseMultiKeys(item.studentAnswer));
    } else {
      _singleAnswer = item.studentAnswer;
    }
  }

  DailyQuizItem? get _currentItem {
    final items = _quiz?.items ?? const <DailyQuizItem>[];
    if (_currentIndex < 0 || _currentIndex >= items.length) return null;
    return items[_currentIndex];
  }

  bool get _selectionReady {
    final item = _currentItem;
    if (item == null) return false;
    if (item.isMultiChoice) return _multiAnswers.isNotEmpty;
    return _singleAnswer != null && _singleAnswer!.isNotEmpty;
  }

  String get _answerValue {
    final item = _currentItem;
    if (item != null && item.isMultiChoice) {
      return jsonEncode(_multiAnswers.toList()..sort());
    }
    return _singleAnswer ?? '';
  }

  Future<void> _submit() async {
    final quiz = _quiz;
    final item = _currentItem;
    if (quiz == null || item == null || !_selectionReady || _submitting) return;
    setState(() => _submitting = true);
    try {
      final result = await _service.submitDailyQuizAnswer(
        quizId: quiz.quizId!,
        itemId: item.itemId,
        answer: _answerValue,
        durationSeconds: DateTime.now()
            .difference(_questionStartedAt)
            .inSeconds,
      );
      if (!mounted) return;
      final updated = quiz.markAnswered(
        itemId: item.itemId,
        answer: _answerValue,
        correct: result['correctFlag'] == true,
        correctAnswer: result['correctAnswer']?.toString(),
        analysis: result['analysis']?.toString(),
        answeredCount: (result['answeredCount'] as num?)?.toInt() ?? 0,
        correctCount: (result['correctCount'] as num?)?.toInt() ?? 0,
        completed: result['completed'] == true,
        streakDays: (result['streakDays'] as num?)?.toInt() ?? quiz.streakDays,
        totalCompletedDays:
            (result['totalCompletedDays'] as num?)?.toInt() ??
            quiz.totalCompletedDays,
      );
      setState(() {
        _quiz = updated;
        _submitting = false;
        // 交由用户点击结果入口进入结果页，避免提前置位的标志导致下一题反馈被跳过。
        _showResult = false;
      });
    } on Object catch (error) {
      if (!mounted) return;
      setState(() => _submitting = false);
      MobileFeedback.showSnackBar(
        context,
        SnackBar(content: Text('提交未成功，请检查网络后重试：$error')),
      );
    }
  }

  void _goToIndex(int index) {
    final items = _quiz?.items ?? const <DailyQuizItem>[];
    if (index < 0 || index >= items.length) return;
    setState(() {
      _currentIndex = index;
      _showResult = false;
      _loadSelectionFromItem();
    });
  }

  void _next() {
    final items = _quiz?.items ?? const <DailyQuizItem>[];
    if (_currentIndex >= items.length - 1) {
      _finish();
      return;
    }
    setState(() {
      _currentIndex++;
      _showResult = false;
      _loadSelectionFromItem();
    });
  }

  void _finish() {
    final quiz = _quiz;
    if (quiz != null && quiz.isCompleted) {
      setState(() => _showResult = true);
      return;
    }
    final items = quiz?.items ?? const <DailyQuizItem>[];
    final index = _firstUnansweredIndex(items);
    setState(() {
      _currentIndex = index;
      _showResult = false;
      _loadSelectionFromItem();
    });
  }

  void _openReview({int index = 0}) {
    setState(() {
      _reviewMode = true;
      _showResult = false;
      _currentIndex = index;
      _loadSelectionFromItem();
    });
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: MobilePalette.canvasOf(context),
      appBar: AppBar(
        title: const Text('每日刷题'),
        actions: <Widget>[
          if (!_loading && _quiz != null && !_quiz!.isNotStarted)
            Padding(
              padding: const EdgeInsets.only(right: 14),
              child: Center(child: _StreakPill(days: _quiz!.streakDays)),
            ),
        ],
      ),
      body: _buildBody(),
    );
  }

  Widget _buildBody() {
    if (_loading) {
      return const Center(child: CircularProgressIndicator());
    }
    if (_error != null) {
      return _QuizError(onRetry: _loadToday);
    }
    final quiz = _quiz;
    if (quiz == null) {
      return _QuizError(onRetry: _loadToday);
    }
    if (quiz.isNotStarted) {
      return Column(
        children: <Widget>[
          Expanded(child: _buildIntro(quiz)),
          _IntroStartBar(starting: _starting, onStart: _start),
        ],
      );
    }
    if (_showResult && quiz.isCompleted) {
      return _DailyQuizResult(
        quiz: quiz,
        onReview: (index) => _openReview(index: index),
        onClose: () => Navigator.of(context).pop(),
      );
    }
    return _buildQuestion(quiz);
  }

  Widget _buildIntro(DailyQuiz quiz) {
    final subjectCount = quiz.items
        .map((item) => item.subjectName)
        .toSet()
        .length;
    return ListView(
      padding: const EdgeInsets.fromLTRB(16, 16, 16, 28),
      children: <Widget>[
        _QuizHero(
          streakDays: quiz.streakDays,
          totalCompletedDays: quiz.totalCompletedDays,
        ),
        const SizedBox(height: 16),
        MobileSectionCard(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              const Text(
                '今日挑战',
                style: TextStyle(
                  color: MobilePalette.ink,
                  fontSize: 17,
                  fontWeight: FontWeight.w800,
                ),
              ),
              const SizedBox(height: 14),
              Row(
                children: <Widget>[
                  const _IntroMetric(
                    icon: Icons.quiz_outlined,
                    color: MobilePalette.blue,
                    value: '5',
                    label: '道题',
                  ),
                  const _IntroMetric(
                    icon: Icons.timer_outlined,
                    color: MobilePalette.orange,
                    value: '约 5',
                    label: '分钟',
                  ),
                  _IntroMetric(
                    icon: Icons.menu_book_outlined,
                    color: MobilePalette.green,
                    value: subjectCount > 0 ? '$subjectCount' : '全部',
                    label: '学科',
                  ),
                ],
              ),
              const SizedBox(height: 16),
              Container(
                padding: const EdgeInsets.all(13),
                decoration: BoxDecoration(
                  color: MobilePalette.sky,
                  borderRadius: BorderRadius.circular(14),
                ),
                child: const Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    _SourceLine(
                      icon: Icons.replay_rounded,
                      color: Color(0xFFED4B5E),
                      title: '错题巩固',
                      description: '从近期错题的知识点中召回同类题',
                    ),
                    SizedBox(height: 10),
                    _SourceLine(
                      icon: Icons.auto_stories_rounded,
                      color: MobilePalette.blue,
                      title: '知识库随机',
                      description: '按学科轮转抽取已审核题库题目',
                    ),
                    SizedBox(height: 10),
                    _SourceLine(
                      icon: Icons.auto_awesome_rounded,
                      color: MobilePalette.purple,
                      title: '智能出题',
                      description: '联网生成一道新题，失败自动使用题库',
                    ),
                  ],
                ),
              ),
            ],
          ),
        ),
        const SizedBox(height: 14),
        MobileSectionCard(
          padding: const EdgeInsets.fromLTRB(16, 8, 10, 8),
          child: SwitchListTile(
            contentPadding: EdgeInsets.zero,
            value: _online,
            onChanged: (value) => setState(() => _online = value),
            activeThumbColor: MobilePalette.blue,
            title: const Text(
              '加入 1 道智能题',
              style: TextStyle(
                color: MobilePalette.ink,
                fontWeight: FontWeight.w700,
                fontSize: 14,
              ),
            ),
            subtitle: const Text(
              '需要联网，模型不可用时自动使用知识库题目',
              style: TextStyle(color: MobilePalette.muted, fontSize: 12),
            ),
            secondary: const Icon(
              Icons.cloud_sync_outlined,
              color: MobilePalette.purple,
            ),
          ),
        ),
        const SizedBox(height: 8),
      ],
    );
  }

  Widget _buildQuestion(DailyQuiz quiz) {
    final item = _currentItem;
    if (item == null) return _QuizError(onRetry: _loadToday);
    final answered = item.answered;
    return Column(
      children: <Widget>[
        Padding(
          padding: const EdgeInsets.fromLTRB(16, 12, 16, 0),
          child: _QuizProgress(
            quiz: quiz,
            currentIndex: _currentIndex,
            onTapIndex: _goToIndex,
          ),
        ),
        Expanded(
          child: ListView(
            padding: const EdgeInsets.fromLTRB(16, 14, 16, 18),
            children: <Widget>[
              _QuestionCard(
                item: item,
                selectedSingle: _singleAnswer,
                selectedMulti: _multiAnswers,
                onSelectSingle: answered
                    ? null
                    : (value) => setState(() => _singleAnswer = value),
                onToggleMulti: answered
                    ? null
                    : (value, selected) {
                        setState(() {
                          if (selected) {
                            _multiAnswers.add(value);
                          } else {
                            _multiAnswers.remove(value);
                          }
                        });
                      },
              ),
              if (answered) ...<Widget>[
                const SizedBox(height: 14),
                _AnswerFeedback(item: item),
              ],
            ],
          ),
        ),
        _QuizBottomBar(
          answered: answered,
          selectionReady: _selectionReady,
          submitting: _submitting,
          reviewMode: _reviewMode,
          completed: quiz.isCompleted,
          isLast: _currentIndex >= quiz.items.length - 1,
          onPrevious: _currentIndex > 0
              ? () => _goToIndex(_currentIndex - 1)
              : null,
          onSubmit: _submit,
          onNext: _next,
          onFinish: _finish,
        ),
      ],
    );
  }
}

class _IntroStartBar extends StatelessWidget {
  const _IntroStartBar({required this.starting, required this.onStart});

  final bool starting;
  final Future<void> Function() onStart;

  @override
  Widget build(BuildContext context) => SafeArea(
    top: false,
    child: Container(
      padding: const EdgeInsets.fromLTRB(16, 10, 16, 8),
      decoration: const BoxDecoration(
        color: Colors.white,
        border: Border(top: BorderSide(color: MobilePalette.border)),
      ),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: <Widget>[
          SizedBox(
            width: double.infinity,
            height: 50,
            child: FilledButton(
              onPressed: starting ? null : onStart,
              style: FilledButton.styleFrom(
                backgroundColor: MobilePalette.blue,
                shape: RoundedRectangleBorder(
                  borderRadius: BorderRadius.circular(15),
                ),
              ),
              child: starting
                  ? const Row(
                      mainAxisAlignment: MainAxisAlignment.center,
                      children: <Widget>[
                        SizedBox(
                          width: 18,
                          height: 18,
                          child: CircularProgressIndicator(
                            strokeWidth: 2,
                            color: Colors.white,
                          ),
                        ),
                        SizedBox(width: 10),
                        Text('正在智能组题…'),
                      ],
                    )
                  : const Text(
                      '开始今日挑战',
                      style: TextStyle(
                        fontSize: 16,
                        fontWeight: FontWeight.w800,
                      ),
                    ),
            ),
          ),
          const SizedBox(height: 6),
          const Text(
            '每天 0 点更新，完成后不能修改答案。坚持打卡，养成每日练习习惯。',
            textAlign: TextAlign.center,
            style: TextStyle(
              color: MobilePalette.muted,
              fontSize: 11,
              height: 1.4,
            ),
          ),
        ],
      ),
    ),
  );
}

class _QuizHero extends StatelessWidget {
  const _QuizHero({required this.streakDays, required this.totalCompletedDays});

  final int streakDays;
  final int totalCompletedDays;

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.fromLTRB(20, 22, 20, 20),
    decoration: BoxDecoration(
      gradient: const LinearGradient(
        begin: Alignment.topLeft,
        end: Alignment.bottomRight,
        colors: _quizGradient,
      ),
      borderRadius: BorderRadius.circular(24),
      boxShadow: const <BoxShadow>[
        BoxShadow(
          color: Color(0x334D6BFE),
          blurRadius: 20,
          offset: Offset(0, 9),
        ),
      ],
    ),
    child: Stack(
      children: <Widget>[
        const Positioned(
          right: -18,
          top: -30,
          child: _GlowCircle(size: 110, opacity: 0.10),
        ),
        Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            Row(
              children: <Widget>[
                Container(
                  padding: const EdgeInsets.symmetric(
                    horizontal: 10,
                    vertical: 5,
                  ),
                  decoration: BoxDecoration(
                    color: Colors.white.withValues(alpha: 0.16),
                    borderRadius: BorderRadius.circular(99),
                  ),
                  child: const Text(
                    'DAILY 5',
                    style: TextStyle(
                      color: Colors.white,
                      fontSize: 11,
                      fontWeight: FontWeight.w900,
                      letterSpacing: 1.2,
                    ),
                  ),
                ),
                const Spacer(),
                const Icon(
                  Icons.local_fire_department_rounded,
                  color: _quizWarm,
                  size: 18,
                ),
                const SizedBox(width: 4),
                Text(
                  streakDays > 0 ? '连续 $streakDays 天' : '今天开始打卡',
                  style: const TextStyle(
                    color: Colors.white,
                    fontSize: 12,
                    fontWeight: FontWeight.w700,
                  ),
                ),
              ],
            ),
            const SizedBox(height: 16),
            const Text(
              '每天 5 题\n把进步变成习惯',
              style: TextStyle(
                color: Colors.white,
                fontSize: 26,
                height: 1.28,
                fontWeight: FontWeight.w900,
              ),
            ),
            const SizedBox(height: 9),
            Text(
              totalCompletedDays > 0
                  ? '已累计完成 $totalCompletedDays 天，继续保持'
                  : '覆盖全部学科，随机出题，答完立即看解析',
              style: TextStyle(
                color: Colors.white.withValues(alpha: 0.82),
                fontSize: 13,
              ),
            ),
          ],
        ),
      ],
    ),
  );
}

class _IntroMetric extends StatelessWidget {
  const _IntroMetric({
    required this.icon,
    required this.color,
    required this.value,
    required this.label,
  });

  final IconData icon;
  final Color color;
  final String value;
  final String label;

  @override
  Widget build(BuildContext context) => Expanded(
    child: Column(
      children: <Widget>[
        Container(
          width: 40,
          height: 40,
          decoration: BoxDecoration(
            color: color.withValues(alpha: 0.10),
            borderRadius: BorderRadius.circular(12),
          ),
          child: Icon(icon, color: color, size: 21),
        ),
        const SizedBox(height: 7),
        Text(
          value,
          style: const TextStyle(
            color: MobilePalette.ink,
            fontSize: 17,
            fontWeight: FontWeight.w900,
          ),
        ),
        const SizedBox(height: 2),
        Text(
          label,
          style: const TextStyle(color: MobilePalette.muted, fontSize: 11),
        ),
      ],
    ),
  );
}

class _SourceLine extends StatelessWidget {
  const _SourceLine({
    required this.icon,
    required this.color,
    required this.title,
    required this.description,
  });

  final IconData icon;
  final Color color;
  final String title;
  final String description;

  @override
  Widget build(BuildContext context) => Row(
    children: <Widget>[
      Icon(icon, color: color, size: 19),
      const SizedBox(width: 9),
      Expanded(
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            Text(
              title,
              style: const TextStyle(
                color: MobilePalette.ink,
                fontSize: 13,
                fontWeight: FontWeight.w700,
              ),
            ),
            Text(
              description,
              style: const TextStyle(
                color: MobilePalette.muted,
                fontSize: 11,
                height: 1.4,
              ),
            ),
          ],
        ),
      ),
    ],
  );
}

class _QuizProgress extends StatelessWidget {
  const _QuizProgress({
    required this.quiz,
    required this.currentIndex,
    required this.onTapIndex,
  });

  final DailyQuiz quiz;
  final int currentIndex;
  final ValueChanged<int> onTapIndex;

  @override
  Widget build(BuildContext context) => Column(
    children: <Widget>[
      Row(
        children: <Widget>[
          Text(
            '第 ${currentIndex + 1} 题',
            style: const TextStyle(
              color: MobilePalette.ink,
              fontSize: 16,
              fontWeight: FontWeight.w900,
            ),
          ),
          Text(
            ' / 共 ${quiz.questionCount} 题',
            style: const TextStyle(color: MobilePalette.muted, fontSize: 12),
          ),
          const Spacer(),
          Text(
            '已答对 ${quiz.correctCount} 题',
            style: const TextStyle(
              color: MobilePalette.green,
              fontSize: 12,
              fontWeight: FontWeight.w700,
            ),
          ),
        ],
      ),
      const SizedBox(height: 9),
      Row(
        children: <Widget>[
          for (var index = 0; index < quiz.items.length; index++)
            Expanded(
              child: Padding(
                padding: EdgeInsets.only(
                  right: index == quiz.items.length - 1 ? 0 : 6,
                ),
                child: Semantics(
                  button: true,
                  label: '第 ${index + 1} 题',
                  child: GestureDetector(
                    behavior: HitTestBehavior.opaque,
                    onTap: () => onTapIndex(index),
                    child: AnimatedContainer(
                      duration: const Duration(milliseconds: 180),
                      height: 6,
                      decoration: BoxDecoration(
                        color: _progressColor(quiz.items[index], index),
                        borderRadius: BorderRadius.circular(99),
                      ),
                    ),
                  ),
                ),
              ),
            ),
        ],
      ),
    ],
  );

  Color _progressColor(DailyQuizItem item, int index) {
    if (item.answered) {
      return item.isCorrect ? MobilePalette.green : const Color(0xFFED4B5E);
    }
    if (index == currentIndex) return MobilePalette.blue;
    return MobilePalette.border;
  }
}

class _QuestionCard extends StatelessWidget {
  const _QuestionCard({
    required this.item,
    required this.selectedSingle,
    required this.selectedMulti,
    required this.onSelectSingle,
    required this.onToggleMulti,
  });

  final DailyQuizItem item;
  final String? selectedSingle;
  final Set<String> selectedMulti;
  final ValueChanged<String>? onSelectSingle;
  final void Function(String value, bool selected)? onToggleMulti;

  @override
  Widget build(BuildContext context) {
    final options = _parseOptions(item.optionsJson);
    final correctKeys = _correctKeys(item);
    final studentKeys = item.isMultiChoice
        ? _parseMultiKeys(item.studentAnswer)
        : <String>{if (item.studentAnswer != null) item.studentAnswer!};
    return MobileSectionCard(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Wrap(
            spacing: 6,
            runSpacing: 6,
            children: <Widget>[
              _Pill(
                label: item.subjectName,
                color: MobilePalette.blue,
                background: MobilePalette.sky,
              ),
              _Pill(
                label: item.sourceLabel,
                color: item.sourceType == 1
                    ? const Color(0xFFED4B5E)
                    : MobilePalette.purple,
                background: item.sourceType == 1
                    ? const Color(0xFFFFEFF1)
                    : const Color(0xFFF1EDFF),
              ),
              _Pill(
                label: item.questionTypeLabel,
                color: MobilePalette.muted,
                background: MobilePalette.canvas,
              ),
            ],
          ),
          const SizedBox(height: 14),
          SelectableText(
            _plainText(item.stem),
            style: const TextStyle(
              color: MobilePalette.ink,
              fontSize: 17,
              height: 1.65,
              fontWeight: FontWeight.w600,
            ),
          ),
          if (item.knowledgePointNames.isNotEmpty) ...<Widget>[
            const SizedBox(height: 12),
            Wrap(
              spacing: 6,
              runSpacing: 6,
              children: item.knowledgePointNames
                  .map(
                    (point) => Container(
                      padding: const EdgeInsets.symmetric(
                        horizontal: 8,
                        vertical: 4,
                      ),
                      decoration: BoxDecoration(
                        color: MobilePalette.sky,
                        borderRadius: BorderRadius.circular(99),
                      ),
                      child: Text(
                        point,
                        style: const TextStyle(
                          color: MobilePalette.blue,
                          fontSize: 11,
                        ),
                      ),
                    ),
                  )
                  .toList(growable: false),
            ),
          ],
          const SizedBox(height: 18),
          if (item.isJudge)
            Row(
              children: <Widget>[
                Expanded(
                  child: _JudgeOption(
                    label: '正确',
                    icon: Icons.check_rounded,
                    value: 'true',
                    selected:
                        selectedSingle == 'true' ||
                        (item.answered && studentKeys.contains('true')),
                    correct: item.answered && correctKeys.contains('true'),
                    wrong:
                        item.answered &&
                        studentKeys.contains('true') &&
                        !correctKeys.contains('true'),
                    onTap: onSelectSingle == null
                        ? null
                        : () => onSelectSingle!('true'),
                  ),
                ),
                const SizedBox(width: 10),
                Expanded(
                  child: _JudgeOption(
                    label: '错误',
                    icon: Icons.close_rounded,
                    value: 'false',
                    selected:
                        selectedSingle == 'false' ||
                        (item.answered && studentKeys.contains('false')),
                    correct: item.answered && correctKeys.contains('false'),
                    wrong:
                        item.answered &&
                        studentKeys.contains('false') &&
                        !correctKeys.contains('false'),
                    onTap: onSelectSingle == null
                        ? null
                        : () => onSelectSingle!('false'),
                  ),
                ),
              ],
            )
          else
            Column(
              children: <Widget>[
                if (item.isMultiChoice)
                  const Padding(
                    padding: EdgeInsets.only(bottom: 9),
                    child: Text(
                      '多选题，请选择全部正确选项',
                      style: TextStyle(
                        color: MobilePalette.muted,
                        fontSize: 11,
                      ),
                    ),
                  ),
                for (var index = 0; index < options.length; index++)
                  Padding(
                    padding: const EdgeInsets.only(bottom: 9),
                    child: _OptionTile(
                      option: options[index],
                      selected: item.isMultiChoice
                          ? selectedMulti.contains(options[index]['key'])
                          : selectedSingle == options[index]['key'],
                      correct:
                          item.answered &&
                          correctKeys.contains(options[index]['key']),
                      wrong:
                          item.answered &&
                          studentKeys.contains(options[index]['key']) &&
                          !correctKeys.contains(options[index]['key']),
                      onTap: item.isMultiChoice
                          ? onToggleMulti == null
                                ? null
                                : () => onToggleMulti!(
                                    options[index]['key']!,
                                    selectedMulti.contains(
                                      options[index]['key'],
                                    ),
                                  )
                          : onSelectSingle == null
                          ? null
                          : () => onSelectSingle!(options[index]['key']!),
                    ),
                  ),
              ],
            ),
        ],
      ),
    );
  }
}

class _Pill extends StatelessWidget {
  const _Pill({
    required this.label,
    required this.color,
    required this.background,
  });

  final String label;
  final Color color;
  final Color background;

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.symmetric(horizontal: 9, vertical: 4),
    decoration: BoxDecoration(
      color: background,
      borderRadius: BorderRadius.circular(99),
    ),
    child: Text(
      label,
      style: TextStyle(color: color, fontSize: 11, fontWeight: FontWeight.w700),
    ),
  );
}

class _OptionTile extends StatelessWidget {
  const _OptionTile({
    required this.option,
    required this.selected,
    required this.correct,
    required this.wrong,
    required this.onTap,
  });

  final Map<String, String> option;
  final bool selected;
  final bool correct;
  final bool wrong;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    final background = correct
        ? const Color(0xFFE8F8F1)
        : wrong
        ? const Color(0xFFFFEFF1)
        : selected
        ? MobilePalette.sky
        : Colors.white;
    final border = correct
        ? MobilePalette.green
        : wrong
        ? const Color(0xFFED4B5E)
        : selected
        ? MobilePalette.blue
        : MobilePalette.border;
    final keyColor = correct
        ? MobilePalette.green
        : wrong
        ? const Color(0xFFED4B5E)
        : selected
        ? MobilePalette.blue
        : MobilePalette.muted;
    return Material(
      color: background,
      borderRadius: BorderRadius.circular(14),
      child: InkWell(
        borderRadius: BorderRadius.circular(14),
        onTap: onTap,
        child: Container(
          padding: const EdgeInsets.fromLTRB(12, 11, 12, 11),
          decoration: BoxDecoration(
            border: Border.all(
              color: border,
              width: selected || correct || wrong ? 1.4 : 1,
            ),
            borderRadius: BorderRadius.circular(14),
          ),
          child: Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Container(
                width: 28,
                height: 28,
                alignment: Alignment.center,
                decoration: BoxDecoration(
                  color: keyColor.withValues(alpha: 0.10),
                  shape: BoxShape.circle,
                ),
                child: Text(
                  option['key'] ?? '?',
                  style: TextStyle(
                    color: keyColor,
                    fontWeight: FontWeight.w900,
                    fontSize: 13,
                  ),
                ),
              ),
              const SizedBox(width: 10),
              Expanded(
                child: Text(
                  option['content'] ?? '',
                  style: const TextStyle(
                    color: MobilePalette.ink,
                    fontSize: 14,
                    height: 1.5,
                  ),
                ),
              ),
              if (correct)
                const Icon(
                  Icons.check_circle_rounded,
                  color: MobilePalette.green,
                  size: 19,
                )
              else if (wrong)
                const Icon(
                  Icons.cancel_rounded,
                  color: Color(0xFFED4B5E),
                  size: 19,
                ),
            ],
          ),
        ),
      ),
    );
  }
}

class _JudgeOption extends StatelessWidget {
  const _JudgeOption({
    required this.label,
    required this.icon,
    required this.value,
    required this.selected,
    required this.correct,
    required this.wrong,
    required this.onTap,
  });

  final String label;
  final IconData icon;
  final String value;
  final bool selected;
  final bool correct;
  final bool wrong;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    final color = correct
        ? MobilePalette.green
        : wrong
        ? const Color(0xFFED4B5E)
        : selected
        ? MobilePalette.blue
        : MobilePalette.muted;
    return Material(
      color: correct
          ? const Color(0xFFE8F8F1)
          : wrong
          ? const Color(0xFFFFEFF1)
          : selected
          ? MobilePalette.sky
          : Colors.white,
      borderRadius: BorderRadius.circular(14),
      child: InkWell(
        borderRadius: BorderRadius.circular(14),
        onTap: onTap,
        child: Container(
          padding: const EdgeInsets.symmetric(vertical: 18),
          decoration: BoxDecoration(
            border: Border.all(
              color: color == MobilePalette.muted
                  ? MobilePalette.border
                  : color,
              width: selected || correct || wrong ? 1.4 : 1,
            ),
            borderRadius: BorderRadius.circular(14),
          ),
          child: Column(
            children: <Widget>[
              Icon(icon, color: color, size: 26),
              const SizedBox(height: 5),
              Text(
                label,
                style: TextStyle(
                  color: color,
                  fontSize: 14,
                  fontWeight: FontWeight.w800,
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

class _AnswerFeedback extends StatelessWidget {
  const _AnswerFeedback({required this.item});

  final DailyQuizItem item;

  @override
  Widget build(BuildContext context) {
    final correct = item.isCorrect;
    final color = correct ? MobilePalette.green : const Color(0xFFED4B5E);
    return MobileSectionCard(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Row(
            children: <Widget>[
              Icon(
                correct ? Icons.check_circle_rounded : Icons.cancel_rounded,
                color: color,
                size: 24,
              ),
              const SizedBox(width: 8),
              Text(
                correct ? '回答正确' : '回答错误',
                style: TextStyle(
                  color: color,
                  fontSize: 16,
                  fontWeight: FontWeight.w900,
                ),
              ),
              const Spacer(),
              if (correct)
                const Text(
                  '+1',
                  style: TextStyle(
                    color: MobilePalette.green,
                    fontWeight: FontWeight.w900,
                  ),
                ),
            ],
          ),
          if (!correct && item.studentAnswer != null) ...<Widget>[
            const SizedBox(height: 10),
            Text(
              '你的答案：${_displayAnswer(item.studentAnswer!, item.questionType)}',
              style: const TextStyle(
                color: MobilePalette.muted,
                fontSize: 12,
                height: 1.5,
              ),
            ),
          ],
          const SizedBox(height: 12),
          Container(
            width: double.infinity,
            padding: const EdgeInsets.all(12),
            decoration: BoxDecoration(
              color: MobilePalette.canvas,
              borderRadius: BorderRadius.circular(12),
            ),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                const Text(
                  '正确答案',
                  style: TextStyle(
                    color: MobilePalette.ink,
                    fontSize: 12,
                    fontWeight: FontWeight.w800,
                  ),
                ),
                const SizedBox(height: 4),
                Text(
                  _displayAnswer(item.correctAnswer ?? '', item.questionType),
                  style: const TextStyle(
                    color: MobilePalette.ink,
                    fontSize: 14,
                    fontWeight: FontWeight.w700,
                  ),
                ),
                if ((item.analysis ?? '').isNotEmpty) ...<Widget>[
                  const SizedBox(height: 10),
                  const Text(
                    '解析',
                    style: TextStyle(
                      color: MobilePalette.ink,
                      fontSize: 12,
                      fontWeight: FontWeight.w800,
                    ),
                  ),
                  const SizedBox(height: 4),
                  Text(
                    _plainText(item.analysis),
                    style: const TextStyle(
                      color: MobilePalette.muted,
                      fontSize: 13,
                      height: 1.55,
                    ),
                  ),
                ],
              ],
            ),
          ),
        ],
      ),
    );
  }
}

class _QuizBottomBar extends StatelessWidget {
  const _QuizBottomBar({
    required this.answered,
    required this.selectionReady,
    required this.submitting,
    required this.reviewMode,
    required this.completed,
    required this.isLast,
    required this.onPrevious,
    required this.onSubmit,
    required this.onNext,
    required this.onFinish,
  });

  final bool answered;
  final bool selectionReady;
  final bool submitting;
  final bool reviewMode;
  final bool completed;
  final bool isLast;
  final VoidCallback? onPrevious;
  final VoidCallback onSubmit;
  final VoidCallback onNext;
  final VoidCallback onFinish;

  @override
  Widget build(BuildContext context) => SafeArea(
    top: false,
    child: Container(
      padding: const EdgeInsets.fromLTRB(16, 10, 16, 10),
      decoration: const BoxDecoration(
        color: Colors.white,
        border: Border(top: BorderSide(color: MobilePalette.border)),
      ),
      child: Row(
        children: <Widget>[
          if (onPrevious != null)
            Padding(
              padding: const EdgeInsets.only(right: 8),
              child: IconButton(
                tooltip: '上一题',
                onPressed: onPrevious,
                icon: const Icon(Icons.arrow_back_rounded),
              ),
            ),
          Expanded(
            child: SizedBox(
              height: 48,
              child: !answered
                  ? FilledButton(
                      onPressed: selectionReady && !submitting
                          ? onSubmit
                          : null,
                      style: FilledButton.styleFrom(
                        backgroundColor: MobilePalette.blue,
                        shape: RoundedRectangleBorder(
                          borderRadius: BorderRadius.circular(14),
                        ),
                      ),
                      child: submitting
                          ? const SizedBox(
                              width: 18,
                              height: 18,
                              child: CircularProgressIndicator(
                                strokeWidth: 2,
                                color: Colors.white,
                              ),
                            )
                          : const Text(
                              '确认答案',
                              style: TextStyle(fontWeight: FontWeight.w800),
                            ),
                    )
                  : isLast
                  ? FilledButton(
                      onPressed: onFinish,
                      style: FilledButton.styleFrom(
                        backgroundColor: MobilePalette.blue,
                        shape: RoundedRectangleBorder(
                          borderRadius: BorderRadius.circular(14),
                        ),
                      ),
                      child: Text(
                        reviewMode
                            ? '返回今日结果'
                            : completed
                            ? '查看今日结果'
                            : '继续未答题',
                        style: const TextStyle(fontWeight: FontWeight.w800),
                      ),
                    )
                  : OutlinedButton(
                      onPressed: onNext,
                      style: OutlinedButton.styleFrom(
                        foregroundColor: MobilePalette.blue,
                        side: const BorderSide(color: MobilePalette.blue),
                        shape: RoundedRectangleBorder(
                          borderRadius: BorderRadius.circular(14),
                        ),
                      ),
                      child: const Text(
                        '下一题',
                        style: TextStyle(fontWeight: FontWeight.w800),
                      ),
                    ),
            ),
          ),
        ],
      ),
    ),
  );
}

class _DailyQuizResult extends StatelessWidget {
  const _DailyQuizResult({
    required this.quiz,
    required this.onReview,
    required this.onClose,
  });

  final DailyQuiz quiz;
  final ValueChanged<int> onReview;
  final VoidCallback onClose;

  @override
  Widget build(BuildContext context) {
    final total = quiz.questionCount == 0 ? 1 : quiz.questionCount;
    final rate = quiz.correctCount / total;
    final sourceStats = <String, List<int>>{};
    for (final item in quiz.items) {
      final stat = sourceStats.putIfAbsent(item.sourceLabel, () => <int>[0, 0]);
      stat[0] += item.isCorrect ? 1 : 0;
      stat[1] += 1;
    }
    return ListView(
      padding: const EdgeInsets.fromLTRB(16, 16, 16, 28),
      children: <Widget>[
        Container(
          padding: const EdgeInsets.fromLTRB(20, 22, 20, 20),
          decoration: BoxDecoration(
            gradient: const LinearGradient(
              begin: Alignment.topLeft,
              end: Alignment.bottomRight,
              colors: _quizGradient,
            ),
            borderRadius: BorderRadius.circular(24),
            boxShadow: const <BoxShadow>[
              BoxShadow(
                color: Color(0x334D6BFE),
                blurRadius: 20,
                offset: Offset(0, 9),
              ),
            ],
          ),
          child: Column(
            children: <Widget>[
              Text(
                _resultTitle(rate),
                style: const TextStyle(
                  color: Colors.white,
                  fontSize: 22,
                  fontWeight: FontWeight.w900,
                ),
              ),
              const SizedBox(height: 6),
              Text(
                _resultSubtitle(rate),
                style: TextStyle(
                  color: Colors.white.withValues(alpha: 0.82),
                  fontSize: 12,
                ),
              ),
              const SizedBox(height: 18),
              SizedBox(
                width: 136,
                height: 136,
                child: Stack(
                  alignment: Alignment.center,
                  children: <Widget>[
                    SizedBox.expand(
                      child: CircularProgressIndicator(
                        value: rate,
                        strokeWidth: 11,
                        backgroundColor: Colors.white.withValues(alpha: 0.18),
                        color: Colors.white,
                        strokeCap: StrokeCap.round,
                      ),
                    ),
                    Column(
                      mainAxisSize: MainAxisSize.min,
                      children: <Widget>[
                        Text(
                          '${quiz.correctCount}',
                          style: const TextStyle(
                            color: Colors.white,
                            fontSize: 38,
                            height: 1,
                            fontWeight: FontWeight.w900,
                          ),
                        ),
                        Text(
                          '/ $total 题',
                          style: TextStyle(
                            color: Colors.white.withValues(alpha: 0.82),
                            fontSize: 12,
                          ),
                        ),
                      ],
                    ),
                  ],
                ),
              ),
              const SizedBox(height: 16),
              Container(
                padding: const EdgeInsets.symmetric(
                  horizontal: 14,
                  vertical: 8,
                ),
                decoration: BoxDecoration(
                  color: Colors.white.withValues(alpha: 0.16),
                  borderRadius: BorderRadius.circular(99),
                ),
                child: Row(
                  mainAxisSize: MainAxisSize.min,
                  children: <Widget>[
                    const Icon(
                      Icons.local_fire_department_rounded,
                      color: _quizWarm,
                      size: 17,
                    ),
                    const SizedBox(width: 4),
                    Text(
                      quiz.streakDays > 0
                          ? '已连续打卡 ${quiz.streakDays} 天'
                          : '完成今日打卡',
                      style: const TextStyle(
                        color: Colors.white,
                        fontSize: 12,
                        fontWeight: FontWeight.w700,
                      ),
                    ),
                  ],
                ),
              ),
            ],
          ),
        ),
        const SizedBox(height: 14),
        Row(
          children: <Widget>[
            Expanded(
              child: _ResultMetric(
                label: '正确率',
                value: '${(rate * 100).round()}%',
                color: MobilePalette.blue,
              ),
            ),
            const SizedBox(width: 10),
            Expanded(
              child: _ResultMetric(
                label: '答对',
                value: '${quiz.correctCount} 题',
                color: MobilePalette.green,
              ),
            ),
            const SizedBox(width: 10),
            Expanded(
              child: _ResultMetric(
                label: '累计打卡',
                value: '${quiz.totalCompletedDays} 天',
                color: MobilePalette.orange,
              ),
            ),
          ],
        ),
        const SizedBox(height: 14),
        if (sourceStats.isNotEmpty)
          MobileSectionCard(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                const Text(
                  '今日题目来源',
                  style: TextStyle(
                    color: MobilePalette.ink,
                    fontSize: 16,
                    fontWeight: FontWeight.w800,
                  ),
                ),
                const SizedBox(height: 12),
                for (final entry in sourceStats.entries)
                  Padding(
                    padding: const EdgeInsets.only(bottom: 8),
                    child: Row(
                      children: <Widget>[
                        _Pill(
                          label: entry.key,
                          color: MobilePalette.purple,
                          background: const Color(0xFFF1EDFF),
                        ),
                        const Spacer(),
                        Text(
                          '答对 ${entry.value[0]} / ${entry.value[1]}',
                          style: const TextStyle(
                            color: MobilePalette.muted,
                            fontSize: 12,
                          ),
                        ),
                      ],
                    ),
                  ),
              ],
            ),
          ),
        const SizedBox(height: 14),
        MobileSectionCard(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              const Text(
                '今日题目回顾',
                style: TextStyle(
                  color: MobilePalette.ink,
                  fontSize: 16,
                  fontWeight: FontWeight.w800,
                ),
              ),
              const SizedBox(height: 6),
              for (final item in quiz.items)
                InkWell(
                  borderRadius: BorderRadius.circular(12),
                  onTap: () => onReview(quiz.items.indexOf(item)),
                  child: Padding(
                    padding: const EdgeInsets.symmetric(vertical: 9),
                    child: Row(
                      children: <Widget>[
                        Container(
                          width: 26,
                          height: 26,
                          alignment: Alignment.center,
                          decoration: BoxDecoration(
                            color: item.isCorrect
                                ? const Color(0xFFE8F8F1)
                                : const Color(0xFFFFEFF1),
                            borderRadius: BorderRadius.circular(8),
                          ),
                          child: Text(
                            '${item.seqNo}',
                            style: TextStyle(
                              color: item.isCorrect
                                  ? MobilePalette.green
                                  : const Color(0xFFED4B5E),
                              fontSize: 12,
                              fontWeight: FontWeight.w800,
                            ),
                          ),
                        ),
                        const SizedBox(width: 10),
                        Expanded(
                          child: Text(
                            _plainText(item.stem),
                            maxLines: 2,
                            overflow: TextOverflow.ellipsis,
                            style: const TextStyle(
                              color: MobilePalette.ink,
                              fontSize: 13,
                              height: 1.4,
                            ),
                          ),
                        ),
                        const SizedBox(width: 8),
                        Icon(
                          item.isCorrect
                              ? Icons.check_circle_rounded
                              : Icons.cancel_rounded,
                          size: 19,
                          color: item.isCorrect
                              ? MobilePalette.green
                              : const Color(0xFFED4B5E),
                        ),
                      ],
                    ),
                  ),
                ),
            ],
          ),
        ),
        const SizedBox(height: 18),
        SizedBox(
          height: 50,
          child: FilledButton.tonalIcon(
            onPressed: () => onReview(0),
            icon: const Icon(Icons.menu_book_rounded),
            label: const Text('查看解析'),
            style: FilledButton.styleFrom(
              backgroundColor: MobilePalette.sky,
              foregroundColor: MobilePalette.blue,
              shape: RoundedRectangleBorder(
                borderRadius: BorderRadius.circular(15),
              ),
            ),
          ),
        ),
        const SizedBox(height: 10),
        SizedBox(
          height: 50,
          child: OutlinedButton(
            onPressed: onClose,
            style: OutlinedButton.styleFrom(
              foregroundColor: MobilePalette.muted,
              side: const BorderSide(color: MobilePalette.border),
              shape: RoundedRectangleBorder(
                borderRadius: BorderRadius.circular(15),
              ),
            ),
            child: const Text('完成'),
          ),
        ),
      ],
    );
  }

  String _resultTitle(double rate) {
    if (rate >= 1) return '太棒了，全部答对！';
    if (rate >= 0.6) return '不错，继续保持！';
    return '别灰心，明天再战！';
  }

  String _resultSubtitle(double rate) {
    if (rate >= 1) return '今天的 5 道题全部拿下，继续保持手感';
    if (rate >= 0.6) return '大部分题目都答对了，把错题解析再看一遍';
    return '先看看解析，把薄弱知识点补起来';
  }
}

class _ResultMetric extends StatelessWidget {
  const _ResultMetric({
    required this.label,
    required this.value,
    required this.color,
  });

  final String label;
  final String value;
  final Color color;

  @override
  Widget build(BuildContext context) => MobileSectionCard(
    padding: const EdgeInsets.symmetric(vertical: 14),
    child: Column(
      children: <Widget>[
        Text(
          value,
          style: TextStyle(
            color: color,
            fontSize: 17,
            fontWeight: FontWeight.w900,
          ),
        ),
        const SizedBox(height: 3),
        Text(
          label,
          style: const TextStyle(color: MobilePalette.muted, fontSize: 11),
        ),
      ],
    ),
  );
}

class _StreakPill extends StatelessWidget {
  const _StreakPill({required this.days});

  final int days;

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.symmetric(horizontal: 9, vertical: 4),
    decoration: BoxDecoration(
      color: const Color(0xFFFFF1E2),
      borderRadius: BorderRadius.circular(99),
    ),
    child: Row(
      mainAxisSize: MainAxisSize.min,
      children: <Widget>[
        const Icon(
          Icons.local_fire_department_rounded,
          color: _quizWarm,
          size: 15,
        ),
        const SizedBox(width: 3),
        Text(
          days > 0 ? '$days 天' : '今日',
          style: const TextStyle(
            color: Color(0xFFE36B17),
            fontSize: 11,
            fontWeight: FontWeight.w800,
          ),
        ),
      ],
    ),
  );
}

class _QuizError extends StatelessWidget {
  const _QuizError({required this.onRetry});

  final Future<void> Function() onRetry;

  @override
  Widget build(BuildContext context) => Center(
    child: Padding(
      padding: const EdgeInsets.all(28),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: <Widget>[
          const Icon(
            Icons.cloud_off_outlined,
            size: 52,
            color: MobilePalette.muted,
          ),
          const SizedBox(height: 12),
          const Text(
            '今日题目加载失败',
            style: TextStyle(
              color: MobilePalette.ink,
              fontWeight: FontWeight.w700,
            ),
          ),
          const SizedBox(height: 6),
          const Text(
            '请检查网络后重试',
            style: TextStyle(color: MobilePalette.muted, fontSize: 12),
          ),
          const SizedBox(height: 14),
          OutlinedButton(onPressed: onRetry, child: const Text('重试')),
        ],
      ),
    ),
  );
}

List<Map<String, String>> _parseOptions(String? json) {
  if (json == null || json.trim().isEmpty) return const <Map<String, String>>[];
  try {
    final decoded = jsonDecode(json);
    if (decoded is! List) return const <Map<String, String>>[];
    return decoded
        .whereType<Map>()
        .map(
          (item) => <String, String>{
            'key': (item['key'] ?? '').toString(),
            'content': _plainText(item['content']),
          },
        )
        .where((item) => item['key']!.isNotEmpty)
        .toList(growable: false);
  } catch (_) {
    return const <Map<String, String>>[];
  }
}

Set<String> _parseMultiKeys(String? answer) {
  if (answer == null || answer.trim().isEmpty) return <String>{};
  try {
    final decoded = jsonDecode(answer);
    if (decoded is List) {
      return decoded
          .map((item) => item.toString().trim().toUpperCase())
          .where((item) => item.isNotEmpty)
          .toSet();
    }
  } catch (_) {
    // 兼容逗号分隔的历史作答。
  }
  return answer
      .split(RegExp(r'[,，;；\s]+'))
      .map((item) => item.trim().toUpperCase())
      .where((item) => item.isNotEmpty)
      .toSet();
}

Set<String> _correctKeys(DailyQuizItem item) {
  if (item.correctAnswer == null) return <String>{};
  if (item.questionType == 2) return _parseMultiKeys(item.correctAnswer);
  final value = item.correctAnswer!.trim();
  if (item.questionType == 3) {
    final lower = value.toLowerCase();
    if (lower == 'true' || lower == '正确') return <String>{'true'};
    if (lower == 'false' || lower == '错误') return <String>{'false'};
    return <String>{lower};
  }
  return <String>{value.toUpperCase()};
}

String _displayAnswer(String value, int questionType) {
  if (questionType == 3) {
    final lower = value.trim().toLowerCase();
    if (lower == 'true' || lower == '正确') return '正确';
    if (lower == 'false' || lower == '错误') return '错误';
  }
  if (questionType == 2) {
    final keys = _parseMultiKeys(value);
    if (keys.isNotEmpty) {
      final sorted = keys.toList()..sort();
      return sorted.join('、');
    }
  }
  return _plainText(value);
}

String _plainText(Object? value) => formatFormulaText(
  (value?.toString() ?? '')
      .replaceAll(RegExp(r'<[^>]*>'), ' ')
      .replaceAll('&nbsp;', ' ')
      .replaceAll('&lt;', '<')
      .replaceAll('&gt;', '>')
      .replaceAll('&quot;', '"')
      .replaceAll('&#39;', "'")
      .replaceAll('&amp;', '&')
      .replaceAll(RegExp(r'\s+'), ' ')
      .trim(),
);
