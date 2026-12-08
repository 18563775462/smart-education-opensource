import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:yudao_smart_education_app/core/network/api_exception.dart';
import 'package:yudao_smart_education_app/core/services/captcha_service.dart';

void main() {
  test('captcha encryption matches aj-captcha AES/ECB/PKCS5', () async {
    final requests = <http.Request>[];
    final service = CaptchaService(
      client: MockClient((request) async {
        requests.add(request);
        return http.Response(
          jsonEncode(<String, dynamic>{'repCode': '0000'}),
          200,
          headers: <String, String>{'content-type': 'application/json'},
        );
      }),
    );
    const challenge = BlockPuzzleCaptcha(
      token: '3a12745b9be7492eac322885ee57d80c',
      secretKey: 'byCkjrrhRT39KQpx',
      originalImageBase64: 'a',
      jigsawImageBase64: 'a',
    );

    final verification = await service.verify(challenge, 214 / 263);

    final body = jsonDecode(requests.single.body) as Map<String, dynamic>;
    expect(body['token'], challenge.token);
    expect(body['pointJson'], 'uBTVuLpJ6hwfvRses6btLg==');
    expect(
      verification,
      'hDs5QIRUq/0WdMHj70dU6+IAHYDLquoRo19Kxb3s2rjXwbxQGNOffhBnqboJmVIXMIzFhkPNF92zZhFm8k0ITg==',
    );
  });

  test('captcha check failure surfaces server message', () async {
    final service = CaptchaService(
      client: MockClient(
        (request) async => http.Response.bytes(
          utf8.encode(
            jsonEncode(<String, dynamic>{
              'repCode': '0001',
              'repMsg': '验证码坐标错误',
            }),
          ),
          200,
          headers: <String, String>{
            'content-type': 'application/json; charset=utf-8',
          },
        ),
      ),
    );
    const challenge = BlockPuzzleCaptcha(
      token: 't',
      secretKey: '0123456789abcdef',
      originalImageBase64: 'a',
      jigsawImageBase64: 'a',
    );

    await expectLater(
      service.verify(challenge, 0.5),
      throwsA(isA<ApiException>()),
    );
  });
}
