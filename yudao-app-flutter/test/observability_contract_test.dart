library;

import 'dart:io';

import 'package:flutter_test/flutter_test.dart';

/// 异常可观测性契约测试。
///
/// 背景：P1-14 批量把硬转型换成安全取值后，**崩溃变成了静默降级**。
/// 崩溃虽然体验差，但至少有栈可查；静默降级（页面空白、数据显示为 0）
/// 在线上几乎无法定位。
///
/// 本项目曾出现两类"可观测性下降"：
/// 1. `_future.ignore()` —— 把 Future 的异常彻底吞掉
/// 2. `SnackBar` 从 `'X失败：$error'` 改成固定文案 —— 丢失原始异常
///
/// 本测试扫描源码，确保：
/// - 不使用 `.ignore()` 吞掉可能失败的 Future
/// - 关键错误路径保留 `debugPrint` 或把 error 传给 `userMessage`
void main() {
  group('不得用 .ignore() 静默吞掉异常', () {
    test('lib/ 下不存在 Future.ignore() 调用', () {
      final offenders = <String>[];
      for (final entity in Directory('lib').listSync(recursive: true)) {
        if (entity is! File || !entity.path.endsWith('.dart')) continue;
        final source = _stripComments(entity.readAsStringSync());
        if (RegExp(r'\.ignore\(\)').hasMatch(source)) {
          offenders.add(entity.path);
        }
      }
      expect(
        offenders,
        isEmpty,
        reason:
            '.ignore() 会把异常完全吞掉，页面只表现为"静默空白"。'
            '请改用 .catchError((e, s) { debugPrint(...); return fallback; })',
      );
    });
  });

  group('安全取值后仍保留排查线索', () {
    test('分数录入页对加载失败有 debugPrint', () {
      final source = _stripComments(
        File(
          'lib/features/teacher/screens/teacher_score_entry_screen.dart',
        ).readAsStringSync(),
      );
      expect(
        source.contains('debugPrint'),
        isTrue,
        reason: '成绩加载失败必须留下日志线索，否则线上无法定位',
      );
    });

    test('家长首页打开考试详情的错误路径保留原始异常', () {
      final source = _stripComments(
        File(
          'lib/features/parent/screens/parent_dashboard_screen.dart',
        ).readAsStringSync(),
      );
      // 要么 debugPrint 记录，要么把 error 交给 userMessage 提取原因
      expect(
        source.contains('debugPrint') || source.contains('userMessage(error'),
        isTrue,
        reason: '固定文案会丢失原始异常，至少要留一条日志或原因提取',
      );
    });
  });

  group('守卫必须是类型判断而非硬转型', () {
    test('lib/ 下不存在 (x as num?) != null 形式的伪守卫', () {
      // 伪守卫：`(x as num?) != null` 在 x 为 String 时会抛 TypeError，
      // 起不到防护作用（验证者实测过）。正确写法是 `x is num` 或
      // `jsonAsIntOrNull(x) != null`。
      final offenders = <String>[];
      for (final entity in Directory('lib').listSync(recursive: true)) {
        if (entity is! File || !entity.path.endsWith('.dart')) continue;
        final source = _stripComments(entity.readAsStringSync());
        // 简化匹配：`as num?) != null` / `as String?) != null` 这类形式。
        // 不匹配引号内容，避免正则转义复杂度。
        final matches = RegExp(
          r'\bas\s+(?:num|String|int|double|bool|List|Map)\??\s*\)\s*!=\s*null',
        ).allMatches(source);
        if (matches.isNotEmpty) {
          offenders.add('${entity.path} (${matches.length} 处)');
        }
      }
      expect(
        offenders,
        isEmpty,
        reason:
            '`(x as T?) != null` 是伪守卫——转型本身就会抛异常。'
            '应改为 `x is T` 或 `jsonAsXOrNull(x) != null`',
      );
    });
  });
}

/// 剥离注释与字符串字面量，避免注释里的反例说明被误判。
String _stripComments(String source) {
  var s = source.replaceAll(RegExp(r'/\*.*?\*/', dotAll: true), '');
  s = s.replaceAll(RegExp(r'//[^\n]*'), '');
  s = s.replaceAll(RegExp(r"'(?:\\.|[^'\\])*'"), "''");
  s = s.replaceAll(RegExp(r'"(?:\\.|[^"\\])*"'), '""');
  return s;
}
