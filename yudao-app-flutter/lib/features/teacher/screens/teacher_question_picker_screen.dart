import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:yudao_smart_education_app/core/services/mobile_portal_service.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_dashboard_widgets.dart';

/// 从题库摘录题干和选项；答案、解析永不进入学生可见的作业正文。
/// 带媒体的题目暂不转成纯文本，避免把图片/公式附件静默丢失。
String? homeworkQuestionText(Map<String, dynamic> question) {
  final rawStem = question['stem']?.toString() ?? '';
  final attachments = question['attachments'];
  if (RegExp(
        r'<\s*(img|video|audio|iframe)\b',
        caseSensitive: false,
      ).hasMatch(rawStem) ||
      (attachments is List && attachments.isNotEmpty)) {
    return null;
  }
  final stem = _plainText(rawStem);
  if (stem.isEmpty) return null;
  final type = (question['questionType'] as num?)?.toInt() ?? 0;
  final typeName = switch (type) {
    1 => '单选题',
    2 => '多选题',
    3 => '判断题',
    4 => '填空题',
    5 => '简答题',
    6 => '计算题',
    7 => '综合题',
    _ => '题目',
  };
  final lines = <String>['（$typeName）$stem'];
  if (type == 1 || type == 2) {
    final rawOptions = question['optionsJson']?.toString();
    dynamic parsed;
    try {
      parsed = jsonDecode(rawOptions ?? '[]');
    } on FormatException {
      return null;
    }
    if (parsed is! List || parsed.length < 2) return null;
    for (final item in parsed) {
      if (item is! Map) return null;
      final key = item['key']?.toString().trim() ?? '';
      final content = _plainText(item['content']?.toString() ?? '');
      if (key.isEmpty || content.isEmpty) return null;
      lines.add('$key. $content');
    }
  }
  return lines.join('\n');
}

String formatHomeworkQuestions(List<Map<String, dynamic>> questions) =>
    questions
        .asMap()
        .entries
        .map((entry) {
          final text = homeworkQuestionText(entry.value);
          if (text == null) throw StateError('所选题目不支持转换为作业文字');
          return '${entry.key + 1}. $text';
        })
        .join('\n\n');

String _plainText(String html) => html
    .replaceAll(RegExp(r'<\s*br\s*/?\s*>', caseSensitive: false), '\n')
    .replaceAll(RegExp(r'</\s*(p|div|li)\s*>', caseSensitive: false), '\n')
    .replaceAll(RegExp(r'<[^>]*>'), '')
    .replaceAll('&nbsp;', ' ')
    .replaceAll('&lt;', '<')
    .replaceAll('&gt;', '>')
    .replaceAll('&quot;', '"')
    .replaceAll('&#39;', "'")
    .replaceAll('&amp;', '&')
    .replaceAll(RegExp(r'\n{3,}'), '\n\n')
    .trim();

class TeacherQuestionPickerScreen extends StatefulWidget {
  const TeacherQuestionPickerScreen({
    required this.classId,
    required this.subjectId,
    required this.gradeName,
    super.key,
    this.subjectName = '当前学科',
    this.service,
  });

  final int classId;
  final int subjectId;
  final String gradeName;
  final String subjectName;
  final MobilePortalService? service;

  @override
  State<TeacherQuestionPickerScreen> createState() =>
      _TeacherQuestionPickerScreenState();
}

class _TeacherQuestionPickerScreenState
    extends State<TeacherQuestionPickerScreen> {
  late final MobilePortalService _service;
  final _search = TextEditingController();
  final Map<int, Map<String, dynamic>> _selected =
      <int, Map<String, dynamic>>{};
  MobilePage? _banks;
  MobilePage? _questions;
  int _bankPage = 1;
  int _questionPage = 1;
  int? _bankId;
  int _generation = 0;
  bool _loadingBanks = true;
  bool _loadingQuestions = false;
  String? _error;

  @override
  void initState() {
    super.initState();
    _service = widget.service ?? MobilePortalService();
    _loadBanks();
  }

  @override
  void dispose() {
    _generation++;
    _search.dispose();
    super.dispose();
  }

  Future<void> _loadBanks() async {
    final generation = ++_generation;
    setState(() {
      _loadingBanks = true;
      _error = null;
    });
    try {
      final page = await _service.teacherQuestionBanksPage(
        widget.classId,
        subjectId: widget.subjectId,
        pageNo: _bankPage,
      );
      if (!mounted || generation != _generation) return;
      final currentBank = page.items.any(
        (item) => (item['id'] as num?)?.toInt() == _bankId,
      );
      setState(() {
        _banks = page;
        _loadingBanks = false;
        if (!currentBank) {
          _bankId = (page.items.firstOrNull?['id'] as num?)?.toInt();
          _questionPage = 1;
          _questions = null;
        }
      });
      if (_bankId != null) await _loadQuestions();
    } on Object catch (_) {
      if (!mounted || generation != _generation) return;
      setState(() {
        _loadingBanks = false;
        _error = '题库加载失败，请稍后重试';
      });
    }
  }

  Future<void> _loadQuestions() async {
    final bankId = _bankId;
    if (bankId == null) return;
    final generation = ++_generation;
    setState(() {
      _loadingQuestions = true;
      _error = null;
    });
    try {
      final page = await _service.teacherQuestionsPage(
        widget.classId,
        subjectId: widget.subjectId,
        bankId: bankId,
        keyword: _search.text,
        pageNo: _questionPage,
      );
      if (!mounted || generation != _generation) return;
      setState(() {
        _questions = page;
        _loadingQuestions = false;
      });
    } on Object catch (_) {
      if (!mounted || generation != _generation) return;
      setState(() {
        _loadingQuestions = false;
        _error = '题目加载失败，请稍后重试';
      });
    }
  }

  void _chooseBank(int bankId) {
    setState(() {
      _bankId = bankId;
      _questionPage = 1;
      _questions = null;
      _search.clear();
    });
    _loadQuestions();
  }

  void _toggle(Map<String, dynamic> question) {
    final id = (question['id'] as num?)?.toInt();
    if (id == null) return;
    setState(() {
      if (_selected.containsKey(id)) {
        _selected.remove(id);
      } else {
        _selected[id] = question;
      }
    });
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    backgroundColor: MobilePalette.canvasOf(context),
    appBar: AppBar(title: const Text('从题库选题')),
    body: ListView(
      padding: const EdgeInsets.fromLTRB(16, 16, 16, 24),
      children: <Widget>[
        Text(
          '仅展示本人任教的 ${widget.gradeName} · ${widget.subjectName}题目；不会把答案或解析加入作业。',
        ),
        const SizedBox(height: 14),
        if (_loadingBanks) const Center(child: CircularProgressIndicator()),
        if (!_loadingBanks && _banks != null) ...<Widget>[
          const MobileSectionTitle(title: '选择题库'),
          const SizedBox(height: 10),
          if (_banks!.items.isEmpty)
            const Text('当前任教学科和年级暂无可用题库，可先在电脑端题库管理中创建并启用题库。'),
          Wrap(
            spacing: 8,
            runSpacing: 8,
            children: <Widget>[
              for (final bank in _banks!.items)
                ChoiceChip(
                  label: Text(bank['name']?.toString() ?? '题库'),
                  selected: _bankId == (bank['id'] as num?)?.toInt(),
                  onSelected: (_) {
                    final id = (bank['id'] as num?)?.toInt();
                    if (id != null) _chooseBank(id);
                  },
                ),
            ],
          ),
          if (_banks!.total > 20)
            _paging(
              page: _bankPage,
              total: _banks!.total,
              onChange: (page) {
                _bankPage = page;
                _loadBanks();
              },
            ),
        ],
        if (_bankId != null) ...<Widget>[
          const SizedBox(height: 20),
          TextField(
            controller: _search,
            decoration: InputDecoration(
              labelText: '搜索题干',
              prefixIcon: const Icon(Icons.search_rounded),
              suffixIcon: IconButton(
                tooltip: '搜索',
                icon: const Icon(Icons.arrow_forward_rounded),
                onPressed: () {
                  _questionPage = 1;
                  _loadQuestions();
                },
              ),
            ),
            onSubmitted: (_) {
              _questionPage = 1;
              _loadQuestions();
            },
          ),
          const SizedBox(height: 14),
          if (_loadingQuestions)
            const Center(child: CircularProgressIndicator())
          else if (_questions != null) ...<Widget>[
            if (_questions!.items.isEmpty) const Text('当前题库暂无符合条件的题目'),
            for (final question in _questions!.items) _questionCard(question),
            if (_questions!.total > 20)
              _paging(
                page: _questionPage,
                total: _questions!.total,
                onChange: (page) {
                  _questionPage = page;
                  _loadQuestions();
                },
              ),
          ],
        ],
        if (_error != null) ...<Widget>[
          const SizedBox(height: 12),
          Text(_error!, style: const TextStyle(color: Colors.red)),
          TextButton(
            onPressed: _error!.startsWith('题库') ? _loadBanks : _loadQuestions,
            child: const Text('重试'),
          ),
        ],
      ],
    ),
    bottomNavigationBar: SafeArea(
      child: Padding(
        padding: const EdgeInsets.fromLTRB(16, 8, 16, 12),
        child: FilledButton(
          onPressed: _selected.isEmpty
              ? null
              : () => Navigator.of(context).pop(_selected.values.toList()),
          child: Text('加入作业（${_selected.length} 题）'),
        ),
      ),
    ),
  );

  Widget _questionCard(Map<String, dynamic> question) {
    final id = (question['id'] as num?)?.toInt();
    final text = homeworkQuestionText(question);
    return Padding(
      padding: const EdgeInsets.only(bottom: 10),
      child: MobileSectionCard(
        child: CheckboxListTile(
          contentPadding: EdgeInsets.zero,
          value: id != null && _selected.containsKey(id),
          onChanged: text == null ? null : (_) => _toggle(question),
          title: Text(
            text ?? '本题含图片/附件或选项不完整，暂不能转为文字作业',
            maxLines: 6,
            overflow: TextOverflow.ellipsis,
          ),
          subtitle: text == null
              ? null
              : Text('${question['defaultScore'] ?? '-'} 分'),
        ),
      ),
    );
  }

  Widget _paging({
    required int page,
    required int total,
    required ValueChanged<int> onChange,
  }) => Row(
    mainAxisAlignment: MainAxisAlignment.center,
    children: <Widget>[
      IconButton(
        tooltip: '上一页',
        onPressed: page > 1 ? () => onChange(page - 1) : null,
        icon: const Icon(Icons.chevron_left_rounded),
      ),
      Text('$page / ${(total / 20).ceil()}'),
      IconButton(
        tooltip: '下一页',
        onPressed: page * 20 < total ? () => onChange(page + 1) : null,
        icon: const Icon(Icons.chevron_right_rounded),
      ),
    ],
  );
}
