import 'dart:developer' as developer;

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:yudao_smart_education_app/core/services/agent_v2_session_manager.dart';

class MobileRuntime with WidgetsBindingObserver {
  MobileRuntime._();

  static final instance = MobileRuntime._();
  static const _channel = MethodChannel('cn.iocoder.yudao.education/appRetain');
  final _startup = Stopwatch();
  bool _startupRecorded = false;

  void initialize() {
    _startup.start();
    WidgetsBinding.instance.addObserver(this);
    WidgetsBinding.instance.addPostFrameCallback((_) => _readExitReason());
  }

  void recordStartup() {
    if (_startupRecorded) return;
    _startupRecorded = true;
    _startup.stop();
    recordTiming('education.startup', _startup.elapsedMilliseconds);
  }

  static void recordTiming(String name, int milliseconds) {
    developer.Timeline.instantSync(
      name,
      arguments: {'elapsedMs': milliseconds},
    );
  }

  Future<void> _readExitReason() async {
    try {
      final value = await _channel.invokeMethod<String>(
        'consumeLastExitReason',
      );
      if (value != null) {
        developer.log('Previous process: $value', name: 'education.recovery');
      }
    } on PlatformException {
      // Diagnostics must never block the first screen.
    } on MissingPluginException {
      // The shared recovery path also works on platforms without diagnostics.
    }
  }

  @override
  void didHaveMemoryPressure() {
    PaintingBinding.instance.imageCache.clear();
    AgentV2SessionManager.instance.trimIdleSessions(memoryPressure: true);
  }
}
