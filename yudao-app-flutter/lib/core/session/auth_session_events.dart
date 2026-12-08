import 'dart:async';

/// 登录态过期事件。
///
/// 网络层在 refresh token 也失效时广播，由 App 根节点统一清理路由并提示用户，
/// 避免停留在页面上反复报“登录状态已失效”。
class AuthSessionEvents {
  AuthSessionEvents._();

  static final AuthSessionEvents instance = AuthSessionEvents._();

  final StreamController<void> _expired = StreamController<void>.broadcast();
  DateTime? _lastEmitted;

  Stream<void> get onExpired => _expired.stream;

  /// 同一秒内多个并发请求可能同时 401，这里做一次去重。
  void notifyExpired() {
    final now = DateTime.now();
    final last = _lastEmitted;
    if (last != null && now.difference(last) < const Duration(seconds: 2)) {
      return;
    }
    _lastEmitted = now;
    _expired.add(null);
  }
}
