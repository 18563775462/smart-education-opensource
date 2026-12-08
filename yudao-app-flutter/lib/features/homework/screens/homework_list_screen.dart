import 'dart:async';
import 'dart:convert';
import 'dart:typed_data';

import 'package:yudao_smart_education_app/core/services/offline_draft_store.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_feedback.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_attachment_preview.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_workspace_widgets.dart';

import 'package:flutter/material.dart';
import 'package:intl/intl.dart';
import 'package:yudao_smart_education_app/core/platform/mobile_platform_adapter.dart';
import 'package:yudao_smart_education_app/core/services/mobile_portal_service.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_dashboard_widgets.dart';
import 'package:yudao_smart_education_app/utils/server_date_time.dart';
import 'package:yudao_smart_education_app/features/agent/scenario_agent.dart';
import 'package:yudao_smart_education_app/features/learning/screens/exam_practice_screen.dart';
import 'package:yudao_smart_education_app/core/utils/error_messages.dart';
import 'package:yudao_smart_education_app/core/utils/json_safe.dart';

class HomeworkListScreen extends StatefulWidget {
  const HomeworkListScreen({
    super.key,
    this.childId,
    this.service,
    this.practiceService,
  });
  final int? childId;
  final MobilePortalService? service;
  final ExamPracticeService? practiceService;
  @override
  State<HomeworkListScreen> createState() => _HomeworkListScreenState();
}

class _HomeworkListScreenState extends State<HomeworkListScreen> {
  late final _service = widget.service ?? MobilePortalService();
  late Future<List<Map<String, dynamic>>> _future;
  int? _status;
  String _keyword = '';

  @override
  void initState() {
    super.initState();
    _load();
  }

  void _load() {
    _future = _service.homeworks(childId: widget.childId);
  }

  void _reload() => setState(_load);

  @override
  Widget build(BuildContext context) => MobileDashboardSystemBars(
    statusBarColor: MobilePalette.canvas,
    lightIcons: false,
    child: Scaffold(
      backgroundColor: MobilePalette.canvasOf(context),
      body: SafeArea(
        bottom: false,
        child: FutureBuilder<List<Map<String, dynamic>>>(
          future: _future,
          builder: (context, snapshot) {
            final ready =
                snapshot.connectionState == ConnectionState.done &&
                !snapshot.hasError;
            final all = snapshot.data ?? const <Map<String, dynamic>>[];
            final data = all
                .where(
                  (item) =>
                      (_status == null || _homeworkState(item) == _status) &&
                      (item['title']?.toString() ?? '').toLowerCase().contains(
                        _keyword.toLowerCase(),
                      ),
                )
                .toList();
            int count(int status) =>
                all.where((item) => _homeworkState(item) == status).length;
            return RefreshIndicator(
              onRefresh: () async {
                _reload();
                await _future;
              },
              child: CustomScrollView(
                physics: const AlwaysScrollableScrollPhysics(),
                slivers: [
                  SliverToBoxAdapter(
                    child: WorkspaceHeader(
                      eyebrow: widget.childId == null ? '学习工作台' : '家校学习记录',
                      title: widget.childId == null ? '我的作业' : '孩子的作业',
                      subtitle: widget.childId == null
                          ? '认真完成每一次练习，看见自己的进步。'
                          : '关注作业进度，陪伴每一步成长。',
                      trailing: widget.childId == null
                          ? TextButton.icon(
                              onPressed: () => Navigator.of(context).push<void>(
                                MaterialPageRoute<void>(
                                  builder: (_) => ExamPracticeScreen(
                                    service: widget.practiceService,
                                  ),
                                ),
                              ),
                              icon: const Icon(
                                Icons.auto_stories_outlined,
                                size: 18,
                              ),
                              label: const Text('分层练习'),
                            )
                          : null,
                    ),
                  ),
                  SliverToBoxAdapter(
                    child: Padding(
                      padding: const EdgeInsets.fromLTRB(20, 0, 20, 16),
                      child: Column(
                        children: [
                          WorkspaceMetrics(
                            items: [
                              ('待完成', ready ? '${count(0)}' : '—'),
                              ('已提交', ready ? '${count(1)}' : '—'),
                              ('已批改', ready ? '${count(2)}' : '—'),
                            ],
                          ),
                          const SizedBox(height: 14),
                          WorkspaceSearch(
                            hint: '搜索作业名称',
                            onChanged: (value) =>
                                setState(() => _keyword = value.trim()),
                          ),
                          const SizedBox(height: 14),
                          WorkspaceFilters(
                            labels: [
                              for (final option in [
                                '全部',
                                '待完成',
                                '已提交',
                                '已批改',
                                '已逾期',
                              ])
                                option,
                            ],
                            selectedIndex: _status == null ? 0 : _status! + 1,
                            onSelected: (i) =>
                                setState(() => _status = i == 0 ? null : i - 1),
                          ),
                        ],
                      ),
                    ),
                  ),
                  if (!ready)
                    SliverFillRemaining(
                      hasScrollBody: false,
                      child: Center(
                        child: snapshot.hasError
                            ? WorkspaceEmpty(
                                title: '作业加载失败',
                                description: '请检查网络后重试，筛选和搜索会为你保留。',
                                icon: Icons.cloud_off_outlined,
                                onRetry: _reload,
                              )
                            : const CircularProgressIndicator(),
                      ),
                    )
                  else if (data.isEmpty)
                    const SliverFillRemaining(
                      hasScrollBody: false,
                      child: Center(
                        child: WorkspaceEmpty(
                          title: '当前没有作业',
                          description: '可以调整筛选条件，或下拉刷新查看最新作业。',
                          icon: Icons.assignment_outlined,
                        ),
                      ),
                    )
                  else
                    SliverPadding(
                      padding: const EdgeInsets.fromLTRB(20, 0, 20, 28),
                      sliver: SliverList.separated(
                        itemCount: data.length,
                        separatorBuilder: (_, _) => const SizedBox(height: 12),
                        itemBuilder: (_, index) => _HomeworkCard(
                          item: data[index],
                          readOnly: widget.childId != null,
                          selectedStudentId: widget.childId,
                          audienceLabel: widget.childId == null ? '学生' : '家长',
                          onChanged: _reload,
                        ),
                      ),
                    ),
                ],
              ),
            );
          },
        ),
      ),
    ),
  );
}

/// 作业 4 态：0 待完成 / 1 已提交 / 2 已批改 / 3 已逾期。
///
/// `allowLate == true` 的作业即使过了截止时间仍可提交，因此**不算已逾期**，
/// 仍归入"待完成"。这一点必须与详情页的 `canSubmit`
/// （`!expired || allowLate`）以及家长首页的 pending/overdue 统计保持一致，
/// 否则同一份作业在不同页面会显示互相矛盾的状态。
int _homeworkState(Map<String, dynamic> item) {
  final submission = item['submission'];
  if (submission is Map) {
    return jsonAsInt(submission['status']) == 2 ? 2 : 1;
  }
  final deadline = parseServerDateTime(item['deadline']);
  if (deadline == null || !deadline.isBefore(DateTime.now())) return 0;
  return item['allowLate'] == true ? 0 : 3;
}

List<Map<String, dynamic>> _homeworkQuestions(Map<String, dynamic> item) {
  final raw = item['questions'];
  if (raw is! List) return const <Map<String, dynamic>>[];
  return raw
      .whereType<Map>()
      .map((item) => Map<String, dynamic>.from(item))
      .toList();
}

bool _isObjectiveQuestion(Object? type) =>
    type is num && type >= 1 && type <= 3;

String _questionTypeLabel(Object? type) =>
    switch (type is num ? type.toInt() : -1) {
      1 => '单选题',
      2 => '多选题',
      3 => '判断题',
      4 => '填空题',
      5 => '简答题',
      6 => '计算题',
      7 => '综合题',
      _ => '题目',
    };

List<Map<String, dynamic>> _questionOptions(Object? optionsJson) {
  if (optionsJson is! String || optionsJson.isEmpty) {
    return const <Map<String, dynamic>>[];
  }
  try {
    final decoded = jsonDecode(optionsJson);
    if (decoded is! List) return const <Map<String, dynamic>>[];
    return decoded
        .whereType<Map>()
        .map((item) => Map<String, dynamic>.from(item))
        .where((item) => item['key'] != null && item['content'] != null)
        .toList();
  } catch (_) {
    return const <Map<String, dynamic>>[];
  }
}

String _plainText(Object? value) => (value?.toString() ?? '')
    .replaceAll(RegExp(r'<[^>]*>'), ' ')
    .replaceAll(RegExp(r'\s+'), ' ')
    .trim();

Map<int, Map<String, dynamic>> _questionResults(Map? submission) {
  final raw = submission?['questionResults'];
  if (raw is! List) return const <int, Map<String, dynamic>>{};
  final result = <int, Map<String, dynamic>>{};
  for (final item in raw.whereType<Map>()) {
    final value = Map<String, dynamic>.from(item);
    final id = jsonAsIntOrNull(value['homeworkQuestionId']);
    if (id != null) result[id] = value;
  }
  return result;
}

bool? _judgmentValue(String? value) {
  switch (value?.trim().toLowerCase()) {
    case 'true':
    case 't':
    case '1':
    case '对':
    case '正确':
    case '√':
      return true;
    case 'false':
    case 'f':
    case '0':
    case '错':
    case '错误':
    case '×':
      return false;
    default:
      return null;
  }
}

String _homeworkAiPrompt(Map<String, dynamic> item) {
  final buffer = StringBuffer()
    ..writeln('请帮我讲解这份作业：${item['title'] ?? '作业'}')
    ..writeln('学科：${item['subjectName'] ?? '未标注'}');
  final deadline = parseServerDateTime(item['deadline']);
  if (deadline != null) {
    buffer.writeln(
      // 用 serverWallClock 还原服务端墙上时间，保证非 UTC+8 设备也显示正确钟点。
      '截止时间：${DateFormat('MM月dd日 HH:mm').format(serverWallClock(deadline) ?? deadline)}',
    );
  }
  final content = _plainText(item['content']);
  if (content.isNotEmpty) buffer.writeln('作业说明：$content');
  final questions = _homeworkQuestions(item);
  if (questions.isNotEmpty) {
    buffer.writeln('题目：');
    final visible = questions.take(8).toList(growable: false);
    for (var index = 0; index < visible.length; index++) {
      final question = visible[index];
      buffer.write(
        '${index + 1}. [${_questionTypeLabel(question['questionType'])}] '
        '${_plainText(question['stem'])}',
      );
      final options = _questionOptions(question['optionsJson']);
      if (options.isNotEmpty) {
        buffer.write(
          ' 选项：${options.map((option) => '${option['key']}. ${_plainText(option['content'])}').join('；')}',
        );
      }
      buffer.writeln();
    }
  }
  buffer.writeln(
    '要求：1. 先说明考查的知识点；2. 分步骤讲解解题思路，不要直接给出最终答案；'
    '3. 指出常见易错点，并补充 1 道同类练习。',
  );
  return buffer.toString();
}

class _HomeworkCard extends StatelessWidget {
  const _HomeworkCard({
    required this.item,
    required this.readOnly,
    required this.selectedStudentId,
    required this.audienceLabel,
    required this.onChanged,
  });
  final Map<String, dynamic> item;
  final bool readOnly;
  final int? selectedStudentId;
  final String audienceLabel;
  final VoidCallback onChanged;

  @override
  Widget build(BuildContext context) {
    final state = _homeworkState(item);
    final label = ['待完成', '已提交', '已批改', '已逾期'][state];
    final color = [
      MobilePalette.orange,
      MobilePalette.blue,
      MobilePalette.green,
      const Color(0xFFDC4C4C),
    ][state];
    final deadline = parseServerDateTime(item['deadline']);
    final submission = jsonAsMapOrNull(item['submission']);
    return MobileSectionCard(
      padding: const EdgeInsets.fromLTRB(14, 14, 14, 0),
      onTap: () => Navigator.push<void>(
        context,
        MaterialPageRoute<void>(
          builder: (_) => HomeworkDetailScreen(item: item, readOnly: readOnly),
        ),
      ).then((_) => onChanged()),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              Container(
                width: 30,
                height: 30,
                decoration: BoxDecoration(
                  color: MobilePalette.sky,
                  borderRadius: BorderRadius.circular(9),
                ),
                child: const Icon(
                  Icons.assignment_outlined,
                  color: MobilePalette.blue,
                  size: 18,
                ),
              ),
              const SizedBox(width: 9),
              Expanded(
                child: Text(
                  [
                    item['subjectName'],
                    item['teacherName'],
                  ].where((v) => v != null && '$v'.isNotEmpty).join(' · '),
                  style: const TextStyle(
                    color: MobilePalette.muted,
                    fontSize: 12,
                  ),
                  maxLines: 2,
                  overflow: TextOverflow.ellipsis,
                ),
              ),
              const SizedBox(width: 8),
              Container(
                padding: const EdgeInsets.symmetric(horizontal: 9, vertical: 4),
                decoration: BoxDecoration(
                  color: color.withValues(alpha: .10),
                  borderRadius: BorderRadius.circular(20),
                ),
                child: Text(
                  label,
                  style: TextStyle(
                    color: color,
                    fontSize: 11,
                    fontWeight: FontWeight.w600,
                  ),
                ),
              ),
            ],
          ),
          const SizedBox(height: 10),
          Text(
            item['title']?.toString() ?? '作业',
            style: const TextStyle(
              color: MobilePalette.ink,
              fontSize: 17,
              fontWeight: FontWeight.w800,
              height: 1.4,
            ),
          ),
          const SizedBox(height: 8),
          Row(
            children: [
              const Icon(
                Icons.schedule_rounded,
                size: 15,
                color: MobilePalette.muted,
              ),
              const SizedBox(width: 5),
              Expanded(
                child: Text(
                  deadline == null
                      ? '截止时间待定'
                      : '截止 ${DateFormat('MM月dd日 HH:mm').format(deadline.toLocal())}',
                  style: const TextStyle(
                    color: MobilePalette.muted,
                    fontSize: 12,
                  ),
                ),
              ),
              if (state == 2 && submission?['score'] != null)
                Text(
                  '${submission!['score']} 分',
                  style: const TextStyle(
                    color: MobilePalette.green,
                    fontWeight: FontWeight.w700,
                    fontSize: 13,
                  ),
                ),
            ],
          ),
          const SizedBox(height: 14),
          const Divider(height: 1, color: MobilePalette.border),
          Padding(
            padding: const EdgeInsets.symmetric(vertical: 11),
            child: Row(
              children: [
                Expanded(
                  child: Text(
                    readOnly
                        ? '查看孩子的作业'
                        : state == 0
                        ? '去完成'
                        : '查看作业',
                    style: const TextStyle(
                      color: MobilePalette.ink,
                      fontSize: 13,
                    ),
                  ),
                ),
                TextButton.icon(
                  onPressed: () => openScenarioAgent(
                    context,
                    prompt: _homeworkAiPrompt(item),
                    audienceLabel: audienceLabel,
                    studentId: selectedStudentId,
                  ),
                  icon: const Icon(Icons.auto_awesome_rounded, size: 16),
                  label: const Text('AI 讲解'),
                ),
                const Icon(
                  Icons.chevron_right_rounded,
                  color: MobilePalette.muted,
                  size: 19,
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

class HomeworkDetailScreen extends StatefulWidget {
  const HomeworkDetailScreen({
    required this.item,
    required this.readOnly,
    super.key,
  });
  final Map<String, dynamic> item;
  final bool readOnly;
  @override
  State<HomeworkDetailScreen> createState() => _HomeworkDetailScreenState();
}

class _HomeworkDetailScreenState extends State<HomeworkDetailScreen> {
  late final TextEditingController _controller;
  final List<Map<String, dynamic>> _attachments = <Map<String, dynamic>>[];
  final Map<int, String> _answers = <int, String>{};
  final Map<int, Set<String>> _multiAnswers = <int, Set<String>>{};
  final OfflineDraftStore _drafts = OfflineDraftStore();
  Timer? _draftTimer;
  bool _draftReady = false;
  bool _saving = false;
  bool _uploading = false;
  @override
  void initState() {
    super.initState();
    // initState 内同步执行：若后端把 submission 发成非 Map（如数组），
    // 硬转型会直接抛 TypeError 导致页面红屏。用安全取值降级为 null。
    final submission = jsonAsMapOrNull(widget.item['submission']);
    _controller = TextEditingController(
      text: submission?['content']?.toString(),
    );
    final files = submission?['attachments'];
    if (files is List) {
      _attachments.addAll(
        files.whereType<Map>().map((item) => Map<String, dynamic>.from(item)),
      );
    }
    final results = _questionResults(submission);
    for (final entry in results.entries) {
      final answer = entry.value['studentAnswer']?.toString();
      if (answer == null || answer.isEmpty) continue;
      _answers[entry.key] = answer;
      final type = jsonAsIntOrNull(entry.value['questionType']);
      if (type == 2) {
        try {
          final decoded = jsonDecode(answer);
          if (decoded is List) {
            _multiAnswers[entry.key] = decoded.map((item) => '$item').toSet();
          }
        } catch (_) {
          _multiAnswers[entry.key] = answer
              .split(RegExp(r'[,，;；\s]+'))
              .where((item) => item.trim().isNotEmpty)
              .toSet();
        }
      }
    }
    _controller.addListener(_scheduleDraftSave);
    _restoreDraft();
  }

  @override
  void dispose() {
    _draftTimer?.cancel();
    _controller.dispose();
    super.dispose();
  }

  String get _draftId => '${widget.item['id']}';

  /// 判断草稿是否与服务端已提交内容存在实质差异。
  ///
  /// 比较正文、附件、客观题答案三类载体——只比 `content` 会漏掉
  /// "学生只改了选择题答案"这种最常见的情况，导致明明有变更却不提示。
  bool _draftDiffersFromServer(
    Map<String, dynamic> draft,
    Map<String, dynamic> submission,
  ) {
    final draftContent = draft['content']?.toString().trim() ?? '';
    final serverContent = submission['content']?.toString().trim() ?? '';
    if (draftContent != serverContent) return true;

    final draftAttachments = draft['attachments'];
    final serverAttachments = submission['attachments'];
    final draftFiles = draftAttachments is List
        ? draftAttachments.length
        : 0;
    final serverFiles = serverAttachments is List
        ? serverAttachments.length
        : 0;
    if (draftFiles != serverFiles) return true;

    // 客观题答案：草稿里非空的答案与服务端不一致即视为有差异。
    final draftAnswers = draft['answers'];
    if (draftAnswers is Map && draftAnswers.isNotEmpty) return true;
    final draftMulti = draft['multi'];
    if (draftMulti is Map && draftMulti.isNotEmpty) return true;

    return false;
  }

  /// 本地草稿恢复。
  ///
  /// 冲突策略：**服务端优先**。
  ///
  /// 学生可能在多台设备上作答：A 设备留下未提交草稿，之后在 B 设备（或家长端）
  /// 已提交并被批改。回到 A 设备时若草稿无条件覆盖，界面会显示过期内容，
  /// 用户再点"重新提交"就会用旧内容覆盖服务端已批改的提交。
  ///
  /// 因此这里按以下规则处理：
  /// 1. 服务端已有提交（`submission` 非空）→ **丢弃本地草稿**并提示用户
  /// 2. 服务端无提交 → 正常恢复草稿（这是草稿的主要使用场景：写到一半退出）
  /// 3. 草稿带有 `savedAt` 且明显过期（超过 7 天）→ 丢弃并清理，避免陈旧内容
  Future<void> _restoreDraft() async {
    if (widget.readOnly) {
      _draftReady = true;
      return;
    }
    Map<String, dynamic>? draft;
    try {
      draft = await _drafts.read('homework', _draftId);
    } on Object {
      // 读取草稿失败不应阻断页面：直接视为"无草稿"，
      // 并务必把 _draftReady 置位，否则后续自动保存会永久失效。
      if (mounted) _draftReady = true;
      return;
    }
    if (!mounted) return;

    final submission = widget.item['submission'] is Map
        ? jsonAsMap(widget.item['submission'])
        : null;
    final savedAt = DateTime.tryParse(draft?['savedAt']?.toString() ?? '');
    final submitTime = parseServerDateTime(submission?['submitTime']);

    // 规则 1：草稿过期（> 7 天）→ 丢弃并清理。
    if (draft != null &&
        savedAt != null &&
        DateTime.now().difference(savedAt) > const Duration(days: 7)) {
      await _drafts.remove('homework', _draftId);
      _draftReady = true;
      return;
    }

    // 规则 2：服务端已有提交，且草稿不晚于提交时间 → 服务端优先，草稿作废。
    //
    // 「服务端优先」的边界要精确：只有在"草稿是提交之前留下的旧内容"时
    // 才丢弃它。若草稿的 savedAt 晚于 submitTime，说明用户在提交之后又做了
    // 修改（作业支持"重新提交"，见提交按钮的 `重新提交` 分支），
    // 此时丢弃草稿会让用户的修改静默丢失。
    if (draft != null && submission != null) {
      final draftIsStale =
          savedAt == null || submitTime == null || !savedAt.isAfter(submitTime);
      if (draftIsStale) {
        await _drafts.remove('homework', _draftId);
        if (!mounted) return;
        _draftReady = true;
        // 仅当草稿与服务端内容确实不同才提示，避免无意义打扰。
        // 注意要比较全部作答载体（正文 + 附件 + 客观题答案），
        // 只比 content 会漏掉"仅改了答案/附件"的情况。
        if (_draftDiffersFromServer(draft, submission)) {
          MobileFeedback.showSnackBar(
            context,
            const SnackBar(content: Text('已存在更新的提交，已放弃本地草稿')),
          );
        }
        return;
      }
      // 草稿晚于提交时间：保留草稿，让用户继续未完成的修改。
    }

    final restored = draft;
    if (restored != null) {
      setState(() {
        final content = restored['content']?.toString();
        if (content != null) _controller.text = content;
        final files = restored['attachments'];
        if (files is List) {
          _attachments
            ..clear()
            ..addAll(
              files.whereType<Map>().map(
                (item) => Map<String, dynamic>.from(item),
              ),
            );
        }
        final answers = restored['answers'];
        if (answers is Map) {
          _answers.clear();
          answers.forEach((key, value) {
            final id = int.tryParse('$key');
            if (id != null && value != null) _answers[id] = '$value';
          });
        }
        final multi = restored['multi'];
        if (multi is Map) {
          _multiAnswers.clear();
          multi.forEach((key, value) {
            final id = int.tryParse('$key');
            if (id != null && value is List) {
              _multiAnswers[id] = value.map((item) => '$item').toSet();
            }
          });
        }
      });
    }
    _draftReady = true;
  }

  void _scheduleDraftSave() {
    if (!_draftReady || widget.readOnly) return;
    _draftTimer?.cancel();
    _draftTimer = Timer(const Duration(milliseconds: 500), _saveDraft);
  }

  Future<void> _saveDraft() async {
    if (!_draftReady || widget.readOnly) return;
    await _drafts.write('homework', _draftId, <String, dynamic>{
      'content': _controller.text,
      'attachments': _attachments,
      'answers': _answers.map((key, value) => MapEntry('$key', value)),
      'multi': _multiAnswers.map(
        (key, value) => MapEntry('$key', value.toList()),
      ),
      'savedAt': DateTime.now().toIso8601String(),
    });
  }

  void _selectSingle(int homeworkQuestionId, String value) {
    setState(() => _answers[homeworkQuestionId] = value);
    _scheduleDraftSave();
  }

  void _toggleMulti(int homeworkQuestionId, String key) {
    final selected = _multiAnswers.putIfAbsent(
      homeworkQuestionId,
      () => <String>{},
    );
    if (!selected.remove(key)) selected.add(key);
    if (selected.isEmpty) {
      _answers.remove(homeworkQuestionId);
    } else {
      final keys = selected.toList()..sort();
      _answers[homeworkQuestionId] = jsonEncode(keys);
    }
    setState(() {});
    _scheduleDraftSave();
  }

  Future<void> _submit() async {
    // 函数内防重入：按钮虽有 `_saving ? null : _submit` 守卫，但双击
    // 仍可能在 setState 生效前触发第二次调用（两次 await 之间按钮已禁用，
    // 但第一次 await 之前存在窗口），会造成重复提交。
    if (_saving) return;
    final questions = _homeworkQuestions(widget.item);
    final unanswered = questions.where((question) {
      final id = jsonAsIntOrNull(question['id']);
      return _isObjectiveQuestion(question['questionType']) &&
          id != null &&
          (_answers[id] ?? '').trim().isEmpty;
    }).length;
    if (unanswered > 0) {
      MobileFeedback.showSnackBar(
        context,
        SnackBar(content: Text('还有 $unanswered 道客观题未作答')),
      );
      return;
    }
    if (_controller.text.trim().isEmpty &&
        _answers.isEmpty &&
        _attachments.isEmpty) {
      MobileFeedback.showSnackBar(
        context,
        const SnackBar(content: Text('请先作答或填写内容')),
      );
      return;
    }
    setState(() => _saving = true);
    try {
      await MobilePortalService().submitHomework(
        homeworkId: jsonAsInt(widget.item['id']),
        content: _controller.text.trim(),
        attachments: _attachments,
        answers: _answers.entries
            .where((entry) => entry.value.trim().isNotEmpty)
            .map(
              (entry) => <String, dynamic>{
                'homeworkQuestionId': entry.key,
                'answer': entry.value,
              },
            )
            .toList(),
      );
      await _drafts.remove('homework', _draftId);
      if (!mounted) return;
      MobileFeedback.success(context, '作业已提交');
      Navigator.pop(context);
    } catch (error) {
      if (mounted) {
        MobileFeedback.failure(
        context,
        userMessage(error, action: '提交'),
      );
      }
    } finally {
      if (mounted) setState(() => _saving = false);
    }
  }

  Future<void> _pickFiles() async {
    if (_uploading || widget.readOnly) return;
    final result = await MobilePlatformAdapter.pickFiles();
    if (result.isEmpty || !mounted) return;
    setState(() => _uploading = true);
    try {
      for (final file in result.take(5)) {
        final uploaded = await MobilePortalService().uploadFile(
          file.bytes,
          file.name,
        );
        _attachments.add(<String, dynamic>{
          'fileId': uploaded['id'],
          'fileName': uploaded['name'] ?? file.name,
        });
      }
      _scheduleDraftSave();
    } on Object catch (error) {
      if (mounted) {
        MobileFeedback.failure(
        context,
        userMessage(error, action: '附件上传'),
      );
      }
    } finally {
      if (mounted) setState(() => _uploading = false);
    }
  }

  /// 作业拍照提交：复用平台适配层，Android/iOS 直接调起相机，鸿蒙走系统图片选择。
  Future<void> _capturePhoto() async {
    if (_uploading || widget.readOnly) return;
    final image = await MobilePlatformAdapter.captureOrChooseImage();
    if (image == null || !mounted) return;
    setState(() => _uploading = true);
    try {
      final uploaded = await MobilePortalService().uploadFile(
        image.bytes,
        image.name,
      );
      if (!mounted) return;
      setState(() {
        _attachments.add(<String, dynamic>{
          'fileId': uploaded['id'],
          'fileName': uploaded['name'] ?? image.name,
        });
      });
      _scheduleDraftSave();
    } on Object catch (error) {
      if (mounted) {
        MobileFeedback.failure(
        context,
        userMessage(error, action: '拍照上传'),
      );
      }
    } finally {
      if (mounted) setState(() => _uploading = false);
    }
  }

  Future<void> _previewAttachment(Map<String, dynamic> attachment) async {
    final fileId = jsonAsIntOrNull(attachment['fileId']);
    if (fileId == null) return;
    final fileName = attachment['fileName']?.toString() ?? '附件';
    // 在 showDialog 之前发起请求：若写在 builder 里，每次重建都会
    // 新建一个 Service 并重复发起下载请求（还会多建 Dio/连接池）。
    final bytesFuture = MobilePortalService()
        .downloadHomeworkAttachmentBytes(fileId);
    await showDialog<void>(
      context: context,
      builder: (context) => AlertDialog(
        title: Text(fileName),
        content: FutureBuilder<Uint8List>(
          future: bytesFuture,
          builder: (context, snapshot) {
            if (snapshot.connectionState != ConnectionState.done) {
              return const SizedBox(
                height: 80,
                child: Center(child: CircularProgressIndicator()),
              );
            }
            if (snapshot.hasError) return Text(userMessage(snapshot.error, action: '附件读取'));
            final bytes = snapshot.data ?? Uint8List(0);
            return MobileAttachmentPreview(fileName: fileName, bytes: bytes);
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

  List<Widget> _homeworkAttachments() {
    final files = widget.item['attachments'];
    if (files is! List || files.isEmpty) return const <Widget>[];
    return <Widget>[
      const SizedBox(height: 14),
      Text('作业附件', style: Theme.of(context).textTheme.titleSmall),
      for (final raw in files.whereType<Map>())
        Builder(
          builder: (context) {
            final file = Map<String, dynamic>.from(raw);
            return ListTile(
              contentPadding: EdgeInsets.zero,
              leading: const Icon(Icons.attach_file_rounded),
              title: Text(file['fileName']?.toString() ?? '附件'),
              subtitle: const Text('点击后经权限校验读取'),
              onTap: () => _previewAttachment(file),
            );
          },
        ),
    ];
  }

  List<Widget> _questionCardSection(bool canSubmit) {
    final questions = _homeworkQuestions(widget.item);
    if (questions.isEmpty) return const <Widget>[];
    final submission = widget.item['submission'] is Map
        ? jsonAsMap(widget.item['submission'])
        : null;
    final results = _questionResults(submission);
    return <Widget>[
      const SizedBox(height: 18),
      Text(
        widget.readOnly ? '作业题目' : '题目作答',
        style: Theme.of(context).textTheme.titleMedium,
      ),
      const SizedBox(height: 8),
      for (final question in questions)
        _questionCard(question, results, canSubmit),
    ];
  }

  Widget _questionCard(
    Map<String, dynamic> question,
    Map<int, Map<String, dynamic>> results,
    bool canSubmit,
  ) {
    final id = jsonAsIntOrNull(question['id']);
    if (id == null) return const SizedBox.shrink();
    final type = jsonAsIntOrNull(question['questionType']);
    final answer = _answers[id];
    final result = results[id];
    final options = _questionOptions(question['optionsJson']);
    final correct = result?['correctFlag'] == true;
    final reviewed = jsonAsIntOrNull(result?['reviewStatus']) == 1;
    return Padding(
      padding: const EdgeInsets.only(bottom: 10),
      child: MobileSectionCard(
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                Text(
                  '第${question['questionNo'] ?? ''}题',
                  style: const TextStyle(
                    fontSize: 15,
                    fontWeight: FontWeight.w700,
                  ),
                ),
                const SizedBox(width: 8),
                Text(
                  _questionTypeLabel(type),
                  style: const TextStyle(
                    color: MobilePalette.muted,
                    fontSize: 12,
                  ),
                ),
                const Spacer(),
                Text(
                  '${question['score'] ?? ''} 分',
                  style: const TextStyle(
                    color: MobilePalette.muted,
                    fontSize: 12,
                  ),
                ),
              ],
            ),
            const SizedBox(height: 8),
            Text(
              _plainText(question['stem']),
              style: const TextStyle(fontSize: 15, height: 1.55),
            ),
            if (type == 1 || type == 2) ...[
              const SizedBox(height: 10),
              if (options.isEmpty)
                const Text(
                  '选项未能解析，请在桌面端查看完整题目',
                  style: TextStyle(color: MobilePalette.muted, fontSize: 12),
                )
              else
                Wrap(
                  spacing: 8,
                  runSpacing: 8,
                  children: [
                    for (final option in options)
                      type == 1
                          ? ChoiceChip(
                              label: Text(
                                '${option['key']}. ${_plainText(option['content'])}',
                              ),
                              selected: answer == '${option['key']}',
                              onSelected: canSubmit
                                  ? (_) => _selectSingle(id, '${option['key']}')
                                  : null,
                            )
                          : FilterChip(
                              label: Text(
                                '${option['key']}. ${_plainText(option['content'])}',
                              ),
                              selected:
                                  _multiAnswers[id]?.contains(
                                    '${option['key']}',
                                  ) ??
                                  false,
                              onSelected: canSubmit
                                  ? (_) => _toggleMulti(id, '${option['key']}')
                                  : null,
                            ),
                  ],
                ),
            ],
            if (type == 3) ...[
              const SizedBox(height: 10),
              Wrap(
                spacing: 8,
                children: [
                  ChoiceChip(
                    label: const Text('正确'),
                    selected: _judgmentValue(answer) == true,
                    onSelected: canSubmit
                        ? (_) => _selectSingle(id, 'true')
                        : null,
                  ),
                  ChoiceChip(
                    label: const Text('错误'),
                    selected: _judgmentValue(answer) == false,
                    onSelected: canSubmit
                        ? (_) => _selectSingle(id, 'false')
                        : null,
                  ),
                ],
              ),
            ],
            if (!_isObjectiveQuestion(type)) ...[
              const SizedBox(height: 8),
              Text(
                widget.readOnly ? '主观题由教师批改' : '主观题请在下方作答区填写解答或上传附件',
                style: const TextStyle(
                  color: MobilePalette.muted,
                  fontSize: 12,
                ),
              ),
            ],
            if (result != null) ...[
              const SizedBox(height: 10),
              ..._questionResultWidgets(result, correct, reviewed),
            ],
          ],
        ),
      ),
    );
  }

  List<Widget> _questionResultWidgets(
    Map<String, dynamic> result,
    bool correct,
    bool reviewed,
  ) {
    final objective = _isObjectiveQuestion(result['questionType']);
    final color = objective
        ? (correct ? MobilePalette.green : const Color(0xFFDC4C4C))
        : (reviewed ? MobilePalette.green : MobilePalette.orange);
    final label = objective
        ? (correct ? '回答正确' : '回答错误')
        : (reviewed ? '已判分' : '待教师批改');
    return <Widget>[
      Row(
        children: [
          Icon(
            objective
                ? (correct ? Icons.check_circle_rounded : Icons.cancel_rounded)
                : (reviewed
                      ? Icons.check_circle_rounded
                      : Icons.hourglass_top_rounded),
            size: 18,
            color: color,
          ),
          const SizedBox(width: 6),
          Text(
            label,
            style: TextStyle(
              color: color,
              fontSize: 12,
              fontWeight: FontWeight.w600,
            ),
          ),
          if (result['score'] != null)
            Text(
              '  ${result['score']} / ${result['fullScore'] ?? ''} 分',
              style: const TextStyle(color: MobilePalette.muted, fontSize: 12),
            ),
        ],
      ),
      if (result['correctAnswer'] != null)
        Padding(
          padding: const EdgeInsets.only(top: 6),
          child: Text(
            '参考答案：${_plainText(result['correctAnswer'])}',
            style: const TextStyle(fontSize: 13, height: 1.5),
          ),
        ),
      if (result['analysis'] != null)
        Padding(
          padding: const EdgeInsets.only(top: 4),
          child: Text(
            '解析：${_plainText(result['analysis'])}',
            style: const TextStyle(
              color: MobilePalette.muted,
              fontSize: 12,
              height: 1.5,
            ),
          ),
        ),
    ];
  }

  @override
  Widget build(BuildContext context) {
    final submission = widget.item['submission'] is Map
        ? jsonAsMap(widget.item['submission'])
        : null;
    final deadline = parseServerDateTime(widget.item['deadline']);
    final expired = deadline != null && deadline.isBefore(DateTime.now());
    final published = jsonAsIntOrNull(widget.item['status']) == 1;
    final canSubmit =
        published && (!expired || widget.item['allowLate'] == true);
    return Scaffold(
      backgroundColor: MobilePalette.canvasOf(context),
      appBar: AppBar(
        title: const Text('作业详情'),
        backgroundColor: MobilePalette.canvasOf(context),
        surfaceTintColor: Colors.transparent,
      ),
      body: ListView(
        padding: const EdgeInsets.fromLTRB(20, 12, 20, 28),
        children: <Widget>[
          Text(
            widget.item['title']?.toString() ?? '作业',
            style: const TextStyle(
              color: MobilePalette.ink,
              fontSize: 23,
              fontWeight: FontWeight.w800,
            ),
          ),
          const SizedBox(height: 8),
          Text(
            [
              widget.item['subjectName'],
              widget.item['teacherName'],
              if (deadline != null)
                '截止 ${DateFormat('MM月dd日 HH:mm').format(deadline.toLocal())}',
            ].where((v) => v != null).join(' · '),
            style: const TextStyle(color: MobilePalette.muted, fontSize: 12),
          ),
          const SizedBox(height: 20),
          MobileSectionCard(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  widget.item['content']?.toString() ?? '',
                  style: const TextStyle(fontSize: 16, height: 1.6),
                ),
                ..._homeworkAttachments(),
              ],
            ),
          ),
          ..._questionCardSection(canSubmit),
          const SizedBox(height: 16),
          if (submission?['status'] == 2) ...[
            MobileSectionCard(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  const MobileSectionTitle(title: '教师反馈'),
                  const SizedBox(height: 10),
                  if (submission?['score'] != null)
                    Text(
                      '${submission!['score']} 分',
                      style: const TextStyle(
                        color: MobilePalette.green,
                        fontSize: 25,
                        fontWeight: FontWeight.w800,
                      ),
                    ),
                  if (submission?['teacherComment'] != null)
                    Text(
                      '${submission!['teacherComment']}',
                      style: const TextStyle(
                        color: MobilePalette.ink,
                        height: 1.6,
                      ),
                    ),
                ],
              ),
            ),
            const SizedBox(height: 16),
          ],
          Text(
            widget.readOnly ? '孩子的作答' : '我的作答',
            style: Theme.of(context).textTheme.titleMedium,
          ),
          const SizedBox(height: 10),
          TextField(
            controller: _controller,
            readOnly: widget.readOnly || !canSubmit,
            minLines: 6,
            maxLines: 12,
            decoration: const InputDecoration(hintText: '写下你的解答，也可以添加附件'),
          ),
          if (_attachments.isNotEmpty) ...<Widget>[
            const SizedBox(height: 10),
            Text(
              widget.readOnly ? '学生提交附件' : '已选提交附件',
              style: Theme.of(context).textTheme.titleSmall,
            ),
            for (final file in _attachments)
              ListTile(
                contentPadding: EdgeInsets.zero,
                leading: const Icon(Icons.insert_drive_file_outlined),
                title: Text(file['fileName']?.toString() ?? '附件'),
                onTap: () => _previewAttachment(file),
                trailing: widget.readOnly || !canSubmit
                    ? null
                    : IconButton(
                        icon: const Icon(Icons.close_rounded),
                        onPressed: () {
                          setState(() => _attachments.remove(file));
                          _scheduleDraftSave();
                        },
                      ),
              ),
          ],
          if (!widget.readOnly && canSubmit) ...<Widget>[
            const SizedBox(height: 10),
            Wrap(
              spacing: 10,
              runSpacing: 8,
              children: <Widget>[
                if (MobilePlatformAdapter.supportsImageInput)
                  OutlinedButton.icon(
                    onPressed: _uploading ? null : _capturePhoto,
                    icon: const Icon(Icons.photo_camera_outlined),
                    label: Text(
                      _uploading
                          ? '上传中…'
                          : MobilePlatformAdapter.supportsDirectCamera
                          ? '拍照提交'
                          : '选择照片',
                    ),
                  ),
                OutlinedButton.icon(
                  onPressed: _uploading ? null : _pickFiles,
                  icon: const Icon(Icons.attach_file_rounded),
                  label: Text(_uploading ? '上传中…' : '添加附件'),
                ),
              ],
            ),
          ],
          if (!widget.readOnly && !canSubmit)
            Padding(
              padding: const EdgeInsets.only(top: 18),
              child: Text(
                published ? '作业已截止，不允许迟交' : '作业已关闭，不能继续提交',
                style: const TextStyle(color: MobilePalette.muted),
              ),
            ),
          if (!widget.readOnly && canSubmit) ...<Widget>[
            const SizedBox(height: 18),
            FilledButton.icon(
              onPressed: _saving ? null : _submit,
              icon: const Icon(Icons.send_rounded),
              label: Text(
                _saving
                    ? '提交中…'
                    : submission == null
                    ? '提交作业'
                    : '重新提交',
              ),
            ),
          ],
        ],
      ),
    );
  }
}
