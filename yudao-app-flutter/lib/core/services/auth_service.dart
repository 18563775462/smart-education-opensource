import 'dart:async';
import 'dart:convert';

import 'package:yudao_smart_education_app/core/models/auth_models.dart';
import 'package:yudao_smart_education_app/core/models/user.dart';
import 'package:yudao_smart_education_app/core/network/api_client.dart';
import 'package:yudao_smart_education_app/core/network/api_exception.dart';
import 'package:yudao_smart_education_app/core/network/byte_lru_cache.dart';
import 'package:yudao_smart_education_app/core/services/agent_v2_session_manager.dart';
import 'package:yudao_smart_education_app/core/services/mobile_message_realtime_manager.dart';
import 'package:yudao_smart_education_app/core/services/mobile_notification_service.dart';
import 'package:yudao_smart_education_app/core/storage/session_storage.dart';
import 'package:yudao_smart_education_app/core/utils/json_safe.dart';

class AuthService {
  factory AuthService({SessionStorage? storage, ApiClient? apiClient}) {
    final resolvedStorage = storage ?? SessionStorage();
    return AuthService._(
      resolvedStorage,
      apiClient ?? ApiClient(storage: resolvedStorage),
    );
  }

  AuthService._(this._storage, this._api);

  final SessionStorage _storage;
  final ApiClient _api;

  Future<List<TenantOption>> getTenants() async {
    final data = await _api.get(
      '/system/tenant/simple-list',
      authenticated: false,
    );
    if (data is! List) {
      throw const ApiException('学校列表响应格式错误');
    }
    return data
        .map(
          // 单个租户数据异常时跳过，不影响其它租户可选。
          (item) => TenantOption.fromJson(jsonAsMap(item)),
        )
        .where((item) => item.id > 0 && item.name.isNotEmpty)
        .toList(growable: false);
  }

  Future<User> login({
    required int tenantId,
    required String username,
    required String password,
    String? captchaVerification,
  }) async {
    try {
      final data = await _api.post(
        '/system/auth/login',
        authenticated: false,
        tenantId: tenantId,
        body: <String, dynamic>{
          'username': username,
          'password': password,
          'captchaVerification': ?captchaVerification,
        },
      );
      // 无守卫硬转型：登录返回非 Map 会抛异常且提示不明确。
      final token = AuthToken.fromJson(jsonAsMap(data));
      await _storage.saveToken(token, tenantId);
      return await _loadServerSession(tenantId);
    } catch (_) {
      await _storage.clear();
      rethrow;
    }
  }

  Future<User?> restoreSession({
    bool allowRetryOnTransient = false,
    bool Function()? stillCurrent,
  }) async {
    try {
      final cached = await _storage.readSession();
      final tenantId = await _storage.tenantId;
      final token = await _storage.accessToken;
      if (cached == null || tenantId == null || token == null) return null;
      return await _loadServerSession(tenantId, stillCurrent: stillCurrent);
    } on ApiException catch (error) {
      if (error.isUnauthorized && (stillCurrent?.call() ?? true)) {
        await _storage.clear();
      }
      if (!error.isUnauthorized && allowRetryOnTransient) rethrow;
      return null;
    } on Object {
      if (allowRetryOnTransient) rethrow;
      // 模拟器未签名或系统钥匙串暂不可用时，不能让启动页阻断进入登录页。
      return null;
    }
  }

  Future<User> _loadServerSession(
    int tenantId, {
    bool Function()? stillCurrent,
  }) async {
    // The portal remains independent of the model and Agent gateway.
    final results = await Future.wait([
      _api.get('/system/auth/get-permission-info'),
      _api.get('/education/mobile/me/identity'),
    ]);
    final permissionData = results[0];
    final identityData = results[1];
    if (permissionData is! Map) {
      throw const ApiException('未获取到登录用户信息');
    }
    final permissionInfo = PermissionInfo.fromJson(
      Map<String, dynamic>.from(permissionData),
    );

    // 门户登录只依赖教育模块。Agent V2 是可选能力，模型、网关或 AI
    // 模块不可用时也不应影响学生、家长和教师进入日常业务页面。
    final identity = AgentIdentity.fromJson(jsonAsMap(identityData));

    final profile = permissionInfo.user;
    final user = User(
      id: profile['id'].toString(),
      name: (profile['nickname'] ?? profile['username'] ?? '用户').toString(),
      username: (profile['username'] ?? '').toString(),
      role: resolveServerRole(
        permissionInfo: permissionInfo,
        identity: identity,
      ),
      tenantId: tenantId,
      roles: permissionInfo.roles,
      permissions: permissionInfo.permissions,
      photoUrl: profile['avatar']?.toString(),
      studentId: identity.studentId,
      guardianId: identity.guardianId,
      childStudentIds: identity.childStudentIds,
      agentCode: identity.agentCode,
      allowedTools: identity.allowedTools,
      multimodalEnabled: identity.multimodalEnabled,
    );
    if (stillCurrent?.call() == false) return user;
    await _storage.saveSession(user);
    if (stillCurrent?.call() == false) return user;
    // 会话建立后绑定受保护媒体缓存归属；归属变化会自动清空旧缓存，
    // 避免同一进程内切换账号后读到上一位用户的图片。
    setProtectedMediaOwner('${user.tenantId}.${user.id}');
    unawaited(MobileMessageRealtimeManager.instance.connect());
    // 每次登录都确保通知服务处于初始化状态：
    // 登出时 dispose() 会把 _initialized 置 false，若这里只 requestPermission()
    // （其内部有"已请求过就跳过"的短路），则同一进程内"登出→再登录"后
    // 通知服务不再订阅 WS 事件，后台通知静默失效直到重启应用。
    unawaited(
      MobileNotificationService.instance.ensureInitialized().then(
        (_) => MobileNotificationService.instance.requestPermission(),
      ),
    );
    return user;
  }

  Future<void> logout() async {
    try {
      await _api.post('/system/auth/logout');
    } on Object {
      // 本地登出不应被网络错误阻断。
    } finally {
      await AgentV2SessionManager.instance.closeAll();
      // 通知服务持有 WS 订阅与生命周期观察者，登出时必须一并释放，
      // 否则会继续为已登出的账号弹通知（原 dispose() 全项目 0 处调用）。
      await MobileNotificationService.instance.dispose();
      await MobileMessageRealtimeManager.instance.disconnect();
      await _storage.clear();
      // 受保护媒体（树洞图片、作业附件等）属于敏感数据，
      // 必须在退出登录时清空，否则换账号后会命中上一位用户的缓存。
      setProtectedMediaOwner('');
    }
  }

  Future<String?> getToken() => _storage.accessToken;

  Future<String?> getUserData() async {
    final user = await _storage.readSession();
    return user == null ? null : jsonEncode(user.toJson());
  }
}
