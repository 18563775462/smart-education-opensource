import 'dart:async';

import 'package:flutter/widgets.dart';
import 'package:yudao_smart_education_app/core/platform/mobile_platform_adapter.dart';
import 'package:yudao_smart_education_app/core/services/mobile_message_realtime_manager.dart';

typedef NotificationTapHandler = void Function(String payload);

/// 站内消息本地通知：应用在后台时把实时消息投递到系统通知栏。
///
/// 真正的离线推送仍需要 APNs/FCM/HMS；这里只解决应用存活但不在前台时的提醒，
/// 不伪造服务端推送能力。
class MobileNotificationService with WidgetsBindingObserver {
  MobileNotificationService._();

  static final MobileNotificationService instance =
      MobileNotificationService._();

  AppLifecycleState _lifecycle = AppLifecycleState.resumed;
  StreamSubscription<Map<String, dynamic>>? _subscription;
  bool _initialized = false;
  bool _permissionRequested = false;
  NotificationTapHandler? _onTap;
  String? _pendingTap;
  String? _lastTap;
  DateTime? _lastTapAt;

  NotificationTapHandler? get onTap => _onTap;

  /// 设置通知点击处理器；若启动前已有点击载荷，会立即补发一次。
  set onTap(NotificationTapHandler? handler) {
    _onTap = handler;
    final pending = _pendingTap;
    if (handler != null && pending != null) {
      _pendingTap = null;
      handler(pending);
    }
  }

  /// 确保服务已初始化（幂等）。
  ///
  /// 与 [initialize] 等价，但语义上强调"若已释放则重新初始化"。
  /// 登录流程应调用本方法：`dispose()` 后 `_initialized` 被置 false，
  /// 直接调 `initialize()` 也能恢复，但用本方法表达意图更清晰。
  Future<void> ensureInitialized() => initialize();

  Future<void> initialize() async {
    if (_initialized) return;
    _initialized = true;
    WidgetsBinding.instance.addObserver(this);
    _lifecycle =
        WidgetsBinding.instance.lifecycleState ?? AppLifecycleState.resumed;
    MobilePlatformAdapter.setNotificationTapHandler(_nativeTap);
    _subscription = MobileMessageRealtimeManager.instance.events.listen(
      _onMessage,
    );
    final pending = await MobilePlatformAdapter.consumePendingNotificationTap();
    if (pending != null && pending.isNotEmpty) {
      _dispatchTap(pending);
    }
  }

  Future<void> requestPermission() async {
    if (_permissionRequested) return;
    _permissionRequested = true;
    await MobilePlatformAdapter.requestNotificationPermission();
  }

  Future<void> _nativeTap(String? payload) async {
    if (payload == null || payload.isEmpty) return;
    _dispatchTap(payload);
  }

  void _dispatchTap(String payload) {
    final now = DateTime.now();
    if (_lastTap == payload &&
        _lastTapAt != null &&
        now.difference(_lastTapAt!) < const Duration(seconds: 1)) {
      return;
    }
    _lastTap = payload;
    _lastTapAt = now;
    final handler = _onTap;
    if (handler == null) {
      _pendingTap = payload;
      return;
    }
    handler(payload);
  }

  void _onMessage(Map<String, dynamic> event) {
    if (_lifecycle == AppLifecycleState.resumed) return;
    final rawId = (event['id'] as num?)?.toInt();
    final id =
        rawId ?? DateTime.now().millisecondsSinceEpoch.remainder(0x7FFFFFFF);
    final title = event['title']?.toString().trim() ?? '';
    final content = event['content']?.toString().trim() ?? '';
    unawaited(
      MobilePlatformAdapter.showNotification(
        id: id,
        title: title.isEmpty ? '智慧教育新消息' : title,
        body: content.isEmpty ? '你有一条新的站内消息' : content,
        payload: '${event['bizType'] ?? ''}:${event['bizId'] ?? ''}',
      ),
    );
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    _lifecycle = state;
  }

  Future<void> dispose() async {
    WidgetsBinding.instance.removeObserver(this);
    await _subscription?.cancel();
    _subscription = null;
    _initialized = false;
    // 一并重置权限请求标记：否则登出后再登录时 requestPermission()
    // 会因"已请求过"直接返回，不再触发 initialize()，通知永久失效。
    _permissionRequested = false;
  }
}
