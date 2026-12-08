import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yudao_smart_education_app/features/teacher/screens/teacher_dashboard_screen.dart';

void main() {
  testWidgets('教师首页：快捷操作与 AI 入口在上方，不再显示今日课程', (WidgetTester tester) async {
    // 首页内容较长，用超高视口保证下方统计卡也被构建，避免懒加载导致找不到。
    tester.view.physicalSize = const Size(1200, 3200);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    await tester.pumpWidget(
      const MaterialApp(
        home: TeacherDashboardScreen(teacherName: '张老师', embedded: true),
      ),
    );
    await tester.pump();

    // 今日课程整块已移除
    expect(find.text('今日课程'), findsNothing);

    // 「我的班级」只保留统计卡里的那一个，原来的班级列表卡片已删除
    expect(find.text('我的班级'), findsOneWidget);

    // 顺序：快捷操作 → 教师 AI 助手 → 待批改统计
    final quickY = tester.getTopLeft(find.text('快捷操作')).dy;
    final agentY = tester.getTopLeft(find.text('教师 AI 助手')).dy;
    final statY = tester.getTopLeft(find.text('待批改')).dy;

    expect(quickY, lessThan(agentY));
    expect(agentY, lessThan(statY));
  });
}
