import 'package:yudao_smart_education_app/core/widgets/mobile_feedback.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yudao_smart_education_app/core/models/user.dart';
import 'package:yudao_smart_education_app/core/platform/mobile_platform_adapter.dart';
import 'package:yudao_smart_education_app/core/state/session_providers.dart';
import 'package:yudao_smart_education_app/core/services/mobile_notification_service.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_dashboard_widgets.dart';
import 'package:yudao_smart_education_app/features/agent/screens/agent_v2_chat_screen.dart';
import 'package:yudao_smart_education_app/features/student/screens/student_dashboard_screen.dart';
import 'package:yudao_smart_education_app/features/parent/screens/parent_dashboard_screen.dart';
import 'package:yudao_smart_education_app/features/teacher/screens/teacher_dashboard_screen.dart';
import 'package:yudao_smart_education_app/features/teacher/screens/teacher_mobile_work_screens.dart';
import 'package:yudao_smart_education_app/features/learning/screens/learning_hub_screen.dart';
import 'package:yudao_smart_education_app/features/messages/screens/message_center_screen.dart';
import 'package:yudao_smart_education_app/features/profile/screens/mobile_profile_screen.dart';

class RoleHomeShell extends ConsumerStatefulWidget {
  const RoleHomeShell({required this.user, super.key});
  final User user;
  @override
  ConsumerState<RoleHomeShell> createState() => _RoleHomeShellState();
}

class _RoleHomeShellState extends ConsumerState<RoleHomeShell> {
  late final NotificationTapHandler _tapHandler = _openNotification;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) MobileNotificationService.instance.onTap = _tapHandler;
    });
  }

  void _openNotification(String payload) {
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) return;
      final parts = payload.split(':');
      final bizType = parts.isNotEmpty && parts.first.isNotEmpty
          ? parts.first
          : null;
      final bizId = parts.length > 1 ? int.tryParse(parts[1]) : null;
      final user = widget.user;
      final selected = user.role == UserRole.parent
          ? ref.read(selectedChildProvider)
          : null;
      Navigator.of(context, rootNavigator: true).push<void>(
        MaterialPageRoute<void>(
          builder: (_) => MessageCenterScreen(
            focusBizType: bizType,
            focusBizId: bizId,
            childId: user.childStudentIds.contains(selected) ? selected : null,
            parentMode: user.role == UserRole.parent,
          ),
        ),
      );
    });
    WidgetsBinding.instance.ensureVisualUpdate();
  }

  @override
  void dispose() {
    final notifications = MobileNotificationService.instance;
    if (identical(notifications.onTap, _tapHandler)) notifications.onTap = null;
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final user = widget.user;
    final teacher = user.role == UserRole.teacher;
    final parent = user.role == UserRole.parent;
    final selectedChild = parent ? ref.watch(selectedChildProvider) : null;
    final childId = user.childStudentIds.contains(selectedChild)
        ? selectedChild
        : null;
    return PersistentRoleTabs(
      items: [
        MobileBottomItem(
          label: teacher ? '工作台' : '首页',
          icon: Icons.home_outlined,
          selectedIcon: Icons.home_rounded,
        ),
        MobileBottomItem(
          label: teacher
              ? '班级'
              : parent
              ? '孩子'
              : '学习',
          icon: teacher ? Icons.groups_outlined : Icons.menu_book_outlined,
          selectedIcon: teacher
              ? Icons.groups_rounded
              : Icons.menu_book_rounded,
        ),
        MobileBottomItem(
          label: teacher ? '作业' : 'AI助手',
          icon: teacher
              ? Icons.assignment_outlined
              : Icons.auto_awesome_outlined,
          selectedIcon: teacher
              ? Icons.assignment_rounded
              : Icons.auto_awesome_rounded,
        ),
        const MobileBottomItem(
          label: '我的',
          icon: Icons.person_outline_rounded,
          selectedIcon: Icons.person_rounded,
        ),
      ],
      pageBuilder: (index) => switch (index) {
        0 =>
          teacher
              ? TeacherDashboardScreen(
                  teacherId: user.id,
                  teacherName: user.name,
                  embedded: true,
                )
              : parent
              ? ParentDashboardScreen(user: user, embedded: true)
              : StudentDashboardScreen(user: user, embedded: true),
        1 =>
          teacher
              ? const TeacherClassesScreen()
              : parent && childId == null
              ? const Scaffold(body: Center(child: Text('请先在首页选择已绑定的孩子')))
              : LearningHubScreen(
                  key: ValueKey('learning:${user.id}:$childId'),
                  childId: childId,
                ),
        2 =>
          teacher
              ? const TeacherHomeworkScreen()
              : parent && childId == null
              ? const Scaffold(body: Center(child: Text('请先在首页选择已绑定的孩子')))
              : AgentV2ChatScreen(
                  // 切换分析对象时重建会话，避免沿用上一个孩子的上下文。
                  key: ValueKey('agent:${user.id}:$childId'),
                  audienceLabel: parent ? '家长' : '学生',
                  selectedStudentId: childId,
                  embedded: true,
                ),
        _ => const MobileProfileScreen(),
      },
    );
  }
}

/// Bottom navigation changes the visible child, never the Navigator route stack.
/// Children mount on first visit and retain scroll/filter/form state while hidden.
class PersistentRoleTabs extends StatefulWidget {
  const PersistentRoleTabs({
    required this.items,
    required this.pageBuilder,
    super.key,
  });
  final List<MobileBottomItem> items;
  final Widget Function(int) pageBuilder;
  @override
  State<PersistentRoleTabs> createState() => _PersistentRoleTabsState();
}

class _PersistentRoleTabsState extends State<PersistentRoleTabs>
    with WidgetsBindingObserver {
  int _index = 0;
  final Set<int> _visited = {0};
  DateTime? _lastBack;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
  }

  @override
  void didHaveMemoryPressure() {
    setState(
      () => _visited.removeWhere((index) => index != 0 && index != _index),
    );
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  void _select(int index) {
    if (index == _index) return;
    FocusManager.instance.primaryFocus?.unfocus();
    setState(() {
      _lastBack = null;
      _index = index;
      _visited.add(index);
    });
  }

  Future<void> _back(bool didPop) async {
    if (didPop) return;
    if (_index != 0) {
      _select(0);
      return;
    }
    final now = DateTime.now();
    if (_lastBack == null ||
        now.difference(_lastBack!) > const Duration(seconds: 2)) {
      _lastBack = now;
      MobileFeedback.showSnackBar(
        context,
        const SnackBar(content: Text('再按一次退出应用')),
      );
      return;
    }
    await MobilePlatformAdapter.sendToBackground();
  }

  @override
  Widget build(BuildContext context) => PopScope(
    canPop: false,
    onPopInvokedWithResult: (didPop, _) => _back(didPop),
    child: Scaffold(
      body: IndexedStack(
        index: _index,
        children: List.generate(
          widget.items.length,
          (index) => TickerMode(
            enabled: index == _index,
            child: _visited.contains(index)
                ? widget.pageBuilder(index)
                : const SizedBox.shrink(),
          ),
        ),
      ),
      bottomNavigationBar: MobileBottomBar(
        items: widget.items,
        selectedIndex: _index,
        onSelected: _select,
      ),
    ),
  );
}
