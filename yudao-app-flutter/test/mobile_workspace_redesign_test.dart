import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yudao_smart_education_app/core/models/agent_v2_models.dart';
import 'package:yudao_smart_education_app/core/services/agent_v2_service.dart';
import 'package:yudao_smart_education_app/core/services/agent_v2_session_manager.dart';
import 'package:yudao_smart_education_app/core/services/mobile_portal_service.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_dashboard_widgets.dart';
import 'package:yudao_smart_education_app/features/agent/screens/agent_v2_chat_screen.dart';
import 'package:yudao_smart_education_app/features/home/role_home_shell.dart';
import 'package:yudao_smart_education_app/features/teacher/screens/teacher_mobile_work_screens.dart';

class _Observer extends NavigatorObserver {
  int pushes = 0;
  @override
  void didPush(Route<dynamic> route, Route<dynamic>? previousRoute) {
    pushes++;
  }
}

class _HomeworkService extends MobilePortalService {
  int loads = 0;
  @override
  Future<List<Map<String, dynamic>>> homeworks({
    bool teacher = false,
    int? childId,
    int? status,
  }) async {
    loads++;
    return [
      {
        'id': 1,
        'title': '二次函数巩固练习',
        'deadline': DateTime(2030, 1, 1, 8).millisecondsSinceEpoch,
        'subjectName': '数学',
        'classNames': ['七年级1班'],
        'status': 1,
        'submittedCount': 3,
        'gradedCount': 1,
        'targetStudentCount': 5,
      },
      {
        'id': 2,
        'title': '一次函数图像与性质练习',
        'subjectName': '数学',
        'classNames': ['七年级1班'],
        'status': 0,
      },
    ];
  }
}

class _AgentService extends AgentV2Service {
  @override
  Future<List<AgentConversation>> getConversations({
    int? selectedStudentId,
    int? beforeId,
  }) async => [];
}

const _items = [
  MobileBottomItem(
    label: '工作台',
    icon: Icons.home_outlined,
    selectedIcon: Icons.home,
  ),
  MobileBottomItem(
    label: '作业',
    icon: Icons.assignment_outlined,
    selectedIcon: Icons.assignment,
  ),
];
void main() {
  Future<void> mobileSize(WidgetTester tester) async {
    tester.view.physicalSize = const Size(420, 940);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
  }

  testWidgets('底部切换不压入路由，保留作业筛选，系统返回先回工作台', (tester) async {
    await mobileSize(tester);
    final service = _HomeworkService();
    final observer = _Observer();
    await tester.pumpWidget(
      MaterialApp(
        navigatorObservers: [observer],
        home: PersistentRoleTabs(
          items: _items,
          pageBuilder: (i) => i == 0
              ? const Scaffold(body: Center(child: Text('工作台内容')))
              : TeacherHomeworkScreen(service: service),
        ),
      ),
    );
    await tester.tap(find.text('作业'));
    await tester.pumpAndSettle();
    expect(find.text('已发布 1'), findsOneWidget);
    await tester.tap(find.text('草稿 1'));
    await tester.pumpAndSettle();
    expect(find.text('二次函数巩固练习'), findsNothing);
    expect(find.text('一次函数图像与性质练习'), findsOneWidget);
    for (var i = 0; i < 3; i++) {
      await tester.tap(find.text('工作台'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('作业'));
      await tester.pumpAndSettle();
    }
    expect(observer.pushes, 1);
    expect(service.loads, 1);
    expect(find.text('二次函数巩固练习'), findsNothing);
    await tester.binding.handlePopRoute();
    await tester.pumpAndSettle();
    expect(find.text('工作台内容'), findsOneWidget);
    expect(observer.pushes, 1);
  });
  testWidgets('作业统计、搜索和状态组合筛选使用真实数据', (tester) async {
    await mobileSize(tester);
    await tester.pumpWidget(
      MaterialApp(home: TeacherHomeworkScreen(service: _HomeworkService())),
    );
    await tester.pumpAndSettle();
    expect(find.text('待批改'), findsOneWidget);
    expect(find.text('截止 01月01日 08:00'), findsOneWidget);
    expect(find.text('2'), findsOneWidget);
    await tester.enterText(find.byType(TextField), '二次');
    await tester.pumpAndSettle();
    expect(find.text('二次函数巩固练习'), findsOneWidget);
    expect(find.text('一次函数图像与性质练习'), findsNothing);
    await tester.tap(find.text('草稿 1'));
    await tester.pumpAndSettle();
    expect(find.text('当前筛选条件下没有作业'), findsOneWidget);
    await tester.enterText(find.byType(TextField), '');
    await tester.pumpAndSettle();
    expect(find.text('一次函数图像与性质练习'), findsOneWidget);
  });
  for (final role in ['教师', '学生', '家长']) {
    testWidgets('$role 助手显示对应身份与范围，快捷提问仅填入输入框', (tester) async {
      await mobileSize(tester);
      final manager = AgentV2SessionManager(service: _AgentService());
      await tester.pumpWidget(
        MaterialApp(
          home: AgentV2ChatScreen(
            audienceLabel: role,
            sessionManager: manager,
            selectedStudentId: role == '家长' ? 101 : null,
            selectedStudentName: role == '家长' ? '小明' : null,
          ),
        ),
      );
      await tester.pumpAndSettle();
      expect(
        find.text({'教师': '教学助手', '学生': '学习助手', '家长': '家校助手'}[role]!),
        findsOneWidget,
      );
      final chip = {'教师': '班级学情', '学生': '知识点讲解', '家长': '孩子学情'}[role]!;
      await tester.tap(find.text(chip));
      await tester.pumpAndSettle();
      expect(
        tester.widget<TextField>(find.byType(TextField)).controller!.text,
        isNotEmpty,
      );
      expect(
        manager
            .resumeOrCreate(contextKey: role == '家长' ? '家长:101' : role)
            .messages,
        isEmpty,
      );
      await tester.pumpWidget(const SizedBox());
      await manager.closeAll();
    });
  }
  testWidgets('对话显示 Markdown、来源、复制及反馈入口', (tester) async {
    await mobileSize(tester);
    final manager = AgentV2SessionManager(service: _AgentService());
    final session = manager.resumeOrCreate(contextKey: '教师');
    session.messages.addAll(const [
      AgentMessage(role: 'user', content: '请帮我分析这个班的学习情况'),
      AgentMessage(
        id: 12,
        role: 'assistant',
        content: '## 本次分析建议\n\n1. 查看近期成绩分布\n2. 定位高频失分知识点\n3. 制定分层练习建议',
        citations: [AgentCitation(title: '授权教学记录', excerpt: '班级作业与成绩')],
      ),
    ]);
    await tester.pumpWidget(
      MaterialApp(
        home: AgentV2ChatScreen(audienceLabel: '教师', sessionManager: manager),
      ),
    );
    await tester.pumpAndSettle();
    expect(find.text('本次分析建议'), findsOneWidget);
    expect(find.text('参考来源'), findsOneWidget);
    expect(find.byTooltip('复制'), findsOneWidget);
    expect(find.byTooltip('有帮助'), findsOneWidget);
    expect(tester.takeException(), isNull);
    await tester.pumpWidget(const SizedBox());
    await manager.closeAll();
  });
  testWidgets('小屏和键盘弹出时输入区可见且无布局溢出', (tester) async {
    tester.view.physicalSize = const Size(360, 780);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    final manager = AgentV2SessionManager(service: _AgentService());
    await tester.pumpWidget(
      MaterialApp(
        home: AgentV2ChatScreen(audienceLabel: '家长', sessionManager: manager),
      ),
    );
    await tester.pumpAndSettle();
    tester.view.viewInsets = const FakeViewPadding(bottom: 310);
    addTearDown(tester.view.resetViewInsets);
    await tester.tap(find.byType(TextField));
    await tester.enterText(find.byType(TextField), '请帮我整理学习建议');
    await tester.pumpAndSettle();
    expect(tester.getBottomLeft(find.byTooltip('发送')).dy, lessThan(470));
    expect(tester.takeException(), isNull);
    await tester.pumpWidget(const SizedBox());
    await manager.closeAll();
  });
}
