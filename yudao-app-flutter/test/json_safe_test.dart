import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:yudao_smart_education_app/core/utils/json_safe.dart';

/// 安全 JSON 取值层测试。
///
/// 背景：项目里曾有 132 处硬转型（`as num` / `as String` / `as List`），
/// 后端字段缺失或类型变化时会抛 TypeError。在 `initState` 里同步转型会直接红屏。
/// 本文件验证取值函数对各类异常输入的处理。
void main() {
  group('jsonAsInt', () {
    test('正常整数', () {
      expect(jsonAsInt(42), 42);
      expect(jsonAsIntOrNull(42), 42);
    });

    test('浮点数截断', () {
      expect(jsonAsInt(42.9), 42);
      expect(jsonAsInt(-42.9), -42);
    });

    test('字符串数字', () {
      expect(jsonAsInt('42'), 42);
      expect(jsonAsInt(' 42 '), 42);
      expect(jsonAsInt('42.0'), 42);
      expect(jsonAsInt('42.9'), 42);
    });

    test('布尔转 0/1', () {
      expect(jsonAsInt(true), 1);
      expect(jsonAsInt(false), 0);
    });

    test('null 与非法值返回 fallback', () {
      expect(jsonAsInt(null), 0);
      expect(jsonAsInt(null, fallback: -1), -1);
      expect(jsonAsInt('abc'), 0);
      expect(jsonAsInt('abc', fallback: 7), 7);
      expect(jsonAsInt(<String, dynamic>{}), 0);
      expect(jsonAsIntOrNull(null), isNull);
      expect(jsonAsIntOrNull('abc'), isNull);
    });

    test('空串', () {
      expect(jsonAsInt(''), 0);
      expect(jsonAsIntOrNull(''), isNull);
      expect(jsonAsInt('   '), 0);
    });

    test('Infinity 不抛异常（回归：jsonDecode 1e999 会产出 infinity）', () {
      // jsonDecode('{"a":1e999}') 会静默得到 double.infinity，
      // 直接 .toInt() 会抛 UnsupportedError。本模块承诺不抛异常。
      expect(() => jsonAsIntOrNull(double.infinity), returnsNormally);
      expect(jsonAsIntOrNull(double.infinity), isNull);
      expect(jsonAsInt(double.infinity), 0);
      expect(jsonAsInt(double.infinity, fallback: 9), 9);
      expect(jsonAsIntOrNull(double.nan), isNull);
    });

    test('真实 JSON 溢出场景', () {
      // 模拟后端返回超大数值
      final decoded = jsonDecode('{"big": 1e999}') as Map<String, dynamic>;
      expect(() => jsonAsInt(decoded['big']), returnsNormally);
      expect(jsonAsInt(decoded['big']), 0);
      expect(() => jsonAsDouble(decoded['big']), returnsNormally);
      expect(jsonAsDouble(decoded['big']), 0);
    });
  });

  group('jsonAsDouble', () {
    test('正常数值', () {
      expect(jsonAsDouble(3.14), 3.14);
      expect(jsonAsDouble(42), 42.0);
      expect(jsonAsDouble('3.14'), 3.14);
    });

    test('null 与非法值', () {
      expect(jsonAsDouble(null), 0);
      expect(jsonAsDouble(null, fallback: 1.5), 1.5);
      expect(jsonAsDouble('abc'), 0);
      expect(jsonAsDoubleOrNull('abc'), isNull);
    });

    test('Infinity/NaN 字符串被拒绝', () {
      expect(jsonAsDoubleOrNull('Infinity'), isNull);
      expect(jsonAsDoubleOrNull('NaN'), isNull);
      expect(jsonAsDouble('NaN'), 0);
    });

    test('原生 double 的 NaN/Infinity 也被拒绝（回归：曾漏掉此路径）', () {
      expect(jsonAsDoubleOrNull(double.nan), isNull);
      expect(jsonAsDoubleOrNull(double.infinity), isNull);
      expect(jsonAsDoubleOrNull(double.negativeInfinity), isNull);
      expect(jsonAsDouble(double.nan), 0);
      expect(jsonAsDouble(double.infinity, fallback: -1), -1);
    });
  });

  group('jsonAsString', () {
    test('正常字符串', () {
      expect(jsonAsString('hello'), 'hello');
      expect(jsonAsStringOrNull('hello'), 'hello');
    });

    test('数字与布尔会被 toString', () {
      expect(jsonAsString(42), '42');
      expect(jsonAsString(true), 'true');
    });

    test('null 与空串', () {
      expect(jsonAsString(null), '');
      expect(jsonAsString(null, fallback: '默认'), '默认');
      expect(jsonAsString(''), '');
      expect(jsonAsStringOrNull(''), isNull);
      expect(jsonAsStringOrNull(null), isNull);
    });

    test('trim 版本', () {
      expect(jsonAsTrimmedString('  hi  '), 'hi');
      expect(jsonAsTrimmedString('   '), '');
      expect(jsonAsTrimmedString('   ', fallback: 'x'), 'x');
    });
  });

  group('jsonAsBool', () {
    test('布尔直传', () {
      expect(jsonAsBool(true), isTrue);
      expect(jsonAsBool(false), isFalse);
    });

    test('数字 0/1', () {
      expect(jsonAsBool(1), isTrue);
      expect(jsonAsBool(0), isFalse);
      expect(jsonAsBool(2), isTrue);
    });

    test('各种字符串形式', () {
      for (final v in <String>['true', 'TRUE', '1', 'y', 'yes', 'on']) {
        expect(jsonAsBool(v), isTrue, reason: '"$v" 应为 true');
      }
      for (final v in <String>['false', 'FALSE', '0', 'n', 'no', 'off', '']) {
        expect(jsonAsBool(v), isFalse, reason: '"$v" 应为 false');
      }
    });

    test('null 与未知值返回 fallback', () {
      expect(jsonAsBool(null), isFalse);
      expect(jsonAsBool(null, fallback: true), isTrue);
      expect(jsonAsBool('maybe'), isFalse);
      expect(jsonAsBool('maybe', fallback: true), isTrue);
    });
  });

  group('jsonAsMap', () {
    test('正常 Map', () {
      expect(jsonAsMap(<String, dynamic>{'a': 1}), <String, dynamic>{'a': 1});
    });

    test('动态类型 Map 转换', () {
      final dynamic raw = <dynamic, dynamic>{'a': 1, 'b': 'x'};
      expect(jsonAsMap(raw), <String, dynamic>{'a': 1, 'b': 'x'});
    });

    test('null 与非 Map 返回空 Map', () {
      expect(jsonAsMap(null), isEmpty);
      expect(jsonAsMap('str'), isEmpty);
      expect(jsonAsMap(<int>[1, 2]), isEmpty);
    });

    test('OrNull 版本区分缺失', () {
      expect(jsonAsMapOrNull(null), isNull);
      expect(jsonAsMapOrNull('str'), isNull);
      expect(jsonAsMapOrNull(<String, dynamic>{}), isNotNull);
    });
  });

  group('jsonAsMapList', () {
    test('正常列表', () {
      final list = jsonAsMapList(<dynamic>[
        <String, dynamic>{'a': 1},
        <String, dynamic>{'b': 2},
      ]);
      expect(list, hasLength(2));
      expect(list.first['a'], 1);
    });

    test('过滤非 Map 元素', () {
      final list = jsonAsMapList(<dynamic>[
        <String, dynamic>{'a': 1},
        'not a map',
        42,
        null,
      ]);
      expect(list, hasLength(1));
    });

    test('null 与非 List 返回空列表', () {
      expect(jsonAsMapList(null), isEmpty);
      expect(jsonAsMapList('str'), isEmpty);
      expect(jsonAsMapList(<String, dynamic>{}), isEmpty);
    });
  });

  group('jsonAsList 单项容错', () {
    test('单个元素解析失败不影响其余', () {
      final items = jsonAsList<int>(<dynamic>[
        <String, dynamic>{'id': 1},
        <String, dynamic>{'id': 'bad'}, // 抛异常
        <String, dynamic>{'id': 3},
      ], (json) => jsonAsInt(json['id']));
      // 注意：jsonAsInt 不抛异常，所以三项都会保留（bad → 0）
      expect(items, hasLength(3));
      expect(items, <int>[1, 0, 3]);
    });

    test('mapper 抛 Exception 时跳过该项', () {
      final items = jsonAsList<int>(<dynamic>[
        <String, dynamic>{'id': 1},
        <String, dynamic>{'id': 2},
        <String, dynamic>{'id': 3},
      ], (json) {
        // 用 Exception 而非 Error：前者代表数据问题（可跳过），
        // 后者代表编程错误（应暴露，见下一个测试）。
        if (json['id'] == 2) throw const FormatException('bad item');
        return jsonAsInt(json['id']);
      });
      expect(items, <int>[1, 3], reason: '失败项应被跳过而非整列表失败');
    });

    test('null 与非 List 返回空', () {
      expect(jsonAsList<int>(null, (j) => 0), isEmpty);
      expect(jsonAsList<int>('str', (j) => 0), isEmpty);
    });

    test('Exception 被跳过，但 Error 必须透传（不吞编程错误）', () {
      // Exception（数据问题）→ 跳过
      final withException = jsonAsList<int>(<dynamic>[
        <String, dynamic>{'id': 1},
        <String, dynamic>{'id': 2},
      ], (json) {
        if (json['id'] == 2) throw const FormatException('bad data');
        return jsonAsInt(json['id']);
      });
      expect(withException, <int>[1]);

      // Error（编程错误，如 ArgumentError 是 Error 子类）→ 必须抛出
      expect(
        () => jsonAsList<int>(<dynamic>[
          <String, dynamic>{'id': 1},
        ], (json) => throw ArgumentError('programming bug')),
        throwsA(isA<ArgumentError>()),
        reason: 'Error 属编程错误，不应被静默吞掉',
      );
    });
  });

  group('jsonAsStringList', () {
    test('过滤空值', () {
      expect(
        jsonAsStringList(<dynamic>['a', '', null, 'b']),
        <String>['a', 'b'],
      );
    });

    test('null 与非 List', () {
      expect(jsonAsStringList(null), isEmpty);
      expect(jsonAsStringList('str'), isEmpty);
    });
  });

  group('真实场景回归', () {
    test('后端字段缺失不再抛异常', () {
      // 模拟后端漏发 itemId 的响应
      final json = <String, dynamic>{'stem': '题目', 'fullScore': 5};
      expect(() => jsonAsInt(json['itemId']), returnsNormally);
      expect(jsonAsInt(json['itemId']), 0);
    });

    test('字段类型从 int 变 double 仍可解析', () {
      final json = <String, dynamic>{'score': 95.5};
      expect(jsonAsDouble(json['score']), 95.5);
      expect(jsonAsInt(json['score']), 95);
    });

    test('字段类型从 int 变 String 仍可解析', () {
      final json = <String, dynamic>{'score': '95'};
      expect(jsonAsDouble(json['score']), 95.0);
      expect(jsonAsInt(json['score']), 95);
    });
  });
}
