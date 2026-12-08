import 'package:yudao_smart_education_app/core/widgets/mobile_workspace_widgets.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_feedback.dart';
import 'package:flutter/material.dart';
import 'package:yudao_smart_education_app/core/services/mobile_portal_service.dart';
import 'package:yudao_smart_education_app/core/services/report_export_service.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_dashboard_widgets.dart';
import 'package:yudao_smart_education_app/features/agent/screens/agent_v2_chat_screen.dart';
import 'package:yudao_smart_education_app/features/learning/models/wrong_question_snapshot.dart';
import 'package:yudao_smart_education_app/features/learning/screens/learning_plan_editor_screen.dart';
import 'package:yudao_smart_education_app/features/learning/screens/wrong_question_practice_screen.dart';
import 'package:yudao_smart_education_app/utils/server_date_time.dart';
import 'package:yudao_smart_education_app/core/utils/error_messages.dart';
import 'package:yudao_smart_education_app/core/utils/json_safe.dart';

class LearningHubScreen extends StatefulWidget {
  const LearningHubScreen({super.key, this.childId, this.service});
  final int? childId;
  final MobilePortalService? service;
  @override
  State<LearningHubScreen> createState() => _LearningHubScreenState();
}

class _LearningHubScreenState extends State<LearningHubScreen> {
  late final _service = widget.service ?? MobilePortalService();
  bool get _parentMode => widget.childId != null;
  int _sectionForTab(int tab) => _parentMode ? tab + 2 : tab;
  late Future<List<MobilePage>> _future;
  /// 每个分区"加载更多"追加的条目上限。
  ///
  /// 原实现无上限：用户反复点"加载更多"会让列表无限增长，已滚过的旧数据
  /// 永远不释放，长时间停留该页会持续吃内存。这里设一个远大于单屏可见量
  /// 的上限（200 条/分区），超出后丢弃最早的部分。
  static const int _extraItemsLimit = 200;

  final Map<int, List<Map<String, dynamic>>> _extraItems =
      <int, List<Map<String, dynamic>>>{};
  final Map<int, int> _nextPage = <int, int>{};
  final Set<int> _exhaustedSections = <int>{};
  /// 正在加载更多的分区集合。
  /// 原先是单个 bool，导致在「错题」分区点加载更多时，切到「成长记录」
  /// 也会显示转圈且点击被吞掉（交互状态串台）。
  final Set<int> _loadingSections = <int>{};
  int _generation = 0;
  int _tabIndex = 0;
  String _subjectFilter = '全部';
  @override
  void initState() {
    super.initState();
    _load();
  }

  void _load() {
    _generation++;
    _extraItems.clear();
    _nextPage.clear();
    _exhaustedSections.clear();
    _loadingSections.clear();
    final empty = Future.value(
      const MobilePage(items: <Map<String, dynamic>>[], total: 0),
    );
    _future = Future.wait(<Future<MobilePage>>[
      if (_parentMode) empty else _service.wrongQuestionsPage(),
      if (_parentMode) empty else _service.learningPlansPage(),
      _service.growthPage(childId: widget.childId),
      _service.qualityPage(childId: widget.childId),
    ]);
  }

  Future<void> _loadMore(int section) async {
    if (_loadingSections.contains(section)) return;
    final generation = _generation;
    final pageNo = _nextPage[section] ?? 2;
    setState(() => _loadingSections.add(section));
    try {
      final page = switch (section) {
        0 => await _service.wrongQuestionsPage(
          childId: widget.childId,
          pageNo: pageNo,
        ),
        1 => await _service.learningPlansPage(
          childId: widget.childId,
          pageNo: pageNo,
        ),
        2 => await _service.growthPage(childId: widget.childId, pageNo: pageNo),
        _ => await _service.qualityPage(
          childId: widget.childId,
          pageNo: pageNo,
        ),
      };
      if (!mounted) return;
      if (generation != _generation) {
        // 代次失配也要复位，否则该分区会永久卡在"加载中"。
        setState(() => _loadingSections.remove(section));
        return;
      }
      setState(() {
        final bucket = _extraItems.putIfAbsent(
          section,
          () => <Map<String, dynamic>>[],
        )..addAll(page.items);
        // 超出上限时裁掉最早的条目，避免无限增长。
        if (bucket.length > _extraItemsLimit) {
          bucket.removeRange(0, bucket.length - _extraItemsLimit);
        }
        if (page.items.isEmpty) _exhaustedSections.add(section);
        _nextPage[section] = pageNo + 1;
        // 只移除本分区：用 clear() 会把其他分区在途的 loading 标记一并抹掉，
        // 导致那个分区按钮提前恢复可点 → 同一 pageNo 二次请求 → 重复追加。
        _loadingSections.remove(section);
      });
    } on Object catch (error) {
      if (!mounted) return;
      setState(() => _loadingSections.remove(section));
      if (generation != _generation) return;
      MobileFeedback.failure(
        context,
        userMessage(error, action: '加载更多'),
      );
    }
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    backgroundColor: MobilePalette.canvasOf(context),
    appBar: AppBar(title: const Text('学习成长')),
    body: FutureBuilder<List<MobilePage>>(
      future: _future,
      builder: (context, snapshot) {
        if (snapshot.connectionState != ConnectionState.done) {
          return const Center(child: CircularProgressIndicator());
        }
        if (snapshot.hasError) {
          return Center(
            child: WorkspaceEmpty(
              title: '加载失败',
              description: '请检查网络后重试。',
              icon: Icons.cloud_off_outlined,
              onRetry: () => setState(_load),
            ),
          );
        }
        final pages =
            snapshot.data ??
            List.generate(
              4,
              (_) =>
                  const MobilePage(items: <Map<String, dynamic>>[], total: 0),
            );
        final sections = List<List<Map<String, dynamic>>>.generate(
          4,
          (index) => <Map<String, dynamic>>[
            ...pages[index].items,
            ...?_extraItems[index],
          ],
        );
        final visibleWrongQuestions = _filteredWrongQuestions(sections[0]);
        return RefreshIndicator(
          onRefresh: () async {
            setState(_load);
            await _future;
          },
          child: ListView(
            physics: const AlwaysScrollableScrollPhysics(),
            padding: const EdgeInsets.fromLTRB(16, 16, 16, 28),
            children: <Widget>[
              _LearningOverview(
                wrongCount: pages[0].total,
                planCount: pages[1].total,
                growthCount: pages[2].total,
                qualityLevel: _qualityLevel(sections[3]),
                hidePersonalLearning: _parentMode,
              ),
              const SizedBox(height: 14),
              _LearningTabs(
                selectedIndex: _tabIndex,
                onSelected: (index) => setState(() => _tabIndex = index),
                parentMode: _parentMode,
              ),
              if (_sectionForTab(_tabIndex) == 2 ||
                  _sectionForTab(_tabIndex) == 3)
                Align(
                  alignment: Alignment.centerRight,
                  child: TextButton.icon(
                    onPressed: () => _exportGrowth(sections),
                    icon: const Icon(Icons.file_download_outlined, size: 18),
                    label: const Text('导出成长报告'),
                  ),
                ),
              const SizedBox(height: 14),
              switch (_sectionForTab(_tabIndex)) {
                0 => _WrongQuestionPanel(
                  items: visibleWrongQuestions,
                  allItems: sections[0],
                  selectedSubject: _subjectFilter,
                  onSubjectSelected: (value) =>
                      setState(() => _subjectFilter = value),
                  onTap: _showWrongQuestion,
                ),
                1 => _PlanSection(
                  plans: sections[1],
                  editable: widget.childId == null,
                  onUpdateProgress: _updateProgress,
                  onCreate: widget.childId == null
                      ? () => _openPlanEditor()
                      : null,
                  onEdit: widget.childId == null
                      ? (plan) => _openPlanEditor(plan: plan)
                      : null,
                ),
                2 => _Section(
                  icon: Icons.auto_graph_rounded,
                  title: '成长记录',
                  empty: '暂无成长记录',
                  items: sections[2],
                  titleOf: (item) => item['title']?.toString() ?? '成长记录',
                  subtitleOf: (item) =>
                      item['content']?.toString() ??
                      item['description']?.toString() ??
                      '',
                ),
                _ => _QualityPanel(items: sections[3]),
              },
              if (sections[_sectionForTab(_tabIndex)].length <
                      pages[_sectionForTab(_tabIndex)].total &&
                  !_exhaustedSections.contains(
                    _sectionForTab(_tabIndex),
                  )) ...<Widget>[
                const SizedBox(height: 12),
                Center(
                  child: OutlinedButton.icon(
                    onPressed:
                        _loadingSections.contains(_sectionForTab(_tabIndex))
                        ? null
                        : () => _loadMore(_sectionForTab(_tabIndex)),
                    icon: _loadingSections.contains(_sectionForTab(_tabIndex))
                        ? const SizedBox(
                            width: 16,
                            height: 16,
                            child: CircularProgressIndicator(strokeWidth: 2),
                          )
                        : const Icon(Icons.expand_more_rounded),
                    label: Text(
                      _loadingSections.contains(_sectionForTab(_tabIndex))
                          ? '加载中…'
                          : '加载更多',
                    ),
                  ),
                ),
              ],
              if (!_parentMode) ...<Widget>[
                const SizedBox(height: 14),
                _AiWeaknessCard(onTap: _openAgentAnalysis),
              ],
            ],
          ),
        );
      },
    ),
  );

  List<Map<String, dynamic>> _filteredWrongQuestions(
    List<Map<String, dynamic>> items,
  ) {
    if (_subjectFilter == '全部') return items;
    return items
        .where((item) => item['subjectName']?.toString() == _subjectFilter)
        .toList(growable: false);
  }

  String _qualityLevel(List<Map<String, dynamic>> items) {
    if (items.isEmpty) return '—';
    final item = items.first;
    return item['evaluationLevel']?.toString() ??
        item['levelName']?.toString() ??
        item['score']?.toString() ??
        '—';
  }

  void _openAgentAnalysis() => Navigator.push(
    context,
    MaterialPageRoute<void>(
      builder: (_) => AgentV2ChatScreen(
        audienceLabel: widget.childId == null ? '学生' : '家长',
        selectedStudentId: widget.childId,
        initialPrompt: '请结合当前成绩、错题和学习计划，分析薄弱知识点并给出可执行的复习建议。',
      ),
    ),
  );

  Future<void> _updateProgress(int itemId, int completedCount) async {
    try {
      await _service.updateLearningPlanProgress(
        itemId: itemId,
        completedCount: completedCount,
      );
      if (mounted) {
        setState(_load);
      }
    } catch (error) {
      if (mounted) {
        MobileFeedback.failure(
        context,
        userMessage(error, action: '更新进度'),
      );
      }
    }
  }

  Future<void> _openPlanEditor({Map<String, dynamic>? plan}) async {
    final saved = await Navigator.push<bool>(
      context,
      MaterialPageRoute<bool>(
        builder: (_) => LearningPlanEditorScreen(plan: plan, service: _service),
      ),
    );
    if (saved == true && mounted) setState(_load);
  }

  Future<void> _exportGrowth(List<List<Map<String, dynamic>>> sections) async {
    final opened = await ReportExportService.exportGrowthReport(
      growth: sections.length > 2
          ? sections[2]
          : const <Map<String, dynamic>>[],
      quality: sections.length > 3
          ? sections[3]
          : const <Map<String, dynamic>>[],
    );
    if (!mounted) return;
    if (!opened) {
      MobileFeedback.showSnackBar(
        context,
        const SnackBar(content: Text('当前设备无法打开报告，请在桌面端查看')),
      );
    }
  }

  void _showWrongQuestion(Map<String, dynamic> item) {
    final snapshot = WrongQuestionSnapshot.fromMap(item);
    final id = jsonAsIntOrNull(item['id']);
    showModalBottomSheet<void>(
      context: context,
      showDragHandle: true,
      builder: (sheetContext) => Padding(
        padding: const EdgeInsets.fromLTRB(20, 0, 20, 32),
        child: SingleChildScrollView(
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Text('错题详情', style: Theme.of(context).textTheme.titleLarge),
              const SizedBox(height: 16),
              Text(
                snapshot.sourceLabel,
                style: const TextStyle(
                  color: MobilePalette.muted,
                  fontSize: 13,
                ),
              ),
              if (snapshot.isVerified && snapshot.sourceId != null)
                Text(
                  '试卷题目编号：${snapshot.sourceId}',
                  style: const TextStyle(
                    color: MobilePalette.muted,
                    fontSize: 12,
                  ),
                ),
              const SizedBox(height: 10),
              Text(
                snapshot.content,
                style: const TextStyle(fontSize: 16, height: 1.6),
              ),
              const SizedBox(height: 16),
              Text(snapshot.countLabel),
              const SizedBox(height: 6),
              const Text(
                WrongQuestionSnapshot.countNote,
                style: TextStyle(color: MobilePalette.muted, fontSize: 12),
              ),
              if (snapshot.answer != null) ...<Widget>[
                const SizedBox(height: 16),
                Text('参考答案：${snapshot.answer}'),
              ],
              if (snapshot.analysis != null) ...<Widget>[
                const SizedBox(height: 10),
                Text(
                  '解析：${snapshot.analysis}',
                  style: const TextStyle(height: 1.5),
                ),
              ],
              if (id != null) ...<Widget>[
                const SizedBox(height: 20),
                SizedBox(
                  width: double.infinity,
                  child: FilledButton.icon(
                    onPressed: () {
                      Navigator.of(sheetContext).pop();
                      Navigator.of(context)
                          .push<void>(
                            MaterialPageRoute<void>(
                              builder: (_) => WrongQuestionPracticeScreen(
                                wrongQuestion: item,
                                service: _service,
                              ),
                            ),
                          )
                          .then((_) {
                            if (mounted) setState(_load);
                          });
                    },
                    icon: const Icon(Icons.replay_rounded),
                    label: const Text('开始重练'),
                  ),
                ),
              ],
            ],
          ),
        ),
      ),
    );
  }
}

class _LearningOverview extends StatelessWidget {
  const _LearningOverview({
    required this.wrongCount,
    required this.planCount,
    required this.growthCount,
    required this.qualityLevel,
    required this.hidePersonalLearning,
  });

  final int wrongCount;
  final int planCount;
  final int growthCount;
  final String qualityLevel;
  final bool hidePersonalLearning;

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.fromLTRB(18, 20, 18, 18),
    decoration: BoxDecoration(
      gradient: const LinearGradient(
        begin: Alignment.topLeft,
        end: Alignment.bottomRight,
        colors: <Color>[Color(0xFF2778F6), Color(0xFF6AB7FC)],
      ),
      borderRadius: BorderRadius.circular(24),
      boxShadow: const <BoxShadow>[
        BoxShadow(
          color: Color(0x302778F6),
          blurRadius: 20,
          offset: Offset(0, 8),
        ),
      ],
    ),
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        const Text(
          '持续进步',
          style: TextStyle(
            color: Colors.white,
            fontSize: 25,
            fontWeight: FontWeight.w900,
          ),
        ),
        const SizedBox(height: 5),
        const Text(
          '点滴积累，遇见更好的自己！',
          style: TextStyle(color: Color(0xFFDDEEFF), fontSize: 13),
        ),
        const SizedBox(height: 18),
        Container(
          padding: const EdgeInsets.symmetric(vertical: 15),
          decoration: BoxDecoration(
            color: Colors.white.withValues(alpha: 0.96),
            borderRadius: BorderRadius.circular(18),
          ),
          child: hidePersonalLearning
              ? Row(
                  children: <Widget>[
                    _OverviewMetric(
                      icon: Icons.bar_chart_rounded,
                      color: MobilePalette.green,
                      label: '成长',
                      value: '$growthCount',
                      suffix: '项',
                    ),
                    _OverviewMetricDivider(),
                    _OverviewMetric(
                      icon: Icons.workspace_premium_rounded,
                      color: MobilePalette.orange,
                      label: '综合素质',
                      value: qualityLevel,
                      suffix: '',
                    ),
                  ],
                )
              : Row(
                  children: <Widget>[
                    _OverviewMetric(
                      icon: Icons.quiz_outlined,
                      color: const Color(0xFFFF6277),
                      label: '错题',
                      value: '$wrongCount',
                      suffix: '题',
                    ),
                    _OverviewMetricDivider(),
                    _OverviewMetric(
                      icon: Icons.assignment_outlined,
                      color: MobilePalette.blue,
                      label: '计划',
                      value: '$planCount',
                      suffix: '项',
                    ),
                    _OverviewMetricDivider(),
                    _OverviewMetric(
                      icon: Icons.bar_chart_rounded,
                      color: MobilePalette.green,
                      label: '成长',
                      value: '$growthCount',
                      suffix: '项',
                    ),
                    _OverviewMetricDivider(),
                    _OverviewMetric(
                      icon: Icons.workspace_premium_rounded,
                      color: MobilePalette.orange,
                      label: '综合素质',
                      value: qualityLevel,
                      suffix: '',
                    ),
                  ],
                ),
        ),
      ],
    ),
  );
}

class _OverviewMetric extends StatelessWidget {
  const _OverviewMetric({
    required this.icon,
    required this.color,
    required this.label,
    required this.value,
    required this.suffix,
  });

  final IconData icon;
  final Color color;
  final String label;
  final String value;
  final String suffix;

  @override
  Widget build(BuildContext context) => Expanded(
    child: Column(
      children: <Widget>[
        Icon(icon, color: color, size: 23),
        const SizedBox(height: 5),
        Text(
          label,
          maxLines: 1,
          overflow: TextOverflow.ellipsis,
          style: const TextStyle(color: MobilePalette.muted, fontSize: 10),
        ),
        const SizedBox(height: 3),
        Text.rich(
          TextSpan(
            children: <InlineSpan>[
              TextSpan(
                text: value,
                style: const TextStyle(
                  color: MobilePalette.blue,
                  fontSize: 19,
                  fontWeight: FontWeight.w900,
                ),
              ),
              if (suffix.isNotEmpty)
                TextSpan(
                  text: suffix,
                  style: const TextStyle(
                    color: MobilePalette.muted,
                    fontSize: 10,
                  ),
                ),
            ],
          ),
        ),
      ],
    ),
  );
}

class _OverviewMetricDivider extends StatelessWidget {
  @override
  Widget build(BuildContext context) => const SizedBox(
    height: 58,
    child: VerticalDivider(color: MobilePalette.border, width: 1),
  );
}

class _LearningTabs extends StatelessWidget {
  const _LearningTabs({
    required this.selectedIndex,
    required this.onSelected,
    required this.parentMode,
  });

  final int selectedIndex;
  final ValueChanged<int> onSelected;
  final bool parentMode;

  static const studentLabels = <String>['错题本', '学习计划', '成长记录', '综合素质'];
  static const parentLabels = <String>['成长记录', '综合素质'];

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.all(5),
    decoration: BoxDecoration(
      color: Colors.white,
      borderRadius: BorderRadius.circular(18),
      border: Border.all(color: MobilePalette.border),
    ),
    child: Row(
      children: <Widget>[
        for (
          var index = 0;
          index < (parentMode ? parentLabels : studentLabels).length;
          index++
        )
          Expanded(
            child: InkWell(
              borderRadius: BorderRadius.circular(14),
              onTap: () => onSelected(index),
              child: AnimatedContainer(
                duration: const Duration(milliseconds: 180),
                padding: const EdgeInsets.symmetric(vertical: 11),
                decoration: BoxDecoration(
                  color: selectedIndex == index
                      ? MobilePalette.blue
                      : Colors.transparent,
                  borderRadius: BorderRadius.circular(14),
                ),
                child: Text(
                  (parentMode ? parentLabels : studentLabels)[index],
                  textAlign: TextAlign.center,
                  style: TextStyle(
                    color: selectedIndex == index
                        ? Colors.white
                        : MobilePalette.ink,
                    fontSize: 12,
                    fontWeight: FontWeight.w700,
                  ),
                ),
              ),
            ),
          ),
      ],
    ),
  );
}

class _WrongQuestionPanel extends StatelessWidget {
  const _WrongQuestionPanel({
    required this.items,
    required this.allItems,
    required this.selectedSubject,
    required this.onSubjectSelected,
    required this.onTap,
  });

  final List<Map<String, dynamic>> items;
  final List<Map<String, dynamic>> allItems;
  final String selectedSubject;
  final ValueChanged<String> onSubjectSelected;
  final ValueChanged<Map<String, dynamic>> onTap;

  @override
  Widget build(BuildContext context) {
    final subjects = <String>{
      '全部',
      ...allItems
          .map((item) => item['subjectName']?.toString() ?? '')
          .where((name) => name.isNotEmpty),
    }.toList(growable: false);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        SingleChildScrollView(
          scrollDirection: Axis.horizontal,
          child: Row(
            children: <Widget>[
              for (final subject in subjects) ...<Widget>[
                ChoiceChip(
                  label: Text(subject),
                  selected: selectedSubject == subject,
                  onSelected: (_) => onSubjectSelected(subject),
                  showCheckmark: false,
                  selectedColor: MobilePalette.sky,
                  backgroundColor: Colors.white,
                  side: BorderSide(
                    color: selectedSubject == subject
                        ? MobilePalette.blue
                        : MobilePalette.border,
                  ),
                  labelStyle: TextStyle(
                    color: selectedSubject == subject
                        ? MobilePalette.blue
                        : MobilePalette.ink,
                    fontWeight: FontWeight.w700,
                  ),
                ),
                const SizedBox(width: 8),
              ],
            ],
          ),
        ),
        const SizedBox(height: 8),
        if (items.isEmpty)
          const SizedBox(
            width: double.infinity,
            child: MobileSectionCard(
              child: Padding(
                padding: EdgeInsets.symmetric(vertical: 28),
                child: Column(
                  children: <Widget>[
                    Icon(
                      Icons.task_alt_rounded,
                      color: MobilePalette.green,
                      size: 42,
                    ),
                    SizedBox(height: 10),
                    Text(
                      '暂无错题记录',
                      style: TextStyle(
                        color: MobilePalette.ink,
                        fontWeight: FontWeight.w700,
                      ),
                    ),
                    SizedBox(height: 5),
                    Text(
                      '考试逐题数据发布后会自动沉淀到这里',
                      textAlign: TextAlign.center,
                      style: TextStyle(
                        color: MobilePalette.muted,
                        fontSize: 12,
                      ),
                    ),
                  ],
                ),
              ),
            ),
          )
        else
          for (final item in items) ...<Widget>[
            _WrongQuestionCard(item: item, onTap: () => onTap(item)),
            const SizedBox(height: 10),
          ],
      ],
    );
  }
}

class _WrongQuestionCard extends StatelessWidget {
  const _WrongQuestionCard({required this.item, required this.onTap});

  final Map<String, dynamic> item;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    // Legacy flag records review progress, not independently verified mastery.
    final reviewMarked = item['masterStatus'] == 1;
    final evidence = item['reviewEvidence'];
    final evidenceDescription = evidence is Map
        ? evidence['description']?.toString()
        : null;
    final subject = item['subjectName']?.toString() ?? '学科';
    final snapshot = WrongQuestionSnapshot.fromMap(item);
    return MobileSectionCard(
      onTap: onTap,
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Container(
            width: 50,
            height: 50,
            alignment: Alignment.center,
            decoration: BoxDecoration(
              gradient: const LinearGradient(
                colors: <Color>[Color(0xFF5794FF), Color(0xFF2775F2)],
              ),
              borderRadius: BorderRadius.circular(14),
            ),
            child: Text(
              subject.length > 2 ? subject.substring(0, 2) : subject,
              style: const TextStyle(
                color: Colors.white,
                fontWeight: FontWeight.w800,
              ),
            ),
          ),
          const SizedBox(width: 13),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                Text(
                  item['knowledgeName']?.toString() ?? '错题记录',
                  style: const TextStyle(
                    color: MobilePalette.ink,
                    fontWeight: FontWeight.w800,
                  ),
                ),
                const SizedBox(height: 5),
                Text(
                  snapshot.sourceLabel,
                  style: const TextStyle(
                    color: MobilePalette.muted,
                    fontSize: 12,
                  ),
                ),
                const SizedBox(height: 5),
                Text(
                  snapshot.content,
                  maxLines: 2,
                  overflow: TextOverflow.ellipsis,
                  style: const TextStyle(
                    color: MobilePalette.muted,
                    fontSize: 13,
                  ),
                ),
                const SizedBox(height: 11),
                Row(
                  children: <Widget>[
                    Text(
                      snapshot.countLabel,
                      style: const TextStyle(
                        color: Color(0xFFED4B5E),
                        fontWeight: FontWeight.w700,
                      ),
                    ),
                    const Spacer(),
                    Container(
                      padding: const EdgeInsets.symmetric(
                        horizontal: 10,
                        vertical: 5,
                      ),
                      decoration: BoxDecoration(
                        color: reviewMarked
                            ? const Color(0xFFE6F8F1)
                            : const Color(0xFFFFF0E4),
                        borderRadius: BorderRadius.circular(14),
                      ),
                      child: Text(
                        reviewMarked ? '已标记完成' : '待巩固',
                        style: TextStyle(
                          color: reviewMarked
                              ? MobilePalette.green
                              : const Color(0xFFE86B28),
                          fontSize: 12,
                          fontWeight: FontWeight.w700,
                        ),
                      ),
                    ),
                  ],
                ),
                const SizedBox(height: 8),
                const Text(
                  WrongQuestionSnapshot.countNote,
                  style: TextStyle(color: MobilePalette.muted, fontSize: 12),
                ),
                const SizedBox(height: 8),
                Text(
                  evidenceDescription ?? '还没有复习记录，做完复习题后会显示',
                  style: const TextStyle(
                    color: MobilePalette.muted,
                    fontSize: 12,
                  ),
                ),
              ],
            ),
          ),
          const Icon(Icons.chevron_right_rounded, color: MobilePalette.muted),
        ],
      ),
    );
  }
}

class _QualityPanel extends StatelessWidget {
  const _QualityPanel({required this.items});

  final List<Map<String, dynamic>> items;

  @override
  Widget build(BuildContext context) {
    if (items.isEmpty) {
      return const MobileSectionCard(
        child: Padding(
          padding: EdgeInsets.all(24),
          child: Center(child: Text('暂无综合素质评价')),
        ),
      );
    }
    return Column(
      children: <Widget>[
        for (final item in items) ...<Widget>[
          MobileSectionCard(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                Row(
                  children: <Widget>[
                    const CircleAvatar(
                      backgroundColor: Color(0xFFFFF3D6),
                      child: Icon(
                        Icons.workspace_premium_rounded,
                        color: MobilePalette.orange,
                      ),
                    ),
                    const SizedBox(width: 12),
                    Expanded(
                      child: Text(
                        item['evaluationName']?.toString() ?? '综合素质评价',
                        style: const TextStyle(
                          color: MobilePalette.ink,
                          fontWeight: FontWeight.w800,
                        ),
                      ),
                    ),
                    Text(
                      item['evaluationLevel']?.toString() ??
                          item['levelName']?.toString() ??
                          '—',
                      style: const TextStyle(
                        color: MobilePalette.blue,
                        fontSize: 18,
                        fontWeight: FontWeight.w900,
                      ),
                    ),
                  ],
                ),
                if (item['totalScore'] != null) ...<Widget>[
                  const SizedBox(height: 14),
                  LinearProgressIndicator(
                    // 原写法在 build() 内直接 `as num`，字段漂移即红屏。
                    value: (jsonAsDouble(item['totalScore']) / 100).clamp(
                      0,
                      1,
                    ),
                    minHeight: 9,
                    borderRadius: BorderRadius.circular(8),
                    color: MobilePalette.blue,
                    backgroundColor: MobilePalette.sky,
                    stopIndicatorColor: MobilePalette.blue,
                  ),
                  const SizedBox(height: 6),
                  Text(
                    '综合得分 ${item['totalScore']}',
                    style: const TextStyle(
                      color: MobilePalette.muted,
                      fontSize: 12,
                    ),
                  ),
                ],
                if ((item['strengths']?.toString() ?? '').isNotEmpty) ...<
                  Widget
                >[const SizedBox(height: 13), Text('优势：${item['strengths']}')],
                if ((item['improvementAdvice']?.toString() ?? '').isNotEmpty)
                  Padding(
                    padding: const EdgeInsets.only(top: 7),
                    child: Text('建议：${item['improvementAdvice']}'),
                  ),
              ],
            ),
          ),
          const SizedBox(height: 10),
        ],
      ],
    );
  }
}

class _AiWeaknessCard extends StatelessWidget {
  const _AiWeaknessCard({required this.onTap});

  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) => MobileSectionCard(
    onTap: onTap,
    child: Row(
      children: <Widget>[
        Container(
          width: 54,
          height: 54,
          decoration: BoxDecoration(
            gradient: const LinearGradient(
              colors: <Color>[Color(0xFF80D0FF), Color(0xFF6374F7)],
            ),
            borderRadius: BorderRadius.circular(17),
          ),
          child: const Icon(
            Icons.smart_toy_rounded,
            color: Colors.white,
            size: 29,
          ),
        ),
        const SizedBox(width: 14),
        const Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Text(
                'AI 分析薄弱知识点',
                style: TextStyle(
                  color: MobilePalette.ink,
                  fontSize: 16,
                  fontWeight: FontWeight.w800,
                ),
              ),
              SizedBox(height: 4),
              Text(
                '结合成绩、错题和计划生成个性化建议',
                style: TextStyle(color: MobilePalette.muted, fontSize: 12),
              ),
            ],
          ),
        ),
        const Icon(Icons.chevron_right_rounded, color: MobilePalette.blue),
      ],
    ),
  );
}

class _PlanSection extends StatelessWidget {
  const _PlanSection({
    required this.plans,
    required this.editable,
    required this.onUpdateProgress,
    this.onCreate,
    this.onEdit,
  });

  final List<Map<String, dynamic>> plans;
  final bool editable;
  final Future<void> Function(int itemId, int completedCount) onUpdateProgress;
  final VoidCallback? onCreate;
  final ValueChanged<Map<String, dynamic>>? onEdit;

  List<Widget> _reminderWidgets() {
    final reminders = <String>[];
    final now = DateTime.now();
    final today = DateTime(now.year, now.month, now.day);
    for (final plan in plans) {
      final end = parseServerDateTime(plan['endDate']);
      final rawItems = plan['items'];
      if (end == null || rawItems is! List) continue;
      var pending = 0;
      for (final raw in rawItems.whereType<Map>()) {
        final expected = jsonAsInt(raw['expectedCount'], fallback: 1);
        final completed = jsonAsInt(raw['completedCount'], fallback: 0);
        if (completed < expected) pending++;
      }
      if (pending == 0) continue;
      final days = DateTime(
        end.year,
        end.month,
        end.day,
      ).difference(today).inDays;
      if (days > 3) continue;
      final when = days < 0
          ? '已到期'
          : days == 0
          ? '今天截止'
          : '还有 $days 天';
      reminders.add('《${plan['planTitle'] ?? '学习计划'}》$when，$pending 项未完成');
    }
    if (reminders.isEmpty) return const <Widget>[];
    return <Widget>[
      Container(
        margin: const EdgeInsets.only(bottom: 8),
        padding: const EdgeInsets.all(10),
        decoration: BoxDecoration(
          color: const Color(0xFFFFF4E8),
          borderRadius: BorderRadius.circular(10),
        ),
        child: Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            const Icon(
              Icons.notifications_active_outlined,
              size: 18,
              color: MobilePalette.orange,
            ),
            const SizedBox(width: 7),
            Expanded(
              child: Text(
                reminders.take(2).join('\n'),
                style: const TextStyle(
                  color: MobilePalette.ink,
                  fontSize: 12,
                  height: 1.5,
                ),
              ),
            ),
          ],
        ),
      ),
    ];
  }

  @override
  Widget build(BuildContext context) => MobileSectionCard(
    padding: const EdgeInsets.all(16),
    child: Padding(
      padding: const EdgeInsets.all(14),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Row(
            children: <Widget>[
              const Icon(
                Icons.track_changes_rounded,
                color: MobilePalette.blue,
              ),
              const SizedBox(width: 9),
              const Text(
                '学习计划',
                style: TextStyle(
                  color: MobilePalette.ink,
                  fontSize: 17,
                  fontWeight: FontWeight.w800,
                ),
              ),
              const Spacer(),
              if (onCreate != null)
                TextButton.icon(
                  onPressed: onCreate,
                  icon: const Icon(Icons.add_rounded, size: 17),
                  label: const Text('新建'),
                )
              else
                Text('${plans.length} 条'),
            ],
          ),
          const SizedBox(height: 8),
          ..._reminderWidgets(),
          if (plans.isEmpty)
            const Padding(
              padding: EdgeInsets.all(16),
              child: Center(child: Text('暂无学习计划')),
            ),
          for (final plan in plans.take(5)) ...<Widget>[
            ListTile(
              contentPadding: EdgeInsets.zero,
              onTap: onEdit == null ? null : () => onEdit!(plan),
              title: Text(
                plan['planTitle']?.toString() ??
                    plan['title']?.toString() ??
                    '学习计划',
              ),
              subtitle: Text(
                plan['planContent']?.toString() ??
                    plan['description']?.toString() ??
                    '按计划持续进步',
              ),
              trailing: onEdit == null
                  ? null
                  : const Icon(
                      Icons.edit_outlined,
                      size: 18,
                      color: MobilePalette.muted,
                    ),
            ),
            for (final raw
                in plan['items'] is List
                    ? plan['items'] as List
                    : const <dynamic>[])
              if (raw is Map)
                _PlanItem(
                  item: Map<String, dynamic>.from(raw),
                  editable: editable,
                  onUpdateProgress: onUpdateProgress,
                ),
          ],
        ],
      ),
    ),
  );
}

class _PlanItem extends StatelessWidget {
  const _PlanItem({
    required this.item,
    required this.editable,
    required this.onUpdateProgress,
  });

  final Map<String, dynamic> item;
  final bool editable;
  final Future<void> Function(int itemId, int completedCount) onUpdateProgress;

  @override
  Widget build(BuildContext context) {
    final completed = jsonAsInt(item['completedCount'], fallback: 0);
    final expected = jsonAsInt(item['expectedCount'], fallback: 0);
    final itemId = jsonAsIntOrNull(item['id']);
    final progress = expected <= 0
        ? 0.0
        : (completed / expected).clamp(0.0, 1.0);
    return Container(
      margin: const EdgeInsets.only(bottom: 8),
      padding: const EdgeInsets.fromLTRB(12, 8, 8, 8),
      decoration: BoxDecoration(
        color: const Color(0xFFF7F9FC),
        borderRadius: BorderRadius.circular(10),
      ),
      child: Row(
        children: <Widget>[
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                Text(
                  item['itemTitle']?.toString() ??
                      item['taskContent']?.toString() ??
                      item['content']?.toString() ??
                      '计划任务',
                ),
                const SizedBox(height: 6),
                LinearProgressIndicator(
                  value: progress,
                  minHeight: 7,
                  borderRadius: BorderRadius.circular(6),
                  color: MobilePalette.blue,
                  backgroundColor: MobilePalette.border,
                  stopIndicatorColor: MobilePalette.blue,
                ),
                const SizedBox(height: 4),
                Text(
                  '$completed / $expected',
                  style: Theme.of(context).textTheme.bodySmall,
                ),
              ],
            ),
          ),
          if (editable && itemId != null && completed < expected)
            IconButton(
              tooltip: '完成一次',
              icon: const Icon(Icons.add_task_rounded),
              onPressed: () => onUpdateProgress(itemId, completed + 1),
            ),
        ],
      ),
    );
  }
}

class _Section extends StatelessWidget {
  const _Section({
    required this.icon,
    required this.title,
    required this.empty,
    required this.items,
    required this.titleOf,
    required this.subtitleOf,
  });
  final IconData icon;
  final String title;
  final String empty;
  final List<Map<String, dynamic>> items;
  final String Function(Map<String, dynamic>) titleOf;
  final String Function(Map<String, dynamic>) subtitleOf;

  @override
  Widget build(BuildContext context) => MobileSectionCard(
    padding: const EdgeInsets.all(16),
    child: Padding(
      padding: const EdgeInsets.all(14),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Row(
            children: <Widget>[
              Icon(icon, color: MobilePalette.blue),
              const SizedBox(width: 9),
              Text(
                title,
                style: const TextStyle(
                  color: MobilePalette.ink,
                  fontSize: 17,
                  fontWeight: FontWeight.w800,
                ),
              ),
              const Spacer(),
              Text('${items.length} 条'),
            ],
          ),
          const SizedBox(height: 8),
          if (items.isEmpty)
            Padding(
              padding: const EdgeInsets.all(16),
              child: Center(child: Text(empty)),
            )
          else
            for (final item in items.take(5))
              ListTile(
                contentPadding: EdgeInsets.zero,
                title: Text(
                  titleOf(item),
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                ),
                subtitle: Text(
                  subtitleOf(item),
                  maxLines: 2,
                  overflow: TextOverflow.ellipsis,
                ),
              ),
        ],
      ),
    ),
  );
}
