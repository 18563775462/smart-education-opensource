import 'package:flutter_test/flutter_test.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'package:yudao_smart_education_app/core/services/offline_draft_store.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  test('草稿按用户与业务编号隔离并可删除', () async {
    SharedPreferences.setMockInitialValues(<String, Object>{});
    final store = OfflineDraftStore(ownerKey: () async => '7.1');

    await store.write('homework', '10', <String, dynamic>{
      'content': '我的解答',
      'answers': <String, dynamic>{'1': 'A'},
    });

    final restored = await store.read('homework', '10');
    expect(restored?['content'], '我的解答');
    expect((restored?['answers'] as Map?)?['1'], 'A');
    expect(await store.read('homework', '11'), isNull);

    await store.remove('homework', '10');
    expect(await store.read('homework', '10'), isNull);
  });
}
