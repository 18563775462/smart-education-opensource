import 'dart:async';
import 'dart:convert';
import 'dart:typed_data';

import 'package:dio/dio.dart' as dio;
import 'package:http/http.dart' as http;
import 'package:yudao_smart_education_app/core/network/api_exception.dart';
import 'package:yudao_smart_education_app/core/network/token_refresher.dart';
import 'package:yudao_smart_education_app/core/session/auth_session_events.dart';
import 'package:yudao_smart_education_app/core/storage/session_storage.dart';
import 'package:yudao_smart_education_app/utils/constants.dart';

class ApiClient {
  ApiClient({
    SessionStorage? storage,
    http.Client? httpClient,
    dio.Dio? dioClient,
    String? baseUrl,
  }) : _storage = storage ?? SessionStorage(),
       _http = httpClient,
       _dio = dioClient ?? (httpClient == null ? dio.Dio() : null),
       _baseUri = Uri.parse(baseUrl ?? ApiConstants.baseUrl);

  final SessionStorage _storage;
  final http.Client? _http;
  final dio.Dio? _dio;
  final Uri _baseUri;

  /// 进程级共享实例。
  ///
  /// 此前每个 Service 各自 `ApiClient()`，会各自 new 一个 `dio.Dio()`，
  /// 而 dio 的 `IOHttpClientAdapter` 是惰性建 `HttpClient` 并缓存在实例上的，
  /// 于是每个实例各自持有一个 keep-alive 连接池，且没有任何地方调用
  /// `Dio.close()`，连接池随进程存活、无法回收。
  ///
  /// 统一走这个实例可以让全 App 共用一个连接池。需要独立配置（如测试注入
  /// mock client）时仍可直接 `ApiClient(...)` 构造。
  static final ApiClient shared = ApiClient();

  /// 是否已释放。释放后不应再发起请求。
  bool _disposed = false;
  bool get isDisposed => _disposed;

  /// 释放底层连接资源。
  ///
  /// dio 的 `close(force: true)` 会关闭其内部缓存的 `HttpClient` 及连接池；
  /// `http.Client.close()` 同理。
  ///
  /// ⚠️ **不可逆**：dio 的 `IOHttpClientAdapter.close()` 会把内部 `_closed`
  /// 永久置位，之后任何请求都会抛 `StateError`。因此：
  /// - **只能**在进程终止级别调用（如测试 teardown 释放自己创建的实例）
  /// - **绝不**能挂到"退出登录""切后台"等场景，否则全 App 会静默断网，
  ///   用户只会看到通用的"加载失败，请稍后重试"
  /// - 对 [shared] 实例尤其不要调用
  void dispose() {
    if (_disposed) return;
    _disposed = true;
    _dio?.close(force: true);
    _http?.close();
  }

  /// 请求前的一致性检查：已释放则立即给出明确错误，
  /// 而不是让 dio 抛出难懂的 `StateError` 再被兜成通用文案。
  void _ensureUsable() {
    if (_disposed) {
      throw const ApiException('客户端已释放，请重新创建后重试', statusCode: 0);
    }
  }

  Future<dynamic> get(
    String path, {
    Map<String, dynamic>? query,
    bool authenticated = true,
    int? tenantId,
  }) => _request(
    'GET',
    path,
    query: query,
    authenticated: authenticated,
    tenantId: tenantId,
  );

  Future<dynamic> post(
    String path, {
    Map<String, dynamic>? query,
    Object? body,
    bool authenticated = true,
    int? tenantId,
  }) => _request(
    'POST',
    path,
    query: query,
    body: body,
    authenticated: authenticated,
    tenantId: tenantId,
  );

  Future<dynamic> put(
    String path, {
    Map<String, dynamic>? query,
    Object? body,
    bool authenticated = true,
    int? tenantId,
  }) => _request(
    'PUT',
    path,
    query: query,
    body: body,
    authenticated: authenticated,
    tenantId: tenantId,
  );

  Future<dynamic> delete(
    String path, {
    Map<String, dynamic>? query,
    Object? body,
    bool authenticated = true,
    int? tenantId,
  }) => _request(
    'DELETE',
    path,
    query: query,
    body: body,
    authenticated: authenticated,
    tenantId: tenantId,
  );

  Future<dynamic> upload(
    String path,
    Uint8List bytes,
    String fileName, {
    String fieldName = 'file',
    bool retryAfterRefresh = true,
  }) => _uploadMultipart(
    path,
    () async => dio.MultipartFile.fromBytes(bytes, filename: fileName),
    fieldName: fieldName,
    retryAfterRefresh: retryAfterRefresh,
  );

  Future<dynamic> uploadFile(
    String path,
    String filePath,
    String fileName, {
    dio.CancelToken? cancelToken,
    dio.ProgressCallback? onProgress,
  }) => _uploadMultipart(
    path,
    () => dio.MultipartFile.fromFile(filePath, filename: fileName),
    cancelToken: cancelToken,
    onProgress: onProgress,
  );

  Future<dynamic> _uploadMultipart(
    String path,
    Future<dio.MultipartFile> Function() createPart, {
    String fieldName = 'file',
    bool retryAfterRefresh = true,
    dio.CancelToken? cancelToken,
    dio.ProgressCallback? onProgress,
  }) async {
    _ensureUsable();
    final requestUri = _buildUri(path, null);
    final client = _dio ?? dio.Dio();
    try {
      // `_headers()` 的 401 必须落在 try 内，与 _request 保持同一语义。
      final headers = await _headers(authenticated: true);
      final response = await client.post<dynamic>(
        requestUri.toString(),
        data: dio.FormData.fromMap(<String, dynamic>{
          fieldName: await createPart(),
        }),
        cancelToken: cancelToken,
        onSendProgress: onProgress,
        options: dio.Options(
          sendTimeout: const Duration(seconds: 45),
          receiveTimeout: const Duration(seconds: 30),
          headers: headers..remove('Content-Type'),
          responseType: dio.ResponseType.json,
          validateStatus: (_) => true,
        ),
      );
      return _unwrapDio(response);
    } on ApiException catch (error) {
      if (retryAfterRefresh && error.isUnauthorized) {
        if (await _refreshToken()) {
          return _uploadMultipart(
            path,
            createPart,
            fieldName: fieldName,
            retryAfterRefresh: false,
            cancelToken: cancelToken,
            onProgress: onProgress,
          );
        }
        await _markSessionExpired();
      }
      rethrow;
    } on dio.DioException catch (error) {
      throw ApiException(
        error.type == dio.DioExceptionType.connectionTimeout ||
                error.type == dio.DioExceptionType.receiveTimeout ||
                error.type == dio.DioExceptionType.sendTimeout
            ? '请求超时，请检查网络后重试'
            : error.type == dio.DioExceptionType.cancel
            ? '已取消上传'
            : '无法连接服务器：${error.message ?? '网络错误'}',
      );
    }
  }

  /// 读取受保护的二进制资源，例如仅学生可查看的树洞图片或视频。
  Future<Uint8List> downloadBytes(
    String path, {
    Map<String, dynamic>? query,
    bool authenticated = true,
    int? tenantId,
    bool retryAfterRefresh = true,
  }) async {
    try {
      final requestUri = _buildUri(path, query);
      final headers = await _headers(
        authenticated: authenticated,
        tenantId: tenantId,
      );
      final response = await _send('GET', requestUri, headers, null);
      if (response.statusCode < 200 || response.statusCode >= 300) {
        throw ApiException(
          '文件读取失败（${response.statusCode}）',
          statusCode: response.statusCode,
        );
      }
      // 后端遵循统一 CommonResult 约定，业务拒绝会以 HTTP 200 + JSON 错误体
      // 返回。绝不能把这类响应当作图片、视频或附件字节交给渲染组件。
      final contentType = response.headers['content-type'] ?? '';
      if (contentType.toLowerCase().contains('application/json')) {
        try {
          final body = jsonDecode(utf8.decode(response.bodyBytes));
          if (body is Map && body['code'] != null && body['code'] != 0) {
            throw ApiException(
              body['msg']?.toString() ?? '无权读取该文件',
              code: body['code'] is num ? (body['code'] as num).toInt() : null,
              statusCode: response.statusCode,
            );
          }
        } on FormatException {
          // 某些附件可能使用 JSON MIME；无法解析时仍按二进制返回。
        }
      }
      return response.bodyBytes;
    } on ApiException catch (error) {
      if (authenticated && retryAfterRefresh && error.isUnauthorized) {
        if (await _refreshToken()) {
          return downloadBytes(
            path,
            query: query,
            authenticated: authenticated,
            tenantId: tenantId,
            retryAfterRefresh: false,
          );
        }
        await _markSessionExpired();
      }
      rethrow;
    }
  }

  /// 构造供系统媒体组件使用的受保护资源请求。
  ///
  /// 树洞图片、视频等文件不能暴露为永久公开 URL；播放组件会携带
  /// 此处生成的登录与租户请求头，由服务端继续执行学生身份校验。
  Future<ProtectedResource> protectedResource(
    String path, {
    Map<String, dynamic>? query,
  }) async => ProtectedResource(
    uri: _buildUri(path, query),
    headers: await _headers(authenticated: true),
  );

  Future<dynamic> _request(
    String method,
    String path, {
    Map<String, dynamic>? query,
    Object? body,
    required bool authenticated,
    int? tenantId,
    bool retryAfterRefresh = true,
  }) async {
    _ensureUsable();
    final requestUri = _buildUri(path, query);
    // `_headers()` 在没有 token 时会抛 401 的 ApiException。它必须在 try 内，
    // 否则这个 401 会绕过下面的刷新/过期处理：用户看到普通报错，但实际已登出，
    // 既不会跳登录页也不会有任何提示。
    try {
      final headers = await _headers(
        authenticated: authenticated,
        tenantId: tenantId,
      );
      final response = await _send(
        method,
        requestUri,
        headers,
        body == null ? null : jsonEncode(body),
      );
      return _unwrap(response);
    } on ApiException catch (error) {
      if (authenticated && retryAfterRefresh && error.isUnauthorized) {
        if (await _refreshToken()) {
          return _request(
            method,
            path,
            query: query,
            body: body,
            authenticated: authenticated,
            tenantId: tenantId,
            retryAfterRefresh: false,
          );
        }
        await _markSessionExpired();
      }
      rethrow;
    }
  }

  Uri _buildUri(String path, Map<String, dynamic>? query) {
    if (!path.startsWith('/')) {
      throw ArgumentError.value(path, 'path', '接口路径必须以 / 开头');
    }
    final parameters = <String, String>{};
    query?.forEach((key, value) {
      if (value != null) parameters[key] = value.toString();
    });
    final basePath = _baseUri.path.endsWith('/')
        ? _baseUri.path.substring(0, _baseUri.path.length - 1)
        : _baseUri.path;
    return _baseUri.replace(
      path: '$basePath$path',
      queryParameters: parameters.isEmpty ? null : parameters,
    );
  }

  Future<Map<String, String>> _headers({
    required bool authenticated,
    int? tenantId,
  }) async {
    final resolvedTenantId =
        tenantId ?? (authenticated ? await _storage.tenantId : null);
    final headers = <String, String>{
      'Accept': 'application/json',
      'Content-Type': 'application/json; charset=UTF-8',
      'Accept-Language': 'zh-CN',
    };
    if (resolvedTenantId != null) {
      headers['tenant-id'] = resolvedTenantId.toString();
    }
    if (authenticated) {
      final token = await _storage.accessToken;
      if (token == null || token.isEmpty) {
        throw const ApiException('登录状态已失效，请重新登录', statusCode: 401);
      }
      headers['Authorization'] = 'Bearer $token';
    }
    return headers;
  }

  Future<http.Response> _send(
    String method,
    Uri uri,
    Map<String, String> headers,
    String? body,
  ) async {
    final dioClient = _dio;
    if (dioClient != null) {
      try {
        final response = await dioClient.request<Uint8List>(
          uri.toString(),
          data: body,
          options: dio.Options(
            method: method,
            headers: headers,
            responseType: dio.ResponseType.bytes,
            sendTimeout: const Duration(seconds: 20),
            receiveTimeout: const Duration(seconds: 20),
            validateStatus: (_) => true,
          ),
        );
        return http.Response.bytes(
          response.data ?? Uint8List(0),
          response.statusCode ?? 0,
          headers: response.headers.map.map(
            (key, value) => MapEntry(key, value.join(',')),
          ),
          request: http.Request(method, uri),
        );
      } on dio.DioException catch (error) {
        if (error.type == dio.DioExceptionType.connectionTimeout ||
            error.type == dio.DioExceptionType.receiveTimeout ||
            error.type == dio.DioExceptionType.sendTimeout) {
          throw const ApiException('请求超时，请检查网络后重试');
        }
        throw ApiException('无法连接服务器：${error.message ?? '网络错误'}');
      }
    }
    try {
      final request = http.Request(method, uri)..headers.addAll(headers);
      if (body != null) request.body = body;
      final streamed = await _http!
          .send(request)
          .timeout(const Duration(seconds: 20));
      return http.Response.fromStream(streamed);
    } on TimeoutException {
      throw const ApiException('请求超时，请检查网络后重试');
    } on http.ClientException catch (error) {
      throw ApiException('无法连接服务器：${error.message}');
    }
  }

  dynamic _unwrap(http.Response response) {
    dynamic decoded;
    try {
      decoded = response.bodyBytes.isEmpty
          ? null
          : jsonDecode(utf8.decode(response.bodyBytes));
    } on FormatException {
      throw ApiException('服务器返回了无法识别的数据', statusCode: response.statusCode);
    }

    if (response.statusCode < 200 || response.statusCode >= 300) {
      final message = decoded is Map
          ? (decoded['msg'] ?? decoded['message'])?.toString()
          : null;
      throw ApiException(
        message ?? '请求失败（${response.statusCode}）',
        statusCode: response.statusCode,
      );
    }
    if (decoded is! Map) {
      throw ApiException('服务器响应格式错误', statusCode: response.statusCode);
    }

    final result = Map<String, dynamic>.from(decoded);
    final code = result['code'] is num ? (result['code'] as num).toInt() : -1;
    if (code != 0) {
      throw ApiException(
        (result['msg'] ?? '操作失败').toString(),
        code: code,
        statusCode: response.statusCode,
      );
    }
    return result['data'];
  }

  dynamic _unwrapDio(dio.Response<dynamic> response) {
    dynamic decoded = response.data;
    if (decoded is String && decoded.isNotEmpty) {
      try {
        decoded = jsonDecode(decoded);
      } on FormatException {
        throw ApiException('服务器返回了无法识别的数据', statusCode: response.statusCode);
      }
    }
    final statusCode = response.statusCode ?? 0;
    if (statusCode < 200 || statusCode >= 300) {
      final message = decoded is Map
          ? (decoded['msg'] ?? decoded['message'])?.toString()
          : null;
      throw ApiException(
        message ?? '请求失败（$statusCode）',
        statusCode: statusCode,
      );
    }
    if (decoded is! Map) {
      throw ApiException('服务器响应格式错误', statusCode: statusCode);
    }
    final result = Map<String, dynamic>.from(decoded);
    final code = result['code'] is num ? (result['code'] as num).toInt() : -1;
    if (code != 0) {
      throw ApiException(
        (result['msg'] ?? '操作失败').toString(),
        code: code,
        statusCode: statusCode,
      );
    }
    return result['data'];
  }

  /// refresh token 也失效时清空本地会话，并通知根节点跳回登录页。
  Future<void> _markSessionExpired() async {
    await _storage.clear();
    AuthSessionEvents.instance.notifyExpired();
  }

  /// 刷新令牌。
  ///
  /// 去重逻辑已提升到进程级的 [TokenRefresher]：多个 ApiClient 实例并发遇到
  /// 401 时只会发起一次刷新，避免后端"刷新即删除旧 accessToken"的语义把
  /// 彼此刚拿到的令牌删掉，导致用户被无故登出。
  Future<bool> _refreshToken() => TokenRefresher.instance.refresh(
    () => TokenRefresher.performRefresh(
      storage: _storage,
      send: (refreshToken, tenantId) => _request(
        'POST',
        '/system/auth/refresh-token',
        query: <String, dynamic>{'refreshToken': refreshToken},
        authenticated: false,
        tenantId: tenantId,
        retryAfterRefresh: false,
      ),
    ),
  );
}

class ProtectedResource {
  const ProtectedResource({required this.uri, required this.headers});

  final Uri uri;
  final Map<String, String> headers;
}
