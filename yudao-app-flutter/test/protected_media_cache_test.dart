import 'dart:typed_data';

import 'package:flutter_test/flutter_test.dart';
import 'package:yudao_smart_education_app/core/network/api_client.dart';
import 'package:yudao_smart_education_app/core/network/byte_lru_cache.dart';
import 'package:yudao_smart_education_app/core/services/student_wellbeing_service.dart';

class _CountingApiClient extends ApiClient {
  _CountingApiClient() : super(baseUrl: 'https://school.test/admin-api');

  int calls = 0;

  @override
  Future<Uint8List> downloadBytes(
    String path, {
    Map<String, dynamic>? query,
    bool authenticated = true,
    int? tenantId,
    bool retryAfterRefresh = true,
  }) async {
    calls += 1;
    return Uint8List.fromList(<int>[1, 2, 3, calls]);
  }
}

void main() {
  setUp(protectedMediaCache.clear);
  tearDown(protectedMediaCache.clear);

  test('同一张受保护图片只下载一次', () async {
    final api = _CountingApiClient();
    final service = StudentWellbeingService(apiClient: api);

    final first = await service.treeholeMediaBytes(9);
    final second = await service.treeholeMediaBytes(9);

    expect(api.calls, 1);
    expect(identical(first, second), isTrue);
    expect(protectedMediaCache.length, 1);
  });

  test('数量超限时淘汰最久未使用的条目', () {
    final cache = ByteLruCache(maxEntries: 2, maxBytes: 1024);
    cache.put('a', Uint8List.fromList(<int>[1]));
    cache.put('b', Uint8List.fromList(<int>[2]));
    cache.get('a'); // a 变成最近使用
    cache.put('c', Uint8List.fromList(<int>[3]));

    expect(cache.get('b'), isNull, reason: 'b 最久未使用，应被淘汰');
    expect(cache.get('a'), isNotNull);
    expect(cache.get('c'), isNotNull);
  });

  test('总字节超限时按插入顺序淘汰', () {
    final cache = ByteLruCache(maxEntries: 10, maxBytes: 10);
    cache.put('a', Uint8List(6));
    cache.put('b', Uint8List(6));

    expect(cache.get('a'), isNull);
    expect(cache.get('b'), isNotNull);
    expect(cache.byteSize, 6);
  });

  test('单条超过上限时不写入，避免挤占全部预算', () {
    final cache = ByteLruCache(maxEntries: 10, maxBytes: 8);
    cache.put('big', Uint8List(9));

    expect(cache.get('big'), isNull);
    expect(cache.length, 0);
  });
}
