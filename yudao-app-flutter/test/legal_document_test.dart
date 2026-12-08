import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yudao_smart_education_app/features/legal/legal_documents.dart';
import 'package:yudao_smart_education_app/features/legal/screens/legal_document_screen.dart';

void main() {
  testWidgets('隐私政策正文可渲染', (WidgetTester tester) async {
    await tester.pumpWidget(
      const MaterialApp(home: LegalDocumentScreen(document: privacyPolicy)),
    );
    await tester.pumpAndSettle();

    expect(find.text('隐私政策'), findsWidgets);
    expect(find.text('一、我们收集哪些信息'), findsOneWidget);
    expect(find.textContaining('生效日期'), findsOneWidget);
  });

  testWidgets('用户协议正文可渲染', (WidgetTester tester) async {
    await tester.pumpWidget(
      const MaterialApp(home: LegalDocumentScreen(document: userAgreement)),
    );
    await tester.pumpAndSettle();

    expect(find.text('一、服务内容'), findsOneWidget);
    expect(find.textContaining('生效日期'), findsOneWidget);
  });
}
