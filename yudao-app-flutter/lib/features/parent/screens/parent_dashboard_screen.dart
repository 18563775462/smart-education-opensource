import 'package:yudao_smart_education_app/core/widgets/mobile_workspace_widgets.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_feedback.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yudao_smart_education_app/core/models/user.dart';
import 'package:yudao_smart_education_app/core/platform/mobile_platform_adapter.dart';
import 'package:yudao_smart_education_app/core/services/mobile_portal_service.dart';
import 'package:yudao_smart_education_app/core/services/portal_dashboard_service.dart';
import 'package:yudao_smart_education_app/core/state/session_providers.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_dashboard_widgets.dart';
import 'package:yudao_smart_education_app/features/agent/screens/agent_v2_chat_screen.dart';
import 'package:yudao_smart_education_app/features/exams/screens/exam_schedule_screen.dart';
import 'package:yudao_smart_education_app/features/homework/screens/homework_list_screen.dart';
import 'package:yudao_smart_education_app/features/leave/screens/leave_list_screen.dart';
import 'package:yudao_smart_education_app/features/learning/screens/score_analysis_screen.dart';
import 'package:yudao_smart_education_app/features/learning/screens/learning_hub_screen.dart';
import 'package:yudao_smart_education_app/features/learning/screens/exam_report_screen.dart';
import 'package:yudao_smart_education_app/features/messages/screens/message_center_screen.dart';
import 'package:yudao_smart_education_app/features/parent/screens/parent_homework_progress_screen.dart';
import 'package:yudao_smart_education_app/features/portal/screens/mobile_timetable_screen.dart';
import 'package:yudao_smart_education_app/features/profile/screens/mobile_profile_screen.dart';
import 'package:yudao_smart_education_app/utils/server_date_time.dart';
import 'package:yudao_smart_education_app/core/utils/json_safe.dart';
import 'package:yudao_smart_education_app/core/utils/error_messages.dart';

class ParentDashboardScreen extends ConsumerStatefulWidget {
  const ParentDashboardScreen({
    required this.user,
    this.embedded = false,
    this.service,
    this.portalService,
    super.key,
  });

  final User user;
  final PortalDashboardService? service;
  final MobilePortalService? portalService;

  final bool embedded;

  @override
  ConsumerState<ParentDashboardScreen> createState() =>
      _ParentDashboardScreenState();
}

class _ParentDashboardScreenState extends ConsumerState<ParentDashboardScreen>
    with DashboardSections<ParentDashboardScreen> {
  late final _service = widget.service ?? PortalDashboardService();
  late final _portal = widget.portalService ?? MobilePortalService();
  DateTime? _lastPressedAt;
  List<Map<String, dynamic>> _children = const <Map<String, dynamic>>[];
  List<Map<String, dynamic>> _scores = const <Map<String, dynamic>>[];
  List<Map<String, dynamic>> _homeworks = const <Map<String, dynamic>>[];
  List<Map<String, dynamic>> _messages = const <Map<String, dynamic>>[];

  int? get _selectedStudentId => ref.read(selectedChildProvider);

  Map<String, dynamic>? get _selectedChild {
    for (final child in _children) {
      if (_int(child['id']) == _selectedStudentId) return child;
    }
    return null;
  }

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() => Future.wait([
    _loadChildren(),
    loadSection('消息', () => _portal.messages(), (value) => _messages = value),
  ]);

  Future<void> _loadChildren() async {
    int? refreshChild;
    await loadSection('绑定关系', _service.getChildren, (children) {
      final previous = _selectedStudentId;
      final selected = children.any((item) => _int(item['id']) == previous)
          ? previous
          : _int(children.firstOrNull?['id']);
      _children = children;
      refreshChild = selected;
      if (previous != selected) _updateSelectedChild(selected);
    }, retry: _loadChildren);
    if (!mounted ||
        refreshChild == null ||
        refreshChild != _selectedStudentId) {
      return;
    }
    await _loadChildData(refreshChild!);
  }

  void _updateSelectedChild(int? id) {
    invalidateSections(['成绩', '作业']);
    ref.read(selectedChildProvider.notifier).select(id);
    _scores = const [];
    _homeworks = const [];
  }

  Future<void> _loadChildData(int id) => Future.wait([
    loadSection(
      '成绩',
      () => _service.getScores(studentId: id),
      (value) => _scores = value,
    ),
    loadSection(
      '作业',
      () => _portal.homeworks(childId: id),
      (value) => _homeworks = value,
    ),
  ]);

  Future<void> _handleBack(bool didPop) async {
    if (didPop) return;
    final now = DateTime.now();
    if (_lastPressedAt == null ||
        now.difference(_lastPressedAt!) > const Duration(seconds: 2)) {
      _lastPressedAt = now;
      MobileFeedback.showSnackBar(
        context,
        const SnackBar(content: Text('再按一次退出应用')),
      );
      return;
    }
    await MobilePlatformAdapter.sendToBackground();
  }

  Future<void> _selectChild(int? id) async {
    if (id == null || id == _selectedStudentId) return;
    if (!_children.any((child) => _int(child['id']) == id)) return;
    setState(() => _updateSelectedChild(id));
    await _loadChildData(id);
  }

  /// 取真正"最近一场考试"的成绩行。
  ///
  /// 后端按成绩行主键倒序返回（EduExamScoreMapper.orderByDesc(id)），
  /// 教师给旧考试补录后该行 id 最大，"最近考试"会突然变成几个月前的考试。
  /// 这里改为按 `examStartDate` 排序取真正最新的一场，并优先选含总分的行。
  Map<String, dynamic>? _latestExamScore() {
    if (_scores.isEmpty) return null;

    DateTime? examDate(Map<String, dynamic> row) =>
        parseServerDateTime(row['examStartDate']);

    int examId(Map<String, dynamic> row) =>
        jsonAsIntOrNull(row['examId']) ?? -1;

    final sorted = List<Map<String, dynamic>>.from(_scores);
    sorted.sort((a, b) {
      final da = examDate(a);
      final db = examDate(b);
      if (da != null && db != null) {
        final byDate = db.compareTo(da);
        if (byDate != 0) return byDate;
      } else if (da != null) {
        return -1;
      } else if (db != null) {
        return 1;
      }
      return examId(b).compareTo(examId(a));
    });

    final newest = sorted.first;
    final newestExamId = examId(newest);
    // 同一场考试有多条单科行时，优先返回带考试总分的那一行。
    for (final row in sorted) {
      if (examId(row) != newestExamId) continue;
      if (row['examTotalScore'] is num) return row;
    }
    return newest;
  }


  @override
  Widget build(BuildContext context) {
    final submitted = _homeworks
        .where((item) => item['submission'] is Map)
        .length;
    final graded = _homeworks
        .where(
          (item) =>
              item['submission'] is Map &&
              jsonAsMap(item['submission'])['status'] == 2,
        )
        .length;
    // 「待完成」与「已逾期」必须分开统计。
    // 原先直接用 `总数 - 已提交`，把已逾期未交的作业也算进"待完成"，
    // 与作业列表页的 4 态状态机（待完成/已提交/已批改/已逾期）口径不一致，
    // 家长看到的"待完成 3"里可能全是早已逾期的作业。
    var pending = 0;
    var overdue = 0;
    for (final item in _homeworks) {
      if (item['submission'] is Map) continue;
      final deadline = parseServerDateTime(item['deadline']);
      final expired =
          deadline != null && deadline.isBefore(DateTime.now());
      // allowLate 为 true 时逾期仍可提交，算"待完成"而非"已逾期"。
      if (expired && item['allowLate'] != true) {
        overdue++;
      } else {
        pending++;
      }
    }
    final recentSubjects = <Map<String, dynamic>>[];
    final seenSubjects = <String>{};
    for (final score in _scores) {
      final name = score['subjectName']?.toString().trim() ?? '';
      if (name.isNotEmpty &&
          !seenSubjects.contains(name) &&
          score['score'] is num &&
          score['fullScore'] is num &&
          jsonAsDouble(score['fullScore']) > 0) {
        seenSubjects.add(name);
        recentSubjects.add(score);
      }
      if (recentSubjects.length == 5) break;
    }
    final valid = !sectionLoading('作业') && !sectionFailed('作业');
    // 后端按成绩行主键倒序返回（EduExamScoreMapper.orderByDesc(id)），
    // 教师给旧考试补录后该行 id 最大，"最近考试"会突然变成几个月前的考试。
    // 这里改为按 examStartDate 排序取真正最新的一场，并优先选含总分的行。
    final latest = _latestExamScore();
    // 只取"真正待完成"的作业：已逾期且不允许迟交的不算，
    // 否则"待完成：<标题>"会展示一条早已逾期的作业。
    final pendingHomework = _homeworks
        .where((item) {
          if (item['submission'] is Map) return false;
          final deadline = parseServerDateTime(item['deadline']);
          final expired =
              deadline != null && deadline.isBefore(DateTime.now());
          return !expired || item['allowLate'] == true;
        })
        .firstOrNull;
    return PopScope(
      canPop: widget.embedded,
      onPopInvokedWithResult: (didPop, _) {
        if (!widget.embedded) _handleBack(didPop);
      },
      child: MobileDashboardSystemBars(
        statusBarColor: MobilePalette.canvas,
        lightIcons: false,
        child: Scaffold(
          backgroundColor: MobilePalette.canvasOf(context),
          body: SafeArea(
            bottom: false,
            child: RefreshIndicator(
              onRefresh: _load,
              child: ListView(
                physics: const AlwaysScrollableScrollPhysics(),
                padding: const EdgeInsets.only(bottom: 24),
                children: [
                  _ParentHero(
                    name: widget.user.name,
                    children: _children,
                    selectedId: _selectedStudentId,
                    onSelected: _selectChild,
                    onMessages: _openMessages,
                    loading: sectionLoading('绑定关系'),
                  ),
                  Padding(
                    padding: const EdgeInsets.symmetric(horizontal: 20),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        sectionStatus('绑定关系'),
                        sectionStatus('作业'),
                        if (!sectionLoading('绑定关系') &&
                            !sectionFailed('绑定关系') &&
                            _children.isEmpty)
                          const WorkspaceEmpty(
                            title: '尚未绑定孩子',
                            description: '请联系学校完成监护关系绑定后查看学习记录。',
                            icon: Icons.person_add_alt_outlined,
                          ),
                        if (_children.isNotEmpty && !sectionFailed('绑定关系')) ...[
                          const MobileSectionTitle(title: '学习概览'),
                          const SizedBox(height: 12),
                          WorkspaceMetrics(
                            items: [
                              (
                                overdue > 0 ? '待完成/逾期' : '待完成',
                                valid ? (overdue > 0 ? '$pending/$overdue' : '$pending') : '—',
                              ),
                              ('已提交', valid ? '$submitted' : '—'),
                              ('已批改', valid ? '$graded' : '—'),
                            ],
                          ),
                          const SizedBox(height: 18),
                          MobileSectionCard(
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                const Text(
                                  '常用服务',
                                  style: TextStyle(
                                    color: MobilePalette.ink,
                                    fontSize: 16,
                                    fontWeight: FontWeight.w800,
                                  ),
                                ),
                                const SizedBox(height: 15),
                                Row(
                                  children: [
                                    _serviceLink(
                                      Icons.insert_chart_outlined_rounded,
                                      '成绩趋势',
                                      _openScores,
                                    ),
                                    _serviceLink(
                                      Icons.assignment_outlined,
                                      '作业进度',
                                      _openHomeworkProgress,
                                    ),
                                    _serviceLink(
                                      Icons.calendar_month_outlined,
                                      '课程表',
                                      _openTimetable,
                                    ),
                                    _serviceLink(
                                      Icons.event_note_outlined,
                                      '考试安排',
                                      _openExams,
                                    ),
                                  ],
                                ),
                                const SizedBox(height: 12),
                                const Divider(
                                  height: 1,
                                  color: MobilePalette.border,
                                ),
                                TextButton.icon(
                                  onPressed: _openLearningHub,
                                  icon: const Icon(
                                    Icons.spa_outlined,
                                    size: 18,
                                  ),
                                  label: const Text('查看成长档案'),
                                ),
                                TextButton.icon(
                                  onPressed: _openLeave,
                                  icon: const Icon(
                                    Icons.event_available_outlined,
                                    size: 18,
                                  ),
                                  label: const Text('请假申请'),
                                ),
                              ],
                            ),
                          ),
                          const SizedBox(height: 14),
                          MobileSectionCard(
                            onTap: _openAgent,
                            child: Row(
                              children: [
                                Container(
                                  width: 44,
                                  height: 44,
                                  decoration: BoxDecoration(
                                    color: MobilePalette.blue,
                                    borderRadius: BorderRadius.circular(14),
                                  ),
                                  child: const Icon(
                                    Icons.auto_awesome_rounded,
                                    color: Colors.white,
                                    size: 24,
                                  ),
                                ),
                                const SizedBox(width: 12),
                                const Expanded(
                                  child: Column(
                                    crossAxisAlignment:
                                        CrossAxisAlignment.start,
                                    children: [
                                      Text(
                                        '家长 AI 助手',
                                        style: TextStyle(
                                          color: MobilePalette.ink,
                                          fontSize: 16,
                                          fontWeight: FontWeight.w800,
                                        ),
                                      ),
                                      SizedBox(height: 5),
                                      Text(
                                        '读懂孩子的学习记录，让陪伴更有方向。',
                                        style: TextStyle(
                                          color: MobilePalette.muted,
                                          fontSize: 12,
                                          height: 1.5,
                                        ),
                                      ),
                                    ],
                                  ),
                                ),
                                const Icon(
                                  Icons.arrow_forward_rounded,
                                  color: MobilePalette.blue,
                                  size: 20,
                                ),
                              ],
                            ),
                          ),
                          const SizedBox(height: 18),
                          MobileSectionCard(
                            onTap: _openHomework,
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                MobileSectionTitle(
                                  title: '作业进度',
                                  actionLabel: '查看作业',
                                  onAction: _openHomework,
                                ),
                                const SizedBox(height: 12),
                                Row(
                                  crossAxisAlignment: CrossAxisAlignment.end,
                                  children: [
                                    Text(
                                      valid
                                          ? '${_homeworks.isEmpty ? 0 : (submitted / _homeworks.length * 100).round()}%'
                                          : '—',
                                      style: const TextStyle(
                                        color: MobilePalette.blue,
                                        fontSize: 30,
                                        fontWeight: FontWeight.w800,
                                        height: 1.2,
                                      ),
                                    ),
                                    const SizedBox(width: 10),
                                    const Padding(
                                      padding: EdgeInsets.only(bottom: 3),
                                      child: Text(
                                        '作业完成率',
                                        style: TextStyle(
                                          color: MobilePalette.muted,
                                          fontSize: 12,
                                        ),
                                      ),
                                    ),
                                  ],
                                ),
                                const SizedBox(height: 12),
                                LinearProgressIndicator(
                                  value: valid && _homeworks.isNotEmpty
                                      ? submitted / _homeworks.length
                                      : 0,
                                  minHeight: 6,
                                  borderRadius: BorderRadius.circular(6),
                                  backgroundColor: MobilePalette.sky,
                                  color: MobilePalette.blue,
                                ),
                                const SizedBox(height: 10),
                                Text(
                                  valid
                                      ? '已提交 $submitted 份 · 待完成 $pending 份'
                                            '${overdue > 0 ? ' · 已逾期 $overdue 份' : ''}'
                                            ' · 已批改 $graded 份'
                                      : '正在加载当前孩子的作业记录',
                                  style: const TextStyle(
                                    color: MobilePalette.muted,
                                    fontSize: 12,
                                  ),
                                ),
                                if (valid && pendingHomework != null) ...[
                                  const SizedBox(height: 12),
                                  Text(
                                    '待完成：${pendingHomework['title'] ?? '作业'}',
                                    maxLines: 2,
                                    overflow: TextOverflow.ellipsis,
                                    style: const TextStyle(
                                      color: MobilePalette.ink,
                                      fontSize: 13,
                                    ),
                                  ),
                                ],
                              ],
                            ),
                          ),
                          const SizedBox(height: 14),
                          MobileSectionCard(
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                MobileSectionTitle(
                                  title: '近期各科成绩',
                                  actionLabel: '更多',
                                  onAction: _openScores,
                                ),
                                const SizedBox(height: 8),
                                if (sectionLoading('成绩') || sectionFailed('成绩'))
                                  sectionStatus('成绩')
                                else if (recentSubjects.isEmpty)
                                  const Text(
                                    '暂无已发布成绩',
                                    style: TextStyle(
                                      color: MobilePalette.muted,
                                    ),
                                  )
                                else
                                  for (final score in recentSubjects)
                                    _SubjectScoreRow(score: score),
                              ],
                            ),
                          ),
                          const SizedBox(height: 14),
                          MobileSectionCard(
                            onTap: _openLatestExam,
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                MobileSectionTitle(
                                  title: '最近考试',
                                  actionLabel: '详情',
                                  onAction: _openLatestExam,
                                ),
                                const SizedBox(height: 8),
                                Text(
                                  latest?['examName']?.toString() ?? '暂无已发布成绩',
                                  style: TextStyle(
                                    color: MobilePalette.inkOf(context),
                                    fontSize: 14,
                                    fontWeight: FontWeight.w600,
                                  ),
                                ),
                                if (latest?['examTotalScore'] is num &&
                                    latest?['examTotalFullScore'] is num) ...[
                                  const SizedBox(height: 12),
                                  Text(
                                    // 展示考试总分，而非某一单科分；
                                    // 后端 examTotalScore/examTotalFullScore 已下发。
                                    '${latest!['examTotalScore']} / ${latest['examTotalFullScore']} 分',
                                    style: TextStyle(
                                      color: MobilePalette.blueOf(context),
                                      fontSize: 24,
                                      fontWeight: FontWeight.w800,
                                    ),
                                  ),
                                  Text(
                                    latest['examComplete'] == false
                                        ? '部分科目尚未录入'
                                        : '总分',
                                    style: TextStyle(
                                      color: MobilePalette.mutedOf(context),
                                      fontSize: 12,
                                    ),
                                  ),
                                ] else if (latest?['score'] is num &&
                                    latest?['fullScore'] is num) ...[
                                  // 兜底：没有总分字段时退回单科分，并明确标注科目。
                                  const SizedBox(height: 12),
                                  Text(
                                    '${latest!['score']} / ${latest['fullScore']} 分',
                                    style: TextStyle(
                                      color: MobilePalette.blueOf(context),
                                      fontSize: 24,
                                      fontWeight: FontWeight.w800,
                                    ),
                                  ),
                                  Text(
                                    '${latest['subjectName'] ?? '单科'}成绩',
                                    style: TextStyle(
                                      color: MobilePalette.mutedOf(context),
                                      fontSize: 12,
                                    ),
                                  ),
                                ],
                              ],
                            ),
                          ),
                          const SizedBox(height: 14),
                          MobileSectionCard(
                            onTap: _openMessages,
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                MobileSectionTitle(
                                  title: '最近消息',
                                  actionLabel: '更多',
                                  onAction: _openMessages,
                                ),
                                const SizedBox(height: 6),
                                if (sectionLoading('消息') || sectionFailed('消息'))
                                  sectionStatus('消息')
                                else if (_messages.isEmpty)
                                  const Text(
                                    '暂无消息',
                                    style: TextStyle(
                                      color: MobilePalette.muted,
                                    ),
                                  )
                                else
                                  for (final message in _messages.take(3))
                                    _ParentMessageRow(message: message),
                              ],
                            ),
                          ),
                        ],
                      ],
                    ),
                  ),
                ],
              ),
            ),
          ),
          bottomNavigationBar: widget.embedded
              ? null
              : MobileBottomBar(
                  items: const [
                    MobileBottomItem(
                      label: '首页',
                      icon: Icons.home_outlined,
                      selectedIcon: Icons.home_rounded,
                    ),
                    MobileBottomItem(
                      label: '孩子',
                      icon: Icons.menu_book_outlined,
                      selectedIcon: Icons.menu_book_rounded,
                    ),
                    MobileBottomItem(
                      label: '消息',
                      icon: Icons.chat_bubble_outline_rounded,
                      selectedIcon: Icons.chat_bubble_rounded,
                    ),
                    MobileBottomItem(
                      label: '我的',
                      icon: Icons.person_outline_rounded,
                      selectedIcon: Icons.person_rounded,
                    ),
                  ],
                  onSelected: (i) {
                    if (i == 1) _openLearningHub();
                    if (i == 2) _openMessages();
                    if (i == 3) _openProfile();
                  },
                ),
        ),
      ),
    );
  }

  Widget _serviceLink(IconData icon, String label, VoidCallback onTap) =>
      Expanded(
        child: InkWell(
          onTap: onTap,
          borderRadius: BorderRadius.circular(12),
          child: Padding(
            padding: const EdgeInsets.symmetric(vertical: 3),
            child: Column(
              children: [
                Container(
                  width: 42,
                  height: 42,
                  decoration: BoxDecoration(
                    color: MobilePalette.sky,
                    borderRadius: BorderRadius.circular(13),
                  ),
                  child: Icon(icon, color: MobilePalette.blue, size: 23),
                ),
                const SizedBox(height: 9),
                Text(
                  label,
                  style: const TextStyle(
                    color: MobilePalette.ink,
                    fontSize: 12,
                    fontWeight: FontWeight.w600,
                  ),
                ),
              ],
            ),
          ),
        ),
      );

  void _openAgent() {
    final child = _selectedChild;
    final childId = _selectedStudentId;
    if (child == null || childId == null) return;
    Navigator.push(
      context,
      MaterialPageRoute<void>(
        builder: (_) => AgentV2ChatScreen(
          audienceLabel: '家长',
          selectedStudentId: childId,
          selectedStudentName: child['name']?.toString(),
        ),
      ),
    );
  }

  void _openTimetable() {
    final id = _selectedStudentId;
    if (id != null) {
      Navigator.push(
        context,
        MaterialPageRoute<void>(
          builder: (_) => MobileTimetableScreen(childId: id),
        ),
      );
    }
  }

  void _openHomework() {
    final id = _selectedStudentId;
    if (id != null) {
      Navigator.push(
        context,
        MaterialPageRoute<void>(
          builder: (_) => HomeworkListScreen(childId: id),
        ),
      );
    }
  }

  void _openLeave() {
    final id = _selectedStudentId;
    if (id == null) {
      MobileFeedback.showSnackBar(
        context,
        const SnackBar(content: Text('请先在首页选择孩子')),
      );
      return;
    }
    Navigator.push(
      context,
      MaterialPageRoute<void>(
        builder: (_) => LeaveListScreen(
          childId: id,
          studentName: _selectedChild?['name']?.toString(),
        ),
      ),
    );
  }

  void _openHomeworkProgress() {
    final id = _selectedStudentId;
    if (id != null) {
      Navigator.push(
        context,
        MaterialPageRoute<void>(
          builder: (_) => ParentHomeworkProgressScreen(childId: id),
        ),
      );
    }
  }

  void _openScores() {
    final id = _selectedStudentId;
    if (id != null) {
      Navigator.push(
        context,
        MaterialPageRoute<void>(
          builder: (_) => ScoreAnalysisScreen(childId: id),
        ),
      );
    }
  }

  Future<void> _openLatestExam() async {
    final childId = _selectedStudentId;
    // 必须与卡片展示用同一套取行逻辑，否则会出现"卡片显示新考试、
    // 点进去却是旧考试详情"的不一致。
    final latestExamId =
        (_latestExamScore()?['examId'] as num?)?.toInt();
    if (childId == null || latestExamId == null) {
      _openScores();
      return;
    }
    try {
      final scores = await _portal.scores(childId: childId);
      if (!mounted || _selectedStudentId != childId) return;
      await Navigator.of(context).push<void>(
        MaterialPageRoute<void>(
          builder: (_) =>
              ExamReportScreen(examId: latestExamId, scores: scores),
        ),
      );
    } on Object catch (error) {
      // 记录原始异常：固定文案对用户友好，但会丢失排查线索。
      debugPrint('[ParentDashboard] 打开考试详情失败: $error');
      if (mounted) {
        MobileFeedback.failure(
          context,
          userMessage(error, action: '考试详情加载'),
        );
      }
    }
  }

  void _openLearningHub() {
    final id = _selectedStudentId;
    if (id != null) {
      Navigator.push(
        context,
        MaterialPageRoute<void>(builder: (_) => LearningHubScreen(childId: id)),
      );
    }
  }

  void _openExams() {
    final id = _selectedStudentId;
    if (id != null) {
      Navigator.push(
        context,
        MaterialPageRoute<void>(
          builder: (_) => ExamScheduleScreen(childId: id),
        ),
      );
    }
  }

  Future<void> _openMessages() => Navigator.push(
    context,
    MaterialPageRoute<void>(
      builder: (_) =>
          MessageCenterScreen(childId: _selectedStudentId, parentMode: true),
    ),
  );
  void _openProfile() => Navigator.push(
    context,
    MaterialPageRoute<void>(builder: (_) => const MobileProfileScreen()),
  );

  int? _int(dynamic value) => switch (value) {
    final int number => number,
    final num number => number.toInt(),
    final String text => int.tryParse(text),
    _ => null,
  };
}

class _ParentHero extends StatelessWidget {
  const _ParentHero({
    required this.name,
    required this.children,
    required this.selectedId,
    required this.onSelected,
    required this.onMessages,
    required this.loading,
  });
  final String name;
  final List<Map<String, dynamic>> children;
  final int? selectedId;
  final ValueChanged<int?> onSelected;
  final Future<void> Function() onMessages;
  final bool loading;
  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.fromLTRB(20, 18, 20, 20),
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        const Text(
          '家校同行 · 成长有迹',
          style: TextStyle(
            color: MobilePalette.muted,
            fontSize: 12,
            fontWeight: FontWeight.w600,
          ),
        ),
        const SizedBox(height: 7),
        Row(
          children: [
            const Expanded(
              child: Text(
                '家长工作台',
                style: TextStyle(
                  color: MobilePalette.ink,
                  fontSize: 27,
                  fontWeight: FontWeight.w800,
                ),
              ),
            ),
            MobileUnreadMessageButton(
              onPressed: onMessages,
              foregroundColor: MobilePalette.ink,
            ),
          ],
        ),
        const SizedBox(height: 6),
        Text(
          '您好，$name',
          style: const TextStyle(
            color: MobilePalette.muted,
            fontSize: 13,
            height: 1.6,
          ),
        ),
        const SizedBox(height: 18),
        MobileSectionCard(
          padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 10),
          child: Row(
            children: [
              Container(
                width: 44,
                height: 44,
                decoration: BoxDecoration(
                  color: MobilePalette.sky,
                  borderRadius: BorderRadius.circular(14),
                ),
                child: const Icon(
                  Icons.face_rounded,
                  color: MobilePalette.blue,
                  size: 27,
                ),
              ),
              const SizedBox(width: 12),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    const Text(
                      '当前孩子',
                      style: TextStyle(
                        color: MobilePalette.muted,
                        fontSize: 11,
                      ),
                    ),
                    if (children.isEmpty)
                      Padding(
                        padding: const EdgeInsets.symmetric(vertical: 9),
                        child: Text(
                          loading ? '正在加载绑定关系…' : '尚未绑定孩子',
                          style: const TextStyle(
                            color: MobilePalette.ink,
                            fontWeight: FontWeight.w600,
                          ),
                        ),
                      )
                    else
                      DropdownButtonHideUnderline(
                        child: DropdownButton<int>(
                          value:
                              children.any(
                                (c) => int.tryParse('${c['id']}') == selectedId,
                              )
                              ? selectedId
                              : null,
                          isExpanded: true,
                          borderRadius: BorderRadius.circular(16),
                          dropdownColor: Colors.white,
                          icon: const Icon(
                            Icons.expand_more_rounded,
                            size: 21,
                            color: MobilePalette.muted,
                          ),
                          items: children
                              .map(
                                (child) => DropdownMenuItem<int>(
                                  value: int.tryParse('${child['id']}'),
                                  child: Text(
                                    '${child['name'] ?? '学生'} · ${child['studentNo'] ?? '学号待完善'}',
                                    maxLines: 1,
                                    overflow: TextOverflow.ellipsis,
                                    style: const TextStyle(
                                      color: MobilePalette.ink,
                                      fontSize: 14,
                                      fontWeight: FontWeight.w700,
                                    ),
                                  ),
                                ),
                              )
                              .toList(),
                          onChanged: loading ? null : onSelected,
                        ),
                      ),
                  ],
                ),
              ),
            ],
          ),
        ),
      ],
    ),
  );
}

class _SubjectScoreRow extends StatelessWidget {
  const _SubjectScoreRow({required this.score});

  final Map<String, dynamic> score;

  @override
  Widget build(BuildContext context) {
    final earned = jsonAsDouble(score['score']);
    final full = jsonAsDouble(score['fullScore']);
    final rate = (earned / full).clamp(0.0, 1.0);
    final color = _subjectColor(score['subjectName']?.toString() ?? '');
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 7),
      child: Row(
        children: <Widget>[
          SizedBox(
            width: 54,
            child: Text(
              score['subjectName'].toString(),
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: const TextStyle(
                color: MobilePalette.ink,
                fontWeight: FontWeight.w600,
              ),
            ),
          ),
          const SizedBox(width: 10),
          Expanded(
            child: ClipRRect(
              borderRadius: BorderRadius.circular(6),
              child: LinearProgressIndicator(
                value: rate,
                minHeight: 9,
                backgroundColor: color.withValues(alpha: 0.12),
                color: color,
              ),
            ),
          ),
          const SizedBox(width: 10),
          SizedBox(
            width: 62,
            child: Text(
              '${(rate * 100).round()}%',
              textAlign: TextAlign.right,
              style: const TextStyle(
                color: MobilePalette.ink,
                fontWeight: FontWeight.w700,
              ),
            ),
          ),
        ],
      ),
    );
  }
}

class _ParentMessageRow extends StatelessWidget {
  const _ParentMessageRow({required this.message});

  final Map<String, dynamic> message;

  @override
  Widget build(BuildContext context) {
    final businessType = message['bizType']?.toString().toUpperCase() ?? '';
    final isRead = message['readTime'] != null;
    final (icon, color) = switch (businessType) {
      'HOMEWORK' => (Icons.assignment_rounded, MobilePalette.orange),
      'EXAM' => (Icons.workspace_premium_rounded, MobilePalette.blue),
      'CLASS_NOTICE' => (Icons.campaign_rounded, MobilePalette.purple),
      _ => (Icons.notifications_rounded, MobilePalette.green),
    };
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 7),
      child: Row(
        children: <Widget>[
          Container(
            width: 34,
            height: 34,
            decoration: BoxDecoration(
              color: color.withValues(alpha: 0.12),
              borderRadius: BorderRadius.circular(10),
            ),
            child: Icon(icon, color: color, size: 18),
          ),
          const SizedBox(width: 10),
          Expanded(
            child: Text(
              message['title']?.toString() ?? '消息',
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: TextStyle(
                color: MobilePalette.ink,
                fontWeight: isRead ? FontWeight.w500 : FontWeight.w700,
              ),
            ),
          ),
          if (!isRead)
            Container(
              width: 7,
              height: 7,
              decoration: const BoxDecoration(
                color: Color(0xFFEF5B5B),
                shape: BoxShape.circle,
              ),
            ),
        ],
      ),
    );
  }
}

Color _subjectColor(String subjectName) {
  if (subjectName.contains('数学') || subjectName.contains('物理')) {
    return MobilePalette.blue;
  }
  if (subjectName.contains('英语') || subjectName.contains('外语')) {
    return MobilePalette.purple;
  }
  if (subjectName.contains('语文') || subjectName.contains('历史')) {
    return MobilePalette.orange;
  }
  return MobilePalette.green;
}
