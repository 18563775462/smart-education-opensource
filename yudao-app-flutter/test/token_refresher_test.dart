import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:yudao_smart_education_app/core/network/token_refresher.dart';

/// 令牌刷新去重测试。
///
/// 背景：项目有 9 处独立 `ApiClient()` 实例化，原先的去重锁是实例级的。
/// 并发 401 时多个实例会各自 refresh，而后端刷新会删除旧 accessToken，
/// 导致互相删掉刚拿到的令牌 → 用户被无故登出。
/// `TokenRefresher` 把去重提升到进程级，本文件验证该语义。
void main() {
  setUp(() => TokenRefresher.instance.resetForTest());
  tearDown(() => TokenRefresher.instance.resetForTest());

  group('TokenRefresher 并发去重', () {
    test('并发调用只执行一次 perform', () async {
      var calls = 0;
      final completer = Completer<bool>();

      Future<bool> perform() {
        calls++;
        return completer.future;
      }

      // 同时发起 5 次刷新
      final futures = List<Future<bool>>.generate(
        5,
        (_) => TokenRefresher.instance.refresh(perform),
      );

      expect(calls, 1, reason: '并发刷新应只真正执行一次');

      completer.complete(true);
      final results = await Future.wait(futures);

      expect(results, everyElement(isTrue));
      expect(calls, 1, reason: '所有调用方应共享同一个结果');
    });

    test('刷新完成后可再次刷新', () async {
      var calls = 0;

      Future<bool> perform() async {
        calls++;
        return true;
      }

      expect(await TokenRefresher.instance.refresh(perform), isTrue);
      expect(await TokenRefresher.instance.refresh(perform), isTrue);
      expect(calls, 2, reason: '串行调用应各自执行');
    });

    test('刷新失败后锁会释放，允许重试', () async {
      var calls = 0;

      Future<bool> perform() async {
        calls++;
        return calls > 1; // 第一次失败，第二次成功
      }

      expect(await TokenRefresher.instance.refresh(perform), isFalse);
      expect(TokenRefresher.instance.isRefreshing, isFalse);
      expect(await TokenRefresher.instance.refresh(perform), isTrue);
      expect(calls, 2);
    });

    test('perform 抛异常时锁也会释放', () async {
      var calls = 0;

      Future<bool> perform() async {
        calls++;
        if (calls == 1) throw StateError('boom');
        return true;
      }

      await expectLater(
        TokenRefresher.instance.refresh(perform),
        throwsA(isA<StateError>()),
      );
      expect(
        TokenRefresher.instance.isRefreshing,
        isFalse,
        reason: '异常后必须释放锁，否则后续刷新会被永久卡住',
      );
      expect(await TokenRefresher.instance.refresh(perform), isTrue);
    });

    test('isRefreshing 在飞行期间为 true', () async {
      final completer = Completer<bool>();
      final future = TokenRefresher.instance.refresh(() => completer.future);

      expect(TokenRefresher.instance.isRefreshing, isTrue);
      completer.complete(true);
      await future;
      expect(TokenRefresher.instance.isRefreshing, isFalse);
    });
  });
}
