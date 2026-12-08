import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_dashboard_widgets.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_workspace_widgets.dart';

/// 深色模式配色回归测试。
///
/// 背景：P0-4 修复时曾出现「文字改为主题感知、但宿主画布仍写死浅色」的
/// 次生回归——`inkOf` 在深色下返回 #F5F5F5，落在写死的 #F4F7FE 画布上，
/// 对比度只有 1.02:1，比修复前更差。这组测试用真实的 ThemeData 渲染组件，
/// 断言关键文字与其背景的对比度达到 WCAG AA（4.5:1）。
void main() {
  /// WCAG 2.1 相对亮度。
  double luminance(Color color) {
    double channel(double value) =>
        value <= 0.03928 ? value / 12.92 : math.pow((value + 0.055) / 1.055, 2.4).toDouble();
    return 0.2126 * channel(color.r) +
        0.7152 * channel(color.g) +
        0.0722 * channel(color.b);
  }

  /// WCAG 对比度，范围 1:1 ~ 21:1。
  double contrast(Color a, Color b) {
    final la = luminance(a);
    final lb = luminance(b);
    final lighter = math.max(la, lb);
    final darker = math.min(la, lb);
    return (lighter + 0.05) / (darker + 0.05);
  }

  /// 取组件树里第一个匹配的 Text 的颜色。
  Color? textColor(WidgetTester tester, String text) {
    final finder = find.text(text);
    if (finder.evaluate().isEmpty) return null;
    final widget = tester.widget<Text>(finder.first);
    return widget.style?.color;
  }

  Future<void> pumpDark(WidgetTester tester, Widget child) async {
    await tester.pumpWidget(
      MaterialApp(
        theme: ThemeData(
          brightness: Brightness.dark,
          colorScheme: const ColorScheme.dark(
            surface: Color(0xFF151515),
            primary: Color(0xFF6E9BFF),
          ),
          scaffoldBackgroundColor: const Color(0xFF0A0A0A),
        ),
        home: Scaffold(body: SingleChildScrollView(child: child)),
      ),
    );
    await tester.pumpAndSettle();
  }

  /// 在指定 brightness 下读取一次主题色（每次用全新 widget 树，避免 context 复用）。
  Future<Color> readPalette(
    WidgetTester tester,
    Brightness brightness,
    Color Function(BuildContext) read,
  ) async {
    late Color value;
    await tester.pumpWidget(
      MaterialApp(
        theme: ThemeData(brightness: brightness),
        home: Builder(
          builder: (context) {
            value = read(context);
            return const SizedBox.shrink();
          },
        ),
      ),
    );
    await tester.pump();
    // 卸载当前树，确保下一次 pumpWidget 不会复用同一 Element。
    await tester.pumpWidget(const SizedBox.shrink());
    return value;
  }

  group('MobilePalette 深色对比度', () {
    testWidgets('卡片标题在深色卡片上达到 WCAG AA', (tester) async {
      await pumpDark(
        tester,
        const MobileSectionCard(
          child: MobileSectionTitle(title: '学习概览'),
        ),
      );

      final fg = textColor(tester, '学习概览');
      expect(fg, isNotNull, reason: '未找到标题文字');
      // 卡片背景来自 colorScheme.surface = #151515
      const bg = Color(0xFF151515);
      final ratio = contrast(fg!, bg);
      expect(
        ratio,
        greaterThanOrEqualTo(4.5),
        reason:
            '深色模式下卡片标题对比度 $ratio 低于 WCAG AA 4.5:1'
            '（文字 $fg / 背景 $bg）',
      );
    });

    testWidgets('WorkspaceEmpty 标题在深色画布上达到 WCAG AA', (tester) async {
      await pumpDark(
        tester,
        const WorkspaceEmpty(
          title: '暂无数据',
          description: '稍后再试',
        ),
      );

      final fg = textColor(tester, '暂无数据');
      expect(fg, isNotNull);
      // WorkspaceEmpty 直接放在 scaffold 画布上
      const bg = Color(0xFF0A0A0A);
      final ratio = contrast(fg!, bg);
      expect(
        ratio,
        greaterThanOrEqualTo(4.5),
        reason: '深色模式下空态标题对比度 $ratio 低于 4.5:1（文字 $fg / 背景 $bg）',
      );
    });

    testWidgets('WorkspaceMetrics 指标值在深色卡片上达到 WCAG AA', (tester) async {
      await pumpDark(
        tester,
        const MobileSectionCard(
          child: WorkspaceMetrics(
            items: <(String, String)>[('作业', '12'), ('课程', '8')],
          ),
        ),
      );

      final fg = textColor(tester, '12');
      expect(fg, isNotNull, reason: '未找到指标值文字');
      const bg = Color(0xFF151515);
      final ratio = contrast(fg!, bg);
      expect(
        ratio,
        greaterThanOrEqualTo(4.5),
        reason:
            '深色模式下指标值对比度 $ratio 低于 4.5:1（文字 $fg / 背景 $bg）。'
            '这里曾因写死 MobilePalette.ink 只有 1.18:1。',
      );
    });
  });

  group('主题感知变体不回归为写死常量', () {
    testWidgets('inkOf 在浅色/深色下返回不同值', (tester) async {
      final lightInk = await readPalette(
        tester,
        Brightness.light,
        MobilePalette.inkOf,
      );
      final darkInk = await readPalette(
        tester,
        Brightness.dark,
        MobilePalette.inkOf,
      );

      expect(
        lightInk,
        isNot(equals(darkInk)),
        reason: 'inkOf 未随主题变化，可能被误改为返回固定常量',
      );
      // 深色必须是浅色文字，否则在深色背景上不可读
      expect(luminance(darkInk), greaterThan(luminance(lightInk)));
    });

    testWidgets('canvasOf 跟随 scaffoldBackgroundColor', (tester) async {
      late Color canvas;
      const expected = Color(0xFF123456);

      await tester.pumpWidget(
        MaterialApp(
          theme: ThemeData(
            brightness: Brightness.dark,
            scaffoldBackgroundColor: expected,
          ),
          home: Builder(
            builder: (context) {
              canvas = MobilePalette.canvasOf(context);
              return const SizedBox.shrink();
            },
          ),
        ),
      );

      expect(canvas, equals(expected));
    });

    testWidgets('blueOf 深色下比浅色更亮', (tester) async {
      final lightBlue = await readPalette(
        tester,
        Brightness.light,
        MobilePalette.blueOf,
      );
      final darkBlue = await readPalette(
        tester,
        Brightness.dark,
        MobilePalette.blueOf,
      );

      expect(luminance(darkBlue), greaterThan(luminance(lightBlue)));
    });
  });
}
