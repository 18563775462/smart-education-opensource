import 'package:yudao_smart_education_app/core/widgets/mobile_feedback.dart';
import 'package:flutter/material.dart';
import 'package:yudao_smart_education_app/core/models/user.dart';
import 'package:yudao_smart_education_app/core/platform/mobile_platform_adapter.dart';
import 'package:yudao_smart_education_app/core/services/mobile_portal_service.dart';
import 'package:yudao_smart_education_app/core/services/portal_dashboard_service.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_dashboard_widgets.dart';
import 'package:yudao_smart_education_app/features/agent/screens/agent_v2_chat_screen.dart';
import 'package:yudao_smart_education_app/features/classroom/screens/student_classroom_screen.dart';
import 'package:yudao_smart_education_app/features/exams/screens/exam_schedule_screen.dart';
import 'package:yudao_smart_education_app/features/homework/screens/homework_list_screen.dart';
import 'package:yudao_smart_education_app/features/leave/screens/leave_list_screen.dart';
import 'package:yudao_smart_education_app/features/learning/screens/score_analysis_screen.dart';
import 'package:yudao_smart_education_app/features/learning/screens/learning_hub_screen.dart';
import 'package:yudao_smart_education_app/features/learning/screens/daily_quiz_screen.dart';
import 'package:yudao_smart_education_app/features/learning/screens/student_practice_screen.dart';
import 'package:yudao_smart_education_app/features/messages/screens/message_center_screen.dart';
import 'package:yudao_smart_education_app/features/portal/screens/mobile_timetable_screen.dart';
import 'package:yudao_smart_education_app/features/profile/screens/mobile_profile_screen.dart';
import 'package:yudao_smart_education_app/features/psychology/screens/psych_assessment_screen.dart';
import 'package:yudao_smart_education_app/features/treehole/screens/treehole_screen.dart';

class StudentDashboardScreen extends StatefulWidget {
  const StudentDashboardScreen({
    required this.user,
    this.embedded = false,
    super.key,
  });

  final User user;

  final bool embedded;

  @override
  State<StudentDashboardScreen> createState() => _StudentDashboardScreenState();
}

class _StudentDashboardScreenState extends State<StudentDashboardScreen>
    with DashboardSections<StudentDashboardScreen> {
  final _service = PortalDashboardService();
  final _mobileService = MobilePortalService();
  DateTime? _lastPressedAt;
  Map<String, dynamic> _profile = const <String, dynamic>{};
  List<Map<String, dynamic>> _scores = const <Map<String, dynamic>>[];
  List<Map<String, dynamic>> _todayLessons = const <Map<String, dynamic>>[];
  int _pendingHomeworkCount = 0;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() => Future.wait([
    loadSection('档案', _service.getProfile, (value) => _profile = value),
    loadSection('成绩', _service.getScores, (value) => _scores = value),
    loadSection('课表', _mobileService.timetable, (value) {
      _todayLessons = value
          .where(
            (item) =>
                (item['weekDay'] as num?)?.toInt() == DateTime.now().weekday,
          )
          .toList();
    }),
    loadSection(
      '作业',
      () => _mobileService.homeworks(status: 0),
      (value) => _pendingHomeworkCount = value.length,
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

  @override
  Widget build(BuildContext context) {
    final latest = _scores.isEmpty ? null : _scores.first;
    return PopScope(
      canPop: widget.embedded,
      onPopInvokedWithResult: (didPop, _) {
        if (!widget.embedded) _handleBack(didPop);
      },
      child: MobileDashboardSystemBars(
        statusBarColor: const Color(0xFFF4FAFF),
        lightIcons: false,
        child: Scaffold(
          backgroundColor: MobilePalette.canvasOf(context),
          body: SafeArea(
            bottom: false,
            child: RefreshIndicator(
              onRefresh: _load,
              child: CustomScrollView(
                physics: const AlwaysScrollableScrollPhysics(),
                slivers: <Widget>[
                  SliverToBoxAdapter(
                    child: _StudentHero(
                      user: widget.user,
                      onMessages: _openMessages,
                    ),
                  ),
                  SliverPadding(
                    padding: const EdgeInsets.fromLTRB(16, 18, 16, 24),
                    sliver: SliverList.list(
                      children: <Widget>[
                        for (final name in ['成绩', '作业', '档案'])
                          sectionStatus(name),
                        MobileSectionCard(
                          child: Column(
                            children: <Widget>[
                              MobileSectionTitle(
                                title: '今日课程',
                                actionLabel: '全部',
                                onAction: _openTimetable,
                              ),
                              const SizedBox(height: 10),
                              if (sectionLoading('课表') || sectionFailed('课表'))
                                sectionStatus('课表')
                              else if (_todayLessons.isEmpty)
                                const _EmptyLine(
                                  icon: Icons.calendar_today_outlined,
                                  text: '今天没有安排课程',
                                )
                              else
                                for (final lesson in _todayLessons.take(2))
                                  _LessonLine(lesson: lesson),
                            ],
                          ),
                        ),
                        const SizedBox(height: 14),
                        DailyQuizEntryCard(service: _mobileService),
                        ListTile(
                          leading: const Icon(Icons.live_tv_outlined),
                          title: const Text('课堂直播与回放'),
                          trailing: const Icon(Icons.chevron_right),
                          onTap: () => Navigator.of(context).push<void>(
                            MaterialPageRoute(
                              builder: (_) => const StudentClassroomScreen(),
                            ),
                          ),
                        ),
                        const SizedBox(height: 14),
                        Row(
                          children: <Widget>[
                            Expanded(
                              child: _HighlightCard(
                                icon: Icons.assignment_outlined,
                                iconColor: const Color(0xFFFF6A2A),
                                title: '待完成作业',
                                value:
                                    sectionLoading('作业') || sectionFailed('作业')
                                    ? '—'
                                    : _pendingHomeworkCount.toString(),
                                suffix: '项',
                                background: const Color(0xFFFFF5E9),
                                onTap: _openHomework,
                              ),
                            ),
                            const SizedBox(width: 12),
                            Expanded(
                              child: _HighlightCard(
                                icon: Icons.emoji_events_outlined,
                                iconColor: MobilePalette.blue,
                                title: '最近成绩',
                                value: latest?['score']?.toString() ?? '—',
                                suffix: latest?['fullScore'] == null
                                    ? '分'
                                    : '/ ${latest!['fullScore']}',
                                background: const Color(0xFFEEF6FF),
                                onTap: _openScores,
                              ),
                            ),
                          ],
                        ),
                        const SizedBox(height: 14),
                        MobileSectionCard(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: <Widget>[
                              const MobileSectionTitle(title: '学习服务'),
                              const SizedBox(height: 14),
                              Row(
                                children: <Widget>[
                                  Expanded(
                                    child: MobileQuickAction(
                                      icon: Icons.menu_book_rounded,
                                      label: '我的作业',
                                      color: MobilePalette.blue,
                                      onTap: _openHomework,
                                    ),
                                  ),
                                  Expanded(
                                    child: MobileQuickAction(
                                      icon: Icons.query_stats_rounded,
                                      label: '成绩分析',
                                      color: MobilePalette.green,
                                      onTap: _openScores,
                                    ),
                                  ),
                                  Expanded(
                                    child: MobileQuickAction(
                                      icon: Icons.favorite_rounded,
                                      label: '心理评测',
                                      color: const Color(0xFFFF6684),
                                      onTap: _openPsych,
                                    ),
                                  ),
                                  Expanded(
                                    child: MobileQuickAction(
                                      icon: Icons.forum_rounded,
                                      label: '心灵树洞',
                                      color: MobilePalette.purple,
                                      onTap: _openTreehole,
                                    ),
                                  ),
                                ],
                              ),
                              const SizedBox(height: 16),
                              Row(
                                children: <Widget>[
                                  Expanded(
                                    child: MobileQuickAction(
                                      icon: Icons.calendar_month_rounded,
                                      label: '课程表',
                                      color: MobilePalette.orange,
                                      onTap: _openTimetable,
                                    ),
                                  ),
                                  Expanded(
                                    child: MobileQuickAction(
                                      icon: Icons.event_seat_rounded,
                                      label: '考试安排',
                                      color: MobilePalette.blue,
                                      onTap: _openExams,
                                    ),
                                  ),
                                  Expanded(
                                    child: MobileQuickAction(
                                      icon: Icons.auto_stories_rounded,
                                      label: '自主练习',
                                      color: MobilePalette.green,
                                      onTap: _openPractice,
                                    ),
                                  ),
                                  Expanded(
                                    child: MobileQuickAction(
                                      icon: Icons.bolt_rounded,
                                      label: '每日刷题',
                                      color: MobilePalette.purple,
                                      onTap: _openDailyQuiz,
                                    ),
                                  ),
                                ],
                              ),
                            ],
                          ),
                        ),
                        const SizedBox(height: 14),
                        MobileSectionCard(
                          onTap: _openLeave,
                          padding: const EdgeInsets.all(16),
                          child: Row(
                            children: <Widget>[
                              Container(
                                width: 46,
                                height: 46,
                                decoration: BoxDecoration(
                                  color: const Color(0xFFFFF5E9),
                                  borderRadius: BorderRadius.circular(15),
                                ),
                                child: const Icon(
                                  Icons.event_available_rounded,
                                  color: MobilePalette.orange,
                                  size: 26,
                                ),
                              ),
                              const SizedBox(width: 14),
                              const Expanded(
                                child: Column(
                                  crossAxisAlignment: CrossAxisAlignment.start,
                                  children: <Widget>[
                                    Text(
                                      '请假申请',
                                      style: TextStyle(
                                        color: MobilePalette.ink,
                                        fontSize: 16,
                                        fontWeight: FontWeight.w800,
                                      ),
                                    ),
                                    SizedBox(height: 4),
                                    Text(
                                      '提交病假、事假，查看老师审批进度',
                                      style: TextStyle(
                                        color: MobilePalette.muted,
                                        fontSize: 12.5,
                                      ),
                                    ),
                                  ],
                                ),
                              ),
                              const Icon(
                                Icons.chevron_right_rounded,
                                color: MobilePalette.muted,
                              ),
                            ],
                          ),
                        ),
                        const SizedBox(height: 14),
                        MobileSectionCard(
                          onTap: _openAgent,
                          padding: const EdgeInsets.all(16),
                          child: Row(
                            children: <Widget>[
                              Container(
                                width: 54,
                                height: 54,
                                decoration: BoxDecoration(
                                  color: const Color(0xFFEAF1FF),
                                  borderRadius: BorderRadius.circular(18),
                                  border: Border.all(
                                    color: const Color(0xFFCFE0FF),
                                  ),
                                ),
                                child: const Icon(
                                  Icons.smart_toy_rounded,
                                  color: MobilePalette.blue,
                                  size: 30,
                                ),
                              ),
                              const SizedBox(width: 14),
                              const Expanded(
                                child: Column(
                                  crossAxisAlignment: CrossAxisAlignment.start,
                                  children: <Widget>[
                                    Text(
                                      'AI 学习助手',
                                      style: TextStyle(
                                        color: MobilePalette.ink,
                                        fontSize: 17,
                                        fontWeight: FontWeight.w800,
                                      ),
                                    ),
                                    SizedBox(height: 4),
                                    Text(
                                      '拍题、问知识点，随时陪你一起思考',
                                      style: TextStyle(
                                        color: MobilePalette.muted,
                                        fontSize: 13,
                                      ),
                                    ),
                                  ],
                                ),
                              ),
                              const Icon(
                                Icons.chevron_right_rounded,
                                color: MobilePalette.muted,
                              ),
                            ],
                          ),
                        ),
                        if (_profile.isNotEmpty) ...<Widget>[
                          const SizedBox(height: 14),
                          Text(
                            '学号 ${_profile['studentNo'] ?? '-'} · 班级档案 ${_profile['classId'] ?? '-'}',
                            textAlign: TextAlign.center,
                            style: const TextStyle(
                              color: MobilePalette.muted,
                              fontSize: 12,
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
                  items: const <MobileBottomItem>[
                    MobileBottomItem(
                      label: '首页',
                      icon: Icons.home_outlined,
                      selectedIcon: Icons.home_rounded,
                    ),
                    MobileBottomItem(
                      label: '学习',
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
                  onSelected: (index) {
                    if (index == 1) _openLearningHub();
                    if (index == 2) _openMessages();
                    if (index == 3) _openProfile();
                  },
                ),
        ),
      ),
    );
  }

  void _openAgent() {
    Navigator.push(
      context,
      MaterialPageRoute<void>(
        builder: (_) => const AgentV2ChatScreen(audienceLabel: '学生'),
      ),
    );
  }

  void _openTimetable() => Navigator.push(
    context,
    MaterialPageRoute<void>(builder: (_) => const MobileTimetableScreen()),
  );
  void _openHomework() => Navigator.push(
    context,
    MaterialPageRoute<void>(builder: (_) => const HomeworkListScreen()),
  );
  void _openLeave() => Navigator.push(
    context,
    MaterialPageRoute<void>(builder: (_) => const LeaveListScreen()),
  );
  void _openScores() => Navigator.push(
    context,
    MaterialPageRoute<void>(builder: (_) => const ScoreAnalysisScreen()),
  );
  void _openExams() => Navigator.push(
    context,
    MaterialPageRoute<void>(builder: (_) => const ExamScheduleScreen()),
  );
  void _openPractice() => Navigator.push(
    context,
    MaterialPageRoute<void>(builder: (_) => const StudentPracticeScreen()),
  );
  void _openDailyQuiz() => Navigator.push(
    context,
    MaterialPageRoute<void>(builder: (_) => const DailyQuizScreen()),
  );
  void _openLearningHub() => Navigator.push(
    context,
    MaterialPageRoute<void>(builder: (_) => const LearningHubScreen()),
  );
  void _openPsych() => Navigator.push(
    context,
    MaterialPageRoute<void>(builder: (_) => const PsychAssessmentScreen()),
  );
  void _openTreehole() => Navigator.push(
    context,
    MaterialPageRoute<void>(builder: (_) => const TreeholeScreen()),
  );
  Future<void> _openMessages() => Navigator.push(
    context,
    MaterialPageRoute<void>(builder: (_) => const MessageCenterScreen()),
  );
  void _openProfile() => Navigator.push(
    context,
    MaterialPageRoute<void>(builder: (_) => const MobileProfileScreen()),
  );
}

class _StudentHero extends StatelessWidget {
  const _StudentHero({required this.user, required this.onMessages});

  final User user;
  final Future<void> Function() onMessages;

  @override
  Widget build(BuildContext context) {
    final hour = DateTime.now().hour;
    final greeting = hour < 12
        ? '上午好'
        : hour < 18
        ? '下午好'
        : '晚上好';
    return Container(
      padding: const EdgeInsets.fromLTRB(20, 18, 20, 25),
      decoration: const BoxDecoration(
        gradient: LinearGradient(
          begin: Alignment.topLeft,
          end: Alignment.bottomRight,
          colors: <Color>[Color(0xFFF4FAFF), Color(0xFFE9F3FF)],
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
                  '智慧校园',
                  style: TextStyle(
                    color: MobilePalette.ink,
                    fontSize: 24,
                    fontWeight: FontWeight.w900,
                  ),
                ),
              ),
              MobileUnreadMessageButton(
                onPressed: onMessages,
                foregroundColor: MobilePalette.ink,
              ),
            ],
          ),
          const SizedBox(height: 24),
          Text(
            '$greeting，${user.name}',
            style: const TextStyle(
              color: MobilePalette.ink,
              fontSize: 26,
              fontWeight: FontWeight.w900,
            ),
          ),
          const SizedBox(height: 7),
          const Text(
            '持续努力，遇见更好的自己！',
            style: TextStyle(color: MobilePalette.muted, fontSize: 15),
          ),
        ],
      ),
    );
  }
}

class _HighlightCard extends StatelessWidget {
  const _HighlightCard({
    required this.icon,
    required this.iconColor,
    required this.title,
    required this.value,
    required this.suffix,
    required this.background,
    required this.onTap,
  });

  final IconData icon;
  final Color iconColor;
  final String title;
  final String value;
  final String suffix;
  final Color background;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) => Material(
    color: background,
    borderRadius: BorderRadius.circular(20),
    child: InkWell(
      borderRadius: BorderRadius.circular(20),
      onTap: onTap,
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            Row(
              children: <Widget>[
                Icon(icon, color: iconColor, size: 24),
                const SizedBox(width: 8),
                Expanded(
                  child: Text(
                    title,
                    style: const TextStyle(
                      color: MobilePalette.ink,
                      fontWeight: FontWeight.w700,
                    ),
                  ),
                ),
              ],
            ),
            const SizedBox(height: 16),
            RichText(
              text: TextSpan(
                children: <InlineSpan>[
                  TextSpan(
                    text: value,
                    style: TextStyle(
                      color: iconColor,
                      fontSize: 28,
                      fontWeight: FontWeight.w900,
                    ),
                  ),
                  TextSpan(
                    text: ' $suffix',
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
    ),
  );
}

class _EmptyLine extends StatelessWidget {
  const _EmptyLine({required this.icon, required this.text});

  final IconData icon;
  final String text;

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 17),
    decoration: BoxDecoration(
      color: MobilePalette.sky,
      borderRadius: BorderRadius.circular(14),
    ),
    child: Row(
      children: <Widget>[
        Icon(icon, color: MobilePalette.blue, size: 22),
        const SizedBox(width: 12),
        Expanded(
          child: Text(text, style: const TextStyle(color: MobilePalette.muted)),
        ),
      ],
    ),
  );
}

class _LessonLine extends StatelessWidget {
  const _LessonLine({required this.lesson});

  final Map<String, dynamic> lesson;

  @override
  Widget build(BuildContext context) => Container(
    margin: const EdgeInsets.only(bottom: 8),
    padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 12),
    decoration: BoxDecoration(
      color: MobilePalette.sky,
      borderRadius: BorderRadius.circular(14),
    ),
    child: Row(
      children: <Widget>[
        const Icon(Icons.schedule_rounded, color: MobilePalette.blue, size: 21),
        const SizedBox(width: 10),
        Expanded(
          child: Text(
            '${lesson['lessonNo'] ?? ''} ${lesson['subjectName'] ?? '课程'} · ${lesson['timeSlotName'] ?? ''}',
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
            style: const TextStyle(
              color: MobilePalette.ink,
              fontWeight: FontWeight.w600,
            ),
          ),
        ),
      ],
    ),
  );
}
