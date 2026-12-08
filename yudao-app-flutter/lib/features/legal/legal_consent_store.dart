import 'package:shared_preferences/shared_preferences.dart';

import 'legal_documents.dart';

/// 记录用户对隐私政策与用户协议的同意状态。
///
/// 每次协议版本变化（[legalVersion]）都会要求重新同意，符合《个人信息保护法》
/// 对“处理目的、方式、种类变更需重新取得同意”的要求。
class LegalConsentStore {
  LegalConsentStore._();

  static final LegalConsentStore instance = LegalConsentStore._();

  static const String _versionKey = 'legal.consent.version';
  static const String _acceptedAtKey = 'legal.consent.acceptedAt';

  String? _acceptedVersion;
  DateTime? _acceptedAt;

  String? get acceptedVersion => _acceptedVersion;

  DateTime? get acceptedAt => _acceptedAt;

  bool get accepted => _acceptedVersion == legalVersion;

  Future<void> load() async {
    final prefs = await SharedPreferences.getInstance();
    _acceptedVersion = prefs.getString(_versionKey);
    final millis = prefs.getInt(_acceptedAtKey);
    _acceptedAt = millis == null
        ? null
        : DateTime.fromMillisecondsSinceEpoch(millis);
  }

  Future<void> accept() async {
    _acceptedVersion = legalVersion;
    _acceptedAt = DateTime.now();
    final prefs = await SharedPreferences.getInstance();
    await prefs.setString(_versionKey, legalVersion);
    await prefs.setInt(_acceptedAtKey, _acceptedAt!.millisecondsSinceEpoch);
  }

  /// 仅供测试与账号注销场景使用。
  Future<void> reset() async {
    _acceptedVersion = null;
    _acceptedAt = null;
    final prefs = await SharedPreferences.getInstance();
    await prefs.remove(_versionKey);
    await prefs.remove(_acceptedAtKey);
  }
}
