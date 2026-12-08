import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:yudao_smart_education_app/core/network/api_client.dart';
import 'package:yudao_smart_education_app/core/network/api_exception.dart';
import 'package:yudao_smart_education_app/core/session/auth_session_events.dart';
import 'package:yudao_smart_education_app/core/storage/session_storage.dart';

/// 只覆盖网络层用到的几个读写，避免测试依赖 Keychain / Keystore。
class _FakeSessionStorage extends SessionStorage {
  _FakeSessionStorage({this.access, this.refresh, this.tenant});

  String? access;
  String? refresh;
  int? tenant;
  bool cleared = false;

  @override
  Future<String?> get accessToken async => access;

  @override
  Future<String?> get refreshToken async => refresh;

  @override
  Future<int?> get tenantId async => tenant;

  @override
  Future<void> clear() async {
    cleared = true;
    access = null;
    refresh = null;
    tenant = null;
  }
}

void main() {
  test('refresh 也失败时清空会话并广播登录过期', () async {
    final storage = _FakeSessionStorage(
      access: 'expired-token',
      refresh: 'expired-refresh',
      tenant: 1,
    );
    final httpClient = MockClient((request) async {
      if (request.url.path.endsWith('/system/auth/refresh-token')) {
        return http.Response(
          jsonEncode(<String, dynamic>{'code': 401, 'msg': '刷新凭证已失效'}),
          200,
          headers: <String, String>{'content-type': 'application/json'},
        );
      }
      return http.Response(
        jsonEncode(<String, dynamic>{'code': 401, 'msg': '账号未登录'}),
        401,
        headers: <String, String>{'content-type': 'application/json'},
      );
    });

    final expired = <void>[];
    final subscription = AuthSessionEvents.instance.onExpired.listen(
      expired.add,
    );
    addTearDown(subscription.cancel);

    final client = ApiClient(
      storage: storage,
      httpClient: httpClient,
      baseUrl: 'https://school.test/admin-api',
    );

    await expectLater(
      client.get('/education/mobile/me/profile'),
      throwsA(isA<ApiException>()),
    );
    await Future<void>.delayed(Duration.zero);

    expect(storage.cleared, isTrue, reason: '刷新失败后必须清空本地会话');
    expect(expired, hasLength(1), reason: '应广播一次登录过期事件');
  });
}
