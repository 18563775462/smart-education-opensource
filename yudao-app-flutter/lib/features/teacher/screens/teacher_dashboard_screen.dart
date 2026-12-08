import 'package:yudao_smart_education_app/core/widgets/mobile_feedback.dart';
import 'package:flutter/material.dart';
import 'package:yudao_smart_education_app/core/platform/mobile_platform_adapter.dart';
import 'package:yudao_smart_education_app/core/services/mobile_portal_service.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_dashboard_widgets.dart';
import 'package:yudao_smart_education_app/features/agent/screens/agent_v2_chat_screen.dart';
import 'package:yudao_smart_education_app/features/leave/screens/leave_approval_screen.dart';
import 'package:yudao_smart_education_app/features/messages/screens/message_center_screen.dart';
import 'package:yudao_smart_education_app/features/portal/screens/mobile_timetable_screen.dart';
import 'package:yudao_smart_education_app/features/profile/screens/mobile_profile_screen.dart';
import 'package:yudao_smart_education_app/features/teacher/screens/teacher_homework_editor_screen.dart';
import 'package:yudao_smart_education_app/features/teacher/screens/teacher_mobile_work_screens.dart';
import 'package:yudao_smart_education_app/features/teacher/screens/teacher_psych_warning_screen.dart';
import 'package:yudao_smart_education_app/features/teacher/screens/teacher_score_entry_screen.dart';

class TeacherDashboardScreen extends StatefulWidget {
  const TeacherDashboardScreen({
    super.key,
    this.teacherId = '',
    this.teacherName = '教师',
    this.embedded = false,
  });

  final String teacherId;
  final String teacherName;

  final bool embedded;

  @override
  State<TeacherDashboardScreen> createState() => _TeacherDashboardScreenState();
}

class _TeacherDashboardScreenState extends State<TeacherDashboardScreen>
    with DashboardSections<TeacherDashboardScreen> {
  DateTime? _lastPressedAt;
  final _service = MobilePortalService();
  int _pendingGradeCount = 0;
  int _classCount = 0;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() => Future.wait([
    loadSection('作业', () => _service.homeworks(teacher: true), (value) {
      _pendingGradeCount = value.fold<int>(0, (total, item) {
        final submitted = (item['submittedCount'] as num?)?.toInt() ?? 0;
        final graded = (item['gradedCount'] as num?)?.toInt() ?? 0;
        return total + (submitted - graded).clamp(0, submitted);
      });
    }),
    loadSection('班级', _service.teacherClasses, (value) {
      _classCount = value
          .map((item) => item['classId'])
          .whereType<num>()
          .map((id) => id.toInt())
          .toSet()
          .length;
    }),
  ]);

  @override
  Widget build(BuildContext context) {
    return PopScope(
      canPop: widget.embedded,
      onPopInvokedWithResult: (didPop, _) {
        if (!widget.embedded) _handleBack(didPop);
      },
      child: MobileDashboardSystemBars(
        statusBarColor: const Color(0xFF3180FF),
        child: Scaffold(
          backgroundColor: MobilePalette.canvasOf(context),
          body: SafeArea(
            bottom: false,
            child: RefreshIndicator(
              onRefresh: _load,
              child: CustomScrollView(
                // 内容不足一屏时也要能下拉刷新。
                physics: const AlwaysScrollableScrollPhysics(),
                slivers: <Widget>[
                  SliverToBoxAdapter(
                    child: _TeacherHero(
                      name: widget.teacherName,
                      onMessages: _openMessages,
                    ),
                  ),
                  SliverPadding(
                    padding: const EdgeInsets.fromLTRB(16, 18, 16, 24),
                    sliver: SliverList.list(
                      children: <Widget>[
                        sectionStatus('作业'),
                        MobileSectionCard(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: <Widget>[
                              const MobileSectionTitle(title: '快捷操作'),
                              const SizedBox(height: 14),
                              Row(
                                children: <Widget>[
                                  Expanded(
                                    child: MobileQuickAction(
                                      icon: Icons.rocket_launch_rounded,
                                      label: '发布作业',
                                      color: MobilePalette.blue,
                                      onTap: _createHomework,
                                    ),
                                  ),
                                  Expanded(
                                    child: MobileQuickAction(
                                      icon: Icons.bar_chart_rounded,
                                      label: '成绩学情',
                                      color: MobilePalette.green,
                                      onTap: _openClasses,
                                    ),
                                  ),
                                  Expanded(
                                    child: MobileQuickAction(
                                      icon: Icons.campaign_rounded,
                                      label: '班级通知',
                                      color: const Color(0xFFFF6A2A),
                                      onTap: _openNotices,
                                    ),
                                  ),
                                  Expanded(
                                    child: MobileQuickAction(
                                      icon: Icons.how_to_reg_rounded,
                                      label: '我的课表',
                                      color: MobilePalette.purple,
                                      onTap: _openTimetable,
                                    ),
                                  ),
                                ],
                              ),
                              const SizedBox(height: 16),
                              Row(
                                children: <Widget>[
                                  Expanded(
                                    child: MobileQuickAction(
                                      icon: Icons.edit_note_rounded,
                                      label: '成绩录入',
                                      color: MobilePalette.blue,
                                      onTap: _openScoreEntry,
                                    ),
                                  ),
                                  Expanded(
                                    child: MobileQuickAction(
                                      icon: Icons.psychology_alt_rounded,
                                      label: '心理预警',
                                      color: const Color(0xFFE25575),
                                      onTap: _openPsychWarnings,
                                    ),
                                  ),
                                  Expanded(
                                    child: MobileQuickAction(
                                      icon: Icons.leaderboard_outlined,
                                      label: '班级排名',
                                      color: MobilePalette.green,
                                      onTap: _openScoreEntry,
                                    ),
                                  ),
                                  Expanded(
                                    child: MobileQuickAction(
                                      icon: Icons.groups_2_outlined,
                                      label: '学生名单',
                                      color: MobilePalette.orange,
                                      onTap: _openClasses,
                                    ),
                                  ),
                                ],
                              ),
                              const SizedBox(height: 14),
                              SizedBox(
                                width: double.infinity,
                                child: OutlinedButton.icon(
                                  onPressed: _openLeaveApproval,
                                  icon: const Icon(
                                    Icons.event_available_outlined,
                                    size: 18,
                                  ),
                                  label: const Text('请假审批'),
                                ),
                              ),
                            ],
                          ),
                        ),
                        const SizedBox(height: 14),
                        const SizedBox(height: 14),
                        MobileSectionCard(
                          onTap: _openAgent,
                          child: const Row(
                            children: <Widget>[
                              CircleAvatar(
                                radius: 27,
                                backgroundColor: Color(0xFFEAF2FF),
                                child: Icon(
                                  Icons.auto_awesome_rounded,
                                  color: MobilePalette.blue,
                                  size: 28,
                                ),
                              ),
                              SizedBox(width: 14),
                              Expanded(
                                child: Column(
                                  crossAxisAlignment: CrossAxisAlignment.start,
                                  children: <Widget>[
                                    Text(
                                      '教师 AI 助手',
                                      style: TextStyle(
                                        color: MobilePalette.ink,
                                        fontSize: 17,
                                        fontWeight: FontWeight.w800,
                                      ),
                                    ),
                                    SizedBox(height: 4),
                                    Text(
                                      '备课、学情洞察与教学建议',
                                      style: TextStyle(
                                        color: MobilePalette.muted,
                                        fontSize: 13,
                                      ),
                                    ),
                                  ],
                                ),
                              ),
                              Icon(
                                Icons.chevron_right_rounded,
                                color: MobilePalette.muted,
                              ),
                            ],
                          ),
                        ),
                        const SizedBox(height: 14),
                        ...<Widget>[
                          Row(
                            children: <Widget>[
                              Expanded(
                                child: _TeacherStat(
                                  icon: Icons.fact_check_outlined,
                                  label: '待批改',
                                  value:
                                      sectionLoading('作业') ||
                                          sectionFailed('作业')
                                      ? '—'
                                      : _pendingGradeCount.toString(),
                                  color: MobilePalette.orange,
                                  onTap: _openHomework,
                                ),
                              ),
                              const SizedBox(width: 12),
                              Expanded(
                                child: _TeacherStat(
                                  icon: Icons.groups_rounded,
                                  label: '我的班级',
                                  value:
                                      sectionLoading('班级') ||
                                          sectionFailed('班级')
                                      ? '—'
                                      : _classCount.toString(),
                                  color: MobilePalette.blue,
                                  onTap: _openClasses,
                                ),
                              ),
                            ],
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
                  items: const <MobileBottomItem>[
                    MobileBottomItem(
                      label: '工作台',
                      icon: Icons.home_work_outlined,
                      selectedIcon: Icons.home_work_rounded,
                    ),
                    MobileBottomItem(
                      label: '班级',
                      icon: Icons.groups_outlined,
                      selectedIcon: Icons.groups_rounded,
                    ),
                    MobileBottomItem(
                      label: '作业',
                      icon: Icons.assignment_outlined,
                      selectedIcon: Icons.assignment_rounded,
                    ),
                    MobileBottomItem(
                      label: '我的',
                      icon: Icons.person_outline_rounded,
                      selectedIcon: Icons.person_rounded,
                    ),
                  ],
                  onSelected: (index) {
                    if (index == 1) _openClasses();
                    if (index == 2) _openHomework();
                    if (index == 3) _openProfile();
                  },
                ),
        ),
      ),
    );
  }

  void _openHomework() => Navigator.push(
    context,
    MaterialPageRoute<void>(builder: (_) => const TeacherHomeworkScreen()),
  );
  Future<void> _createHomework() async {
    final saved = await Navigator.push<bool>(
      context,
      MaterialPageRoute<bool>(
        builder: (_) => const TeacherHomeworkEditorScreen(),
      ),
    );
    if (saved == true && mounted) _load();
  }

  void _openScoreEntry() => Navigator.push(
    context,
    MaterialPageRoute<void>(builder: (_) => const TeacherScoreEntryScreen()),
  );

  void _openPsychWarnings() => Navigator.push(
    context,
    MaterialPageRoute<void>(builder: (_) => const TeacherPsychWarningsScreen()),
  );

  void _openLeaveApproval() => Navigator.push(
    context,
    MaterialPageRoute<void>(builder: (_) => const LeaveApprovalScreen()),
  );

  void _openClasses() => Navigator.push(
    context,
    MaterialPageRoute<void>(builder: (_) => const TeacherClassesScreen()),
  );
  void _openNotices() => Navigator.push(
    context,
    MaterialPageRoute<void>(builder: (_) => const TeacherNoticesScreen()),
  );
  void _openTimetable() => Navigator.push(
    context,
    MaterialPageRoute<void>(builder: (_) => const MobileTimetableScreen()),
  );
  Future<void> _openMessages() => Navigator.push(
    context,
    MaterialPageRoute<void>(builder: (_) => const MessageCenterScreen()),
  );
  void _openProfile() => Navigator.push(
    context,
    MaterialPageRoute<void>(builder: (_) => const MobileProfileScreen()),
  );
  void _openAgent() => Navigator.push(
    context,
    MaterialPageRoute<void>(
      builder: (_) => const AgentV2ChatScreen(audienceLabel: '教师'),
    ),
  );

  void _handleBack(bool didPop) {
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
    MobilePlatformAdapter.sendToBackground();
  }
}

class _TeacherHero extends StatelessWidget {
  const _TeacherHero({required this.name, required this.onMessages});
  final String name;
  final Future<void> Function() onMessages;

  @override
  Widget build(BuildContext context) {
    final now = DateTime.now();
    final greeting = now.hour < 12
        ? '上午好'
        : now.hour < 18
        ? '下午好'
        : '晚上好';
    const weekdays = <String>['星期一', '星期二', '星期三', '星期四', '星期五', '星期六', '星期日'];
    final dateLabel = '${now.month}月${now.day}日  ${weekdays[now.weekday - 1]}';
    return Container(
      padding: const EdgeInsets.fromLTRB(20, 18, 20, 24),
      decoration: const BoxDecoration(
        gradient: LinearGradient(
          begin: Alignment.topLeft,
          end: Alignment.bottomRight,
          colors: <Color>[Color(0xFF2563EB), Color(0xFF1D4ED8)],
        ),
        borderRadius: BorderRadius.only(
          bottomLeft: Radius.circular(30),
          bottomRight: Radius.circular(30),
        ),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Row(
            children: <Widget>[
              const Expanded(
                child: Text(
                  '教师工作台',
                  style: TextStyle(
                    color: Colors.white,
                    fontSize: 26,
                    fontWeight: FontWeight.w900,
                  ),
                ),
              ),
              MobileUnreadMessageButton(onPressed: onMessages),
            ],
          ),
          const SizedBox(height: 14),
          Text(
            '$greeting，$name！',
            style: const TextStyle(
              color: Colors.white,
              fontSize: 18,
              fontWeight: FontWeight.w700,
            ),
          ),
          const SizedBox(height: 5),
          const Text(
            '高效教学，从这里开始。',
            style: TextStyle(color: Color(0xFFD9E8FF), fontSize: 14),
          ),
          const SizedBox(height: 21),
          Container(
            padding: const EdgeInsets.symmetric(horizontal: 15, vertical: 13),
            decoration: BoxDecoration(
              color: Colors.white,
              borderRadius: BorderRadius.circular(16),
            ),
            child: Row(
              children: <Widget>[
                const Icon(
                  Icons.calendar_today_rounded,
                  color: MobilePalette.blue,
                  size: 20,
                ),
                const SizedBox(width: 10),
                Text(
                  dateLabel,
                  style: const TextStyle(
                    color: MobilePalette.ink,
                    fontWeight: FontWeight.w700,
                  ),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

class _TeacherStat extends StatelessWidget {
  const _TeacherStat({
    required this.icon,
    required this.label,
    required this.value,
    required this.color,
    required this.onTap,
  });
  final IconData icon;
  final String label;
  final String value;
  final Color color;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) => MobileSectionCard(
    onTap: onTap,
    padding: const EdgeInsets.all(16),
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Row(
          children: <Widget>[
            Icon(icon, color: color),
            const SizedBox(width: 8),
            Text(
              label,
              style: const TextStyle(
                color: MobilePalette.ink,
                fontWeight: FontWeight.w700,
              ),
            ),
          ],
        ),
        const SizedBox(height: 14),
        Text(
          value,
          style: TextStyle(
            color: color,
            fontSize: 28,
            fontWeight: FontWeight.w900,
          ),
        ),
      ],
    ),
  );
}
