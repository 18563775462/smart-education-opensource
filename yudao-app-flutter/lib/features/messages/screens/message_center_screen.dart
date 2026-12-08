import 'package:yudao_smart_education_app/core/widgets/mobile_workspace_widgets.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_feedback.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_attachment_preview.dart';
import 'dart:async';
import 'dart:typed_data';

import 'package:flutter/material.dart';
import 'package:intl/intl.dart';
import 'package:yudao_smart_education_app/core/services/mobile_message_realtime_manager.dart';
import 'package:yudao_smart_education_app/core/services/mobile_portal_service.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_dashboard_widgets.dart';
import 'package:yudao_smart_education_app/features/homework/screens/homework_list_screen.dart';
import 'package:yudao_smart_education_app/features/leave/screens/leave_approval_screen.dart';
import 'package:yudao_smart_education_app/features/leave/screens/leave_list_screen.dart';
import 'package:yudao_smart_education_app/features/learning/screens/exam_report_screen.dart';
import 'package:yudao_smart_education_app/features/learning/screens/exam_practice_screen.dart';
import 'package:yudao_smart_education_app/utils/server_date_time.dart';
import 'package:yudao_smart_education_app/core/utils/error_messages.dart';
import 'package:yudao_smart_education_app/core/utils/json_safe.dart';

class MessageCenterScreen extends StatefulWidget {
  const MessageCenterScreen({
    super.key,
    this.childId,
    this.parentMode = false,
    this.service,
    this.practiceService,
    this.focusBizType,
    this.focusBizId,
  });
  final int? childId;
  final bool parentMode;
  final MobilePortalService? service;
  final ExamPracticeService? practiceService;
  final String? focusBizType;
  final int? focusBizId;
  @override
  State<MessageCenterScreen> createState() => _MessageCenterScreenState();
}

class _MessageCenterScreenState extends State<MessageCenterScreen> {
  late final _service = widget.service ?? MobilePortalService();
  late Future<MobilePage> _future;
  final List<Map<String, dynamic>> _extraItems = <Map<String, dynamic>>[];
  int _nextPage = 2;
  int _generation = 0;
  bool _loadingMore = false;
  bool _exhausted = false;
  bool _unreadOnly = false;
  bool _focusHandled = false;
  StreamSubscription<void>? _messageSubscription;
  @override
  void initState() {
    super.initState();
    _load();
    // 订阅节流后的刷新信号，避免每条 WS 消息都触发一次全量重载。
    _messageSubscription = MobileMessageRealtimeManager.instance.refreshSignal
        .listen((_) {
          if (mounted) _reload();
        });
  }

  @override
  void dispose() {
    _messageSubscription?.cancel();
    super.dispose();
  }

  void _load() {
    _generation++;
    _extraItems.clear();
    _nextPage = 2;
    _loadingMore = false;
    _exhausted = false;
    _future = _service.messagesPage(unread: _unreadOnly ? true : null);
  }

  void _reload() => setState(_load);

  Future<void> _loadMore() async {
    if (_loadingMore) return;
    final generation = _generation;
    setState(() => _loadingMore = true);
    try {
      final page = await _service.messagesPage(
        unread: _unreadOnly ? true : null,
        pageNo: _nextPage,
      );
      if (!mounted || generation != _generation) return;
      setState(() {
        _extraItems.addAll(page.items);
        if (page.items.isEmpty) _exhausted = true;
        _nextPage++;
        _loadingMore = false;
      });
    } on Object catch (error) {
      if (!mounted || generation != _generation) return;
      setState(() => _loadingMore = false);
      MobileFeedback.failure(
        context,
        userMessage(error, action: '加载更多'),
      );
    }
  }

  Future<void> _openHomeworkMessage(int homeworkId) async {
    final navigator = Navigator.of(context);
    try {
      final readOnly = widget.parentMode;
      final homework = await _service.homeworkForMessage(
        homeworkId,
        parentMode: widget.parentMode,
        preferredChildId: widget.childId,
      );
      if (!mounted) return;
      if (homework == null) {
        MobileFeedback.showSnackBar(
          context,
          const SnackBar(content: Text('该作业已不可查看或当前账号无权访问')),
        );
        return;
      }
      await navigator.push<void>(
        MaterialPageRoute<void>(
          builder: (_) =>
              HomeworkDetailScreen(item: homework, readOnly: readOnly),
        ),
      );
    } on Object catch (error) {
      if (!mounted) return;
      MobileFeedback.failure(
        context,
        userMessage(error, action: '打开作业'),
      );
    }
  }

  Future<void> _openExamMessage(int examId) async {
    final navigator = Navigator.of(context);
    try {
      if (!widget.parentMode) {
        final scores = await _service.scores();
        if (!mounted) return;
        if (!_containsExam(scores, examId)) {
          _showUnavailableExam();
          return;
        }
        await navigator.push<void>(
          MaterialPageRoute<void>(
            builder: (_) => ExamReportScreen(examId: examId, scores: scores),
          ),
        );
        return;
      }

      // 家长消息只保存考试编号，不信任前端传入任意学生编号。仅在后端返回的绑定孩子
      // 范围内逐个查询，并优先当前选择的孩子；每次查询仍由监护关系接口再次鉴权。
      final children = await _service.children();
      final childIds = children
          .map((item) => jsonAsIntOrNull(item['id']))
          .whereType<int>()
          .toList(growable: false);
      final preferred = widget.childId;
      final ordered = <int>{
        if (preferred != null && childIds.contains(preferred)) preferred,
        ...childIds,
      };
      for (final childId in ordered) {
        final scores = await _service.scores(childId: childId);
        if (!_containsExam(scores, examId)) continue;
        if (!mounted) return;
        await navigator.push<void>(
          MaterialPageRoute<void>(
            builder: (_) => ExamReportScreen(examId: examId, scores: scores),
          ),
        );
        return;
      }
      if (mounted) _showUnavailableExam();
    } on Object catch (error) {
      if (!mounted) return;
      MobileFeedback.failure(
        context,
        userMessage(error, action: '打开成绩详情'),
      );
    }
  }

  bool _containsExam(List<Map<String, dynamic>> scores, int examId) =>
      scores.any((item) => jsonAsIntOrNull(item['examId']) == examId);

  void _showUnavailableExam() {
    MobileFeedback.showSnackBar(
      context,
      const SnackBar(content: Text('该考试成绩尚不可查看或当前账号无权访问')),
    );
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    backgroundColor: MobilePalette.canvasOf(context),
    body: SafeArea(
      bottom: false,
      child: Column(
        children: <Widget>[
          const WorkspaceHeader(
            title: '消息中心',
            eyebrow: '消息与提醒',
            subtitle: '作业、成绩和班级通知，重要动态及时了解。',
          ),
          Padding(
            padding: const EdgeInsets.fromLTRB(20, 0, 20, 8),
            child: Row(
              children: <Widget>[
                _MessageFilterChip(
                  label: '全部',
                  selected: !_unreadOnly,
                  onTap: () {
                    if (_unreadOnly) {
                      setState(() {
                        _unreadOnly = false;
                        _load();
                      });
                    }
                  },
                ),
                const SizedBox(width: 10),
                _MessageFilterChip(
                  label: '未读',
                  selected: _unreadOnly,
                  onTap: () {
                    if (!_unreadOnly) {
                      setState(() {
                        _unreadOnly = true;
                        _load();
                      });
                    }
                  },
                ),
              ],
            ),
          ),
          Expanded(
            child: FutureBuilder<MobilePage>(
              future: _future,
              builder: (context, snapshot) {
                if (snapshot.connectionState != ConnectionState.done) {
                  return const Center(child: CircularProgressIndicator());
                }
                if (snapshot.hasError) {
                  return Center(
                    child: WorkspaceEmpty(
                      title: '消息加载失败',
                      description: '请检查网络后重试。',
                      icon: Icons.cloud_off_outlined,
                      onRetry: _reload,
                    ),
                  );
                }
                final page =
                    snapshot.data ??
                    const MobilePage(items: <Map<String, dynamic>>[], total: 0);
                final data = <Map<String, dynamic>>[
                  ...page.items,
                  ..._extraItems,
                ];
                _maybeOpenFocused(data);
                return RefreshIndicator(
                  onRefresh: () async {
                    _reload();
                    await _future;
                  },
                  child: data.isEmpty
                      ? ListView(
                          physics: const AlwaysScrollableScrollPhysics(),
                          padding: const EdgeInsets.fromLTRB(16, 70, 16, 24),
                          children: <Widget>[
                            Icon(
                              _unreadOnly
                                  ? Icons.mark_email_read_outlined
                                  : Icons.notifications_none_rounded,
                              size: 54,
                              color: MobilePalette.blue,
                            ),
                            const SizedBox(height: 13),
                            Text(
                              _unreadOnly ? '没有未读消息' : '暂无消息',
                              textAlign: TextAlign.center,
                              style: const TextStyle(
                                color: MobilePalette.muted,
                              ),
                            ),
                          ],
                        )
                      : ListView.separated(
                          padding: const EdgeInsets.fromLTRB(20, 8, 20, 24),
                          itemCount:
                              data.length +
                              (data.length < page.total && !_exhausted ? 1 : 0),
                          separatorBuilder: (_, _) =>
                              const SizedBox(height: 12),
                          itemBuilder: (_, index) {
                            if (index == data.length) {
                              return Center(
                                child: OutlinedButton.icon(
                                  onPressed: _loadingMore ? null : _loadMore,
                                  icon: _loadingMore
                                      ? const SizedBox(
                                          width: 16,
                                          height: 16,
                                          child: CircularProgressIndicator(
                                            strokeWidth: 2,
                                          ),
                                        )
                                      : const Icon(Icons.expand_more_rounded),
                                  label: Text(_loadingMore ? '加载中…' : '加载更多'),
                                ),
                              );
                            }
                            final item = data[index];
                            final read = item['readTime'] != null;
                            final time = parseServerDateTime(
                              item['createTime'],
                            );
                            final style = _messageStyle(
                              item['bizType']?.toString(),
                            );
                            return MobileSectionCard(
                              padding: EdgeInsets.zero,
                              onTap: () => _openMessage(item, read),
                              child: Padding(
                                padding: const EdgeInsets.all(16),
                                child: Row(
                                  crossAxisAlignment: CrossAxisAlignment.start,
                                  children: <Widget>[
                                    Container(
                                      width: 46,
                                      height: 46,
                                      decoration: BoxDecoration(
                                        color: style.$2.withValues(alpha: 0.13),
                                        borderRadius: BorderRadius.circular(15),
                                      ),
                                      child: Icon(style.$1, color: style.$2),
                                    ),
                                    const SizedBox(width: 12),
                                    Expanded(
                                      child: Column(
                                        crossAxisAlignment:
                                            CrossAxisAlignment.start,
                                        children: <Widget>[
                                          Row(
                                            children: <Widget>[
                                              Expanded(
                                                child: Text(
                                                  item['title']?.toString() ??
                                                      '消息',
                                                  maxLines: 1,
                                                  overflow:
                                                      TextOverflow.ellipsis,
                                                  style: TextStyle(
                                                    color: MobilePalette.ink,
                                                    fontWeight: read
                                                        ? FontWeight.w600
                                                        : FontWeight.w800,
                                                  ),
                                                ),
                                              ),
                                              if (!read)
                                                Container(
                                                  width: 8,
                                                  height: 8,
                                                  decoration:
                                                      const BoxDecoration(
                                                        color:
                                                            MobilePalette.blue,
                                                        shape: BoxShape.circle,
                                                      ),
                                                ),
                                            ],
                                          ),
                                          const SizedBox(height: 5),
                                          Text(
                                            item['content']?.toString() ?? '',
                                            maxLines: 2,
                                            overflow: TextOverflow.ellipsis,
                                            style: const TextStyle(
                                              color: MobilePalette.muted,
                                              height: 1.4,
                                            ),
                                          ),
                                          if (time != null) ...<Widget>[
                                            const SizedBox(height: 7),
                                            Text(
                                              DateFormat(
                                                'MM-dd HH:mm',
                                              ).format(time),
                                              style: const TextStyle(
                                                color: MobilePalette.muted,
                                                fontSize: 12,
                                              ),
                                            ),
                                          ],
                                        ],
                                      ),
                                    ),
                                    const Icon(
                                      Icons.chevron_right_rounded,
                                      color: MobilePalette.muted,
                                    ),
                                  ],
                                ),
                              ),
                            );
                          },
                        ),
                );
              },
            ),
          ),
        ],
      ),
    ),
  );

  void _maybeOpenFocused(List<Map<String, dynamic>> messages) {
    final focusId = widget.focusBizId;
    if (_focusHandled || focusId == null) return;
    Map<String, dynamic>? target;
    for (final item in messages) {
      if (jsonAsIntOrNull(item['bizId']) != focusId) continue;
      if (widget.focusBizType != null &&
          item['bizType']?.toString() != widget.focusBizType) {
        continue;
      }
      target = item;
      break;
    }
    if (target == null) return;
    _focusHandled = true;
    final matched = target;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) return;
      _openMessage(matched, matched['readTime'] != null);
    });
  }

  Future<void> _openMessage(Map<String, dynamic> item, bool read) async {
    final navigator = Navigator.of(context);
    final id = jsonAsIntOrNull(item['id']);
    if (!read && id != null) {
      try {
        await _service.markRead(id);
      } on Object {
        if (!mounted) return;
        MobileFeedback.showSnackBar(
          context,
          const SnackBar(content: Text('消息已读状态更新失败，请重试')),
        );
        return;
      }
    }
    if (!mounted) return;
    _reload();
    final bizId = jsonAsIntOrNull(item['bizId']);
    if (item['bizType'] == 'CLASS_NOTICE' && bizId != null) {
      await navigator.push<void>(
        MaterialPageRoute<void>(
          builder: (_) => NoticeDetailScreen(noticeId: bizId),
        ),
      );
    } else if (item['bizType'] == 'HOMEWORK' && bizId != null) {
      await _openHomeworkMessage(bizId);
    } else if (item['bizType'] == 'EXAM' && bizId != null) {
      await _openExamMessage(bizId);
    } else if (item['bizType'] == 'LEAVE' && bizId != null) {
      // 审批通知直达教师审批页；审批结果通知直达申请人的请假记录。
      await navigator.push<void>(
        MaterialPageRoute<void>(
          builder: (_) => item['messageType'] == 'LEAVE_APPLY'
              ? const LeaveApprovalScreen()
              : LeaveListScreen(childId: widget.childId),
        ),
      );
    } else if (item['bizType'] == 'EXAM_PRACTICE' &&
        bizId != null &&
        bizId > 0) {
      if (widget.parentMode || widget.childId != null) {
        MobileFeedback.showSnackBar(
          context,
          const SnackBar(content: Text('该学习任务仅限学生本人查看')),
        );
        return;
      }
      // 消息只作为导航指针；详情必须重新调用服务端student/get验证本人目标关系。
      // 不把消息正文、附加题目或答案用于作答界面，旧消息也不授予任何业务权限。
      await navigator.push<void>(
        MaterialPageRoute<void>(
          builder: (_) => ExamPracticeDetailScreen(
            id: bizId,
            service: widget.practiceService ?? ExamPracticeService(),
          ),
        ),
      );
    }
  }

  (IconData, Color) _messageStyle(String? bizType) => switch (bizType) {
    'EXAM' => (Icons.fact_check_rounded, MobilePalette.green),
    'HOMEWORK' => (Icons.assignment_turned_in_rounded, MobilePalette.orange),
    'EXAM_PRACTICE' => (Icons.psychology_alt_rounded, MobilePalette.green),
    'CLASS_NOTICE' => (
      Icons.notifications_active_rounded,
      MobilePalette.purple,
    ),
    'LEAVE' => (Icons.event_available_rounded, MobilePalette.green),
    _ => (Icons.campaign_rounded, MobilePalette.blue),
  };
}

class _MessageFilterChip extends StatelessWidget {
  const _MessageFilterChip({
    required this.label,
    required this.selected,
    required this.onTap,
  });

  final String label;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) => InkWell(
    borderRadius: BorderRadius.circular(11),
    onTap: onTap,
    child: AnimatedContainer(
      duration: const Duration(milliseconds: 180),
      padding: const EdgeInsets.symmetric(horizontal: 22, vertical: 9),
      decoration: BoxDecoration(
        color: selected ? MobilePalette.blue : Colors.white,
        borderRadius: BorderRadius.circular(11),
        border: Border.all(
          color: selected ? MobilePalette.blue : MobilePalette.border,
        ),
      ),
      child: Text(
        label,
        style: TextStyle(
          color: selected ? Colors.white : MobilePalette.muted,
          fontWeight: FontWeight.w700,
        ),
      ),
    ),
  );
}

class NoticeDetailScreen extends StatefulWidget {
  const NoticeDetailScreen({required this.noticeId, super.key});
  final int noticeId;
  @override
  State<NoticeDetailScreen> createState() => _NoticeDetailScreenState();
}

class _NoticeDetailScreenState extends State<NoticeDetailScreen> {
  final _service = MobilePortalService();
  late Future<Map<String, dynamic>> _future;
  @override
  void initState() {
    super.initState();
    _future = _service.notice(widget.noticeId);
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    backgroundColor: MobilePalette.canvasOf(context),
    appBar: AppBar(title: const Text('班级通知')),
    body: FutureBuilder<Map<String, dynamic>>(
      future: _future,
      builder: (context, snapshot) {
        if (snapshot.connectionState != ConnectionState.done) {
          return const Center(child: CircularProgressIndicator());
        }
        if (snapshot.hasError) {
          return Center(
            child: WorkspaceEmpty(
              title: '通知加载失败',
              description: '请检查网络后重试。',
              icon: Icons.cloud_off_outlined,
              onRetry: () =>
                  setState(() => _future = _service.notice(widget.noticeId)),
            ),
          );
        }
        final item = snapshot.data ?? const <String, dynamic>{};
        final attachments = item['attachments'] is List
            ? (item['attachments'] as List)
                  .whereType<Map>()
                  .map(Map<String, dynamic>.from)
                  .toList()
            : const <Map<String, dynamic>>[];
        final classNames = item['classNames'] is List
            ? (item['classNames'] as List)
                  .map((value) => value.toString())
                  .where((value) => value.trim().isNotEmpty)
                  .toList(growable: false)
            : const <String>[];
        final publishTime = parseServerDateTime(item['publishTime']);
        return ListView(
          padding: const EdgeInsets.fromLTRB(16, 16, 16, 24),
          children: <Widget>[
            MobileSectionCard(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  Container(
                    width: 44,
                    height: 44,
                    decoration: BoxDecoration(
                      color: MobilePalette.sky,
                      borderRadius: BorderRadius.circular(14),
                    ),
                    child: const Icon(
                      Icons.campaign_outlined,
                      color: MobilePalette.blue,
                    ),
                  ),
                  const SizedBox(height: 16),
                  Text(
                    item['title']?.toString() ?? '班级通知',
                    style: const TextStyle(
                      color: MobilePalette.ink,
                      fontSize: 22,
                      fontWeight: FontWeight.w800,
                    ),
                  ),
                  const SizedBox(height: 16),
                  Container(
                    width: double.infinity,
                    padding: const EdgeInsets.all(13),
                    decoration: BoxDecoration(
                      color: MobilePalette.canvas,
                      borderRadius: BorderRadius.circular(14),
                    ),
                    child: Column(
                      children: <Widget>[
                        _NoticeMetaRow(
                          icon: Icons.groups_outlined,
                          label: '发布班级',
                          value: classNames.isEmpty
                              ? '当前班级'
                              : classNames.join('、'),
                        ),
                        const SizedBox(height: 10),
                        _NoticeMetaRow(
                          icon: Icons.schedule_rounded,
                          label: '发布时间',
                          value: publishTime == null
                              ? '未记录'
                              : DateFormat(
                                  'yyyy-MM-dd HH:mm',
                                ).format(publishTime),
                        ),
                      ],
                    ),
                  ),
                  const SizedBox(height: 16),
                  Text(
                    item['content']?.toString() ?? '',
                    style: const TextStyle(
                      color: MobilePalette.ink,
                      fontSize: 16,
                      height: 1.65,
                    ),
                  ),
                ],
              ),
            ),
            if (attachments.isNotEmpty) ...<Widget>[
              const SizedBox(height: 14),
              MobileSectionCard(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    const MobileSectionTitle(title: '通知附件'),
                    const SizedBox(height: 4),
                    for (final attachment in attachments)
                      ListTile(
                        contentPadding: EdgeInsets.zero,
                        leading: Container(
                          width: 38,
                          height: 38,
                          decoration: BoxDecoration(
                            color: MobilePalette.sky,
                            borderRadius: BorderRadius.circular(12),
                          ),
                          child: const Icon(
                            Icons.attach_file_rounded,
                            color: MobilePalette.blue,
                          ),
                        ),
                        title: Text(attachment['fileName']?.toString() ?? '附件'),
                        subtitle: const Text('受保护文件'),
                        trailing: const Icon(
                          Icons.chevron_right_rounded,
                          color: MobilePalette.muted,
                        ),
                        onTap: () => _preview(attachment),
                      ),
                  ],
                ),
              ),
            ],
          ],
        );
      },
    ),
  );

  Future<void> _preview(Map<String, dynamic> attachment) async {
    final id = jsonAsIntOrNull(attachment['fileId']);
    if (id == null) return;
    final name = attachment['fileName']?.toString() ?? '附件';
    await showDialog<void>(
      context: context,
      builder: (context) => AlertDialog(
        title: Text(name),
        content: FutureBuilder<Uint8List>(
          future: _service.downloadNoticeAttachmentBytes(
            noticeId: widget.noticeId,
            fileId: id,
          ),
          builder: (context, snapshot) {
            if (snapshot.connectionState != ConnectionState.done) {
              return const SizedBox(
                height: 100,
                child: Center(child: CircularProgressIndicator()),
              );
            }
            if (snapshot.hasError) return Text(userMessage(snapshot.error, action: '附件读取'));
            final bytes = snapshot.data!;
            return MobileAttachmentPreview(fileName: name, bytes: bytes);
          },
        ),
        actions: <Widget>[
          TextButton(
            onPressed: () => Navigator.pop(context),
            child: const Text('关闭'),
          ),
        ],
      ),
    );
  }
}

class _NoticeMetaRow extends StatelessWidget {
  const _NoticeMetaRow({
    required this.icon,
    required this.label,
    required this.value,
  });

  final IconData icon;
  final String label;
  final String value;

  @override
  Widget build(BuildContext context) => Row(
    crossAxisAlignment: CrossAxisAlignment.start,
    children: <Widget>[
      Icon(icon, size: 19, color: MobilePalette.muted),
      const SizedBox(width: 8),
      SizedBox(
        width: 76,
        child: Text(label, style: const TextStyle(color: MobilePalette.muted)),
      ),
      Expanded(
        child: Text(
          value,
          style: const TextStyle(
            color: MobilePalette.ink,
            fontWeight: FontWeight.w600,
          ),
        ),
      ),
    ],
  );
}
