import 'package:flutter_test/flutter_test.dart';
import 'package:yudao_smart_education_app/utils/server_date_time.dart';

/// 服务端时间解析的语义锁定测试。
///
/// 背景：P1-13 曾计划"把服务端时间按 UTC+8 还原"，但实施中发现这会破坏
/// 所有"是否逾期/是否开始"的判断——`parseServerDateTime` 返回的是**绝对时刻**，
/// 叠加偏移会让已逾期作业显示为未逾期。本文件锁定正确语义，防止后续误改。
void main() {
  group('parseServerDateTime 返回绝对时刻', () {
    test('epoch 毫秒解析后与原始时刻一致（不叠加偏移）', () {
      final millis = DateTime.utc(2026, 12, 7, 2, 0).millisecondsSinceEpoch;
      final parsed = parseServerDateTime(millis);

      expect(parsed, isNotNull);
      expect(
        parsed!.toUtc(),
        DateTime.utc(2026, 12, 7, 2, 0),
        reason: '解析结果必须是同一绝对时刻，不能叠加时区偏移',
      );
    });

    test('epoch 秒（10 位）会被正确放大为毫秒', () {
      final seconds = DateTime.utc(2026, 12, 7, 2, 0).millisecondsSinceEpoch ~/
          1000;
      final parsed = parseServerDateTime(seconds);

      expect(parsed, isNotNull);
      expect(parsed!.toUtc(), DateTime.utc(2026, 12, 7, 2, 0));
    });

    test('与 DateTime.now() 比较语义正确（逾期判定依赖此行为）', () {
      // 服务端存"北京时间 10:00"，序列化为 UTC 02:00 的 epoch。
      final deadline = parseServerDateTime(
        DateTime.utc(2026, 12, 7, 2, 0).millisecondsSinceEpoch,
      )!;

      // 当前若为北京时间 11:00（UTC 03:00），应判定为已逾期。
      final now = DateTime.utc(2026, 12, 7, 3, 0);
      expect(
        deadline.isBefore(now),
        isTrue,
        reason: '北京时间 11:00 应晚于 10:00 截止，判定已逾期',
      );

      // 当前若为北京时间 09:00（UTC 01:00），应判定为未逾期。
      final earlier = DateTime.utc(2026, 12, 7, 1, 0);
      expect(deadline.isBefore(earlier), isFalse);
    });

    test('纯数字字符串走同一路径', () {
      final millis = DateTime.utc(2026, 12, 7, 2, 0).millisecondsSinceEpoch;
      expect(
        parseServerDateTime('$millis')!.toUtc(),
        DateTime.utc(2026, 12, 7, 2, 0),
      );
    });
  });

  group('ISO 字符串解析', () {
    test('日期字符串解析为当天 0 点', () {
      final parsed = parseServerDateTime('2026-12-07');
      expect(parsed, isNotNull);
      expect(parsed!.year, 2026);
      expect(parsed.month, 12);
      expect(parsed.day, 7);
    });

    test('带时区的 ISO 字符串保持绝对时刻', () {
      final parsed = parseServerDateTime('2026-12-07T10:00:00+08:00');
      expect(parsed, isNotNull);
      expect(parsed!.toUtc(), DateTime.utc(2026, 12, 7, 2, 0));
    });

    test('空值与非法值返回 null', () {
      expect(parseServerDateTime(null), isNull);
      expect(parseServerDateTime(''), isNull);
      expect(parseServerDateTime('   '), isNull);
      expect(parseServerDateTime('not-a-date'), isNull);
    });
  });

  group('serverWallClock 仅供展示', () {
    test('把 UTC 时刻还原为服务端墙上时间（+8h）', () {
      final instant = DateTime.utc(2026, 12, 7, 2, 0);
      final wall = serverWallClock(instant);

      expect(wall, isNotNull);
      expect(wall!.hour, 10, reason: 'UTC 02:00 对应北京时间 10:00');
      expect(wall.day, 7);
    });

    test('null 输入返回 null', () {
      expect(serverWallClock(null), isNull);
    });

    test('自定义偏移可用', () {
      final instant = DateTime.utc(2026, 12, 7, 2, 0);
      final wall = serverWallClock(instant, offset: Duration.zero);
      expect(wall!.hour, 2);
    });
  });
}
