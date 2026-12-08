/// 把内部异常转换成可以直接展示给用户的文案。
///
/// ## 为什么需要
///
/// 项目里原有 50+ 处 `Text('加载失败：$error')` / `SnackBar(Text('$error'))`，
/// 把异常的 `toString()` 直接抛给用户。这带来两个问题：
///
/// 1. **技术细节泄露**：用户会看到 `DioException [connection error]:
///    SocketException: OS Error: Connection refused, errno = 61` 这类内容，
///    既看不懂也不知道该做什么。
/// 2. **文案不一致**：同样是超时，有的页面显示"请求超时，请检查网络后重试"，
///    有的显示原始异常，有的显示"加载失败"。
///
/// 本文件提供统一的 [userMessage]，把异常归类成少数几种用户可理解的提示，
/// 并保留服务端主动返回的业务提示（那类信息对用户是有意义的）。
///
/// ## 用法
///
/// ```dart
/// // 之前
/// SnackBar(content: Text('加载失败：$error'))
///
/// // 之后
/// SnackBar(content: Text(userMessage(error, action: '加载')))
/// ```
library;

import 'package:yudao_smart_education_app/core/network/api_exception.dart';

/// 把异常转成用户可读的提示。
///
/// [action] 是动作名（如"加载""提交""删除"），用于拼出"提交失败，请稍后重试"。
/// 传 null 时只返回原因部分。
///
/// 返回值保证**非空且不含技术细节**。
String userMessage(Object? error, {String? action}) {
  final reason = _reason(error);
  if (action == null || action.isEmpty) return reason;
  return '$action失败，$reason';
}

/// 只返回原因部分（不含动作前缀）。
String errorReason(Object? error) => _reason(error);

String _reason(Object? error) {
  if (error == null) return '请稍后重试';

  if (error is ApiException) {
    // 优先用状态码判定：401/403/404 等语义明确，比服务端原始文案更友好。
    final byStatus = _byStatusCode(error.statusCode, error.code);
    if (byStatus != null) return byStatus;

    // 服务端主动返回的业务提示通常已经面向用户（如"作业已截止"），
    // 直接透出比替换成通用文案更有价值。
    final message = error.message.trim();
    if (message.isNotEmpty && !_looksTechnical(message)) {
      return message;
    }
    return '请稍后重试';
  }

  final text = error.toString();

  // 网络类：dio / SocketException / ClientException
  if (_containsAny(text, const <String>[
    'SocketException',
    'Connection refused',
    'Connection closed',
    'ClientException',
    'Failed host lookup',
    'Network is unreachable',
    'connection error',
  ])) {
    return '网络连接不可用，请检查网络后重试';
  }

  if (_containsAny(text, const <String>[
    'TimeoutException',
    'connectionTimeout',
    'receiveTimeout',
    'sendTimeout',
    '请求超时',
  ])) {
    return '请求超时，请稍后重试';
  }

  if (_containsAny(text, const <String>['HandshakeException', 'Certificate'])) {
    return '安全连接失败，请检查网络环境后重试';
  }

  if (_containsAny(text, const <String>['FormatException', 'Unexpected character'])) {
    return '数据格式异常，请稍后重试';
  }

  if (_containsAny(text, const <String>['cancel', '已取消'])) {
    return '操作已取消';
  }

  // 兜底：不把原始异常文本给用户，避免泄露技术细节。
  return '请稍后重试';
}

/// 按错误码给出文案；未命中时返回 null，交由调用方决定。
///
/// **判据优先用 `code` 而非 `statusCode`**：后端 `GlobalExceptionHandler` 不设
/// HTTP status，业务错误一律是 `HTTP 200 + body.code`（见 `_unwrapDio` 里
/// `code != 0` 才抛异常，此时 `statusCode` 就是 200）。若用
/// `statusCode ?? code`，401/403/404 等映射永远不会命中，等于死代码。
/// 只有当 `code` 缺失（纯 HTTP 层错误，如网关 502）时才回退到 `statusCode`。
String? _byStatusCode(int? statusCode, int? code) {
  final status = (code != null && code > 0) ? code : statusCode;
  if (status == null) return null;
  return switch (status) {
    400 => '请求参数有误，请检查后重试',
    401 => '登录状态已失效，请重新登录',
    403 => '没有权限执行该操作',
    404 => '请求的内容不存在',
    409 => '数据已被修改，请刷新后重试',
    429 => '操作过于频繁，请稍后再试',
    >= 500 => '服务暂时不可用，请稍后重试',
    _ => null,
  };
}

bool _containsAny(String source, List<String> needles) {
  final lower = source.toLowerCase();
  return needles.any((needle) => lower.contains(needle.toLowerCase()));
}

/// 判断服务端返回的文案是否像技术报错（而非面向用户的业务提示）。
bool _looksTechnical(String message) {
  return _containsAny(message, const <String>[
    'Exception',
    'Error',
    'errno',
    'SocketException',
    'DioException',
    'TypeError',
    'StackTrace',
    'package:',
    'http://',
    'https://',
    // 网络层原始报文：`ApiClient` 的 `_send` 会拼出
    // "无法连接服务器：${error.message}"，若不拦会把英文报错透给用户。
    'Connection refused',
    'Connection closed',
    'Connection reset',
    'Failed host lookup',
    'No route to host',
    'Broken pipe',
  ]);
}
