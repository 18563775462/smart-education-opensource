import 'dart:convert';

import 'package:shared_preferences/shared_preferences.dart';
import 'package:yudao_smart_education_app/core/storage/session_storage.dart';

/// 作业/练习本地草稿。按租户 + 用户 + 业务编号隔离，避免同一设备换账号后串数据。
class OfflineDraftStore {
  OfflineDraftStore({Future<String> Function()? ownerKey})
    : _ownerKey = ownerKey ?? _sessionOwnerKey;

  static const _prefix = 'offline.draft.';
  final Future<String> Function() _ownerKey;

  static Future<String> _sessionOwnerKey() async {
    final user = await SessionStorage().readSession();
    return '${user?.tenantId ?? 0}.${user?.id ?? 'anonymous'}';
  }

  Future<String> _key(String scope, String id) async =>
      '$_prefix${await _ownerKey()}.$scope.$id';

  Future<Map<String, dynamic>?> read(String scope, String id) async {
    final preferences = await SharedPreferences.getInstance();
    final raw = preferences.getString(await _key(scope, id));
    if (raw == null || raw.isEmpty) return null;
    try {
      final decoded = jsonDecode(raw);
      return decoded is Map ? Map<String, dynamic>.from(decoded) : null;
    } on FormatException {
      return null;
    }
  }

  Future<void> write(
    String scope,
    String id,
    Map<String, dynamic> value,
  ) async {
    final preferences = await SharedPreferences.getInstance();
    await preferences.setString(await _key(scope, id), jsonEncode(value));
  }

  Future<void> remove(String scope, String id) async {
    final preferences = await SharedPreferences.getInstance();
    await preferences.remove(await _key(scope, id));
  }
}
