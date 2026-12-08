library;

import 'package:flutter_test/flutter_test.dart';
import 'package:yudao_smart_education_app/core/utils/json_safe.dart';

/// P1-14 第三批替换的语义正确性测试。
///
/// 背景：本轮批量把 `(x['k'] as num).toInt()` 等硬转型替换为 `jsonAsInt`。
/// 批量替换的风险不在"编译不过"，而在**语义被悄悄改变**：
/// 例如把"成绩缺失"变成"0 分"，会污染平均分且不报错。
///
/// 本文件锁定三类容易出错的语义：
/// 1. 数值聚合前必须先用 `is num` 过滤，不能靠 `jsonAsDouble` 兜底
/// 2. `jsonAsInt` 的 fallback 选择要符合业务语义
/// 3. `is List` 守卫模式等价于安全取值
void main() {
  group('数值聚合必须先过滤再转换', () {
    test('未过滤时 jsonAsDouble 会把脏数据当 0 分（错误用法）', () {
      final scores = <Map<String, dynamic>>[
        <String, dynamic>{'score': 90},
        <String, dynamic>{'score': 'invalid'}, // 脏数据
        <String, dynamic>{'score': 80},
      ];
      // 错误：直接转换 → 脏数据变 0，平均分被拉低
      final wrongAvg =
          scores.map((e) => jsonAsDouble(e['score'])).reduce((a, b) => a + b) /
          scores.length;
      expect(wrongAvg, closeTo(56.67, 0.01), reason: '0+80+90 除以 3');

      // 正确：先过滤
      final valid = scores.where((e) => e['score'] is num).toList();
      final rightAvg =
          valid.map((e) => jsonAsDouble(e['score'])).reduce((a, b) => a + b) /
          valid.length;
      expect(rightAvg, closeTo(85.0, 0.01), reason: '只算 90 和 80');
    });

    test('空列表聚合返回 null 而非 0', () {
      final scores = <Map<String, dynamic>>[
        <String, dynamic>{'score': 'invalid'},
      ];
      final valid = scores.where((e) => e['score'] is num).toList();
      expect(valid, isEmpty);
      // 调用方应据此返回 null（不展示平均分）而非展示 0
      final average = valid.isEmpty
          ? null
          : valid.map((e) => jsonAsDouble(e['score'])).reduce((a, b) => a + b) /
                valid.length;
      expect(average, isNull);
    });

    test('absentFlag 为 true 的成绩应被排除', () {
      final scores = <Map<String, dynamic>>[
        <String, dynamic>{'score': 90, 'absentFlag': false},
        <String, dynamic>{'score': 0, 'absentFlag': true}, // 缺考
      ];
      final valid = scores.where((e) {
        return e['absentFlag'] != true && e['score'] is num;
      }).toList();
      expect(valid, hasLength(1), reason: '缺考不应计入平均分');
    });
  });

  group('fallback 选择要符合业务语义', () {
    test('questionCount 缺失默认 5（业务约定）', () {
      expect(jsonAsInt(null, fallback: 5), 5);
    });

    test('count 类字段缺失默认 0（无数据即无计数）', () {
      expect(jsonAsInt(null, fallback: 0), 0);
    });

    test('id 类字段缺失应保留 null 而非 0（0 是无效 ID）', () {
      expect(jsonAsIntOrNull(null), isNull);
      // 若用 jsonAsInt(..., fallback: 0) 会把"缺失"变成"ID 为 0"，
      // 后续按 id 查表会得到错误结果而非明确的"无此记录"。
    });

    test('deadline 类时间字段缺失必须保留 null（0 意味着 1970）', () {
      final missing = jsonAsIntOrNull(null);
      expect(missing, isNull);
      // 若降级为 0，DateTime.fromMillisecondsSinceEpoch(0) 是 1970，
      // 会让所有"是否过期"判断恒为 true。
    });
  });

  group('is List 守卫模式', () {
    test('守卫后转型等价于安全取值', () {
      final good = <dynamic>[1, 2, 3];
      final bad = 'not a list';

      List<dynamic> safeOf(Object? v) =>
          v is List ? v : const <dynamic>[];

      expect(safeOf(good), <dynamic>[1, 2, 3]);
      expect(safeOf(bad), isEmpty);
      expect(safeOf(null), isEmpty);
    });

    test('守卫后取 length 等价于安全计数', () {
      int countOf(Object? v) => v is List ? v.length : 0;
      expect(countOf(<dynamic>[1, 2]), 2);
      expect(countOf('x'), 0);
      expect(countOf(null), 0);
    });

    test('守卫后 whereType 过滤非 Map 元素', () {
      final raw = <dynamic>[
        <String, dynamic>{'a': 1},
        'bad',
        <String, dynamic>{'b': 2},
      ];
      final maps = raw.whereType<Map>();
      expect(maps, hasLength(2));
    });
  });

  group('批量替换的常见陷阱', () {
    test('jsonAsInt 对 bool 返回 0/1 会掩盖类型错误', () {
      // 若后端把 answered(bool) 误发到整型字段，jsonAsInt 会静默得到 1，
      // 业务上表现为"状态莫名变成某个合法值"，比崩溃更难定位。
      expect(jsonAsInt(true), 1);
      expect(jsonAsInt(false), 0);
      // 因此对语义敏感的整型字段，建议用 jsonAsIntOrNull 并显式处理 null。
    });

    test('jsonAsString 对 null 返回空串（不是 "null"）', () {
      // 这正是 P1-14 修 accessToken 时踩过的坑：
      // `.toString()` 在 null 上会得到字符串 "null"，进而发出 `Bearer null`。
      expect(jsonAsString(null), '');
      expect(jsonAsString(null), isNot('null'));
    });

    test('jsonAsDouble 拒绝 NaN/Infinity（避免污染图表）', () {
      expect(jsonAsDouble(double.nan), 0);
      expect(jsonAsDouble(double.infinity), 0);
      expect(jsonAsDoubleOrNull(double.nan), isNull);
    });
  });
}
