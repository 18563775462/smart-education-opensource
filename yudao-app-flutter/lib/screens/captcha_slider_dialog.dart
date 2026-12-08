import 'dart:convert';
import 'dart:typed_data';

import 'package:flutter/material.dart';
import 'package:yudao_smart_education_app/core/services/captcha_service.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_dashboard_widgets.dart';

class CaptchaSliderDialog extends StatefulWidget {
  const CaptchaSliderDialog({super.key, required this.service});

  final CaptchaService service;

  @override
  State<CaptchaSliderDialog> createState() => _CaptchaSliderDialogState();
}

class _CaptchaSliderDialogState extends State<CaptchaSliderDialog> {
  BlockPuzzleCaptcha? _challenge;
  String? _error;
  bool _loading = true;
  bool _checking = false;
  double _ratio = 0.0;

  /// 背景图与拼图块的已解码字节。
  ///
  /// 滑块 onChanged 每帧 setState，若在 build 里做 base64Decode，
  /// 每帧都会重新解码两个字符串并交给引擎解码两张位图。
  /// 这里在拿到 challenge 时解码一次，拖动期间零解码开销。
  Uint8List? _backgroundBytes;
  Uint8List? _jigsawBytes;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load({String? error}) async {
    setState(() {
      _loading = true;
      _error = error;
      _ratio = 0.0;
    });
    try {
      final challenge = await widget.service.fetch();
      if (!mounted) return;
      // 只在这里解码一次，避免拖动时每帧重复解码。
      final background = base64Decode(challenge.originalImageBase64);
      final jigsaw = base64Decode(challenge.jigsawImageBase64);
      setState(() {
        _challenge = challenge;
        _backgroundBytes = background;
        _jigsawBytes = jigsaw;
        _loading = false;
      });
    } on Object catch (error) {
      if (!mounted) return;
      setState(() {
        _loading = false;
        _error = error.toString();
      });
    }
  }

  Future<void> _submit(double ratio) async {
    final challenge = _challenge;
    if (challenge == null || _checking) return;
    setState(() {
      _checking = true;
      _error = null;
    });
    try {
      final verification = await widget.service.verify(challenge, ratio);
      if (!mounted) return;
      Navigator.of(context).pop(verification);
    } on Object catch (error) {
      if (!mounted) return;
      setState(() {
        _checking = false;
        _challenge = null;
        _backgroundBytes = null;
        _jigsawBytes = null;
        _ratio = 0.0;
      });
      await _load(error: error.toString());
    }
  }

  @override
  Widget build(BuildContext context) => Dialog(
    backgroundColor: Colors.white,
    insetPadding: const EdgeInsets.symmetric(horizontal: 24),
    shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(22)),
    child: ConstrainedBox(
      constraints: const BoxConstraints(maxWidth: 380),
      child: Padding(
        padding: const EdgeInsets.fromLTRB(20, 18, 20, 22),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            Row(
              children: <Widget>[
                const Expanded(
                  child: Text(
                    '安全验证',
                    style: TextStyle(
                      color: MobilePalette.ink,
                      fontSize: 18,
                      fontWeight: FontWeight.w900,
                    ),
                  ),
                ),
                IconButton(
                  tooltip: '换一张',
                  onPressed: _loading || _checking ? null : _load,
                  icon: const Icon(Icons.refresh_rounded),
                ),
                IconButton(
                  tooltip: '关闭',
                  onPressed: _checking
                      ? null
                      : () => Navigator.of(context).pop(),
                  icon: const Icon(Icons.close_rounded),
                ),
              ],
            ),
            const Text(
              '拖动滑块，让拼图块与缺口对齐',
              style: TextStyle(color: MobilePalette.muted, fontSize: 12),
            ),
            const SizedBox(height: 14),
            if (_loading)
              const SizedBox(
                height: 170,
                child: Center(child: CircularProgressIndicator()),
              )
            else if (_challenge != null) ...<Widget>[
              AspectRatio(
                aspectRatio: 310 / 155,
                child: LayoutBuilder(
                  builder: (context, constraints) {
                    final width = constraints.maxWidth;
                    final height = constraints.maxHeight;
                    final dpr = MediaQuery.devicePixelRatioOf(context);
                    final pieceWidth = width * 47 / 310;
                    final maxLeft = width - pieceWidth;
                    return ClipRRect(
                      borderRadius: BorderRadius.circular(14),
                      child: Stack(
                        fit: StackFit.expand,
                        children: <Widget>[
                          if (_backgroundBytes != null)
                            Image.memory(
                              _backgroundBytes!,
                              // 背景图固定 310×155 逻辑像素，按 DPR 降采样解码。
                              cacheWidth: (width * dpr).round(),
                              fit: BoxFit.fill,
                            ),
                          Positioned(
                            left: _ratio * maxLeft,
                            top: 0,
                            width: pieceWidth,
                            height: height,
                            child: _jigsawBytes == null
                                ? const SizedBox.shrink()
                                : Image.memory(
                                    _jigsawBytes!,
                                    // 拼图块宽 47/310，按其显示宽 × DPR 解码。
                                    cacheWidth: (pieceWidth * dpr).round(),
                                    fit: BoxFit.fill,
                                  ),
                          ),
                        ],
                      ),
                    );
                  },
                ),
              ),
              const SizedBox(height: 10),
              SliderTheme(
                data: SliderTheme.of(context).copyWith(
                  activeTrackColor: MobilePalette.blue,
                  thumbColor: MobilePalette.blue,
                  overlayColor: MobilePalette.blue.withValues(alpha: 0.12),
                  trackHeight: 4,
                ),
                child: Slider(
                  value: _ratio,
                  min: 0,
                  max: 1,
                  onChanged: _checking
                      ? null
                      : (value) => setState(() => _ratio = value),
                  onChangeEnd: _checking ? null : _submit,
                ),
              ),
              if (_checking)
                const Row(
                  mainAxisAlignment: MainAxisAlignment.center,
                  children: <Widget>[
                    SizedBox(
                      width: 16,
                      height: 16,
                      child: CircularProgressIndicator(strokeWidth: 2),
                    ),
                    SizedBox(width: 8),
                    Text(
                      '正在验证…',
                      style: TextStyle(
                        color: MobilePalette.muted,
                        fontSize: 12,
                      ),
                    ),
                  ],
                ),
            ],
            if (_error != null) ...<Widget>[
              const SizedBox(height: 10),
              Text(
                _error!,
                style: const TextStyle(
                  color: Color(0xFFD84A4A),
                  fontSize: 12,
                  height: 1.4,
                ),
              ),
            ],
          ],
        ),
      ),
    ),
  );
}
