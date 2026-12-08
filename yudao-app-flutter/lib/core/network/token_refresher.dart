import 'dart:async';

import 'package:yudao_smart_education_app/core/models/auth_models.dart';
import 'package:yudao_smart_education_app/core/network/api_exception.dart';
import 'package:yudao_smart_education_app/core/storage/session_storage.dart';
import 'package:yudao_smart_education_app/core/utils/json_safe.dart';

/// 全局唯一的令牌刷新协调器。
///
/// 背景：原先 `ApiClient` 用实例字段 `_refreshOperation` 做去重，但项目里有
/// 9 处独立 `ApiClient()` 实例化，锁只在单个实例内有效。当同一屏的多个
/// Service 并发遇到 401 时，会各自发起一次 refresh；而后端
/// `refreshAccessToken` 会删除该 refreshToken 名下所有旧 accessToken
/// （`OAuth2TokenServiceImpl` 的"移除相关的访问令牌"），于是后一次刷新会
/// 把前一次刚拿到的 token 删掉，最后写入 storage 的可能是已失效的 token，
/// 下一次请求即 401 → 清空会话 → 用户被无故踢回登录页。
///
/// 本类把去重提升到进程级：无论多少 ApiClient 实例，同一时刻只会有一次
/// refresh 在飞行，其余调用复用同一个 Future。
class TokenRefresher {
  TokenRefresher._();

  /// 进程级单例。
  static final TokenRefresher instance = TokenRefresher._();

  /// 正在进行的刷新。非 null 时所有调用方共享同一个结果。
  Future<bool>? _running;

  /// 是否正在刷新，便于测试与诊断。
  bool get isRefreshing => _running != null;

  /// 仅用于测试：重置内部状态。
  void resetForTest() {
    _running = null;
  }

  /// 执行（或复用）一次令牌刷新。
  ///
  /// [perform] 由调用方提供实际刷新逻辑，返回是否成功。并发调用时只有
  /// 第一个 [perform] 会真正执行，其余等待同一个 Future。
  Future<bool> refresh(Future<bool> Function() perform) {
    final running = _running;
    if (running != null) return running;
    final operation = perform();
    _running = operation;
    return operation.whenComplete(() => _running = null);
  }

  /// 用给定凭据向后端换取新令牌并写回 storage。
  ///
  /// 抽成静态方法是为了让 [ApiClient] 在 refresh 请求本身失败（如网络错误）
  /// 时也能统一处理，避免刷新逻辑散落在多处。
  static Future<bool> performRefresh({
    required SessionStorage storage,
    required Future<dynamic> Function(String refreshToken, int tenantId) send,
  }) async {
    final refreshToken = await storage.refreshToken;
    final tenantId = await storage.tenantId;
    if (refreshToken == null || tenantId == null) return false;
    // 防御性快照：并发场景下 storage 里的 refreshToken 可能已被其他路径更新。
    final tokenBefore = await storage.accessToken;
    try {
      final data = await send(refreshToken, tenantId);
      // 无守卫硬转型：刷新接口返回非 Map 时会让整个刷新流程抛异常，
      // 而刷新失败会导致用户被强制登出。
      final refreshed = AuthToken.fromJson(jsonAsMap(data));
      // 若在我们请求期间已有其他路径写入了更新的 accessToken，放弃覆盖，
      // 避免用较旧的结果覆盖较新的令牌。
      final tokenNow = await storage.accessToken;
      if (tokenNow != null && tokenNow != tokenBefore) {
        return true;
      }
      await storage.saveToken(refreshed, tenantId);
      return true;
    } on ApiException {
      return false;
    }
  }
}
