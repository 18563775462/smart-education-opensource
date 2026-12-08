import 'dart:async';

import 'package:yudao_smart_education_app/core/widgets/agent_math_markdown.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_workspace_widgets.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_feedback.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_markdown_plus/flutter_markdown_plus.dart';
import 'package:yudao_smart_education_app/core/models/agent_v2_models.dart';
import 'package:yudao_smart_education_app/core/platform/mobile_platform_adapter.dart';
import 'package:yudao_smart_education_app/core/services/agent_v2_service.dart';
import 'package:yudao_smart_education_app/core/services/agent_v2_session_manager.dart';
import 'package:yudao_smart_education_app/core/utils/error_messages.dart';
import 'package:yudao_smart_education_app/core/utils/json_safe.dart';

const Color _agentBlue = Color(0xFF2563EB);
const Color _agentIndigo = Color(0xFF6D5EF6);
const Color _agentInk = Color(0xFF17243B);
const Color _agentMuted = Color(0xFF71809B);
const Color _agentLine = Color(0xFFE4EAF5);
const Color _agentSoft = Color(0xFFF5F8FE);

class AgentV2ChatScreen extends StatefulWidget {
  const AgentV2ChatScreen({
    required this.audienceLabel,
    this.selectedStudentId,
    this.selectedStudentName,
    this.initialPrompt,
    this.autoSendInitialPrompt = false,
    this.sessionManager,
    this.embedded = false,
    super.key,
  });

  final String audienceLabel;
  final int? selectedStudentId;
  final String? selectedStudentName;
  final String? initialPrompt;

  /// 场景化入口（作业讲解、错题分析）在首帧后自动发送预置问题。
  final bool autoSendInitialPrompt;
  final AgentV2SessionManager? sessionManager;

  /// 作为底部导航的一级页签嵌在角色工作台时，隐藏返回按钮。
  final bool embedded;

  @override
  State<AgentV2ChatScreen> createState() => _AgentV2ChatScreenState();
}

class _AgentV2ChatScreenState extends State<AgentV2ChatScreen> {
  late final AgentV2SessionManager _manager =
      widget.sessionManager ?? AgentV2SessionManager.instance;
  late final TextEditingController _inputController;
  final ScrollController _scrollController = ScrollController();
  late AgentV2SessionState _session;
  bool _followTail = true;
  bool _attachMenuOpen = false;

  List<AgentMessage> get _messages => _session.messages;
  int? get _conversationId => _session.conversationId;
  bool get _sending => _session.sending;
  bool get _uploading => _session.uploading;
  String get _status =>
      _session.status.isEmpty ? _session.approvalNotice : _session.status;
  List<String> get _attachmentNames => _session.attachmentNames;
  List<Map<String, dynamic>> get _actions => _session.actions;

  @override
  void initState() {
    super.initState();
    _inputController = TextEditingController(text: widget.initialPrompt ?? '');
    _inputController.addListener(_scheduleDraftSave);
    _scrollController.addListener(_trackScroll);
    unawaited(_restoreDraft());
    _session = _manager.resumeOrCreate(
      contextKey: _contextKey,
      selectedStudentId: widget.selectedStudentId,
    );
    _manager.select(_session);
    _session.addListener(_onSessionChanged);
    if (!widget.autoSendInitialPrompt) unawaited(_session.restoreLatestTurn());
    unawaited(_recoverCamera());
    if (widget.autoSendInitialPrompt &&
        (widget.initialPrompt?.trim().isNotEmpty ?? false)) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted) _send();
      });
    }
  }

  Timer? _draftSave;
  String? _draftKey;

  Future<void> _restoreDraft() async {
    final storage = _manager.storage;
    if (storage == null) return;
    try {
      final key = await storage.agentStorageKey('draft', _contextKey);
      if (!mounted || key == null) return;
      _draftKey = key;
      if (widget.initialPrompt != null) return;
      final draft = (await storage.readAgentState(key))?['text'];
      if (mounted && _inputController.text.isEmpty && draft is String) {
        _inputController.text = draft;
      }
    } on Object {
      // A draft is optional when platform storage is unavailable.
    }
  }

  void _scheduleDraftSave() {
    _draftSave?.cancel();
    _draftSave = Timer(const Duration(milliseconds: 350), _saveDraft);
  }

  Future<void> _saveDraft() async {
    final key = _draftKey;
    if (key == null) return;
    final text = _inputController.text;
    try {
      await _manager.storage?.saveAgentState(
        key,
        text.isEmpty ? null : {'text': text},
      );
    } on Object {
      // Leave the editor usable when the device cannot save a draft.
    }
  }

  String get _contextKey => widget.selectedStudentId == null
      ? widget.audienceLabel
      : '${widget.audienceLabel}:${widget.selectedStudentId}';

  void _onSessionChanged() {
    if (!mounted) return;
    setState(() {});
  }

  Future<void> _send() async {
    final question = _inputController.text.trim();
    if (_sending || _uploading || question.isEmpty) return;
    if (question.length > 4000) {
      MobileFeedback.showSnackBar(
        context,
        const SnackBar(content: Text('问题不能超过 4000 个字符')),
      );
      return;
    }
    _scrollToBottom();
    _inputController.clear();
    try {
      await _session.send(question);
    } on Object catch (error) {
      if (mounted) {
        MobileFeedback.failure(
        context,
        userMessage(error, action: '发送'),
      );
      }
    }
  }

  Future<void> _pickAttachment({bool photo = false}) async {
    if (_uploading || _sending) return;
    final session = _session;
    String? cameraKey;
    try {
      if (photo && MobilePlatformAdapter.supportsCameraRecovery) {
        cameraKey = await _cameraStateKey();
        if (cameraKey != null) {
          await _saveCameraState(cameraKey, {
            'context': _contextKey,
            'startedAt': DateTime.now().millisecondsSinceEpoch,
          });
        }
        if (!mounted || !identical(session, _session)) return;
      }
      final files = await MobilePlatformAdapter.pickAgentFiles(photo: photo);
      if (!mounted || !identical(session, _session) || session.sending) return;
      await session.uploadFiles(files);
    } on Object catch (error) {
      if (mounted) {
        MobileFeedback.failure(
        context,
        userMessage(error, action: '附件上传'),
      );
      }
    } finally {
      if (cameraKey != null) unawaited(_saveCameraState(cameraKey, null));
    }
  }

  Future<String?> _cameraStateKey() async {
    try {
      return await _manager.storage
          ?.agentStorageKey('camera', 'active')
          .timeout(const Duration(seconds: 2));
    } on Object {
      return null;
    }
  }

  Future<void> _saveCameraState(String key, Map<String, dynamic>? state) async {
    try {
      await _manager.storage
          ?.saveAgentState(key, state)
          .timeout(const Duration(seconds: 2));
    } on Object {
      // The normal camera result still works without the recovery record.
    }
  }

  Future<void> _recoverCamera() async {
    if (!MobilePlatformAdapter.supportsCameraRecovery) return;
    final session = _session;
    final key = await _cameraStateKey();
    if (key == null) return;
    try {
      final state = await _manager.storage?.readAgentState(key);
      final startedAt = state?['startedAt'];
      if (!mounted ||
          !identical(session, _session) ||
          state?['context'] != _contextKey ||
          startedAt is! int) {
        return;
      }
      if (DateTime.now().millisecondsSinceEpoch - startedAt >
          const Duration(hours: 1).inMilliseconds) {
        await _saveCameraState(key, null);
        return;
      }
      final files = await MobilePlatformAdapter.recoverCameraFiles();
      await _saveCameraState(key, null);
      if (!mounted || !identical(session, _session)) return;
      await session.uploadFiles(files);
    } on Object {
      if (mounted) {
        MobileFeedback.showSnackBar(
          context,
          const SnackBar(content: Text('无法找回上次拍照结果，请重新拍摄')),
        );
      }
    }
  }

  Future<void> _takePhoto() => _pickAttachment(photo: true);

  Future<void> _handleAction(Map<String, dynamic> action, bool confirm) async {
    // 无守卫硬转型：action 数据异常时应提示而非崩溃。
    final id = jsonAsIntOrNull(action['id']);
    if (id == null) {
      if (mounted) {
        MobileFeedback.failure(context, '操作数据异常，请刷新后重试');
      }
      return;
    }
    try {
      await _session.handleAction(id, confirm);
      if (mounted) {
        MobileFeedback.showSnackBar(
          context,
          SnackBar(content: Text(confirm ? '操作已确认执行' : '操作已取消')),
        );
      }
    } on Object catch (error) {
      if (mounted) {
        MobileFeedback.failure(
        context,
        userMessage(error, action: '操作'),
      );
      }
    }
  }

  Future<void> _stop() async {
    await _session.stop();
  }

  void _newConversation() {
    _switchSession(
      _manager.createSession(
        contextKey: _contextKey,
        selectedStudentId: widget.selectedStudentId,
      ),
    );
  }

  Future<void> _selectConversation() async {
    final selected = await showModalBottomSheet<AgentConversation>(
      context: context,
      showDragHandle: true,
      builder: (_) => _AgentHistory(
        selectedId: _conversationId,
        load: (before) => _manager.service.getConversations(
          selectedStudentId: widget.selectedStudentId,
          beforeId: before,
        ),
        delete: _deleteConversation,
      ),
    );
    if (selected == null || !mounted) return;
    try {
      final session = await _manager.openConversation(
        selected.id,
        contextKey: _contextKey,
        selectedStudentId: widget.selectedStudentId,
      );
      if (!mounted) return;
      _switchSession(session);
      _scrollToBottom();
    } on Object catch (error) {
      if (!mounted) return;
      MobileFeedback.failure(
        context,
        userMessage(error, action: '加载对话'),
      );
    }
  }

  Future<bool> _deleteConversation(AgentConversation conversation) async {
    final confirmed = await MobileFeedback.confirm(
      context,
      title: '删除对话',
      message: '将删除“${conversation.title}”及其附件、引用和待确认操作记录。',
      confirmLabel: '删除',
      destructive: true,
    );
    if (!mounted || confirmed != true) return false;
    await _manager.deleteConversation(
      conversation.id,
      selectedStudentId: widget.selectedStudentId,
    );
    if (mounted && _conversationId == conversation.id) _newConversation();
    return true;
  }

  void _switchSession(AgentV2SessionState session) {
    _session.removeListener(_onSessionChanged);
    _session = session;
    _followTail = true;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) _scrollToBottom();
    });
    _manager.select(session);
    _session.addListener(_onSessionChanged);
    _manager.trimIdleSessions(keep: session);
    if (mounted) setState(() {});
  }

  void _trackScroll() {
    if (!_scrollController.hasClients) return;
    final atTail = _scrollController.offset <= 48;
    if (atTail != _followTail && mounted) setState(() => _followTail = atTail);
  }

  void _scrollToBottom() {
    if (_scrollController.hasClients) _scrollController.jumpTo(0);
  }

  Future<void> _loadOlder() async {
    try {
      await _session.loadOlderMessages();
    } on Object {
      if (mounted) {
        MobileFeedback.showSnackBar(
          context,
          const SnackBar(content: Text('历史消息加载失败，请重试')),
        );
      }
    }
  }

  Widget _buildBubble(int index) {
    final message = _messages[index];
    if (_sending && index == _session.activeAssistantIndex) {
      return ValueListenableBuilder<AgentMessage?>(
        valueListenable: _session.streamingAnswer,
        builder: (_, live, _) => _MessageBubble(
          message: live ?? message,
          assistantName: _assistantName,
          streaming: true,
        ),
      );
    }
    return _MessageBubble(
      key: message.id == null ? null : ValueKey(message.id),
      message: message,
      assistantName: _assistantName,
      onFeedback: (rating) => _session.sendFeedback(index, rating),
    );
  }

  @override
  void dispose() {
    _session.removeListener(_onSessionChanged);
    _manager.trimIdleSessions();
    if (_draftSave?.isActive ?? false) unawaited(_saveDraft());
    _draftSave?.cancel();
    _inputController.dispose();
    _scrollController.dispose();
    super.dispose();
  }

  String get _assistantName => widget.audienceLabel.contains('教师')
      ? '教学助手'
      : widget.audienceLabel.contains('家长')
      ? '家校助手'
      : '学习助手';
  List<String> get _suggestions => widget.audienceLabel.contains('教师')
      ? const ['班级学情', '备课建议', '作业讲评']
      : widget.audienceLabel.contains('家长')
      ? const ['孩子学情', '学习建议', '家校沟通']
      : const ['知识点讲解', '错题分析', '学习计划'];
  void _suggest(String value) {
    _inputController.text = switch (value) {
      '班级学情' => '请根据我任教班级已授权的成绩和作业记录，分析需要关注的知识点。',
      '备课建议' => '请帮我梳理下一节课的教学重点，并提供分层练习建议。',
      '作业讲评' => '请根据近期作业情况，帮我准备一份作业讲评提纲。',
      '孩子学情' => '请分析当前所选孩子的近期学习情况。',
      '学习建议' => '请根据当前所选孩子的学习记录，给出可执行的学习建议。',
      '家校沟通' => '请帮我整理与老师沟通孩子学习情况时需要关注的问题。',
      '知识点讲解' => '请帮我讲解一个知识点，并用例题帮助我理解。',
      '错题分析' => '请帮我分析近期错题中需要重点巩固的知识点。',
      _ => '请根据我的学习情况，帮我制定一份学习计划。',
    };
    _inputController.selection = TextSelection.collapsed(
      offset: _inputController.text.length,
    );
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: const Color(0xFFF4F7FE),
      appBar: AppBar(
        backgroundColor: _agentBlue,
        automaticallyImplyLeading: !widget.embedded,
        elevation: 0,
        scrolledUnderElevation: 0,
        surfaceTintColor: Colors.transparent,
        foregroundColor: Colors.white,
        systemOverlayStyle: SystemUiOverlayStyle.light,
        titleSpacing: widget.embedded ? 20 : 0,
        flexibleSpace: const DecoratedBox(
          decoration: BoxDecoration(
            gradient: LinearGradient(
              colors: <Color>[_agentBlue, _agentIndigo],
              begin: Alignment.topLeft,
              end: Alignment.bottomRight,
            ),
          ),
        ),
        title: Row(
          children: [
            Container(
              width: 38,
              height: 38,
              decoration: BoxDecoration(
                color: Colors.white.withValues(alpha: 0.16),
                borderRadius: BorderRadius.circular(13),
                border: Border.all(color: Colors.white.withValues(alpha: 0.32)),
              ),
              child: const Icon(
                Icons.auto_awesome_rounded,
                color: Colors.white,
                size: 22,
              ),
            ),
            const SizedBox(width: 11),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                mainAxisSize: MainAxisSize.min,
                children: [
                  Text(
                    _assistantName,
                    style: const TextStyle(
                      color: Colors.white,
                      fontSize: 18,
                      fontWeight: FontWeight.w800,
                    ),
                  ),
                  const SizedBox(height: 2),
                  Row(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Container(
                        width: 6,
                        height: 6,
                        decoration: const BoxDecoration(
                          color: Color(0xFF6EE7B7),
                          shape: BoxShape.circle,
                        ),
                      ),
                      const SizedBox(width: 5),
                      Text(
                        '在线 · 你的专属智能助手',
                        style: TextStyle(
                          color: Colors.white.withValues(alpha: 0.82),
                          fontSize: 11,
                        ),
                      ),
                    ],
                  ),
                ],
              ),
            ),
          ],
        ),
        actions: [
          _AgentHeaderButton(
            tooltip: '新对话',
            icon: Icons.add_comment_outlined,
            onPressed: _newConversation,
          ),
          _AgentHeaderButton(
            tooltip: '历史对话',
            icon: Icons.history_rounded,
            onPressed: _selectConversation,
          ),
          const SizedBox(width: 8),
        ],
      ),
      body: Column(
        children: <Widget>[
          Expanded(
            child: _messages.isEmpty
                ? _EmptyAgent(
                    name: _assistantName,
                    suggestions: _suggestions,
                    onSuggestion: _suggest,
                  )
                : ListView.builder(
                    controller: _scrollController,
                    reverse: true,
                    padding: const EdgeInsets.fromLTRB(16, 16, 16, 12),
                    itemCount:
                        _messages.length + (_session.hasOlderMessages ? 1 : 0),
                    itemBuilder: (_, index) {
                      if (index < _messages.length) {
                        return _buildBubble(_messages.length - 1 - index);
                      }
                      return TextButton(
                        onPressed: _sending || _session.loadingOlderMessages
                            ? null
                            : _loadOlder,
                        child: Text(
                          _session.loadingOlderMessages ? '正在加载…' : '加载更早消息',
                        ),
                      );
                    },
                  ),
          ),
          if (!_followTail)
            Align(
              alignment: Alignment.centerRight,
              child: TextButton.icon(
                onPressed: _scrollToBottom,
                icon: const Icon(Icons.keyboard_arrow_down),
                label: const Text('返回最新'),
              ),
            ),
          if (_actions.isNotEmpty)
            SizedBox(
              height: 150,
              child: ListView(
                scrollDirection: Axis.horizontal,
                padding: const EdgeInsets.fromLTRB(16, 0, 6, 8),
                children: _actions
                    .map(
                      (action) => Container(
                        width: 300,
                        margin: const EdgeInsets.only(right: 10),
                        padding: const EdgeInsets.fromLTRB(14, 11, 14, 6),
                        decoration: BoxDecoration(
                          color: Colors.white,
                          borderRadius: BorderRadius.circular(18),
                          border: Border.all(color: _agentLine),
                          boxShadow: const <BoxShadow>[
                            BoxShadow(
                              color: Color(0x0F17243B),
                              blurRadius: 18,
                              offset: Offset(0, 8),
                            ),
                          ],
                        ),
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: <Widget>[
                            Row(
                              children: <Widget>[
                                Container(
                                  padding: const EdgeInsets.symmetric(
                                    horizontal: 8,
                                    vertical: 4,
                                  ),
                                  decoration: BoxDecoration(
                                    color: const Color(0xFFFFF3E6),
                                    borderRadius: BorderRadius.circular(8),
                                  ),
                                  child: const Text(
                                    '待确认操作',
                                    style: TextStyle(
                                      fontSize: 11,
                                      fontWeight: FontWeight.w700,
                                      color: Color(0xFFB45309),
                                    ),
                                  ),
                                ),
                                const Spacer(),
                                const Icon(
                                  Icons.task_alt_rounded,
                                  size: 17,
                                  color: Color(0xFF9AA6BA),
                                ),
                              ],
                            ),
                            const SizedBox(height: 6),
                            Expanded(
                              child: Text(
                                action['preview']?.toString() ??
                                    action['actionType']?.toString() ??
                                    '业务操作',
                                maxLines: 3,
                                overflow: TextOverflow.ellipsis,
                                style: const TextStyle(
                                  color: _agentInk,
                                  fontSize: 13,
                                  height: 1.4,
                                ),
                              ),
                            ),
                            Row(
                              mainAxisAlignment: MainAxisAlignment.end,
                              children: <Widget>[
                                TextButton(
                                  onPressed: () => _handleAction(action, false),
                                  child: const Text('取消'),
                                ),
                                FilledButton(
                                  onPressed: () => _handleAction(action, true),
                                  style: FilledButton.styleFrom(
                                    backgroundColor: _agentBlue,
                                  ),
                                  child: const Text('确认'),
                                ),
                              ],
                            ),
                          ],
                        ),
                      ),
                    )
                    .toList(),
              ),
            ),
          if (_uploading)
            Row(
              mainAxisAlignment: MainAxisAlignment.end,
              children: [
                Text(
                  _session.uploadPercent == null
                      ? '正在检查附件'
                      : '上传 ${_session.uploadPercent}%',
                ),
                TextButton(
                  onPressed: _session.cancelUpload,
                  child: const Text('取消上传'),
                ),
              ],
            ),
          if (_session.canRecover)
            Align(
              alignment: Alignment.centerRight,
              child: TextButton.icon(
                onPressed: _session.recoverTurn,
                icon: const Icon(Icons.refresh),
                label: const Text('恢复本轮'),
              ),
            ),
          if (_status.isNotEmpty)
            Padding(
              padding: const EdgeInsets.fromLTRB(18, 4, 18, 8),
              child: Row(
                children: <Widget>[
                  if (_sending)
                    const SizedBox.square(
                      dimension: 14,
                      child: CircularProgressIndicator(
                        strokeWidth: 2,
                        color: _agentBlue,
                      ),
                    ),
                  if (_sending) const SizedBox(width: 8),
                  Flexible(
                    child: Container(
                      padding: const EdgeInsets.symmetric(
                        horizontal: 10,
                        vertical: 6,
                      ),
                      decoration: BoxDecoration(
                        color: const Color(0xFFEDF3FF),
                        borderRadius: BorderRadius.circular(10),
                      ),
                      child: Text(
                        _status,
                        style: const TextStyle(
                          color: Color(0xFF34435B),
                          fontSize: 12,
                          height: 1.4,
                        ),
                      ),
                    ),
                  ),
                ],
              ),
            ),
          SafeArea(
            top: false,
            child: Padding(
              padding: const EdgeInsets.fromLTRB(12, 6, 12, 8),
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  if (_messages.isNotEmpty) ...[
                    SizedBox(
                      height: 36,
                      child: ScrollConfiguration(
                        behavior: ScrollConfiguration.of(
                          context,
                        ).copyWith(scrollbars: false),
                        child: ListView.separated(
                          scrollDirection: Axis.horizontal,
                          padding: EdgeInsets.zero,
                          physics: const ClampingScrollPhysics(),
                          itemCount: _suggestions.length,
                          separatorBuilder: (_, _) => const SizedBox(width: 8),
                          itemBuilder: (context, index) {
                            final text = _suggestions[index];
                            return TextButton(
                              onPressed: _sending ? null : () => _suggest(text),
                              style: TextButton.styleFrom(
                                foregroundColor: _agentBlue,
                                backgroundColor: const Color(0xFFEDF3FF),
                                padding: const EdgeInsets.symmetric(
                                  horizontal: 13,
                                ),
                                minimumSize: const Size(0, 32),
                                shape: RoundedRectangleBorder(
                                  borderRadius: BorderRadius.circular(12),
                                ),
                              ),
                              child: Text(
                                text,
                                style: const TextStyle(
                                  fontSize: 12,
                                  fontWeight: FontWeight.w600,
                                ),
                              ),
                            );
                          },
                        ),
                      ),
                    ),
                    const SizedBox(height: 6),
                  ],
                  Container(
                    padding: const EdgeInsets.fromLTRB(12, 2, 6, 2),
                    decoration: BoxDecoration(
                      color: Colors.white,
                      borderRadius: BorderRadius.circular(18),
                      border: Border.all(color: const Color(0xFFE1E8F6)),
                    ),
                    child: Column(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        if (_attachmentNames.isNotEmpty)
                          Align(
                            alignment: Alignment.centerLeft,
                            child: Padding(
                              padding: const EdgeInsets.only(top: 6),
                              child: Wrap(
                                spacing: 6,
                                children: _attachmentNames
                                    .map(
                                      (name) => Chip(
                                        visualDensity: VisualDensity.compact,
                                        backgroundColor: _agentSoft,
                                        side: const BorderSide(
                                          color: _agentLine,
                                        ),
                                        labelStyle: const TextStyle(
                                          fontSize: 11,
                                          color: Color(0xFF4B5B76),
                                        ),
                                        label: Text(
                                          name,
                                          overflow: TextOverflow.ellipsis,
                                        ),
                                      ),
                                    )
                                    .toList(),
                              ),
                            ),
                          ),
                        TextField(
                          controller: _inputController,
                          minLines: 1,
                          maxLines: 5,
                          maxLength: 4000,
                          textAlignVertical: TextAlignVertical.center,
                          style: const TextStyle(
                            fontSize: 14,
                            color: _agentInk,
                            height: 1.5,
                          ),
                          decoration: InputDecoration(
                            hintText: widget.audienceLabel.contains('教师')
                                ? '输入问题，或添加教学资料…'
                                : '输入问题，或添加相关资料…',
                            hintStyle: const TextStyle(
                              fontSize: 13,
                              color: Color(0xFF8B96A8),
                            ),
                            counterText: '',
                            border: InputBorder.none,
                            enabledBorder: InputBorder.none,
                            focusedBorder: InputBorder.none,
                            filled: false,
                            contentPadding: const EdgeInsets.symmetric(
                              vertical: 10,
                            ),
                          ),
                          onSubmitted: (_) => _sending ? null : _send(),
                        ),
                        Row(
                          children: [
                            const Spacer(),
                            SizedBox.square(
                              dimension: 36,
                              child: IconButton(
                                tooltip: _attachMenuOpen ? '收起' : '添加图片或文件',
                                padding: EdgeInsets.zero,
                                style: IconButton.styleFrom(
                                  backgroundColor: _agentSoft,
                                  shape: RoundedRectangleBorder(
                                    borderRadius: BorderRadius.circular(12),
                                  ),
                                ),
                                onPressed: _uploading || _sending
                                    ? null
                                    : () => setState(
                                        () =>
                                            _attachMenuOpen = !_attachMenuOpen,
                                      ),
                                icon: _uploading
                                    ? const SizedBox.square(
                                        dimension: 16,
                                        child: CircularProgressIndicator(
                                          strokeWidth: 2,
                                          color: _agentBlue,
                                        ),
                                      )
                                    : Icon(
                                        _attachMenuOpen
                                            ? Icons.close_rounded
                                            : Icons.add_rounded,
                                        size: 21,
                                        color: const Color(0xFF4B5B76),
                                      ),
                              ),
                            ),
                            const SizedBox(width: 8),
                            Tooltip(
                              message: _sending ? '停止' : '发送',
                              child: Material(
                                color: Colors.transparent,
                                child: InkWell(
                                  borderRadius: BorderRadius.circular(12),
                                  onTap: _uploading
                                      ? null
                                      : _sending
                                      ? _stop
                                      : _send,
                                  child: Ink(
                                    width: 44,
                                    height: 38,
                                    decoration: BoxDecoration(
                                      gradient: const LinearGradient(
                                        colors: <Color>[
                                          _agentBlue,
                                          _agentIndigo,
                                        ],
                                        begin: Alignment.topLeft,
                                        end: Alignment.bottomRight,
                                      ),
                                      borderRadius: BorderRadius.circular(12),
                                    ),
                                    child: Icon(
                                      _sending
                                          ? Icons.stop_rounded
                                          : Icons.send_rounded,
                                      color: Colors.white,
                                      size: 19,
                                    ),
                                  ),
                                ),
                              ),
                            ),
                          ],
                        ),
                      ],
                    ),
                  ),
                  AnimatedSize(
                    duration: const Duration(milliseconds: 180),
                    curve: Curves.easeOut,
                    alignment: Alignment.topCenter,
                    child: _attachMenuOpen
                        ? Padding(
                            padding: const EdgeInsets.only(top: 8),
                            child: Row(
                              children: [
                                if (MobilePlatformAdapter.supportsImageInput)
                                  Expanded(
                                    child: _ComposerAction(
                                      icon: Icons.image_outlined,
                                      label: '图片',
                                      hint: MobilePlatformAdapter
                                          .imageInputTooltip,
                                      onTap: () {
                                        setState(() => _attachMenuOpen = false);
                                        _takePhoto();
                                      },
                                    ),
                                  ),
                                if (MobilePlatformAdapter.supportsImageInput)
                                  const SizedBox(width: 8),
                                Expanded(
                                  child: _ComposerAction(
                                    icon: Icons.attach_file_rounded,
                                    label: '文件',
                                    hint: '选择文件',
                                    onTap: () {
                                      setState(() => _attachMenuOpen = false);
                                      _pickAttachment();
                                    },
                                  ),
                                ),
                              ],
                            ),
                          )
                        : const SizedBox(width: double.infinity),
                  ),
                ],
              ),
            ),
          ),
        ],
      ),
    );
  }
}

class _AgentHistory extends StatefulWidget {
  const _AgentHistory({
    required this.selectedId,
    required this.load,
    required this.delete,
  });

  final int? selectedId;
  final Future<List<AgentConversation>> Function(int?) load;
  final Future<bool> Function(AgentConversation) delete;

  @override
  State<_AgentHistory> createState() => _AgentHistoryState();
}

class _AgentHistoryState extends State<_AgentHistory> {
  final _conversations = <AgentConversation>[];
  int? _before;
  bool _loading = false;
  bool _hasMore = true;
  bool _failed = false;

  @override
  void initState() {
    super.initState();
    unawaited(_load());
  }

  Future<void> _load() async {
    if (_loading) return;
    setState(() {
      _loading = true;
      _failed = false;
    });
    try {
      final page = await widget.load(_before);
      if (!mounted) return;
      setState(() {
        _conversations.addAll(page);
        if (page.isNotEmpty) _before = page.last.id;
        _hasMore = page.length == AgentV2Service.historyPageSize;
      });
    } on Object {
      if (mounted) setState(() => _failed = true);
    } finally {
      if (mounted) setState(() => _loading = false);
    }
  }

  Future<void> _delete(AgentConversation item) async {
    try {
      if (await widget.delete(item) && mounted) {
        setState(
          () => _conversations.removeWhere((entry) => entry.id == item.id),
        );
      }
    } on Object {
      if (mounted) {
        MobileFeedback.showSnackBar(
          context,
          const SnackBar(content: Text('删除失败，请重试')),
        );
      }
    }
  }

  @override
  Widget build(BuildContext context) => ListView.builder(
    itemCount: _conversations.length + 2,
    itemBuilder: (context, index) {
      if (index == 0) return const ListTile(title: Text('历史对话'));
      if (index > _conversations.length) {
        if (_loading) return const Center(child: CircularProgressIndicator());
        if (_failed || _hasMore) {
          return TextButton(
            onPressed: _load,
            child: Text(_failed ? '加载失败，重试' : '加载更多对话'),
          );
        }
        return _conversations.isEmpty
            ? const WorkspaceEmpty(
                title: '暂无历史对话',
                description: '发送问题后会保存记录。',
                icon: Icons.forum_outlined,
              )
            : const SizedBox.shrink();
      }
      final item = _conversations[index - 1];
      return ListTile(
        selected: item.id == widget.selectedId,
        title: Text(item.title, maxLines: 2, overflow: TextOverflow.ellipsis),
        onTap: () => Navigator.pop(context, item),
        trailing: IconButton(
          tooltip: '删除对话',
          icon: const Icon(Icons.delete_outline),
          onPressed: () => _delete(item),
        ),
      );
    },
  );
}

class _AgentHeaderButton extends StatelessWidget {
  const _AgentHeaderButton({
    required this.tooltip,
    required this.icon,
    required this.onPressed,
  });

  final String tooltip;
  final IconData icon;
  final VoidCallback onPressed;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.only(left: 6),
    child: IconButton(
      tooltip: tooltip,
      onPressed: onPressed,
      style: IconButton.styleFrom(
        backgroundColor: Colors.white.withValues(alpha: 0.16),
        foregroundColor: Colors.white,
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(12)),
        minimumSize: const Size(38, 38),
      ),
      icon: Icon(icon, size: 20),
    ),
  );
}

class _EmptyAgent extends StatelessWidget {
  const _EmptyAgent({
    required this.name,
    required this.suggestions,
    required this.onSuggestion,
  });
  final String name;
  final List<String> suggestions;
  final ValueChanged<String> onSuggestion;
  @override
  Widget build(BuildContext context) => LayoutBuilder(
    builder: (context, constraints) => SingleChildScrollView(
      child: Center(
        child: ConstrainedBox(
          constraints: const BoxConstraints(maxWidth: 560),
          child: Padding(
            padding: const EdgeInsets.fromLTRB(20, 16, 20, 20),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Container(
                  width: double.infinity,
                  padding: const EdgeInsets.fromLTRB(20, 18, 20, 20),
                  decoration: BoxDecoration(
                    gradient: const LinearGradient(
                      colors: <Color>[_agentBlue, _agentIndigo],
                      begin: Alignment.topLeft,
                      end: Alignment.bottomRight,
                    ),
                    borderRadius: BorderRadius.circular(24),
                    boxShadow: const <BoxShadow>[
                      BoxShadow(
                        color: Color(0x332563EB),
                        blurRadius: 26,
                        offset: Offset(0, 12),
                      ),
                    ],
                  ),
                  child: Stack(
                    clipBehavior: Clip.none,
                    children: [
                      const Positioned(
                        top: -34,
                        right: -26,
                        child: _AgentOrb(size: 96, opacity: 0.16),
                      ),
                      const Positioned(
                        bottom: -40,
                        right: 46,
                        child: _AgentOrb(size: 74, opacity: 0.10),
                      ),
                      Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Row(
                            children: [
                              Container(
                                width: 48,
                                height: 48,
                                decoration: BoxDecoration(
                                  color: Colors.white.withValues(alpha: 0.18),
                                  borderRadius: BorderRadius.circular(16),
                                  border: Border.all(
                                    color: Colors.white.withValues(alpha: 0.35),
                                  ),
                                ),
                                child: const Icon(
                                  Icons.auto_awesome_rounded,
                                  color: Colors.white,
                                  size: 26,
                                ),
                              ),
                              const SizedBox(width: 12),
                              Container(
                                padding: const EdgeInsets.symmetric(
                                  horizontal: 10,
                                  vertical: 5,
                                ),
                                decoration: BoxDecoration(
                                  color: Colors.white.withValues(alpha: 0.16),
                                  borderRadius: BorderRadius.circular(20),
                                ),
                                child: const Text(
                                  'AI 学习伙伴',
                                  style: TextStyle(
                                    color: Colors.white,
                                    fontSize: 11,
                                    fontWeight: FontWeight.w600,
                                  ),
                                ),
                              ),
                            ],
                          ),
                          const SizedBox(height: 17),
                          Text(
                            '你好，我是$name',
                            style: const TextStyle(
                              color: Colors.white,
                              fontSize: 24,
                              fontWeight: FontWeight.w900,
                              height: 1.25,
                            ),
                          ),
                          const SizedBox(height: 8),
                          Text(
                            '把问题交给我，一起找到清晰的思路。',
                            style: TextStyle(
                              color: Colors.white.withValues(alpha: 0.82),
                              fontSize: 13,
                              height: 1.6,
                            ),
                          ),
                        ],
                      ),
                    ],
                  ),
                ),
                const SizedBox(height: 20),
                Row(
                  children: [
                    const Text(
                      '可以从这些问题开始',
                      style: TextStyle(
                        color: _agentMuted,
                        fontSize: 11,
                        fontWeight: FontWeight.w700,
                        letterSpacing: 0.3,
                      ),
                    ),
                    const SizedBox(width: 8),
                    Expanded(child: Container(height: 1, color: _agentLine)),
                  ],
                ),
                const SizedBox(height: 12),
                for (var i = 0; i < suggestions.length; i++) ...[
                  _AgentSuggestionTile(
                    label: suggestions[i],
                    icon: _suggestionIcon(suggestions[i]),
                    color: _suggestionColor(i),
                    onTap: () => onSuggestion(suggestions[i]),
                  ),
                  if (i != suggestions.length - 1) const SizedBox(height: 10),
                ],
              ],
            ),
          ),
        ),
      ),
    ),
  );
}

class _AgentOrb extends StatelessWidget {
  const _AgentOrb({required this.size, required this.opacity});

  final double size;
  final double opacity;

  @override
  Widget build(BuildContext context) => Container(
    width: size,
    height: size,
    decoration: BoxDecoration(
      shape: BoxShape.circle,
      color: Colors.white.withValues(alpha: opacity),
    ),
  );
}

class _AgentSuggestionTile extends StatelessWidget {
  const _AgentSuggestionTile({
    required this.label,
    required this.icon,
    required this.color,
    required this.onTap,
  });

  final String label;
  final IconData icon;
  final Color color;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) => Material(
    color: Colors.white,
    borderRadius: BorderRadius.circular(18),
    clipBehavior: Clip.antiAlias,
    child: InkWell(
      borderRadius: BorderRadius.circular(18),
      onTap: onTap,
      child: Container(
        padding: const EdgeInsets.fromLTRB(13, 12, 12, 12),
        decoration: BoxDecoration(
          borderRadius: BorderRadius.circular(18),
          border: Border.all(color: _agentLine),
          boxShadow: const <BoxShadow>[
            BoxShadow(
              color: Color(0x0A17243B),
              blurRadius: 12,
              offset: Offset(0, 4),
            ),
          ],
        ),
        child: Row(
          children: [
            Container(
              width: 40,
              height: 40,
              decoration: BoxDecoration(
                gradient: LinearGradient(
                  colors: <Color>[
                    color.withValues(alpha: 0.16),
                    color.withValues(alpha: 0.06),
                  ],
                ),
                borderRadius: BorderRadius.circular(13),
              ),
              child: Icon(icon, size: 20, color: color),
            ),
            const SizedBox(width: 12),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                mainAxisSize: MainAxisSize.min,
                children: <Widget>[
                  Text(
                    label,
                    style: const TextStyle(
                      color: _agentInk,
                      fontSize: 14,
                      fontWeight: FontWeight.w700,
                    ),
                  ),
                  const SizedBox(height: 3),
                  Text(
                    _suggestionSubtitle(label),
                    style: const TextStyle(
                      color: _agentMuted,
                      fontSize: 11,
                      height: 1.4,
                    ),
                  ),
                ],
              ),
            ),
            Container(
              width: 28,
              height: 28,
              decoration: const BoxDecoration(
                color: _agentSoft,
                shape: BoxShape.circle,
              ),
              child: const Icon(
                Icons.north_east_rounded,
                size: 15,
                color: _agentMuted,
              ),
            ),
          ],
        ),
      ),
    ),
  );
}

IconData _suggestionIcon(String label) => switch (label) {
  '班级学情' => Icons.insights_rounded,
  '备课建议' => Icons.menu_book_rounded,
  '作业讲评' => Icons.rate_review_rounded,
  '孩子学情' => Icons.family_restroom_rounded,
  '学习建议' => Icons.tips_and_updates_rounded,
  '家校沟通' => Icons.forum_rounded,
  '知识点讲解' => Icons.lightbulb_rounded,
  '错题分析' => Icons.fact_check_rounded,
  '学习计划' => Icons.event_note_rounded,
  _ => Icons.auto_awesome_rounded,
};

String _suggestionSubtitle(String label) => switch (label) {
  '班级学情' => '定位班级共性薄弱点',
  '备课建议' => '快速梳理下一课重点',
  '作业讲评' => '生成可直接使用的讲评提纲',
  '孩子学情' => '看懂近期成绩与作业变化',
  '学习建议' => '给出可执行的家庭辅导建议',
  '家校沟通' => '整理与老师沟通的关键要点',
  '知识点讲解' => '用例题把难点讲清楚',
  '错题分析' => '找出需要重点巩固的知识点',
  '学习计划' => '按节奏安排每日学习任务',
  _ => '点一下，快速开始对话',
};

Color _suggestionColor(int index) =>
    const <Color>[_agentBlue, _agentIndigo, Color(0xFF0E9F8F)][index % 3];

class _MessageBubble extends StatelessWidget {
  const _MessageBubble({
    required this.message,
    this.onFeedback,
    this.streaming = false,
    super.key,
    required this.assistantName,
  });

  final AgentMessage message;
  final bool streaming;
  final String assistantName;
  final ValueChanged<int>? onFeedback;

  @override
  Widget build(BuildContext context) {
    final isUser = message.role == 'user';
    return Align(
      alignment: isUser ? Alignment.centerRight : Alignment.centerLeft,
      child: Container(
        constraints: BoxConstraints(
          maxWidth: isUser
              ? (MediaQuery.sizeOf(context).width * .82).clamp(0, 560)
              : 640,
        ),
        margin: const EdgeInsets.only(bottom: 20),
        padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 15),
        decoration: BoxDecoration(
          gradient: isUser
              ? const LinearGradient(
                  colors: <Color>[Color(0xFF2563EB), Color(0xFF5B8CFF)],
                  begin: Alignment.topLeft,
                  end: Alignment.bottomRight,
                )
              : null,
          color: isUser ? null : Colors.white,
          borderRadius: BorderRadius.only(
            topLeft: Radius.circular(isUser ? 18 : 6),
            topRight: Radius.circular(isUser ? 6 : 18),
            bottomLeft: const Radius.circular(18),
            bottomRight: const Radius.circular(18),
          ),
          border: isUser ? null : Border.all(color: const Color(0xFFE6ECF8)),
          boxShadow: <BoxShadow>[
            BoxShadow(
              color: isUser ? const Color(0x2E2563EB) : const Color(0x0F17243B),
              blurRadius: 18,
              offset: const Offset(0, 8),
            ),
          ],
        ),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            if (!isUser) ...[
              Row(
                mainAxisSize: MainAxisSize.min,
                children: [
                  Container(
                    width: 26,
                    height: 26,
                    decoration: BoxDecoration(
                      gradient: const LinearGradient(
                        colors: <Color>[_agentBlue, _agentIndigo],
                      ),
                      borderRadius: BorderRadius.circular(8),
                    ),
                    child: const Icon(
                      Icons.auto_awesome_rounded,
                      size: 15,
                      color: Colors.white,
                    ),
                  ),
                  const SizedBox(width: 7),
                  Text(
                    assistantName,
                    style: const TextStyle(
                      color: Color(0xFF17243B),
                      fontSize: 12,
                      fontWeight: FontWeight.w700,
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 12),
            ],
            if (isUser || streaming || message.content.isEmpty)
              Text(
                message.content.isEmpty ? '…' : message.content,
                style: TextStyle(
                  color: isUser ? Colors.white : null,
                  height: 1.5,
                ),
              )
            else
              _AgentMarkdown(data: message.content),
            if (!isUser && message.citations.isNotEmpty) ...<Widget>[
              const SizedBox(height: 12),
              Container(
                width: double.infinity,
                padding: const EdgeInsets.fromLTRB(12, 10, 12, 10),
                decoration: BoxDecoration(
                  color: _agentSoft,
                  borderRadius: BorderRadius.circular(12),
                  border: Border.all(color: _agentLine),
                ),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    const Row(
                      children: <Widget>[
                        Icon(
                          Icons.menu_book_rounded,
                          size: 14,
                          color: _agentBlue,
                        ),
                        SizedBox(width: 6),
                        Text(
                          '参考来源',
                          style: TextStyle(
                            fontSize: 11,
                            fontWeight: FontWeight.w700,
                            color: _agentMuted,
                          ),
                        ),
                      ],
                    ),
                    ...message.citations.map(
                      (citation) => Padding(
                        padding: const EdgeInsets.only(top: 5),
                        child: Text(
                          '• ${citation.title}${citation.excerpt.isEmpty ? '' : '：${citation.excerpt}'}',
                          maxLines: 2,
                          overflow: TextOverflow.ellipsis,
                          style: const TextStyle(
                            fontSize: 11,
                            color: _agentMuted,
                            height: 1.45,
                          ),
                        ),
                      ),
                    ),
                  ],
                ),
              ),
            ],
            if (!isUser && message.content.isNotEmpty)
              Row(
                mainAxisSize: MainAxisSize.min,
                children: <Widget>[
                  IconButton(
                    tooltip: '复制',
                    visualDensity: VisualDensity.compact,
                    onPressed: () async {
                      await Clipboard.setData(
                        ClipboardData(text: message.content),
                      );
                      if (context.mounted) {
                        MobileFeedback.showSnackBar(
                          context,
                          const SnackBar(content: Text('已复制回答')),
                        );
                      }
                    },
                    icon: const Icon(
                      Icons.copy_outlined,
                      size: 16,
                      color: Color(0xFF72809B),
                    ),
                  ),
                  if (message.id != null)
                    IconButton(
                      visualDensity: VisualDensity.compact,
                      tooltip: '有帮助',
                      color: message.feedbackRating == 1
                          ? const Color(0xFF2563EB)
                          : const Color(0xFF72809B),
                      onPressed: () => onFeedback?.call(1),
                      icon: Icon(
                        message.feedbackRating == 1
                            ? Icons.thumb_up
                            : Icons.thumb_up_outlined,
                        size: 18,
                      ),
                    ),
                  if (message.id != null)
                    IconButton(
                      visualDensity: VisualDensity.compact,
                      tooltip: '需要改进',
                      color: message.feedbackRating == -1
                          ? const Color(0xFF2563EB)
                          : const Color(0xFF72809B),
                      onPressed: () => onFeedback?.call(-1),
                      icon: Icon(
                        message.feedbackRating == -1
                            ? Icons.thumb_down
                            : Icons.thumb_down_outlined,
                        size: 18,
                      ),
                    ),
                ],
              ),
          ],
        ),
      ),
    );
  }
}

class _AgentMarkdown extends StatelessWidget {
  const _AgentMarkdown({required this.data});

  final String data;

  /// 正文颜色（与设计稿一致）。
  static const Color _ink = Color(0xFF17243B);

  /// 缓存的 Markdown 样式表。
  ///
  /// 原先在 `build` 里每次重建：`ThemeData.light().copyWith(...)` +
  /// `MarkdownStyleSheet.fromTheme(...)` + 十余项 `copyWith`，
  /// 流式输出时该 Widget 每 60ms 重建一次，等于每帧都在重建样式对象。
  ///
  /// 样式表本身只依赖固定字号/字重与 `_ink` 常量，可安全缓存为 static。
  /// 注意**不能**用 `Typography.material2021().black` 构造 theme——
  /// 那是未应用字体的裸 TextTheme，`bodyMedium` 可能为 null，
  /// 会让 Markdown 的 `p` 样式丢失、正文不渲染（已踩过）。
  static final MarkdownStyleSheet _styleSheet = _buildStyleSheet();
  static final TextStyle? _bodyStyle = _buildBodyStyle();

  static ThemeData _buildTheme() {
    // ⚠️ 关键：`Typography.material2021().black` 的 bodyMedium **没有 fontSize**
    // （它是"待应用字体"的裸样式，只有 family/color），而
    // `MarkdownStyleSheet.fromTheme` 内部断言 `theme.textTheme.bodyMedium.fontSize != null`，
    // 一旦为 null 会直接抛断言失败、整段 Markdown 不渲染。
    // 因此这里用 englishLike + dense 合并出带字号的完整 TextTheme。
    final base = Typography.material2021();
    final merged = base.englishLike.merge(base.dense);
    // 必须显式指定 fontFamily：SDK 的 `_M3Typography` 全部 inherit:false
    // 且不带 fontFamily，若不补会回落到系统默认字体（iOS 上是 SF UI），
    // 与全站 Outfit 不一致。
    final textTheme = merged.apply(
      bodyColor: _ink,
      displayColor: _ink,
      fontFamily: 'Outfit',
    );
    return ThemeData.light().copyWith(textTheme: textTheme);
  }

  static TextStyle? _buildBodyStyle() {
    final style = _buildTheme().textTheme.bodyMedium;
    // 兜底：即使主题里没有 bodyMedium，也给出带字号的样式，
    // 避免 Markdown 因 p 为 null 或 fontSize 缺失而不显示内容。
    return (style ?? const TextStyle(fontSize: 14)).copyWith(
      height: 1.55,
      color: _ink,
    );
  }

  static MarkdownStyleSheet _buildStyleSheet() {
    final theme = _buildTheme();
    final bodyStyle = _buildBodyStyle();
    return MarkdownStyleSheet.fromTheme(theme).copyWith(
        p: bodyStyle,
        h1: theme.textTheme.headlineSmall?.copyWith(
          color: const Color(0xFF17243B),
          fontWeight: FontWeight.w800,
        ),
        h2: theme.textTheme.titleLarge?.copyWith(
          color: const Color(0xFF17243B),
          fontWeight: FontWeight.w800,
        ),
        h3: theme.textTheme.titleMedium?.copyWith(
          color: const Color(0xFF17243B),
          fontWeight: FontWeight.w700,
        ),
        listBullet: bodyStyle,
        strong: bodyStyle?.copyWith(fontWeight: FontWeight.w800),
        blockquote: bodyStyle?.copyWith(
          color: theme.colorScheme.onSurfaceVariant,
        ),
        tableHead: theme.textTheme.labelLarge?.copyWith(
          fontWeight: FontWeight.w800,
        ),
        tableBody: theme.textTheme.bodySmall?.copyWith(height: 1.4),
        tableBorder: TableBorder.all(
          color: theme.colorScheme.outlineVariant,
          width: 0.8,
        ),
        tableCellsPadding: const EdgeInsets.symmetric(
          horizontal: 8,
          vertical: 7,
        ),
        code: theme.textTheme.bodySmall?.copyWith(
          fontFamily: 'monospace',
          backgroundColor: theme.colorScheme.surfaceContainerHigh,
        ),
    );
  }

  @override
  Widget build(BuildContext context) => AgentMathMarkdown(
    data: data,
    bodyStyle: _bodyStyle,
    selectable: true,
    styleSheet: _styleSheet,
  );
}

/// 输入框下方展开的附件入口（图片 / 文件）。
class _ComposerAction extends StatelessWidget {
  const _ComposerAction({
    required this.icon,
    required this.label,
    required this.hint,
    required this.onTap,
  });

  final IconData icon;
  final String label;
  final String hint;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return Material(
      color: Colors.white,
      borderRadius: BorderRadius.circular(14),
      child: InkWell(
        onTap: onTap,
        borderRadius: BorderRadius.circular(14),
        child: Container(
          padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 10),
          decoration: BoxDecoration(
            borderRadius: BorderRadius.circular(14),
            border: Border.all(color: const Color(0xFFE1E8F6)),
          ),
          child: Row(
            children: <Widget>[
              Icon(icon, size: 19, color: _agentBlue),
              const SizedBox(width: 8),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  mainAxisSize: MainAxisSize.min,
                  children: <Widget>[
                    Text(
                      label,
                      style: const TextStyle(
                        color: Color(0xFF17243B),
                        fontSize: 13,
                        fontWeight: FontWeight.w700,
                      ),
                    ),
                    Text(
                      hint,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: const TextStyle(
                        color: Color(0xFF8B96A8),
                        fontSize: 10,
                      ),
                    ),
                  ],
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}
