/// 安全的 JSON 取值工具。
///
/// ## 为什么需要
///
/// 项目里存在大量 `(json['id'] as num).toInt()` / `json['stem'] as String`
/// 这类硬转型。一旦后端字段缺失、改名或类型变化（例如 `score` 从 `int` 变成
/// `double`，或某次发版漏了字段），就会抛 `TypeError` / `_CastError`：
///
/// - 在 `FutureBuilder` 里：降级成"加载失败"，可接受但用户困惑
/// - 在 `initState` 里同步执行：**直接红屏**，页面无法打开
/// - 在 `fromJson` 里：整页数据解析失败
///
/// 本文件提供带默认值、不抛异常的取值函数。**优先在以下位置替换**：
/// 1. `initState` 内的同步转型（红屏风险最高）
/// 2. `as String` 强转（null 时必抛）
/// 3. 模型类的 `fromJson`
///
/// ## 用法
///
/// ```dart
/// // 之前
/// final id = (json['id'] as num).toInt();
/// final name = json['name'] as String;
///
/// // 之后
/// final id = jsonAsInt(json['id']);
/// final name = jsonAsString(json['name']);
/// ```
///
/// 需要区分"字段缺失"与"字段为 0"时，用可空版本：
/// ```dart
/// final id = jsonAsIntOrNull(json['id']);
/// if (id == null) { /* 提示数据异常 */ }
/// ```
library;

/// 取整数，缺失或类型不符时返回 [fallback]（默认 0）。
///
/// 兼容 `int` / `double` / `String` 数字（如 `"12"`、`"12.0"`）。
int jsonAsInt(Object? value, {int fallback = 0}) =>
    jsonAsIntOrNull(value) ?? fallback;

/// 取整数，缺失或类型不符时返回 null。
int? jsonAsIntOrNull(Object? value) {
  if (value == null) return null;
  if (value is int) return value;
  if (value is num) {
    // 必须先判有限性：`jsonDecode('1e999')` 会产出 double.infinity，
    // 直接 .toInt() 会抛 UnsupportedError，违背本模块"不抛异常"的承诺。
    if (value is double && !value.isFinite) return null;
    return value.toInt();
  }
  if (value is bool) return value ? 1 : 0;
  final text = value.toString().trim();
  if (text.isEmpty) return null;
  final parsed = int.tryParse(text);
  if (parsed != null) return parsed;
  // 兼容 "12.0" 这类整数值的浮点字符串。
  final asDouble = double.tryParse(text);
  if (asDouble != null && asDouble.isFinite) return asDouble.toInt();
  return null;
}

/// 取浮点数，缺失或类型不符时返回 [fallback]（默认 0）。
double jsonAsDouble(Object? value, {double fallback = 0}) =>
    jsonAsDoubleOrNull(value) ?? fallback;

/// 取浮点数，缺失或类型不符时返回 null。
double? jsonAsDoubleOrNull(Object? value) {
  if (value == null) return null;
  // 原生 double 也要拦截 NaN/Infinity，否则会流进图表/进度条造成渲染异常。
  if (value is double) return value.isFinite ? value : null;
  if (value is num) {
    final asDouble = value.toDouble();
    return asDouble.isFinite ? asDouble : null;
  }
  final text = value.toString().trim();
  if (text.isEmpty) return null;
  final parsed = double.tryParse(text);
  if (parsed != null && parsed.isFinite) return parsed;
  return null;
}

/// 取字符串，缺失时返回 [fallback]（默认空串）。
///
/// 注意：数字/布尔会被 `toString()`，这与后端常见行为一致。
String jsonAsString(Object? value, {String fallback = ''}) =>
    jsonAsStringOrNull(value) ?? fallback;

/// 取字符串，缺失或为空串时返回 null。
///
/// 用于"空串等同于没有值"的场景，例如可选的头像 URL、备注等。
String? jsonAsStringOrNull(Object? value) {
  if (value == null) return null;
  final text = value.toString();
  return text.isEmpty ? null : text;
}

/// 取字符串并去除首尾空白，空串时返回 [fallback]。
String jsonAsTrimmedString(Object? value, {String fallback = ''}) {
  final text = jsonAsString(value).trim();
  return text.isEmpty ? fallback : text;
}

/// 取布尔值，缺失或类型不符时返回 [fallback]（默认 false）。
///
/// 兼容 `true`/`false`、`1`/`0`、`"true"`/`"false"`、`"1"`/`"0"`、
/// `"Y"`/`"N"`。后端在不同接口里对布尔的下发方式并不统一。
bool jsonAsBool(Object? value, {bool fallback = false}) {
  if (value == null) return fallback;
  if (value is bool) return value;
  if (value is num) return value != 0;
  switch (value.toString().trim().toLowerCase()) {
    case 'true':
    case '1':
    case 'y':
    case 'yes':
    case 'on':
      return true;
    case 'false':
    case '0':
    case 'n':
    case 'no':
    case 'off':
    case '':
      return false;
    default:
      return fallback;
  }
}

/// 取 `Map<String, dynamic>`，缺失或类型不符时返回空 Map。
///
/// 不会返回 null，调用方可直接 `.isEmpty` 判断。
Map<String, dynamic> jsonAsMap(Object? value) {
  if (value is Map<String, dynamic>) return value;
  if (value is Map) {
    try {
      return Map<String, dynamic>.from(value);
    } on Object {
      return <String, dynamic>{};
    }
  }
  return <String, dynamic>{};
}

/// 取 Map，缺失时返回 null（用于区分"没有这个对象"与"空对象"）。
Map<String, dynamic>? jsonAsMapOrNull(Object? value) {
  if (value == null) return null;
  if (value is Map<String, dynamic>) return value;
  if (value is Map) {
    try {
      return Map<String, dynamic>.from(value);
    } on Object {
      return null;
    }
  }
  return null;
}

/// 取 `List<Map<String, dynamic>>`，自动过滤掉非 Map 元素。
///
/// 不会返回 null，调用方可直接遍历。
List<Map<String, dynamic>> jsonAsMapList(Object? value) {
  if (value is! List) return const <Map<String, dynamic>>[];
  return value
      .whereType<Map>()
      .map((item) {
        try {
          return Map<String, dynamic>.from(item);
        } on Object {
          return <String, dynamic>{};
        }
      })
      .where((item) => item.isNotEmpty)
      .toList(growable: false);
}

/// 取 `List<T>`，用 [mapper] 逐个转换并跳过失败项。
///
/// 单个元素解析失败不会导致整个列表失败——这对"某条数据字段异常不应
/// 让整页空白"的场景很重要。
List<T> jsonAsList<T>(Object? value, T Function(Map<String, dynamic>) mapper) {
  if (value is! List) return <T>[];
  final result = <T>[];
  for (final item in value) {
    if (item is! Map) continue;
    try {
      result.add(mapper(Map<String, dynamic>.from(item)));
    } on Exception {
      // 只跳过"数据问题"（如 FormatException）。Error（TypeError、
      // NoSuchMethodError 等编程错误）必须继续抛出，否则会被静默吞掉。
      continue;
    }
  }
  return List<T>.unmodifiable(result);
}

/// 取字符串列表（如角色、权限、标签），过滤空值。
List<String> jsonAsStringList(Object? value) {
  if (value is! List) return const <String>[];
  return value
      .map((item) => item?.toString() ?? '')
      .where((item) => item.isNotEmpty)
      .toList(growable: false);
}
