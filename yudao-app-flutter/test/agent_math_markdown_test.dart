import 'package:flutter/material.dart';
import 'package:flutter_math_fork/flutter_math.dart';
import 'package:flutter_markdown_plus/flutter_markdown_plus.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yudao_smart_education_app/core/widgets/agent_math_markdown.dart';

Widget _wrap(String data) {
  const body = TextStyle(fontSize: 14, height: 1.5);
  return MaterialApp(
    home: Scaffold(
      body: SingleChildScrollView(
        child: AgentMathMarkdown(
          data: data,
          bodyStyle: body,
          styleSheet: MarkdownStyleSheet(p: body),
        ),
      ),
    ),
  );
}

void main() {
  testWidgets('行内公式渲染为 Math 且保留上下文文字', (WidgetTester tester) async {
    await tester.pumpWidget(_wrap(r'解方程 $\dfrac{x-1}{2}=1$，请写出步骤。'));
    await tester.pumpAndSettle();

    expect(find.byType(Math), findsOneWidget);
    expect(tester.widget<Math>(find.byType(Math)).parseError, isNull);
    expect(find.textContaining('解方程'), findsOneWidget);
    expect(find.textContaining(r'\dfrac'), findsNothing);
  });

  testWidgets('独立公式单独成块', (WidgetTester tester) async {
    await tester.pumpWidget(
      _wrap(r'''步骤如下：

$$
\frac{a}{b}+\sqrt{x}
$$

完成后检查。'''),
    );
    await tester.pumpAndSettle();

    expect(find.byType(Math), findsOneWidget);
    expect(tester.widget<Math>(find.byType(Math)).parseError, isNull);
    expect(find.textContaining('步骤如下'), findsOneWidget);
    expect(find.textContaining('完成后检查'), findsOneWidget);
  });

  testWidgets('非法公式降级为可读文本，不崩溃', (WidgetTester tester) async {
    await tester.pumpWidget(_wrap(r'结果是 $\frac{1$ 结束。'));
    await tester.pumpAndSettle();

    expect(tester.takeException(), isNull);
  });

  testWidgets('没有公式时保持原样', (WidgetTester tester) async {
    await tester.pumpWidget(_wrap('**加粗** 普通段落，无公式。'));
    await tester.pumpAndSettle();

    expect(find.byType(Math), findsNothing);
  });

  testWidgets('相同公式复用同一渲染实例（渲染缓存）', (WidgetTester tester) async {
    debugClearMathCache();
    await tester.pumpWidget(_wrap(r'$\frac{1}{2}$'));
    final first = tester.widget<Math>(find.byType(Math));
    await tester.pumpWidget(_wrap(r'$\frac{1}{2}$'));
    final second = tester.widget<Math>(find.byType(Math));
    expect(identical(first, second), isTrue);
    expect(debugMathCacheSize(), 1);
  });
}
