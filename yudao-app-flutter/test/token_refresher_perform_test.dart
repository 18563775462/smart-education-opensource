import 'package:flutter_test/flutter_test.dart';
import 'package:yudao_smart_education_app/core/models/auth_models.dart';
import 'package:yudao_smart_education_app/core/network/token_refresher.dart';
import 'package:yudao_smart_education_app/core/storage/session_storage.dart';

/// `TokenRefresher.performRefresh` 的防御性快照逻辑测试。
///
/// 该逻辑的目的：若在 refresh 请求飞行期间已有其他路径写入了更新的
/// accessToken（例如用户重新登录），则放弃用较旧的结果覆盖。
class _FakeStorage extends SessionStorage {
  _FakeStorage({
    this.token,
    this.refresh,
    this.tenant,
  });

  String? token;
  String? refresh;
  int? tenant;
  int saveCount = 0;

  @override
  Future<String?> get accessToken async => token;

  @override
  Future<String?> get refreshToken async => refresh;

  @override
  Future<int?> get tenantId async => tenant;

  @override
  Future<void> saveToken(AuthToken value, int tenantId) async {
    saveCount++;
    token = value.accessToken;
    refresh = value.refreshToken;
    tenant = tenantId;
  }
}

/// 与后端 `/system/auth/refresh-token` 返回体一致的最小载荷。
Map<String, dynamic> _payload(String access) => <String, dynamic>{
  'userId': 1,
  'accessToken': access,
  'refreshToken': 'refresh-$access',
  'expiresTime': DateTime.now()
      .add(const Duration(hours: 1))
      .millisecondsSinceEpoch
      .toString(),
};

void main() {
  group('TokenRefresher.performRefresh', () {
    test('正常路径：快照未变，保存新令牌', () async {
      final storage = _FakeStorage(
        token: 'old',
        refresh: 'r',
        tenant: 1,
      );

      final ok = await TokenRefresher.performRefresh(
        storage: storage,
        send: (refreshToken, tenantId) async => _payload('new'),
      );

      expect(ok, isTrue);
      expect(storage.saveCount, 1);
      expect(storage.token, 'new');
    });

    test('快照变化：已有更新的令牌，放弃覆盖', () async {
      final storage = _FakeStorage(
        token: 'old',
        refresh: 'r',
        tenant: 1,
      );

      final ok = await TokenRefresher.performRefresh(
        storage: storage,
        send: (refreshToken, tenantId) async {
          // 模拟请求飞行期间用户重新登录，写入了更新的令牌。
          storage.token = 'newer-from-login';
          return _payload('stale-refresh-result');
        },
      );

      expect(ok, isTrue, reason: '应返回成功，让调用方用当前 storage 里的新令牌重试');
      expect(storage.saveCount, 0, reason: '不应覆盖更新的令牌');
      expect(storage.token, 'newer-from-login');
    });

    test('缺少 refreshToken 或 tenantId 时返回 false', () async {
      final noRefresh = _FakeStorage(token: 'a', refresh: null, tenant: 1);
      expect(
        await TokenRefresher.performRefresh(
          storage: noRefresh,
          send: (_, _) async => _payload('x'),
        ),
        isFalse,
      );

      final noTenant = _FakeStorage(token: 'a', refresh: 'r', tenant: null);
      expect(
        await TokenRefresher.performRefresh(
          storage: noTenant,
          send: (_, _) async => _payload('x'),
        ),
        isFalse,
      );
    });

    test('快照为 null 且刷新后仍为 null 时正常保存', () async {
      final storage = _FakeStorage(token: null, refresh: 'r', tenant: 1);

      final ok = await TokenRefresher.performRefresh(
        storage: storage,
        send: (refreshToken, tenantId) async => _payload('fresh'),
      );

      expect(ok, isTrue);
      expect(storage.saveCount, 1);
      expect(storage.token, 'fresh');
    });

    test('载荷字段缺失时不再抛异常（P1-14 后行为变更）', () async {
      // P1-14 把 AuthToken.fromJson 改为安全取值：字段缺失时得到空串/0，
      // 不再抛 TypeError。这避免了"后端少发一个字段就整条刷新链路崩溃"。
      final storage = _FakeStorage(token: 'a', refresh: 'r', tenant: 1);
      final ok = await TokenRefresher.performRefresh(
        storage: storage,
        send: (_, _) async => <String, dynamic>{'bad': 'payload'},
      );
      expect(ok, isTrue, reason: '解析不应抛异常，应正常写回');
      expect(storage.token, '', reason: '缺失字段应降级为空串');
    });
  });
}
