import 'package:flutter_test/flutter_test.dart';
import 'package:yudao_smart_education_app/core/session/auth_session_events.dart';

void main() {
  test('登录过期事件会广播，且短时间内并发只发一次', () async {
    final events = AuthSessionEvents.instance;
    final received = <void>[];
    final subscription = events.onExpired.listen(received.add);
    addTearDown(subscription.cancel);

    events.notifyExpired();
    events.notifyExpired();
    events.notifyExpired();
    await Future<void>.delayed(Duration.zero);

    expect(received.length, 1);
  });
}
