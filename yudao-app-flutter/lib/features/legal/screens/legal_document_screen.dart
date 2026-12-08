import 'package:flutter/material.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_dashboard_widgets.dart';
import 'package:yudao_smart_education_app/features/legal/legal_documents.dart';

/// 隐私政策 / 用户协议正文阅读页。
class LegalDocumentScreen extends StatelessWidget {
  const LegalDocumentScreen({super.key, required this.document});

  final LegalDocument document;

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: MobilePalette.canvasOf(context),
      appBar: AppBar(title: Text(document.title)),
      body: ListView(
        padding: const EdgeInsets.fromLTRB(16, 12, 16, 32),
        children: <Widget>[
          Text(
            document.title,
            style: const TextStyle(
              color: MobilePalette.ink,
              fontSize: 22,
              fontWeight: FontWeight.w800,
            ),
          ),
          const SizedBox(height: 6),
          const Text(
            '生效日期：$legalEffectiveDate · 版本 $legalVersion',
            style: TextStyle(color: MobilePalette.muted, fontSize: 12),
          ),
          const SizedBox(height: 16),
          Container(
            padding: const EdgeInsets.all(14),
            decoration: BoxDecoration(
              color: MobilePalette.sky,
              borderRadius: BorderRadius.circular(12),
            ),
            child: Text(
              document.summary,
              style: const TextStyle(
                color: MobilePalette.ink,
                fontSize: 13,
                height: 1.6,
              ),
            ),
          ),
          const SizedBox(height: 8),
          for (final section in document.sections) ...<Widget>[
            const SizedBox(height: 20),
            Text(
              section.title,
              style: const TextStyle(
                color: MobilePalette.ink,
                fontSize: 16,
                fontWeight: FontWeight.w800,
              ),
            ),
            const SizedBox(height: 8),
            for (final paragraph in section.paragraphs)
              Padding(
                padding: const EdgeInsets.only(bottom: 8),
                child: SelectableText(
                  paragraph,
                  style: const TextStyle(
                    color: MobilePalette.ink,
                    fontSize: 14,
                    height: 1.7,
                  ),
                ),
              ),
          ],
          const SizedBox(height: 24),
          const Text(
            '如对以上内容有疑问，$legalContactWay。',
            style: TextStyle(
              color: MobilePalette.muted,
              fontSize: 12,
              height: 1.6,
            ),
          ),
        ],
      ),
    );
  }
}
