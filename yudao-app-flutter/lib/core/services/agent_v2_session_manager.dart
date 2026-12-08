import 'dart:async';
import 'dart:developer' as developer;
import 'dart:math';

import 'package:dio/dio.dart' show CancelToken;
import 'package:flutter/foundation.dart';
import 'package:image_picker/image_picker.dart' show XFile;
import 'package:yudao_smart_education_app/core/models/agent_v2_models.dart';
import 'package:yudao_smart_education_app/core/network/api_exception.dart';
import 'package:yudao_smart_education_app/core/services/agent_v2_service.dart';
import 'package:yudao_smart_education_app/core/storage/session_storage.dart';

/// 应用级 Agent 会话管理器。页面只订阅状态，不持有或销毁 SSE 连接。
class AgentV2SessionManager {
  AgentV2SessionManager({AgentV2Service? service, this.storage})
    : service = service ?? AgentV2Service();

  static final AgentV2SessionManager instance = AgentV2SessionManager(
    storage: SessionStorage(),
  );

  final AgentV2Service service;
  final SessionStorage? storage;
  final List<AgentV2SessionState> _sessions = <AgentV2SessionState>[];
  final Map<String, AgentV2SessionState> _lastSessions =
      <String, AgentV2SessionState>{};
  static const _idleSessionLimit = 6;

  AgentV2SessionState resumeOrCreate({
    String contextKey = 'default',
    int? selectedStudentId,
  }) =>
      _lastSessions[contextKey] ??
      createSession(
        contextKey: contextKey,
        selectedStudentId: selectedStudentId,
      );

  AgentV2SessionState createSession({
    String contextKey = 'default',
    int? selectedStudentId,
  }) {
    final session = AgentV2SessionState(
      service,
      contextKey: contextKey,
      selectedStudentId: selectedStudentId,
      storage: storage,
    );
    _sessions.add(session);
    _lastSessions[contextKey] = session;
    trimIdleSessions(keep: session);
    return session;
  }

  Future<AgentV2SessionState> openConversation(
    int conversationId, {
    String contextKey = 'default',
    int? selectedStudentId,
  }) async {
    for (final session in _sessions) {
      if (session.conversationId == conversationId &&
          session.contextKey == contextKey) {
        _lastSessions[contextKey] = session;
        await session.loadHistory();
        unawaited(session.recoverApprovals());
        return session;
      }
    }
    final session = AgentV2SessionState(
      service,
      conversationId: conversationId,
      contextKey: contextKey,
      selectedStudentId: selectedStudentId,
      storage: storage,
    );
    _sessions.add(session);
    _lastSessions[contextKey] = session;
    try {
      await session.loadHistory();
    } on Object {
      _evict(session);
      rethrow;
    }
    trimIdleSessions(keep: session);
    return session;
  }

  void select(AgentV2SessionState session) =>
      _lastSessions[session.contextKey] = session;

  void trimIdleSessions({
    AgentV2SessionState? keep,
    bool memoryPressure = false,
  }) {
    final idle = _sessions
        .where((session) => !identical(session, keep) && session.canEvict)
        .toList();
    final excess = memoryPressure
        ? idle.length
        : idle.length - _idleSessionLimit;
    if (excess <= 0) return;
    for (final session in idle.take(excess)) {
      _evict(session);
    }
  }

  void _evict(AgentV2SessionState session) {
    _sessions.remove(session);
    if (identical(_lastSessions[session.contextKey], session)) {
      _lastSessions.remove(session.contextKey);
    }
    session.dispose();
  }

  Future<void> deleteConversation(
    int conversationId, {
    int? selectedStudentId,
  }) async {
    await service.deleteConversation(
      conversationId,
      selectedStudentId: selectedStudentId,
    );
    final index = _sessions.indexWhere(
      (session) => session.conversationId == conversationId,
    );
    if (index < 0) return;
    final session = _sessions.removeAt(index);
    await session.stop(silent: true);
    session.dispose();
    if (identical(_lastSessions[session.contextKey], session)) {
      _lastSessions.remove(session.contextKey);
    }
  }

  Future<void> closeAll() async {
    for (final session in List<AgentV2SessionState>.of(_sessions)) {
      await session.stop(silent: true);
      session.dispose();
    }
    _sessions.clear();
    _lastSessions.clear();
  }
}

class AgentV2SessionState extends ChangeNotifier {
  AgentV2SessionState(
    this._service, {
    this.conversationId,
    this.contextKey = 'default',
    this.selectedStudentId,
    SessionStorage? storage,
    this.answerTimeout = const Duration(minutes: 4),
  }) : _storage = storage;

  final AgentV2Service _service;
  final SessionStorage? _storage;
  static final _requestRandom = Random.secure();
  final String contextKey;
  final int? selectedStudentId;
  final Duration answerTimeout;
  final List<AgentMessage> messages = <AgentMessage>[];
  final List<int> attachmentIds = <int>[];
  final List<String> attachmentNames = <String>[];
  List<Map<String, dynamic>> actions = const <Map<String, dynamic>>[];

  int? conversationId;
  bool sending = false;
  bool uploading = false;
  int? uploadPercent;
  CancelToken? _uploadCancel;
  String status = '';
  String approvalNotice = '';

  StreamSubscription<AgentV2Event>? _subscription;
  Timer? _typewriter;
  Timer? _answerDeadline;
  final StringBuffer _tokenQueue = StringBuffer();

  /// 流式回答的累积缓冲。
  ///
  /// 原先 `_flushTokens` 每 60ms 执行 `'${messages[index].content}$_tokenQueue'`，
  /// 即每次都要把已累积的全部内容重新拼成一个新字符串。回答长度 n、
  /// flush 次数 m 时总开销是 O(n·m)，长回答（上万字）下会产生可观测的卡顿。
  /// 这里用一个只追加的 StringBuffer 维护完整内容，flush 时只做一次
  /// `toString()` 供 UI 使用，拼接成本降为 O(n)。
  final StringBuffer _answerBuffer = StringBuffer();

  /// `_answerBuffer` 当前对应的消息下标；切换回答时重置。
  int _answerBufferIndex = -1;
  final ValueNotifier<AgentMessage?> streamingAnswer = ValueNotifier(null);
  bool _receivedResult = false;
  bool _receivedDone = false;
  bool _streamDone = false;
  bool _disposed = false;
  bool _metadataSyncing = false;
  String? _activeRequestId;
  String? _activeQuestion;
  List<int> _activeAttachmentIds = const <int>[];
  int? _activeAssistantIndex;
  int? _activeAssistantMessageId;
  int? _activeUserMessageId;
  int _lastEventId = 0;
  int _replayAttempts = 0;
  int _streamGeneration = 0;
  String? _errorMessage;
  final Set<String> _pendingApprovals = <String>{};
  bool _recoveringApprovals = false;
  String? _checkpointKey;
  Timer? _checkpointWrite;
  int? _turnStartedAt;
  Stopwatch? _firstAnswer;
  Future<void>? _historyLoad;
  bool hasOlderMessages = false;
  bool loadingOlderMessages = false;
  bool get canEvict =>
      !hasListeners &&
      !sending &&
      !uploading &&
      _historyLoad == null &&
      !_recoveringApprovals &&
      _pendingApprovals.isEmpty;

  bool get canRecover =>
      !sending && _errorMessage != null && _activeRequestId != null;
  int? get activeAssistantIndex => _activeAssistantIndex;

  /// A partial answer is retained on failure, but must not be presented as complete.
  String? get errorMessage => _errorMessage;

  Future<void> loadHistory() =>
      _historyLoad ??= _loadHistory().whenComplete(() => _historyLoad = null);

  Future<void> _loadHistory() async {
    final id = conversationId;
    if (id == null || messages.isNotEmpty || sending) return;
    final page = await _service.getMessages(
      id,
      selectedStudentId: selectedStudentId,
    );
    if (_disposed || messages.isNotEmpty || sending) return;
    messages.addAll(page);
    hasOlderMessages = page.length == AgentV2Service.historyPageSize;
    _notify();
    unawaited(refreshActions());
    unawaited(recoverApprovals());
  }

  Future<void> loadOlderMessages() async {
    final id = conversationId;
    final before = messages.firstOrNull?.id;
    if (id == null ||
        before == null ||
        !hasOlderMessages ||
        loadingOlderMessages ||
        sending) {
      return;
    }
    loadingOlderMessages = true;
    _notify();
    try {
      final page = await _service.getMessages(
        id,
        selectedStudentId: selectedStudentId,
        beforeId: before,
      );
      if (_disposed || sending || messages.firstOrNull?.id != before) return;
      final existing = messages.map((message) => message.id).toSet();
      final older = page
          .where((message) => !existing.contains(message.id))
          .toList();
      messages.insertAll(0, older);
      if (_activeAssistantIndex != null) {
        _activeAssistantIndex = _activeAssistantIndex! + older.length;
      }
      hasOlderMessages = page.length == AgentV2Service.historyPageSize;
    } finally {
      loadingOlderMessages = false;
      _notify();
    }
  }

  Future<void> recoverApprovals() async {
    final conversation = conversationId;
    if (_disposed || conversation == null || _recoveringApprovals) return;
    _recoveringApprovals = true;
    try {
      var after = 0;
      while (!_disposed) {
        final page = await _service.recoverApprovals(conversation, after);
        if (_disposed || conversationId != conversation) return;
        await Future.wait([
          for (final task in page.continuations.entries)
            _followApproval(task.key, conversation, initial: task.value),
        ]);
        final next = page.nextAfterMessageId;
        if (next == null || next <= after) break;
        after = next;
      }
      // A result can commit between the initial history load and candidate discovery.
      if (!_disposed) await _mergeApprovalMessages(conversation);
    } on Object {
      // The conversation remains available when recovery is temporarily unavailable.
    } finally {
      _recoveringApprovals = false;
    }
  }

  Future<void> _mergeApprovalMessages(
    int conversation, {
    int? messageId,
  }) async {
    final history = await _service.getMessages(
      conversation,
      selectedStudentId: selectedStudentId,
      messageIds: messageId == null ? null : [messageId],
    );
    if (_disposed || conversationId != conversation) return;
    final existing = messages.map((message) => message.id).toSet();
    final assistants = history
        .where((message) => message.role == 'assistant' && message.id != null)
        .map((message) => message.id)
        .toSet();
    messages.addAll(
      history.where((message) {
        if (message.id == null || existing.contains(message.id)) return false;
        return messageId != null
            ? message.id == messageId
            : message.role == 'assistant' &&
                  assistants.contains(message.replyId);
      }),
    );
    _notify();
  }

  Future<void> send(String question) async {
    final value = question.trim();
    if (sending || value.isEmpty) return;
    _typewriter?.cancel();
    _typewriter = null;
    _tokenQueue.clear();
    _resetAnswerBuffer();
    streamingAnswer.value = null;
    final assistantIndex = messages.length + 1;
    messages
      ..add(AgentMessage(role: 'user', content: value))
      ..add(const AgentMessage(role: 'assistant', content: ''));
    sending = true;
    status = '正在理解问题…';
    _receivedResult = false;
    _receivedDone = false;
    _streamDone = false;
    _errorMessage = null;
    _activeAssistantMessageId = null;
    _activeUserMessageId = null;
    _lastEventId = 0;
    _replayAttempts = 0;
    _streamGeneration += 1;
    actions = const <Map<String, dynamic>>[];
    final sentAttachmentIds = List<int>.of(attachmentIds);
    _activeQuestion = value;
    _activeAttachmentIds = sentAttachmentIds;
    _activeAssistantIndex = assistantIndex;
    _activeRequestId = List.generate(
      16,
      (_) => _requestRandom.nextInt(256).toRadixString(16).padLeft(2, '0'),
    ).join();
    _turnStartedAt = DateTime.now().millisecondsSinceEpoch;
    attachmentIds.clear();
    attachmentNames.clear();
    _notify();

    final generation = _streamGeneration;
    if (_storage != null) await _saveCheckpoint();
    if (_disposed || generation != _streamGeneration) return;
    _firstAnswer = Stopwatch()..start();
    _armAnswerDeadline(assistantIndex);
    _openStream();
  }

  void _armAnswerDeadline(int assistantIndex) {
    _answerDeadline?.cancel();
    _answerDeadline = Timer(answerTimeout, () {
      if (_disposed || _streamDone) return;
      _streamGeneration += 1;
      unawaited(_subscription?.cancel());
      _subscription = null;
      unawaited(_finishStream(assistantIndex, '回答等待超时，请恢复本轮或查看历史。'));
    });
  }

  Future<void> _saveCheckpoint() async {
    final storage = _storage;
    final requestId = _activeRequestId;
    if (storage == null || requestId == null) return;
    try {
      final key = await storage
          .agentStorageKey('turn', contextKey)
          .timeout(const Duration(seconds: 2));
      if (key == null || _disposed || requestId != _activeRequestId) return;
      _checkpointKey = key;
      await storage
          .saveAgentState(key, _checkpoint(requestId))
          .timeout(const Duration(seconds: 2));
    } on Object {
      // The online turn remains usable when secure storage is unavailable.
    }
  }

  Map<String, dynamic> _checkpoint(String requestId) {
    final index = _activeAssistantIndex;
    final local = index == null ? '' : messages[index].content;
    final text = local == _errorMessage ? '' : '$local$_tokenQueue';
    final canSaveCursor = text.length <= 12000;
    return {
      'requestId': requestId,
      'question': _activeQuestion,
      'createdAt': _turnStartedAt,
      'cursor': canSaveCursor ? _lastEventId : 0,
      if (canSaveCursor) 'answer': text,
    };
  }

  void _scheduleCheckpoint() {
    final key = _checkpointKey;
    final request = _activeRequestId;
    final storage = _storage;
    if (key == null ||
        request == null ||
        storage == null ||
        _checkpointWrite != null) {
      return;
    }
    _checkpointWrite = Timer(const Duration(seconds: 2), () {
      _checkpointWrite = null;
      if (_disposed || request != _activeRequestId || _receivedDone) return;
      unawaited(
        storage
            .saveAgentState(key, _checkpoint(request))
            .catchError((Object _) {}),
      );
    });
  }

  Future<void> restoreLatestTurn() async {
    final storage = _storage;
    if (storage == null || _disposed || messages.isNotEmpty) return;
    try {
      final key = await storage
          .agentStorageKey('turn', contextKey)
          .timeout(const Duration(seconds: 2));
      if (key == null) return;
      final state = await storage
          .readAgentState(key)
          .timeout(const Duration(seconds: 2));
      final requestId = state?['requestId'];
      final question = state?['question'];
      final created = state?['createdAt'];
      if (_disposed ||
          messages.isNotEmpty ||
          requestId is! String ||
          question is! String ||
          created is! int) {
        return;
      }
      if (DateTime.now().millisecondsSinceEpoch - created >
          const Duration(days: 1).inMilliseconds) {
        return;
      }
      _checkpointKey = key;
      _activeRequestId = requestId;
      _activeQuestion = question;
      _turnStartedAt = created;
      final savedAnswer = state?['answer'];
      final cursor = state?['cursor'];
      if (savedAnswer is String && cursor is int && cursor >= 0) {
        _lastEventId = cursor;
      }
      _activeAssistantIndex = 1;
      messages.addAll([
        AgentMessage(role: 'user', content: question),
        AgentMessage(
          role: 'assistant',
          content: savedAnswer is String ? savedAnswer : '',
        ),
      ]);
      await recoverTurn();
    } on Object {
      // Startup must not depend on a readable checkpoint.
    }
  }

  Future<void> recoverTurn() async {
    final request = _activeRequestId;
    final assistantIndex = _activeAssistantIndex;
    if (_disposed || sending || request == null || assistantIndex == null) {
      return;
    }
    final oldError = _errorMessage;
    if (messages[assistantIndex].content == oldError) {
      // 清空错误占位前重置缓冲，否则重放时会在旧错误文本上追加，
      // 让已经消失的错误信息"复活"。
      _resetAnswerBuffer();
      _replaceAssistant(assistantIndex, '');
    }
    final generation = ++_streamGeneration;
    _errorMessage = null;
    sending = true;
    status = '正在查找本轮回答…';
    _notify();
    try {
      final receipt = await _service
          .findTurn(request, selectedStudentId: selectedStudentId)
          .timeout(const Duration(seconds: 12));
      if (_disposed || generation != _streamGeneration) return;
      if (receipt == null || receipt.assistantMessageId == null) {
        await _finishStream(assistantIndex, '暂时没找到这条回答，稍后再试一次。');
        return;
      }
      conversationId = receipt.conversationId;
      _activeAssistantMessageId = receipt.assistantMessageId;
      _receivedDone = false;
      _receivedResult = false;
      _streamDone = false;
      _replayAttempts = 0;
      _armAnswerDeadline(assistantIndex);
      _subscribe(
        _service.replay(
          conversationId: receipt.conversationId,
          assistantMessageId: receipt.assistantMessageId!,
          after: _lastEventId,
          selectedStudentId: selectedStudentId,
        ),
      );
    } on Object {
      if (_disposed || generation != _streamGeneration) return;
      await _finishStream(assistantIndex, '暂时无法查询本轮，请检查网络后恢复。');
    }
  }

  Future<void> _clearCheckpoint(String? request) async {
    final key = _checkpointKey;
    final storage = _storage;
    if (request == null || key == null || storage == null) return;
    try {
      await storage.saveAgentState(key, null, expectedRequestId: request);
    } on Object {
      // A stale checkpoint can only perform a read-only recovery.
    }
  }

  void _openStream() {
    final question = _activeQuestion;
    if (question == null) return;
    _subscribe(
      _service.chat(
        message: question,
        conversationId: conversationId,
        selectedStudentId: selectedStudentId,
        requestId: _activeRequestId,
        attachmentIds: _activeAttachmentIds,
      ),
    );
  }

  void _subscribe(Stream<AgentV2Event> events) {
    final assistantIndex = _activeAssistantIndex;
    if (assistantIndex == null) return;
    final generation = _streamGeneration;
    _subscription = events.listen(
      (event) {
        if (_disposed || generation != _streamGeneration) return;
        final id = event.id;
        if (id != null) {
          if (id <= _lastEventId) return;
          if (id != _lastEventId + 1) {
            unawaited(_subscription?.cancel());
            if (!_tryReplay()) unawaited(_finishStream(assistantIndex));
            return;
          }
          _lastEventId = id;
          _scheduleCheckpoint();
        }
        _handleEvent(event, assistantIndex);
      },
      onError: (Object error) {
        if (_disposed || generation != _streamGeneration) return;
        final statusCode = error is ApiException ? error.statusCode : null;
        if (statusCode == 404 && _activeAssistantMessageId != null) {
          unawaited(_restoreSavedAnswer(assistantIndex, generation));
          return;
        }
        final retryable = statusCode == null || statusCode >= 500;
        if (retryable && _tryReplay()) return;
        unawaited(
          _finishStream(
            assistantIndex,
            error is TimeoutException
                ? '连接等待超时，请检查网络或恢复本轮。'
                : error is ApiException && !retryable
                ? error.message
                : null,
          ),
        );
      },
      onDone: () {
        if (_disposed || generation != _streamGeneration) return;
        if (_receivedDone) return;
        if (!_tryReplay()) unawaited(_finishStream(assistantIndex));
      },
      cancelOnError: true,
    );
  }

  bool _tryReplay() {
    final conversation = conversationId;
    final assistant = _activeAssistantMessageId;
    if (_receivedDone ||
        _errorMessage != null ||
        _replayAttempts >= 2 ||
        _lastEventId == 0 ||
        conversation == null ||
        assistant == null) {
      return false;
    }
    _replayAttempts += 1;
    _streamGeneration += 1;
    status = '正在恢复回答…';
    _subscribe(
      _service.replay(
        conversationId: conversation,
        assistantMessageId: assistant,
        after: _lastEventId,
        selectedStudentId: selectedStudentId,
      ),
    );
    _notify();
    return true;
  }

  Future<void> _finishStream(int assistantIndex, [String? error]) async {
    _answerDeadline?.cancel();
    if (!_receivedDone || !_receivedResult) {
      _markFailure(error ?? '连接中断，回答可能不完整，请查看历史记录。', assistantIndex);
    }
    _streamDone = true;
    _flushTokens(assistantIndex);
    _finishDisplay();
    _notify();
    await Future.wait([_syncHistoryMetadata(), refreshActions()]);
  }

  Future<void> _restoreSavedAnswer(int index, int generation) async {
    final id = conversationId;
    if (id == null) return;
    try {
      final history = await _service
          .getMessages(
            id,
            selectedStudentId: selectedStudentId,
            messageIds: [?_activeAssistantMessageId],
          )
          .timeout(const Duration(seconds: 12));
      if (_disposed || generation != _streamGeneration) return;
      for (final saved in history) {
        if (saved.id == _activeAssistantMessageId && saved.content.isNotEmpty) {
          _tokenQueue.clear();
          _resetAnswerBuffer();
          messages[index] = saved;
          break;
        }
      }
    } on Object {
      // Keep the local answer when no persisted response can be read.
    }
    if (_disposed || generation != _streamGeneration) return;
    await _finishStream(index, '实时回答已过期，页面保留已收到或已保存的内容。');
  }

  Future<void> uploadFiles(List<XFile> files) async {
    if (_disposed || uploading || files.isEmpty) return;
    if (attachmentIds.length + files.length > 5) {
      throw const ApiException('一次最多使用 5 个附件');
    }
    final cancel = CancelToken();
    _uploadCancel = cancel;
    uploading = true;
    _notify();
    try {
      const extensions = {
        'jpg',
        'jpeg',
        'png',
        'gif',
        'webp',
        'pdf',
        'doc',
        'docx',
        'xls',
        'xlsx',
        'ppt',
        'pptx',
        'txt',
        'md',
        'csv',
      };
      for (final file in files) {
        final size = await file.length();
        if (size < 1 || size > 10 * 1024 * 1024) {
          throw ApiException('${file.name} 必须大于 0 且不超过 10 MB');
        }
        if (!extensions.contains(file.name.split('.').last.toLowerCase())) {
          throw ApiException('不支持 ${file.name} 的文件格式');
        }
      }
      for (final file in files) {
        if (_disposed || cancel.isCancelled) break;
        uploadPercent = 0;
        _notify();
        final id = await _service.uploadAttachmentFile(
          file.path,
          file.name,
          cancelToken: cancel,
          onProgress: (sent, total) {
            if (_disposed || total <= 0) return;
            final percent = (sent * 100 ~/ total).clamp(0, 100);
            if (percent == uploadPercent) return;
            uploadPercent = percent;
            _notify();
          },
        );
        if (_disposed || cancel.isCancelled) break;
        attachmentIds.add(id);
        attachmentNames.add(file.name);
      }
    } on Object {
      if (!cancel.isCancelled) rethrow;
    } finally {
      _uploadCancel = null;
      uploadPercent = null;
      uploading = false;
      _notify();
    }
  }

  void cancelUpload() => _uploadCancel?.cancel();

  Future<void> refreshActions() async {
    final id = conversationId;
    if (id == null) return;
    try {
      actions = (await _service.getActions(
        id,
      )).where((item) => item['actionStatus'] == 0).toList(growable: false);
      _notify();
    } on Object {
      // 回答展示不依赖操作卡片查询成功。
    }
  }

  Future<void> handleAction(int id, bool confirm) async {
    final currentConversationId = conversationId;
    if (currentConversationId == null) return;
    final approvalId = await _service.decideAction(
      id,
      currentConversationId,
      confirm,
    );
    if (confirm && !_disposed) {
      unawaited(_followApproval(approvalId, currentConversationId));
    }
    await refreshActions();
  }

  Future<void> _followApproval(
    String approvalId,
    int conversation, {
    AgentApprovalContinuation? initial,
  }) async {
    if (!_pendingApprovals.add(approvalId)) return;
    final elapsed = Stopwatch()..start();
    try {
      for (
        var attempt = 0;
        attempt < 90 &&
            !_disposed &&
            elapsed.elapsed < const Duration(minutes: 3);
        attempt++
      ) {
        if (attempt > 0) await Future<void>.delayed(const Duration(seconds: 2));
        if (_disposed) return;
        AgentApprovalContinuation? outcome;
        try {
          outcome = attempt == 0 && initial != null
              ? initial
              : await _service.continueApproval(approvalId);
        } on ApiException catch (error) {
          if (const {401, 403, 404}.contains(error.statusCode)) break;
          continue;
        } on Object {
          continue;
        }
        if (_disposed || conversationId != conversation) return;
        if (outcome == null) return;
        if (outcome.pending) {
          approvalNotice = '正在执行审批后的分析…';
          _notify();
          continue;
        }
        approvalNotice = outcome.message ?? '';
        final messageId = outcome.messageId;
        if (outcome.status == 'COMPLETED' && messageId != null) {
          await _mergeApprovalMessages(conversation, messageId: messageId);
        }
        _notify();
        return;
      }
      approvalNotice = '操作已确认，后续分析暂未更新，请稍后查看会话。';
      _notify();
    } on Object {
      if (!_disposed) {
        approvalNotice = '操作已确认，后续分析结果暂未刷新。';
        _notify();
      }
    } finally {
      _pendingApprovals.remove(approvalId);
    }
  }

  Future<void> sendFeedback(int messageIndex, int rating) async {
    if (messageIndex < 0 || messageIndex >= messages.length) return;
    var message = messages[messageIndex];
    if (message.id == null && messageIndex == _activeAssistantIndex) {
      final generation = _streamGeneration;
      await _syncHistoryMetadata();
      final index = _activeAssistantIndex;
      if (_disposed || generation != _streamGeneration || index == null) return;
      message = messages[index];
    }
    if (message.id == null || message.role != 'assistant') return;
    await _service.saveFeedback(message.id!, rating);
    final index = messages.indexWhere((item) => item.id == message.id);
    if (_disposed || index < 0) return;
    messages[index] = messages[index].copyWith(feedbackRating: rating);
    _notify();
  }

  Future<void> stop({bool silent = false}) async {
    final requestId = sending && !_streamDone ? _activeRequestId : null;
    if (!silent) unawaited(_clearCheckpoint(_activeRequestId));
    _streamGeneration += 1;
    final generation = _streamGeneration;
    unawaited(_subscription?.cancel());
    _subscription = null;
    _answerDeadline?.cancel();
    _checkpointWrite?.cancel();
    _checkpointWrite = null;
    _typewriter?.cancel();
    _typewriter = null;
    // Stopping cancels future work, not the chunks that were already received.
    final assistantIndex = _activeAssistantIndex;
    if (assistantIndex != null && assistantIndex < messages.length) {
      // 把队列并入 content 后重置缓冲：此后 content 已是完整文本，
      // 缓冲必须失效，否则下次流式会在旧缓冲上追加导致重复。
      _appendToAnswer(assistantIndex, _tokenQueue.toString());
    }
    _tokenQueue.clear();
    _resetAnswerBuffer();
    sending = false;
    _activeRequestId = null;
    _activeQuestion = null;
    _activeAttachmentIds = const <int>[];
    _activeAssistantIndex = null;
    status = silent ? '' : '已停止生成';
    _notify();
    if (requestId != null) {
      unawaited(_stopRemoteTurn(requestId, generation, silent));
    }
  }

  Future<void> _stopRemoteTurn(
    String requestId,
    int generation,
    bool silent,
  ) async {
    for (var attempt = 0; attempt < 2; attempt++) {
      try {
        await _service.stopTurn(requestId);
        return;
      } on ApiException catch (error) {
        final code = error.statusCode;
        if (code != null && code >= 400 && code < 500) break;
      } on Object {
        // The same request ID can be retried without affecting another turn.
      }
    }
    if (!silent && !_disposed && generation == _streamGeneration) {
      status = '已停止回答。';
      _notify();
    }
  }

  void removeAttachmentAt(int index) {
    if (index < 0 || index >= attachmentIds.length) return;
    attachmentIds.removeAt(index);
    attachmentNames.removeAt(index);
    _notify();
  }

  void _handleEvent(AgentV2Event event, int assistantIndex) {
    switch (event.type) {
      case 'status':
        final data = event.data;
        if (data is Map && data['conversationId'] is num) {
          conversationId = (data['conversationId'] as num).toInt();
          if (data['assistantMessageId'] is num) {
            _activeAssistantMessageId = (data['assistantMessageId'] as num)
                .toInt();
          }
          _activeUserMessageId =
              (data['userMessageId'] as num?)?.toInt() ?? _activeUserMessageId;
        }
        status = _errorMessage ?? _statusText(event.agent);
        break;
      case 'token':
        if (!_receivedResult) {
          final token = event.data?.toString() ?? '';
          if (token.trim().isNotEmpty) _recordFirstAnswer();
          _enqueueToken(token, assistantIndex);
        }
        final nextStatus = _errorMessage ?? '正在生成回答…';
        if (status != nextStatus) {
          status = nextStatus;
          _notify();
        }
        return;
      case 'result':
        final result = event.data?.toString() ?? '';
        if (result.trim().isNotEmpty) _recordFirstAnswer();
        _receivedResult = true;
        final displayed = assistantIndex < messages.length
            ? messages[assistantIndex].content
            : '';
        final received = '$displayed$_tokenQueue';
        if (result.startsWith(received)) {
          // Include server-owned diagnostics appended after the native model chunks.
          _enqueueToken(result.substring(received.length), assistantIndex);
        } else {
          _tokenQueue.clear();
          _resetAnswerBuffer();
          _replaceAssistant(assistantIndex, result);
        }
        break;
      case 'error':
        final data = event.data;
        final message = data is Map ? data['message'] : data;
        _markFailure('生成失败：${message ?? '未知错误'}', assistantIndex);
        break;
      case 'done':
        _answerDeadline?.cancel();
        unawaited(_subscription?.cancel());
        _subscription = null;
        _receivedDone = true;
        if (!_receivedResult) {
          _markFailure('回答缺少最终确认，可能不完整，请查看历史记录后重试。', assistantIndex);
        }
        _streamDone = true;
        if (_receivedResult && _errorMessage == null) {
          unawaited(_clearCheckpoint(_activeRequestId));
        }
        _flushTokens(assistantIndex);
        _finishDisplay();
        unawaited(_syncHistoryMetadata());
        unawaited(refreshActions());
        break;
    }
    _notify();
  }

  void _recordFirstAnswer() {
    final timer = _firstAnswer;
    if (timer == null) return;
    timer.stop();
    _firstAnswer = null;
    developer.Timeline.instantSync(
      'education.agent.firstAnswer',
      arguments: {'elapsedMs': timer.elapsedMilliseconds},
    );
  }

  void _enqueueToken(String value, int assistantIndex) {
    if (value.isEmpty) return;
    _tokenQueue.write(value);
    _typewriter ??= Timer(
      const Duration(milliseconds: 60),
      () => _flushTokens(assistantIndex),
    );
  }

  void _flushTokens(int index) {
    _typewriter?.cancel();
    _typewriter = null;
    if (_tokenQueue.isEmpty || index >= messages.length) return;
    _appendToAnswer(index, _tokenQueue.toString());
    _tokenQueue.clear();
  }

  /// 把一段增量文本追加到指定回答，并推送给 UI。
  ///
  /// 只在缓冲失效（换了回答）时用现有 content 重建一次，之后都是纯追加。
  void _appendToAnswer(int index, String delta) {
    if (delta.isEmpty || index >= messages.length) return;
    if (_answerBufferIndex != index) {
      _answerBuffer
        ..clear()
        ..write(messages[index].content);
      _answerBufferIndex = index;
    }
    _answerBuffer.write(delta);
    _replaceAssistant(index, _answerBuffer.toString());
  }

  /// 重置流式缓冲（新回答开始或会话切换时调用）。
  void _resetAnswerBuffer() {
    _answerBuffer.clear();
    _answerBufferIndex = -1;
  }

  void _markFailure(String message, int assistantIndex) {
    _errorMessage ??= message;
    status = _errorMessage!;
    if (assistantIndex < messages.length &&
        messages[assistantIndex].content.isEmpty &&
        _tokenQueue.isEmpty) {
      _replaceAssistant(assistantIndex, message);
    }
  }

  void _finishDisplay() {
    _typewriter?.cancel();
    _typewriter = null;
    sending = false;
    status = _errorMessage ?? '';
  }

  void _replaceAssistant(int index, String content) {
    if (index >= messages.length) return;
    messages[index] = messages[index].copyWith(content: content);
    if (!_disposed) streamingAnswer.value = messages[index];
  }

  Future<void> _syncHistoryMetadata() async {
    final id = conversationId;
    if (id == null || _metadataSyncing || _disposed) return;
    _metadataSyncing = true;
    final generation = _streamGeneration;
    try {
      final remote = await _service.getMessages(
        id,
        selectedStudentId: selectedStudentId,
        messageIds: [?_activeUserMessageId, ?_activeAssistantMessageId],
      );
      if (generation != _streamGeneration || sending || _disposed) return;
      final assistantIndex = _activeAssistantIndex;
      if (assistantIndex != null && _activeAssistantMessageId != null) {
        final saved = {for (final message in remote) message.id: message};
        final assistant = saved[_activeAssistantMessageId];
        final user = saved[_activeUserMessageId];
        if (user != null) messages[assistantIndex - 1] = user;
        if (assistant != null && assistant.content.isNotEmpty) {
          final partial = messages[assistantIndex].content;
          final keepLocal =
              _errorMessage != null && partial.startsWith(assistant.content);
          if (!keepLocal) {
            // 整体替换为服务端内容前必须重置缓冲：否则 _answerBuffer 里
            // 仍是旧全文，下次 _appendToAnswer 因 index 未变而直接在旧内容上
            // 追加，导致回答内容重复。
            _resetAnswerBuffer();
          }
          messages[assistantIndex] = keepLocal
              ? assistant.copyWith(content: partial)
              : assistant;
        }
        _notify();
      } else if (remote.isNotEmpty && remote.length == messages.length) {
        if (_errorMessage != null) {
          for (var index = 0; index < remote.length; index++) {
            final local = messages[index];
            if (local.role == 'assistant' &&
                local.content.startsWith(remote[index].content)) {
              remote[index] = remote[index].copyWith(content: local.content);
            }
          }
        }
        messages
          ..clear()
          ..addAll(remote);
        _notify();
      }
    } on Object {
      // 元数据同步失败不影响当前回答。
    } finally {
      _metadataSyncing = false;
    }
  }

  String _statusText(String? agent) => switch (agent) {
    'knowledge' => '正在检索 Agentic RAG 知识库…',
    'analytics' => '正在分析学情数据…',
    'operations' => '正在校验教务操作…',
    'file_vision' => '正在处理文件或图像…',
    _ => '多 Agent 正在协作…',
  };

  void _notify() {
    if (!_disposed) notifyListeners();
  }

  @override
  void dispose() {
    _disposed = true;
    _streamGeneration += 1;
    _subscription?.cancel();
    _typewriter?.cancel();
    _answerDeadline?.cancel();
    _checkpointWrite?.cancel();
    cancelUpload();
    streamingAnswer.dispose();
    super.dispose();
  }
}
