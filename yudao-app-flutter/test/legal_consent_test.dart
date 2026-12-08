import 'package:flutter_test/flutter_test.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'package:yudao_smart_education_app/features/legal/legal_consent_store.dart';
import 'package:yudao_smart_education_app/features/legal/legal_documents.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  setUp(() async {
    SharedPreferences.setMockInitialValues(<String, Object>{});
    await LegalConsentStore.instance.reset();
  });

  test('默认未同意', () async {
    await LegalConsentStore.instance.load();
    expect(LegalConsentStore.instance.accepted, isFalse);
    expect(LegalConsentStore.instance.acceptedAt, isNull);
  });

  test('登录时同意后记录版本与时间', () async {
    await LegalConsentStore.instance.accept();
    expect(LegalConsentStore.instance.accepted, isTrue);
    expect(LegalConsentStore.instance.acceptedAt, isNotNull);

    final reloaded = LegalConsentStore.instance;
    await reloaded.load();
    expect(reloaded.accepted, isTrue);
  });

  test('协议版本升级后需要重新勾选', () async {
    SharedPreferences.setMockInitialValues(<String, Object>{
      'legal.consent.version': 'v0.9',
      'legal.consent.acceptedAt': DateTime(2025).millisecondsSinceEpoch,
    });
    await LegalConsentStore.instance.load();
    expect(LegalConsentStore.instance.accepted, isFalse);
    expect(legalVersion, isNot('v0.9'));
  });
}
