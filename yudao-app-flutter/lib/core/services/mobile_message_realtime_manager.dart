import 'dart:async';
import 'dart:convert';

import 'package:flutter/widgets.dart';
import 'package:web_socket_channel/web_socket_channel.dart';
import 'package:yudao_smart_education_app/core/storage/session_storage.dart';
import 'package:yudao_smart_education_app/utils/constants.dart';
import 'package:yudao_smart_education_app/core/utils/json_safe.dart';

/// 应用级站内消息连接。登录期间只维护一个连接，页面切换不会中断。
///
/// 重连采用指数退避（3s → 6s → 12s → 24s → 上限 60s），避免服务端故障时
/// 大量客户端每 3 秒同时重连造成雪崩。
/// 同时监听应用生命周期：切到后台时断开连接，回到前台时重连，
/// 避免在后台持续占用连接与耗电。
class MobileMessageRealtimeManager with WidgetsBindingObserver {
  MobileMessageRealtimeManager._();

  static final MobileMessageRealtimeManager instance =
      MobileMessageRealtimeManager._();

  final ValueNotifier<int> revision = ValueNotifier<int>(0);
  final StreamController<Map<String, dynamic>> _events =
      StreamController<Map<String, dynamic>>.broadcast();
  final _classroomChanges = StreamController<int>.broadcast();
  final SessionStorage _storage = SessionStorage();

  Stream<Map<String, dynamic>> get events => _events.stream;
  Stream<int> get classroomChanges => _classroomChanges.stream;

  /// 节流后的"数据已变更"信号，供列表页/仪表盘订阅。
  ///
  /// 直接用 [events] 时，每个 WS 消息都会触发一次全量刷新；消息风暴下
  /// 会出现 N 个页面各自连发 N 次 HTTP 请求。这里把窗口内的多次变更
  /// 合并为一次通知，订阅方只需响应 [refreshSignal]。
  Stream<void> get refreshSignal => _refreshSignal.stream;
  final StreamController<void> _refreshSignal = StreamController<void>.broadcast();

  /// 节流窗口：窗口内首次变更立即通知，其余合并到窗口结束时补发一次。
  static const Duration _refreshThrottleWindow = Duration(milliseconds: 500);
  Timer? _refreshThrottleTimer;
  bool _refreshPending = false;

  WebSocketChannel? _channel;
  StreamSubscription<dynamic>? _subscription;
  Timer? _reconnectTimer;
  bool _closedByUser = true;
  int _generation = 0;

  /// 连续重连失败次数，用于计算退避时长；连接成功后归零。
  int _reconnectAttempt = 0;

  /// 是否已注册生命周期观察者（幂等保护）。
  bool _observingLifecycle = false;

  /// 退避基数与上限。
  static const Duration _reconnectBase = Duration(seconds: 3);
  static const Duration _reconnectMax = Duration(seconds: 60);

  /// 计算第 [attempt] 次重连的等待时长：3s, 6s, 12s, 24s, 48s, 60s(封顶)。
  @visibleForTesting
  static Duration reconnectDelayFor(int attempt) {
    if (attempt <= 0) return _reconnectBase;
    final factor = 1 << (attempt.clamp(0, 5)); // 1,2,4,8,16,32
    final delay = _reconnectBase * factor;
    return delay > _reconnectMax ? _reconnectMax : delay;
  }

  Future<void> connect() async {
    final token = await _storage.accessToken;
    if (token == null || token.isEmpty) return;
    _closedByUser = false;
    _startObservingLifecycle();
    final currentGeneration = ++_generation;
    await _closeChannel();

    final apiUri = Uri.parse(ApiConstants.baseUrl);
    final basePath = apiUri.path.endsWith('/admin-api')
        ? apiUri.path.substring(0, apiUri.path.length - '/admin-api'.length)
        : '';
    final uri = apiUri.replace(
      scheme: apiUri.scheme == 'https' ? 'wss' : 'ws',
      path: '$basePath/infra/ws',
      queryParameters: <String, String>{'token': token},
    );

    try {
      final channel = WebSocketChannel.connect(uri);
      await channel.ready.timeout(const Duration(seconds: 8));
      if (_closedByUser || currentGeneration != _generation) {
        await channel.sink.close();
        return;
      }
      _channel = channel;
      // 连接成功：重置退避计数，下一次断线重新从 3s 起算。
      _reconnectAttempt = 0;
      _subscription = channel.stream.listen(
        _onData,
        onError: (_) => _scheduleReconnect(currentGeneration),
        onDone: () => _scheduleReconnect(currentGeneration),
        cancelOnError: true,
      );
    } on Object {
      _scheduleReconnect(currentGeneration);
    }
  }

  void _onData(dynamic raw) {
    try {
      final envelope = jsonAsMap(jsonDecode(raw.toString()));
      final type = envelope['type'];
      if (type != 'education-mobile-message' && type != 'edu-whiteboard-chat') {
        return;
      }
      final content = envelope['content'];
      final event = content is String
          ? jsonAsMap(jsonDecode(content))
          : jsonAsMap(content);
      if (type == 'edu-whiteboard-chat') {
        final sessionId = event['sessionId'];
        if (sessionId is num) _classroomChanges.add(sessionId.toInt());
        return;
      }
      if (!_events.isClosed) _events.add(event);
      revision.value++;
      _notifyRefreshThrottled();
    } on Object {
      // 忽略非本业务消息和格式异常，保持长连接可用。
    }
  }

  /// 节流地广播刷新信号。
  ///
  /// 首个事件立即通知（保证及时性），窗口内后续事件合并，
  /// 窗口结束时若有积压则补发一次，避免丢失最后一次变更。
  void _notifyRefreshThrottled() {
    if (_refreshThrottleTimer != null) {
      _refreshPending = true;
      return;
    }
    if (!_refreshSignal.isClosed) _refreshSignal.add(null);
    _refreshThrottleTimer = Timer(_refreshThrottleWindow, () {
      _refreshThrottleTimer = null;
      if (!_refreshPending) return;
      _refreshPending = false;
      if (!_refreshSignal.isClosed) _refreshSignal.add(null);
    });
  }

  void _scheduleReconnect(int failedGeneration) {
    if (_closedByUser || failedGeneration != _generation) return;
    _reconnectTimer?.cancel();
    final delay = reconnectDelayFor(_reconnectAttempt);
    _reconnectAttempt++;
    _reconnectTimer = Timer(delay, connect);
  }

  /// 注册应用生命周期观察者（幂等）。
  void _startObservingLifecycle() {
    if (_observingLifecycle) return;
    _observingLifecycle = true;
    WidgetsBinding.instance.addObserver(this);
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    switch (state) {
      case AppLifecycleState.paused:
      case AppLifecycleState.hidden:
        // 进入后台：断开连接并停止重连，避免后台耗电与无意义重试。
        _closedByUser = true;
        _generation++;
        _reconnectTimer?.cancel();
        _reconnectTimer = null;
        unawaited(_closeChannel());
      case AppLifecycleState.resumed:
        // 回到前台：若仍处于登录态则重连（connect 内部会校验 token）。
        if (_closedByUser) {
          unawaited(connect());
        }
      case AppLifecycleState.inactive:
      case AppLifecycleState.detached:
        break;
    }
  }

  Future<void> disconnect() async {
    _closedByUser = true;
    _generation++;
    _reconnectAttempt = 0;
    _reconnectTimer?.cancel();
    _reconnectTimer = null;
    _refreshThrottleTimer?.cancel();
    _refreshThrottleTimer = null;
    _refreshPending = false;
    if (_observingLifecycle) {
      _observingLifecycle = false;
      WidgetsBinding.instance.removeObserver(this);
    }
    await _closeChannel();
  }

  Future<void> _closeChannel() async {
    final subscription = _subscription;
    final channel = _channel;
    _subscription = null;
    _channel = null;
    await subscription?.cancel();
    await channel?.sink.close();
  }
}
