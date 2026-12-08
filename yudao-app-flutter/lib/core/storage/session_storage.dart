import 'dart:convert';

import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'package:flutter_secure_storage/flutter_secure_storage.dart';
import 'package:yudao_smart_education_app/core/models/auth_models.dart';
import 'package:yudao_smart_education_app/core/models/user.dart';

class SessionStorage {
  SessionStorage({FlutterSecureStorage? storage})
    : _storage = storage ?? const FlutterSecureStorage();

  static const _accessTokenKey = 'auth.accessToken';
  static const _refreshTokenKey = 'auth.refreshToken';
  static const _expiresTimeKey = 'auth.expiresTime';
  static const _tenantIdKey = 'auth.tenantId';
  static const _sessionKey = 'auth.session';

  /// iOS 未签名模拟器没有 Keychain entitlement。仅在这种已知限制下使用内存
  /// 兜底，让调试登录可以继续；正常签名构建仍使用系统安全存储。
  static final Map<String, String> _memoryFallback = <String, String>{};

  final FlutterSecureStorage _storage;
  final Map<String, Future<void>> _agentWrites = {};

  /// 令牌类字段的内存缓存。
  ///
  /// `flutter_secure_storage` 每次 read 都是一次跨平台通道往返。原先每个
  /// 鉴权请求都要读 tenantId + accessToken 两次（且串行），在低端机上是
  /// 固定开销。这里缓存热路径字段，写/删时同步更新，保证与安全存储一致。
  /// 只缓存令牌与租户，不缓存会话体（体积大且变更少）。
  static final Map<String, String?> _cache = <String, String?>{};

  /// 仅用于测试：清空内存缓存。
  static void clearCacheForTest() => _cache.clear();

  bool _isMissingEntitlement(Object error) =>
      error is PlatformException && error.code == '-34018';

  /// 可缓存的键（热路径）。
  static const _cachedKeys = <String>{
    _accessTokenKey,
    _refreshTokenKey,
    _expiresTimeKey,
    _tenantIdKey,
  };

  Future<String?> _read(String key) async {
    if (_cachedKeys.contains(key) && _cache.containsKey(key)) {
      return _cache[key];
    }
    try {
      final value = await _storage.read(key: key);
      if (_cachedKeys.contains(key)) _cache[key] = value;
      return value;
    } on PlatformException catch (error) {
      if (!_isMissingEntitlement(error)) rethrow;
      if (kDebugMode) {
        debugPrint('Secure storage unavailable, using memory fallback: $key');
      }
      return _memoryFallback[key];
    }
  }

  Future<void> _write(String key, String? value) async {
    if (_cachedKeys.contains(key)) _cache[key] = value;
    if (value == null) {
      await _delete(key);
      return;
    }
    try {
      await _storage.write(key: key, value: value);
    } on PlatformException catch (error) {
      if (!_isMissingEntitlement(error)) rethrow;
      _memoryFallback[key] = value;
    }
  }

  Future<void> _delete(String key) async {
    if (_cachedKeys.contains(key)) _cache[key] = null;
    try {
      await _storage.delete(key: key);
    } on PlatformException catch (error) {
      if (!_isMissingEntitlement(error)) rethrow;
      _memoryFallback.remove(key);
    }
  }

  Future<String?> get accessToken => _read(_accessTokenKey);
  Future<String?> get refreshToken => _read(_refreshTokenKey);

  /// V2 SSE 一轮可能经历多次模型和工具调用，使用生命周期更稳定的刷新令牌。
  Future<String?> get streamToken async =>
      await refreshToken ?? await accessToken;

  Future<int?> get tenantId async {
    final value = await _read(_tenantIdKey);
    return value == null ? null : int.tryParse(value);
  }

  Future<void> saveToken(AuthToken token, int tenantId) async {
    await Future.wait(<Future<void>>[
      _write(_accessTokenKey, token.accessToken),
      _write(_refreshTokenKey, token.refreshToken),
      _write(_expiresTimeKey, token.expiresTime),
      _write(_tenantIdKey, tenantId.toString()),
    ]);
  }

  Future<void> saveSession(User user) =>
      _write(_sessionKey, jsonEncode(user.toJson()));

  Future<User?> readSession() async {
    final value = await _read(_sessionKey);
    if (value == null) return null;
    try {
      return User.fromJson(Map<String, dynamic>.from(jsonDecode(value) as Map));
    } on FormatException {
      return null;
    } on TypeError {
      return null;
    }
  }

  Future<String?> agentStorageKey(String kind, String contextKey) async {
    final user = await readSession();
    if (user == null) return null;
    final context = base64Url.encode(utf8.encode(contextKey));
    return 'agent.$kind.${user.tenantId}.${user.id}.${user.role.name}.$context';
  }

  Future<Map<String, dynamic>?> readAgentState(String key) async {
    final value = await _read(key);
    if (value == null) return null;
    try {
      final decoded = jsonDecode(value);
      return decoded is Map<String, dynamic> ? decoded : null;
    } on FormatException {
      return null;
    }
  }

  Future<void> saveAgentState(
    String key,
    Map<String, dynamic>? value, {
    String? expectedRequestId,
  }) async {
    final previous = _agentWrites[key] ?? Future<void>.value();
    final operation = previous.catchError((Object _) {}).then((_) async {
      if (expectedRequestId != null) {
        final state = await readAgentState(key);
        if (state?['requestId'] != expectedRequestId) return;
      }
      await _write(key, value == null ? null : jsonEncode(value));
    });
    _agentWrites[key] = operation;
    try {
      await operation;
    } finally {
      if (identical(_agentWrites[key], operation)) _agentWrites.remove(key);
    }
  }

  Future<void> clear() async {
    await Future.wait(<Future<void>>[
      _delete(_accessTokenKey),
      _delete(_refreshTokenKey),
      _delete(_expiresTimeKey),
      _delete(_tenantIdKey),
      _delete(_sessionKey),
    ]);
  }
}
