import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yudao_smart_education_app/core/models/user.dart';
import 'package:yudao_smart_education_app/core/services/mobile_portal_service.dart';
import 'package:yudao_smart_education_app/core/services/portal_dashboard_service.dart';
import 'package:yudao_smart_education_app/core/state/session_providers.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_feedback.dart';
import 'package:yudao_smart_education_app/features/homework/screens/homework_list_screen.dart';
import 'package:yudao_smart_education_app/features/parent/screens/parent_dashboard_screen.dart';

class _HomeworkService extends MobilePortalService {
  final calls = <int?>[];
  bool fail = false;
  @override
  Future<List<Map<String, dynamic>>> homeworks({
    int? childId,
    int? status,
    bool teacher = false,
  }) async {
    calls.add(childId);
    if (fail) throw Exception('offline');
    return [
      {
        'id': 1,
        'title': '函数巩固练习',
        'status': 1,
        'subjectName': '数学',
        'deadline': DateTime(2099).millisecondsSinceEpoch,
        'content': '给出解题过程',
      },
      {
        'id': 2,
        'title': '古诗背诵',
        'status': 1,
        'subjectName': '语文',
        'deadline': DateTime(2099).millisecondsSinceEpoch,
        'submission': {
          'status': 2,
          'score': 95,
          'content': '学生的作答',
          'teacherComment': '背诵熟练',
        },
      },
      {
        'id': 3,
        'title': '过期练习',
        'status': 1,
        'subjectName': '数学',
        'deadline': DateTime(2020).millisecondsSinceEpoch,
      },
    ];
  }

  @override
  Future<List<Map<String, dynamic>>> messages({bool? unread}) async => [];
}

class _ParentService extends PortalDashboardService {
  final scoreCalls = <int?>[];
  @override
  Future<List<Map<String, dynamic>>> getChildren() async => [
    {'id': 23, 'name': '孩子甲', 'studentNo': 'A23'},
    {'id': 24, 'name': '孩子乙', 'studentNo': 'B24'},
  ];
  @override
  Future<List<Map<String, dynamic>>> getScores({
    int? studentId,
    int pageSize = 12,
  }) async {
    scoreCalls.add(studentId);
    return [];
  }
}

void main() {
  void size(WidgetTester tester) {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
  }

  testWidgets('学生作业搜索与状态组合筛选，逾期统计独立', (tester) async {
    size(tester);
    final service = _HomeworkService();
    await tester.pumpWidget(
      MaterialApp(home: HomeworkListScreen(service: service)),
    );
    await tester.pumpAndSettle();
    expect(find.text('我的作业'), findsOneWidget);
    expect(find.text('分层练习'), findsOneWidget);
    await tester.tap(find.widgetWithText(OutlinedButton, '已批改'));
    await tester.pumpAndSettle();
    expect(find.text('古诗背诵'), findsOneWidget);
    expect(find.text('函数巩固练习'), findsNothing);
    await tester.enterText(find.byType(TextField), '函数');
    await tester.pumpAndSettle();
    expect(find.text('当前没有作业'), findsOneWidget);
    await tester.tap(find.widgetWithText(OutlinedButton, '全部'));
    await tester.pumpAndSettle();
    expect(find.text('函数巩固练习'), findsOneWidget);
    expect(service.calls, [null]);
  });
  testWidgets('家长作业按孩子请求，详情只读并展示批改反馈', (tester) async {
    size(tester);
    final service = _HomeworkService();
    await tester.pumpWidget(
      MaterialApp(home: HomeworkListScreen(childId: 23, service: service)),
    );
    await tester.pumpAndSettle();
    expect(service.calls, [23]);
    expect(find.text('孩子的作业'), findsOneWidget);
    expect(find.text('分层练习'), findsNothing);
    await tester.tap(find.widgetWithText(OutlinedButton, '已批改'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('古诗背诵'));
    await tester.pumpAndSettle();
    expect(find.text('教师反馈'), findsOneWidget);
    expect(find.text('背诵熟练'), findsOneWidget);
    expect(tester.widget<TextField>(find.byType(TextField)).readOnly, isTrue);
    expect(find.text('提交作业'), findsNothing);
    expect(find.text('重新提交'), findsNothing);
  });
  testWidgets('作业失败可重试，搜索条件保留', (tester) async {
    size(tester);
    final service = _HomeworkService()..fail = true;
    await tester.pumpWidget(
      MaterialApp(home: HomeworkListScreen(service: service)),
    );
    await tester.pumpAndSettle();
    await tester.enterText(find.byType(TextField), '函数');
    await tester.pumpAndSettle();
    expect(find.text('作业加载失败'), findsOneWidget);
    service.fail = false;
    await tester.tap(find.text('重试'));
    await tester.pumpAndSettle();
    expect(find.text('函数巩固练习'), findsOneWidget);
    expect(find.text('古诗背诵'), findsNothing);
  });
  testWidgets('家长首页切换孩子后仅加载所选记录', (tester) async {
    size(tester);
    final service = _ParentService();
    final portal = _HomeworkService();
    final container = ProviderContainer();
    addTearDown(container.dispose);
    await tester.pumpWidget(
      UncontrolledProviderScope(
        container: container,
        child: MaterialApp(
          home: ParentDashboardScreen(
            user: const User(
              id: '1',
              username: 'parent',
              name: '测试家长',
              role: UserRole.parent,
              tenantId: 1,
              childStudentIds: [23, 24],
            ),
            embedded: true,
            service: service,
            portalService: portal,
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();
    expect(container.read(selectedChildProvider), 23);
    expect(service.scoreCalls, [23]);
    expect(portal.calls, [23]);
    await tester.tap(find.byType(DropdownButton<int>));
    await tester.pumpAndSettle();
    await tester.tap(find.text('孩子乙 · B24').last);
    await tester.pumpAndSettle();
    expect(container.read(selectedChildProvider), 24);
    expect(service.scoreCalls, [23, 24]);
    expect(portal.calls, [23, 24]);
    expect(find.text('孩子乙 · B24'), findsOneWidget);
    expect(find.text('发布作业'), findsNothing);
  });
  testWidgets('连续提示替换显示，不排队弹出过期消息', (tester) async {
    late BuildContext page;
    await tester.pumpWidget(
      MaterialApp(
        theme: applyMobileSurfaceTheme(ThemeData()),
        home: Scaffold(
          body: Builder(
            builder: (context) {
              page = context;
              return const Text('页面');
            },
          ),
        ),
      ),
    );
    MobileFeedback.showSnackBar(page, const SnackBar(content: Text('第一条')));
    await tester.pumpAndSettle();
    MobileFeedback.showSnackBar(page, const SnackBar(content: Text('第二条')));
    await tester.pumpAndSettle();
    expect(find.text('第一条'), findsNothing);
    expect(find.text('第二条'), findsOneWidget);
    MobileFeedback.showSnackBar(page, const SnackBar(content: Text('第三条')));
    await tester.pumpAndSettle();
    expect(find.text('第二条'), findsNothing);
    expect(find.text('第三条'), findsOneWidget);
    await tester.pump(const Duration(seconds: 6));
    await tester.pumpAndSettle();
    expect(find.text('第一条'), findsNothing);
    expect(find.text('第二条'), findsNothing);
  });
  testWidgets('确认弹窗取消默认不执行，确认才返回true', (tester) async {
    late BuildContext page;
    bool? result;
    await tester.pumpWidget(
      MaterialApp(
        theme: applyMobileSurfaceTheme(ThemeData()),
        home: Scaffold(
          body: Builder(
            builder: (context) {
              page = context;
              return const SizedBox();
            },
          ),
        ),
      ),
    );
    final pending = MobileFeedback.confirm(
      page,
      title: '关闭作业',
      message: '关闭后不能提交',
      destructive: true,
    ).then((value) => result = value);
    await tester.pumpAndSettle();
    await tester.tap(find.text('取消'));
    await tester.pumpAndSettle();
    await pending;
    expect(result, isFalse);
    final next = MobileFeedback.confirm(
      page,
      title: '发布作业',
      message: '发布后通知学生',
    ).then((value) => result = value);
    await tester.pumpAndSettle();
    await tester.tap(find.text('确认'));
    await tester.pumpAndSettle();
    await next;
    expect(result, isTrue);
  });
}
