import 'dart:async';
import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:yudao_smart_education_app/core/services/mobile_portal_service.dart';
import 'package:yudao_smart_education_app/core/services/offline_draft_store.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_dashboard_widgets.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_feedback.dart';
import 'package:yudao_smart_education_app/core/utils/error_messages.dart';
import 'package:yudao_smart_education_app/core/utils/json_safe.dart';

class StudentPracticeScreen extends StatefulWidget {
  const StudentPracticeScreen({super.key, this.service});

  final MobilePortalService? service;

  @override
  State<StudentPracticeScreen> createState() => _StudentPracticeScreenState();
}

class _StudentPracticeScreenState extends State<StudentPracticeScreen> {
  late final _service = widget.service ?? MobilePortalService();
  late Future<Map<String, dynamic>> _optionsFuture;
  Future<List<Map<String, dynamic>>>? _recommendationsFuture;
  final List<Map<String, dynamic>> _questions = <Map<String, dynamic>>[];
  int? _subjectId;
  int? _knowledgePointId;
  int? _bankId;
  int _nextPage = 1;
  int _total = 0;

  /// 题目加载代次。切换学科/筛选时自增，用于丢弃过期响应。
  int _questionsGeneration = 0;
  bool _loadingQuestions = false;
  bool _loadingMore = false;
  bool _exhausted = false;
  String? _questionsError;

  @override
  void initState() {
    super.initState();
    _optionsFuture = _service.practiceOptions();
    _recommendationsFuture = _service.practiceRecommendations();
  }

  Future<void> _refresh() async {
    setState(() {
      _optionsFuture = _service.practiceOptions();
      _recommendationsFuture = _service.practiceRecommendations(
        subjectId: _subjectId,
      );
    });
    await _optionsFuture;
    if (_subjectId != null) await _loadQuestions(reset: true);
  }

  Future<void> _loadQuestions({required bool reset}) async {
    final subjectId = _subjectId;
    if (subjectId == null) return;
    if (reset) {
      // 代次自增：快速切换学科时，旧请求返回后会被下面的代次校验丢弃，
      // 避免"数学"的题目被 addAll 进已清空的"语文"列表。
      _questionsGeneration++;
      setState(() {
        _loadingQuestions = true;
        _loadingMore = false;
        _questionsError = null;
        _questions.clear();
        _nextPage = 1;
        _total = 0;
        _exhausted = false;
      });
    } else {
      if (_loadingMore || _loadingQuestions || _exhausted) return;
      setState(() => _loadingMore = true);
    }
    final generation = _questionsGeneration;
    try {
      final page = await _service.practiceQuestions(
        subjectId: subjectId,
        bankId: _bankId,
        knowledgePointId: _knowledgePointId,
        pageNo: _nextPage,
        pageSize: 20,
      );
      // 只判 mounted 不够：用户可能在请求飞行中切换了学科，
      // 此时必须丢弃这次响应，否则会串数据且 _nextPage 被多加一次。
      if (!mounted || generation != _questionsGeneration) return;
      setState(() {
        _questions.addAll(page.items);
        _total = page.total;
        _nextPage++;
        _exhausted = page.items.isEmpty || _questions.length >= page.total;
        _loadingQuestions = false;
        _loadingMore = false;
      });
    } on Object catch (error) {
      if (!mounted || generation != _questionsGeneration) return;
      setState(() {
        _questionsError = error.toString();
        _loadingQuestions = false;
        _loadingMore = false;
      });
    }
  }

  void _selectSubject(int subjectId) {
    setState(() {
      _subjectId = subjectId;
      _knowledgePointId = null;
      _bankId = null;
      _recommendationsFuture = _service.practiceRecommendations(
        subjectId: subjectId,
      );
    });
    _loadQuestions(reset: true);
  }

  void _reloadQuestions() => _loadQuestions(reset: true);

  @override
  Widget build(BuildContext context) => Scaffold(
    backgroundColor: MobilePalette.canvasOf(context),
    appBar: AppBar(
      title: const Text('自主练习'),
      actions: <Widget>[
        IconButton(
          tooltip: '刷新',
          onPressed: _refresh,
          icon: const Icon(Icons.refresh_rounded),
        ),
      ],
    ),
    body: FutureBuilder<Map<String, dynamic>>(
      future: _optionsFuture,
      builder: (context, snapshot) {
        if (snapshot.connectionState != ConnectionState.done) {
          return const Center(child: CircularProgressIndicator());
        }
        if (snapshot.hasError) {
          return Center(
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
                  const Text('练习配置加载失败'),
                  const SizedBox(height: 8),
                  Text(
                    '${snapshot.error}',
                    textAlign: TextAlign.center,
                    style: const TextStyle(
                      color: MobilePalette.muted,
                      fontSize: 12,
                    ),
                  ),
                  const SizedBox(height: 12),
                  OutlinedButton(onPressed: _refresh, child: const Text('重试')),
                ],
              ),
            ),
          );
        }
        final subjects = _list(
          (snapshot.data ?? const <String, dynamic>{})['subjects'],
        );
        if (subjects.isEmpty) {
          return const Center(
            child: Padding(
              padding: EdgeInsets.all(28),
              child: Text(
                '当前年级还没有可自主练习的公共题库',
                style: TextStyle(color: MobilePalette.muted),
              ),
            ),
          );
        }
        final selected = subjects.firstWhere(
          (item) => jsonAsIntOrNull(item['id']) == _subjectId,
          orElse: () => subjects.first,
        );
        final subjectId = jsonAsInt(selected['id']);
        if (_subjectId == null) {
          WidgetsBinding.instance.addPostFrameCallback((_) {
            if (mounted && _subjectId == null) _selectSubject(subjectId);
          });
        }
        final points = _list(selected['knowledgePoints']);
        final banks = _list(selected['banks']);
        return RefreshIndicator(
          onRefresh: _refresh,
          child: CustomScrollView(
            physics: const AlwaysScrollableScrollPhysics(),
            slivers: <Widget>[
              SliverToBoxAdapter(
                child: Padding(
                  padding: const EdgeInsets.fromLTRB(16, 14, 16, 8),
                  child: _PracticeHeader(
                    subjectName: selected['name']?.toString() ?? '学科',
                  ),
                ),
              ),
              SliverToBoxAdapter(
                child: Padding(
                  padding: const EdgeInsets.fromLTRB(16, 6, 16, 0),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: <Widget>[
                      const _FilterLabel(text: '选择学科'),
                      const SizedBox(height: 8),
                      SingleChildScrollView(
                        scrollDirection: Axis.horizontal,
                        child: Row(
                          children: subjects
                              .map((item) {
                                final id = jsonAsInt(item['id']);
                                return Padding(
                                  padding: const EdgeInsets.only(right: 8),
                                  child: ChoiceChip(
                                    label: Text(
                                      item['name']?.toString() ?? '学科',
                                    ),
                                    selected: id == subjectId,
                                    onSelected: (_) => _selectSubject(id),
                                  ),
                                );
                              })
                              .toList(growable: false),
                        ),
                      ),
                      const SizedBox(height: 14),
                      const _FilterLabel(text: '知识点'),
                      const SizedBox(height: 8),
                      SingleChildScrollView(
                        scrollDirection: Axis.horizontal,
                        child: Row(
                          children: <Widget>[
                            Padding(
                              padding: const EdgeInsets.only(right: 8),
                              child: ChoiceChip(
                                label: const Text('全部'),
                                selected: _knowledgePointId == null,
                                onSelected: (_) {
                                  setState(() => _knowledgePointId = null);
                                  _reloadQuestions();
                                },
                              ),
                            ),
                            for (final point in points)
                              Padding(
                                padding: const EdgeInsets.only(right: 8),
                                child: ChoiceChip(
                                  label: Text(
                                    point['name']?.toString() ?? '知识点',
                                  ),
                                  selected:
                                      _knowledgePointId ==
                                      jsonAsIntOrNull(point['id']),
                                  onSelected: (_) {
                                    setState(
                                      () => _knowledgePointId =
                                          jsonAsInt(point['id']),
                                    );
                                    _reloadQuestions();
                                  },
                                ),
                              ),
                          ],
                        ),
                      ),
                      const SizedBox(height: 14),
                      const _FilterLabel(text: '题库'),
                      const SizedBox(height: 8),
                      SingleChildScrollView(
                        scrollDirection: Axis.horizontal,
                        child: Row(
                          children: <Widget>[
                            Padding(
                              padding: const EdgeInsets.only(right: 8),
                              child: ChoiceChip(
                                label: const Text('全部'),
                                selected: _bankId == null,
                                onSelected: (_) {
                                  setState(() => _bankId = null);
                                  _reloadQuestions();
                                },
                              ),
                            ),
                            for (final bank in banks)
                              Padding(
                                padding: const EdgeInsets.only(right: 8),
                                child: ChoiceChip(
                                  label: Text(bank['name']?.toString() ?? '题库'),
                                  selected:
                                      _bankId == jsonAsIntOrNull(bank['id']),
                                  onSelected: (_) {
                                    setState(
                                      () =>
                                          _bankId = jsonAsInt(bank['id']),
                                    );
                                    _reloadQuestions();
                                  },
                                ),
                              ),
                          ],
                        ),
                      ),
                      const SizedBox(height: 18),
                    ],
                  ),
                ),
              ),
              _recommendationSliver(),
              _questionSliver(),
            ],
          ),
        );
      },
    ),
  );

  Widget _recommendationSliver() {
    final future = _recommendationsFuture;
    if (future == null) {
      return const SliverToBoxAdapter(child: SizedBox.shrink());
    }
    return SliverToBoxAdapter(
      child: FutureBuilder<List<Map<String, dynamic>>>(
        future: future,
        builder: (context, snapshot) {
          final items = snapshot.data ?? const <Map<String, dynamic>>[];
          if (items.isEmpty) return const SizedBox.shrink();
          return Padding(
            padding: const EdgeInsets.fromLTRB(16, 4, 16, 12),
            child: MobileSectionCard(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  const Row(
                    children: <Widget>[
                      Icon(
                        Icons.auto_awesome_rounded,
                        size: 18,
                        color: MobilePalette.blue,
                      ),
                      SizedBox(width: 7),
                      Text(
                        '薄弱点推荐',
                        style: TextStyle(
                          color: MobilePalette.ink,
                          fontSize: 16,
                          fontWeight: FontWeight.w800,
                        ),
                      ),
                    ],
                  ),
                  const SizedBox(height: 4),
                  const Text(
                    '根据最近错题的知识点推荐同类题',
                    style: TextStyle(color: MobilePalette.muted, fontSize: 12),
                  ),
                  const SizedBox(height: 10),
                  SizedBox(
                    height: 142,
                    child: ListView.separated(
                      scrollDirection: Axis.horizontal,
                      itemCount: items.length,
                      separatorBuilder: (_, _) => const SizedBox(width: 10),
                      itemBuilder: (_, index) => _RecommendationCard(
                        question: items[index],
                        onTap: () => Navigator.push<void>(
                          context,
                          MaterialPageRoute<void>(
                            builder: (_) => PracticeQuestionDetailScreen(
                              question: items[index],
                              service: _service,
                            ),
                          ),
                        ),
                      ),
                    ),
                  ),
                ],
              ),
            ),
          );
        },
      ),
    );
  }

  Widget _questionSliver() {
    if (_subjectId == null) {
      return const SliverFillRemaining(
        hasScrollBody: false,
        child: Center(
          child: Text(
            '请选择学科后开始练习',
            style: TextStyle(color: MobilePalette.muted),
          ),
        ),
      );
    }
    if (_loadingQuestions) {
      return const SliverFillRemaining(
        hasScrollBody: false,
        child: Center(child: CircularProgressIndicator()),
      );
    }
    if (_questionsError != null) {
      return SliverFillRemaining(
        hasScrollBody: false,
        child: Center(
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: <Widget>[
              const Text('题目加载失败'),
              const SizedBox(height: 8),
              OutlinedButton(
                onPressed: _reloadQuestions,
                child: const Text('重试'),
              ),
            ],
          ),
        ),
      );
    }
    if (_questions.isEmpty) {
      return const SliverFillRemaining(
        hasScrollBody: false,
        child: Center(
          child: Text(
            '当前筛选条件下没有可练习题目',
            style: TextStyle(color: MobilePalette.muted),
          ),
        ),
      );
    }
    return SliverPadding(
      padding: const EdgeInsets.fromLTRB(16, 0, 16, 28),
      sliver: SliverList.separated(
        itemCount: _questions.length + 1,
        separatorBuilder: (_, _) => const SizedBox(height: 10),
        itemBuilder: (_, index) {
          if (index == _questions.length) {
            return _loadMoreFooter();
          }
          final question = _questions[index];
          return _PracticeQuestionCard(
            question: question,
            index: index,
            onTap: () => Navigator.push<void>(
              context,
              MaterialPageRoute<void>(
                builder: (_) => PracticeQuestionDetailScreen(
                  question: question,
                  service: _service,
                ),
              ),
            ),
          );
        },
      ),
    );
  }

  Widget _loadMoreFooter() => Center(
    child: Padding(
      padding: const EdgeInsets.symmetric(vertical: 10),
      child: _exhausted
          ? Text(
              '已加载全部 $_total 题',
              style: const TextStyle(color: MobilePalette.muted, fontSize: 12),
            )
          : OutlinedButton.icon(
              onPressed: _loadingMore
                  ? null
                  : () => _loadQuestions(reset: false),
              icon: _loadingMore
                  ? const SizedBox(
                      width: 16,
                      height: 16,
                      child: CircularProgressIndicator(strokeWidth: 2),
                    )
                  : const Icon(Icons.expand_more_rounded),
              label: Text(_loadingMore ? '加载中…' : '加载更多'),
            ),
    ),
  );
}

class PracticeQuestionDetailScreen extends StatefulWidget {
  const PracticeQuestionDetailScreen({
    required this.question,
    this.service,
    super.key,
  });

  final Map<String, dynamic> question;
  final MobilePortalService? service;

  @override
  State<PracticeQuestionDetailScreen> createState() =>
      _PracticeQuestionDetailScreenState();
}

class _PracticeQuestionDetailScreenState
    extends State<PracticeQuestionDetailScreen> {
  late final _service = widget.service ?? MobilePortalService();
  final TextEditingController _answer = TextEditingController();
  final Set<String> _multiAnswers = <String>{};
  final OfflineDraftStore _drafts = OfflineDraftStore();
  Timer? _draftTimer;
  bool _draftReady = false;
  String? _singleAnswer;
  Map<String, dynamic>? _result;
  bool _submitting = false;
  late final DateTime _startedAt = DateTime.now();

  String get _draftId => '${widget.question['id']}';

  @override
  void initState() {
    super.initState();
    _answer.addListener(_scheduleDraftSave);
    _restoreDraft();
  }

  int get _questionType =>
      jsonAsIntOrNull(widget.question['questionType']) ?? 5;
  bool get _objective => _questionType >= 1 && _questionType <= 3;
  List<Map<String, dynamic>> get _options =>
      _parseOptions(widget.question['optionsJson']);

  @override
  void dispose() {
    _draftTimer?.cancel();
    _answer.dispose();
    super.dispose();
  }

  /// 本地草稿恢复。
  ///
  /// 与作业页保持一致的「服务端优先」原则：练习页在提交成功后会清除草稿
  /// （见 `_scheduleDraftSave` 的 `_result != null` 守卫），因此这里只需
  /// 处理"草稿过期"——超过 7 天的草稿一律丢弃，避免恢复陈旧作答。
  Future<void> _restoreDraft() async {
    final draft = await _drafts.read('practice', _draftId);
    if (!mounted) return;
    if (draft != null) {
      final savedAt = DateTime.tryParse(draft['savedAt']?.toString() ?? '');
      if (savedAt != null &&
          DateTime.now().difference(savedAt) > const Duration(days: 7)) {
        await _drafts.remove('practice', _draftId);
        _draftReady = true;
        return;
      }
    }
    if (draft != null) {
      setState(() {
        _singleAnswer = draft['single']?.toString();
        final multi = draft['multi'];
        if (multi is List) {
          _multiAnswers
            ..clear()
            ..addAll(multi.map((item) => '$item'));
        }
        final text = draft['text']?.toString();
        if (text != null) _answer.text = text;
      });
    }
    _draftReady = true;
  }

  void _scheduleDraftSave() {
    if (!_draftReady || _result != null) return;
    _draftTimer?.cancel();
    _draftTimer = Timer(const Duration(milliseconds: 500), _saveDraft);
  }

  Future<void> _saveDraft() async {
    if (!_draftReady || _result != null) return;
    await _drafts.write('practice', _draftId, <String, dynamic>{
      'single': _singleAnswer,
      'multi': _multiAnswers.toList(),
      'text': _answer.text,
      'savedAt': DateTime.now().toIso8601String(),
    });
  }

  String get _answerText {
    if (_questionType == 2) return jsonEncode(_multiAnswers.toList()..sort());
    if (_questionType == 3) return _singleAnswer ?? '';
    if (_questionType == 1) return _singleAnswer ?? '';
    return _answer.text.trim();
  }

  Future<void> _submit() async {
    if (_submitting) return;
    final answer = _answerText;
    if (answer.isEmpty) {
      MobileFeedback.showSnackBar(
        context,
        const SnackBar(content: Text('请先作答')),
      );
      return;
    }
    setState(() => _submitting = true);
    try {
      final result = await _service.submitPractice(
        questionId: jsonAsInt(widget.question['id']),
        answerResult: answer,
        durationSeconds: DateTime.now().difference(_startedAt).inSeconds,
      );
      await _drafts.remove('practice', _draftId);
      if (!mounted) return;
      setState(() => _result = result);
    } on Object catch (error) {
      if (mounted) {
        MobileFeedback.failure(
        context,
        userMessage(error, action: '提交'),
      );
      }
    } finally {
      if (mounted) setState(() => _submitting = false);
    }
  }

  void _reset() {
    setState(() {
      _result = null;
      _singleAnswer = null;
      _multiAnswers.clear();
      _answer.clear();
    });
    unawaited(_drafts.remove('practice', _draftId));
  }

  @override
  Widget build(BuildContext context) {
    final submitted = _result != null;
    return Scaffold(
      backgroundColor: MobilePalette.canvasOf(context),
      appBar: AppBar(title: const Text('练习作答')),
      body: ListView(
        padding: const EdgeInsets.fromLTRB(16, 14, 16, 28),
        children: <Widget>[
          _QuestionHeader(question: widget.question),
          const SizedBox(height: 12),
          MobileSectionCard(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                SelectableText(
                  _plainText(widget.question['stem']),
                  style: const TextStyle(
                    color: MobilePalette.ink,
                    fontSize: 16,
                    height: 1.6,
                  ),
                ),
                if (_questionType == 1 || _questionType == 2) ...<Widget>[
                  const SizedBox(height: 14),
                  if (_options.isEmpty)
                    const Text(
                      '选项格式无法解析，请联系老师核查',
                      style: TextStyle(color: MobilePalette.muted),
                    )
                  else
                    Wrap(
                      spacing: 8,
                      runSpacing: 8,
                      children: <Widget>[
                        for (final option in _options)
                          _questionType == 1
                              ? ChoiceChip(
                                  label: Text(
                                    '${option['key']}. ${_plainText(option['content'])}',
                                  ),
                                  selected: _singleAnswer == '${option['key']}',
                                  onSelected: submitted
                                      ? null
                                      : (_) {
                                          setState(
                                            () => _singleAnswer =
                                                '${option['key']}',
                                          );
                                          _scheduleDraftSave();
                                        },
                                )
                              : FilterChip(
                                  label: Text(
                                    '${option['key']}. ${_plainText(option['content'])}',
                                  ),
                                  selected: _multiAnswers.contains(
                                    '${option['key']}',
                                  ),
                                  onSelected: submitted
                                      ? null
                                      : (selected) {
                                          setState(() {
                                            final key = '${option['key']}';
                                            if (selected) {
                                              _multiAnswers.add(key);
                                            } else {
                                              _multiAnswers.remove(key);
                                            }
                                          });
                                          _scheduleDraftSave();
                                        },
                                ),
                      ],
                    ),
                ],
                if (_questionType == 3) ...<Widget>[
                  const SizedBox(height: 14),
                  Wrap(
                    spacing: 8,
                    children: <Widget>[
                      ChoiceChip(
                        label: const Text('正确'),
                        selected: _singleAnswer == 'true',
                        onSelected: submitted
                            ? null
                            : (_) {
                                setState(() => _singleAnswer = 'true');
                                _scheduleDraftSave();
                              },
                      ),
                      ChoiceChip(
                        label: const Text('错误'),
                        selected: _singleAnswer == 'false',
                        onSelected: submitted
                            ? null
                            : (_) {
                                setState(() => _singleAnswer = 'false');
                                _scheduleDraftSave();
                              },
                      ),
                    ],
                  ),
                ],
                if (!_objective) ...<Widget>[
                  const SizedBox(height: 14),
                  TextField(
                    controller: _answer,
                    enabled: !submitted,
                    minLines: 4,
                    maxLines: 10,
                    decoration: const InputDecoration(
                      hintText: '写下你的解答或关键步骤',
                      border: OutlineInputBorder(),
                    ),
                  ),
                ],
              ],
            ),
          ),
          const SizedBox(height: 14),
          if (_result == null)
            FilledButton.icon(
              onPressed: _submitting ? null : _submit,
              icon: _submitting
                  ? const SizedBox(
                      width: 18,
                      height: 18,
                      child: CircularProgressIndicator(strokeWidth: 2),
                    )
                  : const Icon(Icons.check_rounded),
              label: Text(_submitting ? '提交中…' : '提交作答'),
            )
          else
            _ResultCard(result: _result!, onRetry: _reset),
        ],
      ),
    );
  }
}

class _PracticeHeader extends StatelessWidget {
  const _PracticeHeader({required this.subjectName});

  final String subjectName;

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.all(18),
    decoration: BoxDecoration(
      gradient: const LinearGradient(
        colors: <Color>[Color(0xFF2B6EF4), Color(0xFF67ADFB)],
        begin: Alignment.topLeft,
        end: Alignment.bottomRight,
      ),
      borderRadius: BorderRadius.circular(22),
    ),
    child: Row(
      children: <Widget>[
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              const Text(
                '自主练习',
                style: TextStyle(
                  color: Colors.white,
                  fontSize: 22,
                  fontWeight: FontWeight.w900,
                ),
              ),
              const SizedBox(height: 6),
              Text(
                '按学科和知识点选题，答完立即查看参考答案',
                style: TextStyle(
                  color: Colors.white.withValues(alpha: 0.82),
                  fontSize: 12,
                ),
              ),
            ],
          ),
        ),
        Container(
          padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
          decoration: BoxDecoration(
            color: Colors.white.withValues(alpha: 0.18),
            borderRadius: BorderRadius.circular(14),
          ),
          child: Text(
            subjectName,
            style: const TextStyle(
              color: Colors.white,
              fontWeight: FontWeight.w700,
            ),
          ),
        ),
      ],
    ),
  );
}

class _FilterLabel extends StatelessWidget {
  const _FilterLabel({required this.text});

  final String text;

  @override
  Widget build(BuildContext context) => Text(
    text,
    style: const TextStyle(
      color: MobilePalette.ink,
      fontSize: 14,
      fontWeight: FontWeight.w800,
    ),
  );
}

class _RecommendationCard extends StatelessWidget {
  const _RecommendationCard({required this.question, required this.onTap});

  final Map<String, dynamic> question;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) => SizedBox(
    width: 230,
    child: Material(
      color: MobilePalette.sky,
      borderRadius: BorderRadius.circular(14),
      child: InkWell(
        onTap: onTap,
        borderRadius: BorderRadius.circular(14),
        child: Padding(
          padding: const EdgeInsets.all(12),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Text(
                '${_questionTypeLabel(question['questionType'])} · '
                '${question['bankName'] ?? '题库'}',
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: const TextStyle(
                  color: MobilePalette.blue,
                  fontSize: 11,
                  fontWeight: FontWeight.w700,
                ),
              ),
              const SizedBox(height: 8),
              Expanded(
                child: Text(
                  _plainText(question['stem']),
                  maxLines: 4,
                  overflow: TextOverflow.ellipsis,
                  style: const TextStyle(
                    color: MobilePalette.ink,
                    fontSize: 13,
                    height: 1.45,
                  ),
                ),
              ),
              const SizedBox(height: 6),
              const Align(
                alignment: Alignment.centerRight,
                child: Text(
                  '去练习 ›',
                  style: TextStyle(
                    color: MobilePalette.blue,
                    fontSize: 11,
                    fontWeight: FontWeight.w700,
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    ),
  );
}

class _PracticeQuestionCard extends StatelessWidget {
  const _PracticeQuestionCard({
    required this.question,
    required this.index,
    required this.onTap,
  });

  final Map<String, dynamic> question;
  final int index;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final points =
        (question['knowledgePointNames'] as List?)
            ?.whereType<Object>()
            .map((item) => item.toString())
            .toList(growable: false) ??
        const <String>[];
    return MobileSectionCard(
      onTap: onTap,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Row(
            children: <Widget>[
              Container(
                width: 30,
                height: 30,
                alignment: Alignment.center,
                decoration: BoxDecoration(
                  color: MobilePalette.sky,
                  borderRadius: BorderRadius.circular(9),
                ),
                child: Text(
                  '${index + 1}',
                  style: const TextStyle(
                    color: MobilePalette.blue,
                    fontWeight: FontWeight.w800,
                  ),
                ),
              ),
              const SizedBox(width: 9),
              Expanded(
                child: Text(
                  '${_questionTypeLabel(question['questionType'])} · '
                  '${question['bankName'] ?? '题库'}',
                  style: const TextStyle(
                    color: MobilePalette.muted,
                    fontSize: 12,
                  ),
                ),
              ),
              if (question['difficultyLevel'] != null)
                Text(
                  _difficultyLabel(question['difficultyLevel']),
                  style: const TextStyle(
                    color: MobilePalette.orange,
                    fontSize: 11,
                    fontWeight: FontWeight.w700,
                  ),
                ),
            ],
          ),
          const SizedBox(height: 10),
          Text(
            _plainText(question['stem']),
            maxLines: 3,
            overflow: TextOverflow.ellipsis,
            style: const TextStyle(
              color: MobilePalette.ink,
              fontSize: 15,
              height: 1.5,
            ),
          ),
          if (points.isNotEmpty) ...<Widget>[
            const SizedBox(height: 10),
            Wrap(
              spacing: 6,
              runSpacing: 6,
              children: points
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
        ],
      ),
    );
  }
}

class _QuestionHeader extends StatelessWidget {
  const _QuestionHeader({required this.question});

  final Map<String, dynamic> question;

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.all(16),
    decoration: BoxDecoration(
      color: Colors.white,
      borderRadius: BorderRadius.circular(16),
      border: Border.all(color: MobilePalette.border),
    ),
    child: Row(
      children: <Widget>[
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Text(
                '${question['subjectName'] ?? '学科'} · '
                '${_questionTypeLabel(question['questionType'])}',
                style: const TextStyle(
                  color: MobilePalette.ink,
                  fontSize: 15,
                  fontWeight: FontWeight.w800,
                ),
              ),
              const SizedBox(height: 4),
              Text(
                '${question['bankName'] ?? '题库'}'
                '${question['defaultScore'] == null ? '' : ' · ${question['defaultScore']} 分'}',
                style: const TextStyle(
                  color: MobilePalette.muted,
                  fontSize: 12,
                ),
              ),
            ],
          ),
        ),
        if (question['difficultyLevel'] != null)
          Text(
            _difficultyLabel(question['difficultyLevel']),
            style: const TextStyle(
              color: MobilePalette.orange,
              fontWeight: FontWeight.w700,
            ),
          ),
      ],
    ),
  );
}

class _ResultCard extends StatelessWidget {
  const _ResultCard({required this.result, required this.onRetry});

  final Map<String, dynamic> result;
  final VoidCallback onRetry;

  @override
  Widget build(BuildContext context) {
    final autoJudged = result['autoJudged'] == true;
    final correct = result['correctFlag'] == true;
    final color = autoJudged
        ? (correct ? MobilePalette.green : const Color(0xFFDC4C4C))
        : MobilePalette.blue;
    final label = autoJudged ? (correct ? '回答正确' : '回答错误') : '已提交，主观题请对照参考答案';
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        MobileSectionCard(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Row(
                children: <Widget>[
                  Icon(
                    autoJudged
                        ? (correct
                              ? Icons.check_circle_rounded
                              : Icons.cancel_rounded)
                        : Icons.hourglass_top_rounded,
                    color: color,
                  ),
                  const SizedBox(width: 8),
                  Text(
                    label,
                    style: TextStyle(color: color, fontWeight: FontWeight.w800),
                  ),
                ],
              ),
              if ((result['correctAnswer']?.toString() ?? '').isNotEmpty) ...[
                const SizedBox(height: 12),
                const Text(
                  '参考答案',
                  style: TextStyle(
                    color: MobilePalette.ink,
                    fontWeight: FontWeight.w800,
                  ),
                ),
                const SizedBox(height: 4),
                SelectableText(
                  _plainText(result['correctAnswer']),
                  style: const TextStyle(height: 1.5),
                ),
              ],
              if ((result['analysis']?.toString() ?? '').isNotEmpty) ...[
                const SizedBox(height: 12),
                const Text(
                  '解析',
                  style: TextStyle(
                    color: MobilePalette.ink,
                    fontWeight: FontWeight.w800,
                  ),
                ),
                const SizedBox(height: 4),
                SelectableText(
                  _plainText(result['analysis']),
                  style: const TextStyle(
                    color: MobilePalette.muted,
                    height: 1.5,
                  ),
                ),
              ],
            ],
          ),
        ),
        const SizedBox(height: 12),
        OutlinedButton.icon(
          onPressed: onRetry,
          icon: const Icon(Icons.replay_rounded),
          label: const Text('再做一次'),
        ),
      ],
    );
  }
}

List<Map<String, dynamic>> _list(Object? value) => value is List
    ? value
          .whereType<Map>()
          .map((item) => Map<String, dynamic>.from(item))
          .toList(growable: false)
    : const <Map<String, dynamic>>[];

List<Map<String, dynamic>> _parseOptions(Object? value) {
  if (value is! String || value.isEmpty) return const <Map<String, dynamic>>[];
  try {
    final decoded = jsonDecode(value);
    if (decoded is! List) return const <Map<String, dynamic>>[];
    return decoded
        .whereType<Map>()
        .map((item) => Map<String, dynamic>.from(item))
        .where((item) => item['key'] != null && item['content'] != null)
        .toList(growable: false);
  } catch (_) {
    return const <Map<String, dynamic>>[];
  }
}

String _plainText(Object? value) => (value?.toString() ?? '')
    .replaceAll(RegExp(r'<[^>]*>'), ' ')
    .replaceAll(RegExp(r'\s+'), ' ')
    .trim();

String _questionTypeLabel(Object? type) =>
    switch (type is num ? type.toInt() : -1) {
      1 => '单选题',
      2 => '多选题',
      3 => '判断题',
      4 => '填空题',
      5 => '简答题',
      6 => '计算题',
      7 => '综合题',
      _ => '题目',
    };

String _difficultyLabel(Object? level) =>
    switch (level is num ? level.toInt() : -1) {
      1 => '基础',
      2 => '中等',
      3 => '较难',
      4 => '困难',
      _ => '常规',
    };
