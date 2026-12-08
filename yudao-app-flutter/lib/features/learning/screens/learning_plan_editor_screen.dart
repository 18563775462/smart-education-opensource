import 'package:flutter/material.dart';
import 'package:intl/intl.dart';
import 'package:yudao_smart_education_app/core/services/mobile_portal_service.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_dashboard_widgets.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_feedback.dart';
import 'package:yudao_smart_education_app/utils/server_date_time.dart';
import 'package:yudao_smart_education_app/core/utils/error_messages.dart';
import 'package:yudao_smart_education_app/core/utils/json_safe.dart';

class LearningPlanEditorScreen extends StatefulWidget {
  const LearningPlanEditorScreen({this.plan, this.service, super.key});

  final Map<String, dynamic>? plan;
  final MobilePortalService? service;

  @override
  State<LearningPlanEditorScreen> createState() =>
      _LearningPlanEditorScreenState();
}

class _LearningPlanEditorScreenState extends State<LearningPlanEditorScreen> {
  late final _service = widget.service ?? MobilePortalService();
  late final TextEditingController _title;
  late final TextEditingController _content;
  final TextEditingController _weakPoints = TextEditingController();
  late Future<Map<String, dynamic>> _optionsFuture;
  final List<_PlanItemDraft> _items = <_PlanItemDraft>[];
  int? _subjectId;
  DateTime? _startDate;
  DateTime? _endDate;
  bool _saving = false;
  bool _aiLoading = false;

  @override
  void initState() {
    super.initState();
    final plan = widget.plan;
    _title = TextEditingController(text: plan?['planTitle']?.toString() ?? '');
    _content = TextEditingController(
      text: plan?['planContent']?.toString() ?? '',
    );
    // initState 同步执行：硬转型遇类型漂移会直接红屏。
    _subjectId = jsonAsIntOrNull(plan?['targetSubjectId']);
    _startDate = parseServerDateTime(plan?['startDate']);
    _endDate = parseServerDateTime(plan?['endDate']);
    final items = plan?['items'] is List
        ? (plan!['items'] as List).whereType<Map>()
        : const <Map>[];
    for (final raw in items) {
      _items.add(
        _PlanItemDraft(
          title: raw['itemTitle']?.toString() ?? '',
          expectedCount: jsonAsInt(raw['expectedCount'], fallback: 1),
          completedCount: jsonAsInt(raw['completedCount'], fallback: 0),
        ),
      );
    }
    if (_items.isEmpty) _items.add(_PlanItemDraft());
    _optionsFuture = _service.practiceOptions();
  }

  @override
  void dispose() {
    _title.dispose();
    _content.dispose();
    _weakPoints.dispose();
    for (final item in _items) {
      item.dispose();
    }
    super.dispose();
  }

  Future<void> _draftWithAi() async {
    if (_aiLoading) return;
    final options = await _optionsFuture;
    final subjects = options['subjects'] is List
        ? (options['subjects'] as List)
              .whereType<Map>()
              .map((item) => Map<String, dynamic>.from(item))
              .toList()
        : const <Map<String, dynamic>>[];
    if (subjects.isEmpty) return;
    final subject = subjects.firstWhere(
      (item) => jsonAsIntOrNull(item['id']) == _subjectId,
      orElse: () => subjects.first,
    );
    final subjectId = jsonAsInt(subject['id']);
    if (_subjectId == null && mounted) {
      setState(() => _subjectId = subjectId);
    }
    final days = _startDate != null && _endDate != null
        ? _endDate!.difference(_startDate!).inDays.clamp(1, 60)
        : 7;
    var weakPoints = _weakPoints.text.trim();
    if (weakPoints.isEmpty) {
      try {
        final recommendations = await _service.practiceRecommendations(
          subjectId: subjectId,
        );
        weakPoints = recommendations
            .expand(
              (item) =>
                  (item['knowledgePointNames'] as List?)
                      ?.whereType<Object>()
                      .map((name) => name.toString()) ??
                  const <String>[],
            )
            .where((name) => name.trim().isNotEmpty)
            .toSet()
            .take(5)
            .join('、');
      } on Object {
        // 推荐为空或接口不可用时，仍允许仅按学科生成草案。
      }
    }
    if (!mounted) return;
    setState(() => _aiLoading = true);
    try {
      final draft = await _service.draftLearningPlan(
        subjectName: subject['name']?.toString() ?? '学科',
        weakPoints: weakPoints,
        days: days,
      );
      if (!mounted) return;
      final items = draft['items'] is List
          ? (draft['items'] as List).whereType<Map>().toList(growable: false)
          : const <Map>[];
      setState(() {
        _title.text = draft['planTitle']?.toString() ?? _title.text;
        _content.text = draft['planContent']?.toString() ?? _content.text;
        if (items.isNotEmpty) {
          for (final item in _items) {
            item.dispose();
          }
          _items.clear();
          for (final item in items) {
            _items.add(
              _PlanItemDraft(
                title: item['itemTitle']?.toString() ?? '',
                expectedCount: jsonAsIntOrNull(item['expectedCount']) ?? 1,
              ),
            );
          }
        }
      });
      MobileFeedback.showSnackBar(
        context,
        const SnackBar(content: Text('AI 草案已生成，请确认后保存')),
      );
    } on Object catch (error) {
      if (mounted) {
        MobileFeedback.failure(
        context,
        userMessage(error, action: 'AI 起草'),
      );
      }
    } finally {
      if (mounted) setState(() => _aiLoading = false);
    }
  }

  Future<void> _pickDate({required bool start}) async {
    final initial = start
        ? (_startDate ?? DateTime.now())
        : (_endDate ??
              _startDate ??
              DateTime.now().add(const Duration(days: 7)));
    final picked = await showDatePicker(
      context: context,
      initialDate: initial,
      firstDate: DateTime(2020),
      lastDate: DateTime(2100),
    );
    if (picked == null || !mounted) return;
    setState(() {
      if (start) {
        _startDate = picked;
      } else {
        _endDate = picked;
      }
    });
  }

  Future<void> _save() async {
    if (_saving) return;
    final title = _title.text.trim();
    final subjectId = _subjectId;
    final validItems = _items
        .where((item) => item.title.text.trim().isNotEmpty)
        .toList(growable: false);
    if (title.isEmpty) {
      MobileFeedback.showSnackBar(
        context,
        const SnackBar(content: Text('请填写计划标题')),
      );
      return;
    }
    if (subjectId == null) {
      MobileFeedback.showSnackBar(
        context,
        const SnackBar(content: Text('请选择学科')),
      );
      return;
    }
    if (validItems.isEmpty) {
      MobileFeedback.showSnackBar(
        context,
        const SnackBar(content: Text('至少添加一个计划项')),
      );
      return;
    }
    if (_startDate != null &&
        _endDate != null &&
        _endDate!.isBefore(_startDate!)) {
      MobileFeedback.showSnackBar(
        context,
        const SnackBar(content: Text('结束日期不能早于开始日期')),
      );
      return;
    }
    setState(() => _saving = true);
    try {
      final id = await _service.saveLearningPlan(<String, dynamic>{
        if (widget.plan?['id'] != null) 'id': widget.plan!['id'],
        'targetSubjectId': subjectId,
        'planTitle': title,
        'planType': jsonAsIntOrNull(widget.plan?['planType']) ?? 1,
        'planContent': _content.text.trim(),
        if (_startDate != null)
          'startDate': DateFormat('yyyy-MM-dd').format(_startDate!),
        if (_endDate != null)
          'endDate': DateFormat('yyyy-MM-dd').format(_endDate!),
        'completionStatus':
            jsonAsIntOrNull(widget.plan?['completionStatus']) ?? 0,
        'items': validItems
            .map(
              (item) => <String, dynamic>{
                'itemType': 1,
                'itemTitle': item.title.text.trim(),
                'expectedCount': int.tryParse(item.expected.text.trim()) ?? 1,
                'completedCount': item.completedCount,
              },
            )
            .toList(),
      });
      if (!mounted) return;
      Navigator.pop(context, id > 0);
    } on Object catch (error) {
      if (mounted) {
        MobileFeedback.failure(
        context,
        userMessage(error, action: '保存计划'),
      );
      }
    } finally {
      if (mounted) setState(() => _saving = false);
    }
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    backgroundColor: MobilePalette.canvasOf(context),
    appBar: AppBar(title: Text(widget.plan == null ? '新建学习计划' : '编辑学习计划')),
    body: FutureBuilder<Map<String, dynamic>>(
      future: _optionsFuture,
      builder: (context, snapshot) {
        if (snapshot.connectionState != ConnectionState.done) {
          return const Center(child: CircularProgressIndicator());
        }
        final subjects = snapshot.data?['subjects'] is List
            ? (snapshot.data!['subjects'] as List)
                  .whereType<Map>()
                  .map((item) => Map<String, dynamic>.from(item))
                  .toList()
            : const <Map<String, dynamic>>[];
        if (subjects.isEmpty) {
          return const Center(
            child: Padding(
              padding: EdgeInsets.all(28),
              child: Text(
                '当前年级没有可用于学习计划的学科',
                style: TextStyle(color: MobilePalette.muted),
              ),
            ),
          );
        }
        final validSubject = subjects.any(
          (item) => jsonAsIntOrNull(item['id']) == _subjectId,
        );
        final selectedSubjectId = validSubject
            ? _subjectId
            : jsonAsInt(subjects.first['id']);
        return ListView(
          padding: const EdgeInsets.fromLTRB(16, 14, 16, 120),
          children: <Widget>[
            MobileSectionCard(
              child: Column(
                children: <Widget>[
                  TextField(
                    controller: _title,
                    maxLength: 100,
                    decoration: const InputDecoration(
                      labelText: '计划标题',
                      hintText: '例如：两周攻克一元一次方程',
                    ),
                  ),
                  const SizedBox(height: 10),
                  DropdownButtonFormField<int>(
                    initialValue: selectedSubjectId,
                    decoration: const InputDecoration(labelText: '目标学科'),
                    items: subjects
                        .map(
                          (item) => DropdownMenuItem<int>(
                            value: jsonAsInt(item['id']),
                            child: Text(item['name']?.toString() ?? '学科'),
                          ),
                        )
                        .toList(growable: false),
                    onChanged: (value) => setState(() => _subjectId = value),
                  ),
                  const SizedBox(height: 12),
                  TextField(
                    controller: _content,
                    minLines: 3,
                    maxLines: 6,
                    decoration: const InputDecoration(
                      labelText: '计划说明',
                      hintText: '写下目标、方法和完成标准',
                    ),
                  ),
                  const SizedBox(height: 12),
                  TextField(
                    controller: _weakPoints,
                    decoration: const InputDecoration(
                      labelText: '薄弱知识点（可选）',
                      hintText: '例如：一元一次方程、阅读理解',
                    ),
                  ),
                  Align(
                    alignment: Alignment.centerRight,
                    child: TextButton.icon(
                      onPressed: _aiLoading ? null : _draftWithAi,
                      icon: _aiLoading
                          ? const SizedBox(
                              width: 16,
                              height: 16,
                              child: CircularProgressIndicator(strokeWidth: 2),
                            )
                          : const Icon(Icons.auto_awesome_rounded, size: 18),
                      label: Text(_aiLoading ? 'AI 生成中…' : 'AI 起草'),
                    ),
                  ),
                  const SizedBox(height: 12),
                  Row(
                    children: <Widget>[
                      Expanded(
                        child: OutlinedButton.icon(
                          onPressed: () => _pickDate(start: true),
                          icon: const Icon(Icons.event_outlined),
                          label: Text(
                            _startDate == null
                                ? '开始日期'
                                : DateFormat('MM-dd').format(_startDate!),
                          ),
                        ),
                      ),
                      const SizedBox(width: 10),
                      Expanded(
                        child: OutlinedButton.icon(
                          onPressed: () => _pickDate(start: false),
                          icon: const Icon(Icons.event_available_outlined),
                          label: Text(
                            _endDate == null
                                ? '结束日期'
                                : DateFormat('MM-dd').format(_endDate!),
                          ),
                        ),
                      ),
                    ],
                  ),
                ],
              ),
            ),
            const SizedBox(height: 14),
            MobileSectionCard(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  Row(
                    children: <Widget>[
                      const Expanded(
                        child: Text(
                          '计划项',
                          style: TextStyle(
                            color: MobilePalette.ink,
                            fontSize: 16,
                            fontWeight: FontWeight.w800,
                          ),
                        ),
                      ),
                      TextButton.icon(
                        onPressed: () =>
                            setState(() => _items.add(_PlanItemDraft())),
                        icon: const Icon(Icons.add_rounded, size: 18),
                        label: const Text('添加'),
                      ),
                    ],
                  ),
                  for (var index = 0; index < _items.length; index++)
                    Padding(
                      padding: const EdgeInsets.only(top: 10),
                      child: _PlanItemEditor(
                        draft: _items[index],
                        index: index,
                        onRemove: _items.length <= 1
                            ? null
                            : () => setState(() {
                                _items.removeAt(index).dispose();
                              }),
                      ),
                    ),
                ],
              ),
            ),
          ],
        );
      },
    ),
    bottomNavigationBar: SafeArea(
      child: Padding(
        padding: const EdgeInsets.fromLTRB(16, 8, 16, 12),
        child: FilledButton.icon(
          onPressed: _saving ? null : _save,
          icon: _saving
              ? const SizedBox(
                  width: 18,
                  height: 18,
                  child: CircularProgressIndicator(strokeWidth: 2),
                )
              : const Icon(Icons.save_rounded),
          label: Text(_saving ? '保存中…' : '保存计划'),
        ),
      ),
    ),
  );
}

class _PlanItemDraft {
  _PlanItemDraft({
    String title = '',
    int expectedCount = 1,
    this.completedCount = 0,
  }) : title = TextEditingController(text: title),
       expected = TextEditingController(text: '$expectedCount');

  final TextEditingController title;
  final TextEditingController expected;
  final int completedCount;

  void dispose() {
    title.dispose();
    expected.dispose();
  }
}

class _PlanItemEditor extends StatelessWidget {
  const _PlanItemEditor({
    required this.draft,
    required this.index,
    this.onRemove,
  });

  final _PlanItemDraft draft;
  final int index;
  final VoidCallback? onRemove;

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.all(10),
    decoration: BoxDecoration(
      color: const Color(0xFFF7F9FC),
      borderRadius: BorderRadius.circular(12),
    ),
    child: Column(
      children: <Widget>[
        Row(
          children: <Widget>[
            Text(
              '计划项 ${index + 1}',
              style: const TextStyle(
                color: MobilePalette.muted,
                fontSize: 12,
                fontWeight: FontWeight.w700,
              ),
            ),
            const Spacer(),
            if (onRemove != null)
              IconButton(
                tooltip: '删除',
                onPressed: onRemove,
                icon: const Icon(
                  Icons.remove_circle_outline_rounded,
                  size: 19,
                  color: Color(0xFFDC4C4C),
                ),
              ),
          ],
        ),
        TextField(
          controller: draft.title,
          decoration: const InputDecoration(
            labelText: '任务内容',
            hintText: '例如：每天完成 5 道方程练习',
          ),
        ),
        const SizedBox(height: 8),
        TextField(
          controller: draft.expected,
          keyboardType: TextInputType.number,
          decoration: const InputDecoration(
            labelText: '目标次数',
            hintText: '例如：5',
          ),
        ),
      ],
    ),
  );
}
