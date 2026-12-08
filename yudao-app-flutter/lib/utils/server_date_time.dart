/// 服务端时间解析。
///
/// ## 时区语义（重要，改动前务必读完）
///
/// 后端把数据库里**无时区**的 `LocalDateTime`（作业 deadline、成绩
/// submitTime、树洞 postedTime 等）按**服务器 JVM 时区**折算成 epoch 毫秒
/// （`TimestampLocalDateTimeSerializer`：
/// `value.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()`）。
/// 生产部署时区为 `Asia/Shanghai`。
///
/// 因此解析出的 `DateTime` 表示的是**绝对时刻**（instant），而不是
/// "服务端墙上时间"。这带来两个不同层面的正确性：
///
/// 1. **比较是正确的**：`deadline.isBefore(DateTime.now())` 比较的是两个
///    绝对时刻。服务端存 10:00（UTC+8）→ epoch 对应 UTC 02:00；当前若为
///    北京时间 11:00（UTC 03:00），则 03:00 > 02:00 判定已逾期，结论正确。
///    无论设备在哪个时区，这个比较都成立。
///
/// 2. **展示会偏移**：`DateFormat('HH:mm').format(deadline)` 按**设备本地
///    时区**渲染。设备在 UTC+8 时显示 10:00（正确）；设备在 UTC+0 时显示
///    02:00（与用户认知的"10 点截止"不符）。
///
/// **结论**：本函数保持返回绝对时刻，不要在此处叠加时区偏移——那样会
/// 让所有"是否逾期/是否开始"的判断整体偏移，是更严重的 bug。
/// 若需在非 UTC+8 设备上正确展示"服务端墙上时间"，应新增独立的展示层
/// 辅助函数（`serverWallClock`），只在格式化时使用，不要替换本函数。
///
/// 目标用户为国内学校（设备时区均为 UTC+8），展示层偏移的影响范围有限，
/// 已在优化计划中记录为待评估项。
library;

/// 解析服务端下发的数值型时间（epoch 毫秒或秒）为**绝对时刻**。
///
/// 返回值的 `isUtc` 为 false，表示设备本地时区下的同一绝对时刻；
/// 与 `DateTime.now()` 比较是安全的。
DateTime? parseServerEpochMilliseconds(int milliseconds) =>
    DateTime.fromMillisecondsSinceEpoch(milliseconds);

/// 把服务端时间转成"服务端墙上时间"，**仅供展示使用**。
///
/// 例：服务端存 10:00（UTC+8），epoch 对应 UTC 02:00。
/// 本函数返回一个 UTC 标记、值为 10:00 的 `DateTime`，
/// 便于直接格式化出用户预期的"10:00"。
///
/// 注意：返回值的绝对时刻语义已被改变（偏移了 +8h），
/// **不可**再用于 `isBefore`/`isAfter` 等比较。
DateTime? serverWallClock(DateTime? instant, {Duration offset = const Duration(hours: 8)}) {
  if (instant == null) return null;
  return instant.toUtc().add(offset);
}

/// 解析服务端下发的任意时间值。
///
/// 支持：
/// - `num`：epoch 毫秒（> 1e11）或秒（< 1e11）
/// - 纯数字字符串：同上
/// - ISO 字符串（如 `2026-12-07`、`2026-12-07T10:00:00`）：走 `DateTime.tryParse`，
///   这类是 `LocalDate` 或带时区字符串，不受服务器时区折算影响
DateTime? parseServerDateTime(dynamic value) {
  if (value is num) {
    final integer = value.toInt();
    final milliseconds = integer.abs() < 100000000000
        ? integer * 1000
        : integer;
    return parseServerEpochMilliseconds(milliseconds);
  }
  final text = value?.toString().trim() ?? '';
  if (text.isEmpty) return null;
  final numeric = int.tryParse(text);
  if (numeric != null) return parseServerDateTime(numeric);
  return DateTime.tryParse(text);
}
