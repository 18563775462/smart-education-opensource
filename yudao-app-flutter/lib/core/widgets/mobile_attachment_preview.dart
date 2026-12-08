import 'dart:typed_data';

import 'package:flutter/material.dart';
import 'package:yudao_smart_education_app/core/platform/mobile_platform_adapter.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_feedback.dart';

/// 展示已鉴权下载的附件：图片内嵌预览，其他格式交给系统应用打开。
class MobileAttachmentPreview extends StatelessWidget {
  const MobileAttachmentPreview({
    required this.fileName,
    required this.bytes,
    super.key,
  });

  final String fileName;
  final Uint8List bytes;

  bool get _isImage {
    final lower = fileName.toLowerCase();
    return lower.endsWith('.png') ||
        lower.endsWith('.jpg') ||
        lower.endsWith('.jpeg') ||
        lower.endsWith('.webp') ||
        lower.endsWith('.gif');
  }

  Future<void> _open(BuildContext context) async {
    final opened = await MobilePlatformAdapter.openDownloadedFile(
      bytes: bytes,
      fileName: fileName,
    );
    if (!context.mounted) return;
    if (!opened) {
      MobileFeedback.showSnackBar(
        context,
        const SnackBar(content: Text('当前设备暂不支持打开该格式，请在桌面端查看')),
      );
    }
  }

  @override
  Widget build(BuildContext context) {
    if (_isImage) {
      // 按屏宽 × DPR 降采样解码；附件常见 4000x3000 原图，
      // 不限制解码尺寸会占用数十 MB 内存。
      final dpr = MediaQuery.devicePixelRatioOf(context);
      final target = (MediaQuery.sizeOf(context).width * dpr).round();
      return InteractiveViewer(
        child: Image.memory(bytes, cacheWidth: target),
      );
    }
    return Column(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Text(
          '附件已通过权限校验并安全读取（${(bytes.length / 1024).ceil()} KB）。',
          style: const TextStyle(fontSize: 13, height: 1.5),
        ),
        const SizedBox(height: 12),
        FilledButton.icon(
          onPressed: () => _open(context),
          icon: const Icon(Icons.open_in_new_rounded),
          label: const Text('打开文件'),
        ),
      ],
    );
  }
}
