import 'dart:async';

import 'package:flutter/material.dart';
import 'package:video_player/video_player.dart';
import 'package:yudao_smart_education_app/core/network/api_client.dart';
import 'package:yudao_smart_education_app/core/platform/mobile_platform_adapter.dart';
import 'package:yudao_smart_education_app/core/services/mobile_message_realtime_manager.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_dashboard_widgets.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_feedback.dart';
import 'package:yudao_smart_education_app/utils/constants.dart';
import 'package:yudao_smart_education_app/core/utils/error_messages.dart';

class StudentClassroomScreen extends StatefulWidget {
  const StudentClassroomScreen({super.key});

  @override
  State<StudentClassroomScreen> createState() => _StudentClassroomScreenState();
}

class _StudentClassroomScreenState extends State<StudentClassroomScreen>
    with DashboardSections<StudentClassroomScreen>, WidgetsBindingObserver {
  static const _whiteboard = '/education/whiteboard';
  static const _video = '/education/whiteboard-video';
  final _api = ApiClient.shared;
  final _input = TextEditingController();
  StreamSubscription<int>? _chatEvents;
  Timer? _chatRefresh;
  int? _sessionId;
  String? _title;
  bool _sending = false;
  String? _pendingText;
  String? _pendingId;
  List<Map<String, dynamic>> _chat = const [];
  List<Map<String, dynamic>> _replays = const [];

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    final messages = MobileMessageRealtimeManager.instance;
    _chatEvents = messages.classroomChanges.listen((session) {
      if (!mounted ||
          session != _sessionId ||
          ModalRoute.of(context)?.isCurrent != true) {
        return;
      }
      _chatRefresh ??= Timer(const Duration(milliseconds: 500), () {
        _chatRefresh = null;
        if (mounted && _sessionId == session) unawaited(_loadChat(session));
      });
    });
    unawaited(_refresh());
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed &&
        ModalRoute.of(context)?.isCurrent == true) {
      unawaited(_refresh());
    }
  }

  Future<void> _refresh() => Future.wait([_loadLive(), _loadReplays()]);

  Future<void> _loadLive() async {
    final previous = _sessionId;
    await loadSection('实时课堂', () => _api.get('$_whiteboard/session/live'), (
      data,
    ) {
      final snapshot = data is Map ? data : null;
      final session = snapshot?['session'] as Map?;
      final board = snapshot?['whiteboard'] as Map?;
      _sessionId = (session?['id'] as num?)?.toInt();
      _title = board?['title']?.toString();
      if (_sessionId != previous) {
        invalidateSections(['课堂聊天']);
        _chat = const [];
        _pendingText = null;
        _pendingId = null;
        _input.clear();
      }
    }, retry: _loadLive);
    final session = _sessionId;
    if (mounted && session != null && !sectionFailed('实时课堂')) {
      await _loadChat(session);
    }
  }

  Future<void> _loadReplays() => loadSection(
    '课堂回放',
    () => _api.get('$_video/student-replays'),
    (data) => _replays = _rows(data),
  );

  Future<void> _loadChat(int sessionId) => loadSection(
    '课堂聊天',
    () => _api.get(
      '$_whiteboard/session/chat/list',
      query: {'sessionId': sessionId, 'pageSize': 25},
    ),
    (data) => _chat = _rows(data),
  );

  List<Map<String, dynamic>> _rows(Object? data) => data is List
      ? data.whereType<Map<String, dynamic>>().toList(growable: false)
      : const [];

  Future<void> _send() async {
    final sessionId = _sessionId;
    final text = _input.text.trim();
    if (_sending || sessionId == null || text.isEmpty) return;
    if (_pendingText != text) {
      _pendingText = text;
      _pendingId = DateTime.now().microsecondsSinceEpoch.toRadixString(36);
    }
    setState(() => _sending = true);
    try {
      await _api.post(
        '$_whiteboard/session/chat/send',
        body: {
          'sessionId': sessionId,
          'content': text,
          'clientMessageId': _pendingId,
        },
      );
      if (!mounted || sessionId != _sessionId) return;
      _pendingText = null;
      _pendingId = null;
      if (_input.text.trim() == text) _input.clear();
      await _loadChat(sessionId);
    } on Object catch (error) {
      if (mounted) {
        MobileFeedback.failure(
        context,
        userMessage(error, action: '发送'),
      );
      }
    } finally {
      if (mounted) setState(() => _sending = false);
    }
  }

  Future<void> _openLive() async {
    final origin = Uri.parse(ApiConstants.baseUrl);
    final opened = await MobilePlatformAdapter.openWebsite(
      origin.replace(path: '/edu/teaching/whiteboard/live'),
    );
    if (!opened && mounted) {
      MobileFeedback.showSnackBar(
        context,
        const SnackBar(content: Text('无法打开浏览器，请从教育网站进入实时课堂')),
      );
    }
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    _chatRefresh?.cancel();
    unawaited(_chatEvents?.cancel());
    _input.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    appBar: AppBar(
      title: const Text('课堂'),
      actions: [
        IconButton(
          onPressed: _refresh,
          icon: const Icon(Icons.refresh),
          tooltip: '刷新课堂',
        ),
      ],
    ),
    body: RefreshIndicator(
      onRefresh: _refresh,
      child: ListView(
        physics: const AlwaysScrollableScrollPhysics(),
        padding: const EdgeInsets.all(16),
        children: [
          const MobileSectionTitle(title: '实时课堂'),
          sectionStatus('实时课堂'),
          if (_sessionId != null && !sectionFailed('实时课堂')) ...[
            ListTile(
              contentPadding: EdgeInsets.zero,
              title: Text(_title ?? '正在上课'),
              subtitle: const Text('白板和直播视频在浏览器中播放'),
              trailing: FilledButton(
                onPressed: _openLive,
                child: const Text('观看直播'),
              ),
            ),
            const MobileSectionTitle(title: '课堂聊天'),
            sectionStatus('课堂聊天'),
            for (final item in _chat)
              ListTile(
                dense: true,
                title: Text(item['senderName']?.toString() ?? '课堂成员'),
                subtitle: Text(item['content']?.toString() ?? ''),
              ),
            Row(
              children: [
                Expanded(
                  child: TextField(
                    controller: _input,
                    maxLength: 2000,
                    decoration: const InputDecoration(
                      labelText: '课堂留言',
                      counterText: '',
                    ),
                  ),
                ),
                IconButton(
                  onPressed: _sending ? null : _send,
                  tooltip: '发送留言',
                  icon: const Icon(Icons.send),
                ),
              ],
            ),
          ] else if (!sectionLoading('实时课堂') && !sectionFailed('实时课堂'))
            const ListTile(title: Text('当前没有进行中的课堂')),
          const SizedBox(height: 18),
          const MobileSectionTitle(title: '课堂回放'),
          sectionStatus('课堂回放'),
          if (_replays.isEmpty &&
              !sectionLoading('课堂回放') &&
              !sectionFailed('课堂回放'))
            const ListTile(title: Text('暂无可观看的回放')),
          for (final replay in _replays)
            ListTile(
              leading: const Icon(Icons.play_circle_outline),
              title: Text(replay['title']?.toString() ?? '课堂回放'),
              subtitle: Text(replay['finishedAt']?.toString() ?? ''),
              onTap: () {
                final id = replay['id'];
                if (id is! num) return;
                Navigator.of(context).push<void>(
                  MaterialPageRoute(
                    builder: (_) => _StudentReplayScreen(
                      recordingId: id.toInt(),
                      title: replay['title']?.toString() ?? '课堂回放',
                    ),
                  ),
                );
              },
            ),
        ],
      ),
    ),
  );
}

class _StudentReplayScreen extends StatefulWidget {
  const _StudentReplayScreen({required this.recordingId, required this.title});
  final int recordingId;
  final String title;

  @override
  State<_StudentReplayScreen> createState() => _StudentReplayScreenState();
}

class _StudentReplayScreenState extends State<_StudentReplayScreen> {
  VideoPlayerController? _player;
  bool _failed = false;

  @override
  void initState() {
    super.initState();
    unawaited(_load());
  }

  Future<void> _load() async {
    setState(() => _failed = false);
    VideoPlayerController? candidate;
    try {
      // 复用共享实例，避免每次回放都新建一个 Dio + 连接池。
      final response = await ApiClient.shared.post(
        '/education/whiteboard-video/playback-ticket',
        body: {'recordingId': widget.recordingId, 'quality': 360},
      );
      final value = response is Map ? response['ticket'] : null;
      if (value is! String || value.isEmpty) throw StateError('缺少播放凭证');
      if (!mounted) return;
      final base = Uri.parse(ApiConstants.baseUrl);
      final url = base.replace(
        path: '${base.path}/education/whiteboard-video/playback',
        queryParameters: {
          'recordingId': widget.recordingId.toString(),
          'quality': '360',
          'ticket': value,
        },
      );
      candidate = VideoPlayerController.networkUrl(url);
      await candidate.initialize().timeout(const Duration(seconds: 15));
      if (!mounted) return;
      setState(() => _player = candidate);
    } on Object {
      if (mounted) setState(() => _failed = true);
    } finally {
      if (candidate != null && !identical(candidate, _player)) {
        await candidate.dispose();
      }
    }
  }

  @override
  void dispose() {
    unawaited(_player?.dispose());
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final player = _player;
    return Scaffold(
      appBar: AppBar(title: Text(widget.title)),
      body: Center(
        child: _failed
            ? TextButton(onPressed: _load, child: const Text('回放加载失败，重试'))
            : player == null
            ? const CircularProgressIndicator()
            : ValueListenableBuilder<VideoPlayerValue>(
                valueListenable: player,
                builder: (_, value, _) => Column(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    AspectRatio(
                      aspectRatio: value.aspectRatio,
                      child: VideoPlayer(player),
                    ),
                    VideoProgressIndicator(player, allowScrubbing: true),
                    IconButton(
                      tooltip: value.isPlaying ? '暂停' : '播放',
                      icon: Icon(
                        value.isPlaying ? Icons.pause : Icons.play_arrow,
                      ),
                      onPressed: () =>
                          value.isPlaying ? player.pause() : player.play(),
                    ),
                  ],
                ),
              ),
      ),
    );
  }
}
