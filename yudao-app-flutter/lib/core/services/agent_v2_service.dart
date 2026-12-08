import 'dart:async';
import 'dart:convert';

import 'package:dio/dio.dart' show CancelToken, ProgressCallback;
import 'package:http/http.dart' as http;
import 'package:yudao_smart_education_app/core/models/agent_v2_models.dart';
import 'package:yudao_smart_education_app/core/network/api_client.dart';
import 'package:yudao_smart_education_app/core/network/api_exception.dart';
import 'package:yudao_smart_education_app/core/storage/session_storage.dart';
import 'package:yudao_smart_education_app/utils/constants.dart';

class AgentV2Service {
  static const historyPageSize = 30;
  AgentV2Service({
    SessionStorage? storage,
    ApiClient? apiClient,
    http.Client? httpClient,
    String? agentBaseUrl,
    Duration connectTimeout = const Duration(seconds: 20),
    Duration idleTimeout = const Duration(seconds: 75),
  }) : _storage = storage ?? SessionStorage(),
       // 未注入自定义 storage 时复用进程级共享实例。
       _api = apiClient ??
           (storage == null ? ApiClient.shared : ApiClient(storage: storage)),
       _http = httpClient ?? http.Client(),
       _agentBaseUri = Uri.parse(agentBaseUrl ?? ApiConstants.agentV2BaseUrl),
       _connectTimeout = connectTimeout,
       _idleTimeout = idleTimeout;

  final SessionStorage _storage;
  final ApiClient _api;
  final http.Client _http;
  final Uri _agentBaseUri;
  final Duration _connectTimeout;
  final Duration _idleTimeout;

  Future<List<AgentConversation>> getConversations({
    int? selectedStudentId,
    int? beforeId,
  }) async {
    final data = await _api.get(
      '/ai/education-agent-v2/conversation/list',
      query: {
        'selectedStudentId': ?selectedStudentId,
        'beforeId': ?beforeId,
        'limit': historyPageSize,
      },
    );
    if (data is! List) return const <AgentConversation>[];
    return data
        .map(
          (item) => AgentConversation.fromJson(
            Map<String, dynamic>.from(item as Map),
          ),
        )
        .where(
          (conversation) =>
              (beforeId == null || conversation.id < beforeId) &&
              (selectedStudentId == null ||
                  conversation.selectedStudentId == selectedStudentId),
        )
        .take(historyPageSize)
        .toList(growable: false);
  }

  Future<List<AgentMessage>> getMessages(
    int conversationId, {
    int? selectedStudentId,
    int? beforeId,
    List<int>? messageIds,
  }) async {
    final data = await _api.get(
      '/ai/education-agent-v2/message/list',
      query: <String, dynamic>{
        'conversationId': conversationId,
        'selectedStudentId': ?selectedStudentId,
        'beforeId': ?beforeId,
        if (messageIds != null && messageIds.isNotEmpty)
          'messageIds': messageIds.join(','),
        'limit': historyPageSize,
      },
    );
    if (data is! List) return const <AgentMessage>[];
    final messages = data
        .map((item) => Map<String, dynamic>.from(item as Map))
        .map(
          (item) => AgentMessage(
            id: (item['id'] as num?)?.toInt(),
            replyId: (item['replyId'] as num?)?.toInt(),
            role: item['type']?.toString() ?? 'assistant',
            content: item['content']?.toString() ?? '',
            citations: item['citations'] is List
                ? (item['citations'] as List)
                      .whereType<Map>()
                      .map(
                        (value) => AgentCitation.fromJson(
                          Map<String, dynamic>.from(value),
                        ),
                      )
                      .toList(growable: false)
                : const <AgentCitation>[],
            feedbackRating: (item['feedbackRating'] as num?)?.toInt(),
          ),
        )
        .where(
          (message) =>
              (beforeId == null || (message.id ?? beforeId) < beforeId) &&
              (messageIds == null ||
                  messageIds.isEmpty ||
                  messageIds.contains(message.id)),
        )
        .toList(growable: false);
    return messages.length > historyPageSize &&
            (messageIds == null || messageIds.isEmpty)
        ? messages.sublist(messages.length - historyPageSize)
        : messages;
  }

  Future<List<Map<String, dynamic>>> getActions(int conversationId) async {
    final data = await _api.get(
      '/ai/education-agent-v2/action/list',
      query: <String, dynamic>{'conversationId': conversationId},
    );
    return data is List
        ? data
              .whereType<Map>()
              .map((item) => Map<String, dynamic>.from(item))
              .toList(growable: false)
        : const <Map<String, dynamic>>[];
  }

  Future<String> decideAction(int id, int conversationId, bool approved) async {
    const base = '/ai/education-agent-v2/action/approval';
    final approval = await _api.post(
      '$base/start',
      body: <String, dynamic>{'actionId': id, 'conversationId': conversationId},
    );
    if (approval is! Map || approval['approvalId'] is! String) {
      throw const ApiException('审批响应缺少编号');
    }
    final approvalId = approval['approvalId'] as String;
    final receipt = approval['status'] == 'WAITING_APPROVAL'
        ? await _api.post(
            '$base/${Uri.encodeComponent(approvalId)}/resume',
            body: <String, dynamic>{'approved': approved},
          )
        : approval;
    if (receipt is! Map ||
        receipt['status'] != (approved ? 'CONFIRMED' : 'CANCELLED')) {
      throw const ApiException('草案已由另一个操作处理，请刷新后查看结果');
    }
    return approvalId;
  }

  Future<AgentApprovalContinuation?> continueApproval(String approvalId) async {
    final data = await _postApproval(
      'approvals/${Uri.encodeComponent(approvalId)}/continuation',
    );
    return AgentApprovalContinuation.fromJson(data['continuation']);
  }

  Future<AgentApprovalRecoveryPage> recoverApprovals(
    int conversationId,
    int afterMessageId,
  ) async {
    final data = await _postApproval(
      'conversations/$conversationId/approval-continuations',
      {'afterMessageId': afterMessageId.toString()},
    );
    final continuations = <String, AgentApprovalContinuation>{};
    final items = data['continuations'];
    if (items is List) {
      for (final item in items.whereType<Map>()) {
        final id = item['approvalId'];
        final outcome = AgentApprovalContinuation.fromJson(item);
        if (id is String && outcome != null) continuations[id] = outcome;
      }
    }
    return AgentApprovalRecoveryPage(
      continuations,
      (data['nextAfterMessageId'] as num?)?.toInt(),
    );
  }

  Future<Map<String, dynamic>> _postApproval(
    String path, [
    Map<String, String>? query,
  ]) async {
    final request = await _streamRequest('POST', path, query);
    request.headers['Accept'] = 'application/json';
    final response = await _http
        .send(request)
        .then(http.Response.fromStream)
        .timeout(const Duration(seconds: 10));
    if (response.statusCode < 200 || response.statusCode >= 300) {
      throw ApiException(
        _httpErrorMessage(response.body, response.statusCode),
        statusCode: response.statusCode,
      );
    }
    final data = jsonDecode(utf8.decode(response.bodyBytes));
    if (data is! Map) throw const ApiException('审批服务返回了无效结果');
    return Map<String, dynamic>.from(data);
  }

  Future<void> deleteConversation(int id, {int? selectedStudentId}) =>
      _api.delete(
        '/ai/education-agent-v2/conversation/delete',
        query: <String, dynamic>{
          'id': id,
          'selectedStudentId': ?selectedStudentId,
        },
      );

  Future<AgentTurnReceipt?> findTurn(
    String requestId, {
    int? selectedStudentId,
  }) async {
    final data = await _api.get(
      '/ai/education-agent-v2/session/turn',
      query: {'requestId': requestId, 'selectedStudentId': ?selectedStudentId},
    );
    if (data is! Map || data['conversationId'] is! num) return null;
    return (
      conversationId: (data['conversationId'] as num).toInt(),
      assistantMessageId: (data['assistantMessageId'] as num?)?.toInt(),
    );
  }

  Future<void> saveFeedback(int messageId, int rating, {String? reason}) =>
      _api.post(
        '/ai/education-agent-v2/feedback/save',
        body: <String, dynamic>{
          'messageId': messageId,
          'rating': rating,
          if (reason != null && reason.trim().isNotEmpty)
            'reason': reason.trim(),
        },
      );

  Future<int> uploadAttachmentFile(
    String path,
    String name, {
    required CancelToken cancelToken,
    required ProgressCallback onProgress,
  }) async {
    final data = await _api.uploadFile(
      '/ai/education-agent-v2/attachment/upload',
      path,
      name,
      cancelToken: cancelToken,
      onProgress: onProgress,
    );
    final id = data is Map ? data['id'] : null;
    if (id is! num) throw const ApiException('附件上传响应缺少编号');
    return id.toInt();
  }

  Stream<AgentV2Event> chat({
    required String message,
    int? conversationId,
    int? selectedStudentId,
    String? requestId,
    List<int> attachmentIds = const <int>[],
  }) async* {
    if (message.trim().isEmpty || message.length > 4000) {
      throw const ApiException('问题长度需为 1-4000 个字符');
    }
    final request = await _streamRequest('POST', 'chat-stream');
    request.headers['Content-Type'] = 'application/json; charset=UTF-8';
    request.body = jsonEncode(<String, dynamic>{
      'message': message.trim(),
      'conversationId': ?conversationId,
      'selectedStudentId': ?selectedStudentId,
      if (attachmentIds.isNotEmpty) 'attachmentIds': attachmentIds,
      'requestId': ?requestId,
      'resumeOnDisconnect': requestId != null,
    });
    yield* _sendStream(request);
  }

  Stream<AgentV2Event> replay({
    required int conversationId,
    required int assistantMessageId,
    required int after,
    int? selectedStudentId,
  }) async* {
    final request = await _streamRequest('GET', 'chat-stream/replay', {
      'conversationId': conversationId.toString(),
      'assistantMessageId': assistantMessageId.toString(),
      'after': after.toString(),
      'selectedStudentId': ?selectedStudentId?.toString(),
    });
    yield* _sendStream(request);
  }

  Future<void> stopTurn(String requestId) async {
    final request = await _streamRequest('POST', 'chat-stream/stop');
    request.headers['Accept'] = 'application/json';
    request.headers['Content-Type'] = 'application/json; charset=UTF-8';
    request.body = jsonEncode({'requestId': requestId});
    final response = await _http
        .send(request)
        .then(http.Response.fromStream)
        .timeout(const Duration(seconds: 3));
    if (response.statusCode != 202) {
      throw ApiException(
        _httpErrorMessage(response.body, response.statusCode),
        statusCode: response.statusCode,
      );
    }
  }

  Future<http.Request> _streamRequest(
    String method,
    String endpoint, [
    Map<String, String>? query,
  ]) async {
    final credentials = await (
      _storage.streamToken,
      _storage.tenantId,
    ).wait.timeout(_connectTimeout);
    final (token, tenantId) = credentials;
    if (token == null || tenantId == null) {
      throw const ApiException('登录状态已失效，请重新登录', statusCode: 401);
    }
    return http.Request(
        method,
        _agentBaseUri.replace(
          path: '${_normalizedBasePath()}/api/v2/education-agent/$endpoint',
          queryParameters: query,
        ),
      )
      ..headers.addAll(<String, String>{
        'Authorization': 'Bearer $token',
        'tenant-id': tenantId.toString(),
        'Accept': 'text/event-stream',
      });
  }

  Stream<AgentV2Event> _sendStream(http.Request request) {
    final abort = Completer<void>();
    final outgoing =
        http.AbortableRequest(
            request.method,
            request.url,
            abortTrigger: abort.future,
          )
          ..headers.addAll(request.headers)
          ..bodyBytes = request.bodyBytes;

    return Stream<AgentV2Event>.multi((output) {
      StreamSubscription<AgentV2Event>? subscription;
      output.onCancel = () {
        if (!abort.isCompleted) abort.complete();
        unawaited(subscription?.cancel());
      };

      Future<void> connect() async {
        try {
          final response = await _http.send(outgoing).timeout(_connectTimeout);
          if (abort.isCompleted) return;
          if (response.statusCode < 200 || response.statusCode >= 300) {
            final body = await http.ByteStream(
              response.stream.take(4),
            ).bytesToString().timeout(_connectTimeout);
            throw ApiException(
              _httpErrorMessage(body, response.statusCode),
              statusCode: response.statusCode,
            );
          }
          // Arm the transport timeout on bytes so SSE comment heartbeats count.
          subscription =
              decodeSse(
                response.stream.timeout(_idleTimeout).transform(utf8.decoder),
              ).listen(
                output.add,
                onError: (Object error, StackTrace stack) {
                  output.addError(error, stack);
                  output.close();
                },
                onDone: output.close,
                cancelOnError: true,
              );
        } on Object catch (error, stack) {
          if (abort.isCompleted) return;
          output.addError(error, stack);
          output.close();
        }
      }

      unawaited(connect());
    });
  }

  String _normalizedBasePath() {
    final path = _agentBaseUri.path;
    if (path.isEmpty || path == '/') return '';
    return path.endsWith('/') ? path.substring(0, path.length - 1) : path;
  }

  static Stream<AgentV2Event> decodeSse(Stream<String> source) async* {
    String? eventName;
    int? eventId;
    final dataLines = <String>[];
    await for (final line in source.transform(const LineSplitter())) {
      if (line.isEmpty) {
        final event = _parseEvent(eventName, eventId, dataLines);
        if (event != null) yield event;
        eventName = null;
        eventId = null;
        dataLines.clear();
      } else if (line.startsWith('event:')) {
        eventName = line.substring(6).trim();
      } else if (line.startsWith('id:')) {
        eventId = int.tryParse(line.substring(3).trim());
      } else if (line.startsWith('data:')) {
        dataLines.add(line.substring(5).trimLeft());
      }
    }
  }

  static AgentV2Event? _parseEvent(
    String? eventName,
    int? eventId,
    List<String> lines,
  ) {
    if (lines.isEmpty) return null;
    try {
      final payload = jsonDecode(lines.join('\n'));
      if (payload is! Map) return null;
      final json = Map<String, dynamic>.from(payload);
      return AgentV2Event(
        id: eventId,
        type: (json['event'] ?? eventName ?? 'message').toString(),
        agent: json['agent']?.toString(),
        data: json['data'],
      );
    } on FormatException {
      return AgentV2Event(
        type: eventName ?? 'message',
        id: eventId,
        data: lines.join('\n'),
      );
    }
  }

  static String _httpErrorMessage(String body, int statusCode) {
    try {
      final data = jsonDecode(body);
      if (data is Map) {
        return (data['detail'] ?? data['message'] ?? '请求失败').toString();
      }
    } on FormatException {
      // 使用通用错误文案。
    }
    return 'Agent V2 请求失败（$statusCode）';
  }
}
