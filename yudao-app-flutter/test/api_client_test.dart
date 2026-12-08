import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:yudao_smart_education_app/core/network/api_client.dart';
import 'package:yudao_smart_education_app/core/network/api_exception.dart';

void main() {
  test('解包芋道 CommonResult 并传递租户头', () async {
    final httpClient = MockClient((request) async {
      expect(request.url.toString(), 'https://school.test/admin-api/ping');
      expect(request.headers['tenant-id'], '9');
      expect(request.headers.containsKey('authorization'), isFalse);
      return http.Response(
        '{"code":0,"data":{"ready":true},"msg":""}',
        200,
        headers: <String, String>{'content-type': 'application/json'},
      );
    });
    final client = ApiClient(
      httpClient: httpClient,
      baseUrl: 'https://school.test/admin-api',
    );

    final data = await client.get('/ping', authenticated: false, tenantId: 9);

    expect(data, <String, dynamic>{'ready': true});
  });

  test('业务错误保留后端错误码和文案', () async {
    final client = ApiClient(
      httpClient: MockClient(
        (_) async => http.Response.bytes(
          utf8.encode('{"code":400,"data":null,"msg":"无权访问该学生"}'),
          200,
          headers: <String, String>{
            'content-type': 'application/json; charset=utf-8',
          },
        ),
      ),
      baseUrl: 'https://school.test/admin-api',
    );

    expect(
      () => client.get('/denied', authenticated: false, tenantId: 9),
      throwsA(
        isA<ApiException>()
            .having((error) => error.code, 'code', 400)
            .having((error) => error.message, 'message', '无权访问该学生'),
      ),
    );
  });

  test('受保护附件下载不会把 HTTP 200 的越权错误当成文件', () async {
    final client = ApiClient(
      httpClient: MockClient(
        (_) async => http.Response.bytes(
          utf8.encode('{"code":1060000010,"data":null,"msg":"无权访问目标班级"}'),
          200,
          headers: <String, String>{'content-type': 'application/json'},
        ),
      ),
      baseUrl: 'https://school.test/admin-api',
    );

    expect(
      () => client.downloadBytes(
        '/education/mobile/file/2177/download',
        authenticated: false,
        tenantId: 9,
      ),
      throwsA(
        isA<ApiException>().having(
          (error) => error.message,
          'message',
          '无权访问目标班级',
        ),
      ),
    );
  });

  test('拒绝非相对后端路径，避免令牌被发送到外部域名', () {
    final client = ApiClient(
      httpClient: MockClient((_) async => http.Response('{}', 200)),
      baseUrl: 'https://school.test/admin-api',
    );

    expect(
      () => client.get(
        'https://attacker.test/collect',
        authenticated: false,
        tenantId: 9,
      ),
      throwsArgumentError,
    );
  });
}
