import 'package:yudao_smart_education_app/core/widgets/mobile_workspace_widgets.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_feedback.dart';
import 'package:flutter/material.dart';
import 'package:intl/intl.dart';
import 'package:yudao_smart_education_app/core/services/student_wellbeing_service.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_dashboard_widgets.dart';
import 'package:yudao_smart_education_app/features/agent/screens/agent_v2_chat_screen.dart';
import 'package:yudao_smart_education_app/utils/server_date_time.dart';
import 'package:yudao_smart_education_app/core/utils/error_messages.dart';
import 'package:yudao_smart_education_app/core/utils/json_safe.dart';

class PsychAssessmentScreen extends StatefulWidget {
  const PsychAssessmentScreen({super.key});
  @override
  State<PsychAssessmentScreen> createState() => _PsychAssessmentScreenState();
}

class _PsychAssessmentScreenState extends State<PsychAssessmentScreen> {
  final _service = StudentWellbeingService();
  late Future<(List<Map<String, dynamic>>, List<Map<String, dynamic>>)> _future;

  @override
  void initState() {
    super.initState();
    _load();
  }

  void _load() {
    _future = (() async =>
        (await _service.scales(), await _service.assessments()))();
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    backgroundColor: MobilePalette.canvasOf(context),
    appBar: AppBar(
      title: const Text('心理评测'),
      actions: <Widget>[
        IconButton(
          tooltip: '我的历史记录',
          icon: const Icon(Icons.history_rounded),
          onPressed: () => Navigator.push(
            context,
            MaterialPageRoute<void>(
              builder: (_) => const PsychAssessmentHistoryScreen(),
            ),
          ),
        ),
      ],
    ),
    body:
        FutureBuilder<(List<Map<String, dynamic>>, List<Map<String, dynamic>>)>(
          future: _future,
          builder: (context, snapshot) {
            if (snapshot.connectionState != ConnectionState.done) {
              return const Center(child: CircularProgressIndicator());
            }
            if (snapshot.hasError) {
              return Center(
                child: WorkspaceEmpty(
                  title: '加载失败',
                  description: '请检查网络后重试。',
                  icon: Icons.cloud_off_outlined,
                  onRetry: () => setState(_load),
                ),
              );
            }
            final scales = snapshot.data?.$1 ?? const <Map<String, dynamic>>[];
            final records = snapshot.data?.$2 ?? const <Map<String, dynamic>>[];
            return RefreshIndicator(
              onRefresh: () async {
                setState(_load);
                await _future;
              },
              child: ListView(
                physics: const AlwaysScrollableScrollPhysics(),
                padding: const EdgeInsets.fromLTRB(16, 16, 16, 28),
                children: <Widget>[
                  const _PsychPrivacyCard(),
                  const SizedBox(height: 14),
                  _PsychAgentCard(onTap: _openAgentAssessment),
                  const SizedBox(height: 20),
                  Row(
                    children: <Widget>[
                      Container(
                        width: 5,
                        height: 22,
                        decoration: BoxDecoration(
                          color: MobilePalette.blue,
                          borderRadius: BorderRadius.circular(4),
                        ),
                      ),
                      const SizedBox(width: 9),
                      const Expanded(
                        child: Text(
                          '可用量表',
                          style: TextStyle(
                            color: MobilePalette.ink,
                            fontSize: 20,
                            fontWeight: FontWeight.w900,
                          ),
                        ),
                      ),
                      Text(
                        '${scales.length} 个',
                        style: const TextStyle(color: MobilePalette.muted),
                      ),
                    ],
                  ),
                  const SizedBox(height: 11),
                  if (scales.isEmpty)
                    const MobileSectionCard(
                      child: Padding(
                        padding: EdgeInsets.all(24),
                        child: Center(child: Text('暂无可用心理量表')),
                      ),
                    )
                  else
                    for (final scale in scales) ...<Widget>[
                      _PsychScaleCard(
                        scale: scale,
                        latestRecord: _latestRecord(records, scale['id']),
                        onTap: () async {
                          await Navigator.push(
                            context,
                            MaterialPageRoute<void>(
                              builder: (_) => PsychQuestionsScreen(
                                scaleId: jsonAsInt(scale['id']),
                              ),
                            ),
                          );
                          if (mounted) setState(_load);
                        },
                      ),
                      const SizedBox(height: 11),
                    ],
                  const _PsychSupportNote(),
                ],
              ),
            );
          },
        ),
  );

  Map<String, dynamic>? _latestRecord(
    List<Map<String, dynamic>> records,
    dynamic scaleId,
  ) {
    final id = (scaleId as num?)?.toInt();
    for (final record in records) {
      if (jsonAsIntOrNull(record['scaleId']) == id) return record;
    }
    return null;
  }

  void _openAgentAssessment() => Navigator.push(
    context,
    MaterialPageRoute<void>(
      builder: (_) => const AgentV2ChatScreen(
        audienceLabel: '学生',
        initialPrompt:
            '请通过自然对话引导我完成一次校园生活状态心理评测。请逐题询问，分析后发起待确认操作，只有我确认后才写入正式评测记录。',
      ),
    ),
  );
}

class _PsychPrivacyCard extends StatelessWidget {
  const _PsychPrivacyCard();

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.all(20),
    decoration: BoxDecoration(
      gradient: const LinearGradient(
        begin: Alignment.topLeft,
        end: Alignment.bottomRight,
        colors: <Color>[Color(0xFFFFE8F1), Color(0xFFE8F5FF)],
      ),
      borderRadius: BorderRadius.circular(24),
      border: Border.all(color: Colors.white),
    ),
    child: Row(
      children: <Widget>[
        const Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Text(
                '你的感受，只属于你',
                style: TextStyle(
                  color: MobilePalette.ink,
                  fontSize: 22,
                  fontWeight: FontWeight.w900,
                ),
              ),
              SizedBox(height: 8),
              Text(
                '学生端仅本人查看；家长无法访问，学校授权人员可按规定处理风险。',
                style: TextStyle(
                  color: MobilePalette.muted,
                  fontSize: 13,
                  height: 1.5,
                ),
              ),
              SizedBox(height: 13),
              Wrap(
                spacing: 8,
                children: <Widget>[
                  _PrivacyTag(icon: Icons.lock_outline_rounded, label: '权限保护'),
                  _PrivacyTag(
                    icon: Icons.visibility_off_outlined,
                    label: '结果保密',
                  ),
                ],
              ),
            ],
          ),
        ),
        const SizedBox(width: 12),
        Container(
          width: 72,
          height: 72,
          decoration: BoxDecoration(
            color: Colors.white.withValues(alpha: 0.75),
            shape: BoxShape.circle,
          ),
          child: const Icon(
            Icons.favorite_rounded,
            color: Color(0xFFFF6C94),
            size: 38,
          ),
        ),
      ],
    ),
  );
}

class _PrivacyTag extends StatelessWidget {
  const _PrivacyTag({required this.icon, required this.label});

  final IconData icon;
  final String label;

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.symmetric(horizontal: 9, vertical: 5),
    decoration: BoxDecoration(
      color: Colors.white.withValues(alpha: 0.72),
      borderRadius: BorderRadius.circular(13),
    ),
    child: Row(
      mainAxisSize: MainAxisSize.min,
      children: <Widget>[
        Icon(icon, size: 14, color: MobilePalette.blue),
        const SizedBox(width: 4),
        Text(
          label,
          style: const TextStyle(color: MobilePalette.muted, fontSize: 11),
        ),
      ],
    ),
  );
}

class _PsychAgentCard extends StatelessWidget {
  const _PsychAgentCard({required this.onTap});

  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) => Container(
    decoration: BoxDecoration(
      gradient: const LinearGradient(
        colors: <Color>[Color(0xFF4E91FA), Color(0xFF7B7AF4)],
      ),
      borderRadius: BorderRadius.circular(22),
      boxShadow: const <BoxShadow>[
        BoxShadow(
          color: Color(0x264E91FA),
          blurRadius: 16,
          offset: Offset(0, 7),
        ),
      ],
    ),
    child: Material(
      color: Colors.transparent,
      child: InkWell(
        borderRadius: BorderRadius.circular(22),
        onTap: onTap,
        child: const Padding(
          padding: EdgeInsets.all(18),
          child: Row(
            children: <Widget>[
              CircleAvatar(
                radius: 27,
                backgroundColor: Color(0x33FFFFFF),
                child: Icon(
                  Icons.auto_awesome_rounded,
                  color: Colors.white,
                  size: 28,
                ),
              ),
              SizedBox(width: 14),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    Text(
                      'AI 对话生成评测',
                      style: TextStyle(
                        color: Colors.white,
                        fontSize: 18,
                        fontWeight: FontWeight.w900,
                      ),
                    ),
                    SizedBox(height: 5),
                    Text(
                      '和 AI 聊一聊，确认后生成正式评测记录',
                      style: TextStyle(color: Color(0xFFEAF3FF), fontSize: 12),
                    ),
                  ],
                ),
              ),
              Icon(Icons.chevron_right_rounded, color: Colors.white),
            ],
          ),
        ),
      ),
    ),
  );
}

class _PsychScaleCard extends StatelessWidget {
  const _PsychScaleCard({
    required this.scale,
    required this.latestRecord,
    required this.onTap,
  });

  final Map<String, dynamic> scale;
  final Map<String, dynamic>? latestRecord;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) => MobileSectionCard(
    onTap: onTap,
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Row(
          children: <Widget>[
            Container(
              width: 54,
              height: 54,
              decoration: BoxDecoration(
                color: const Color(0xFFEAF4FF),
                borderRadius: BorderRadius.circular(17),
              ),
              child: const Icon(
                Icons.assignment_turned_in_rounded,
                color: MobilePalette.blue,
                size: 29,
              ),
            ),
            const SizedBox(width: 13),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  Text(
                    scale['name']?.toString() ?? '心理量表',
                    style: const TextStyle(
                      color: MobilePalette.ink,
                      fontSize: 16,
                      fontWeight: FontWeight.w800,
                    ),
                  ),
                  const SizedBox(height: 7),
                  Row(
                    children: <Widget>[
                      const Icon(
                        Icons.schedule_rounded,
                        size: 16,
                        color: MobilePalette.blue,
                      ),
                      Text(
                        ' 约 ${scale['estimatedMinutes'] ?? '-'} 分钟',
                        style: const TextStyle(
                          color: MobilePalette.muted,
                          fontSize: 12,
                        ),
                      ),
                      const SizedBox(width: 12),
                      const Icon(
                        Icons.article_outlined,
                        size: 16,
                        color: MobilePalette.blue,
                      ),
                      Text(
                        ' ${scale['questionCount'] ?? '-'} 题',
                        style: const TextStyle(
                          color: MobilePalette.muted,
                          fontSize: 12,
                        ),
                      ),
                    ],
                  ),
                ],
              ),
            ),
            Container(
              padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 6),
              decoration: BoxDecoration(
                color: latestRecord == null
                    ? MobilePalette.sky
                    : const Color(0xFFE4F8EF),
                borderRadius: BorderRadius.circular(14),
              ),
              child: Text(
                latestRecord == null ? '未开始' : '最近已完成',
                style: TextStyle(
                  color: latestRecord == null
                      ? MobilePalette.blue
                      : MobilePalette.green,
                  fontSize: 11,
                  fontWeight: FontWeight.w700,
                ),
              ),
            ),
            const SizedBox(width: 3),
            const Icon(Icons.chevron_right_rounded, color: MobilePalette.muted),
          ],
        ),
        if ((scale['description']?.toString() ?? '').isNotEmpty) ...<Widget>[
          const Divider(height: 25),
          Text(
            scale['description'].toString(),
            maxLines: 3,
            overflow: TextOverflow.ellipsis,
            style: const TextStyle(
              color: MobilePalette.muted,
              fontSize: 13,
              height: 1.5,
            ),
          ),
        ],
      ],
    ),
  );
}

class _PsychSupportNote extends StatelessWidget {
  const _PsychSupportNote();

  @override
  Widget build(BuildContext context) => Container(
    margin: const EdgeInsets.only(top: 3),
    padding: const EdgeInsets.all(16),
    decoration: BoxDecoration(
      color: const Color(0xFFEAF5FF),
      borderRadius: BorderRadius.circular(18),
    ),
    child: const Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Icon(Icons.health_and_safety_rounded, color: MobilePalette.blue),
        SizedBox(width: 10),
        Expanded(
          child: Text(
            '如果你持续感到不适或情绪困扰，请及时联系学校心理老师或值得信任的成年人。',
            style: TextStyle(
              color: MobilePalette.muted,
              fontSize: 12,
              height: 1.5,
            ),
          ),
        ),
      ],
    ),
  );
}

class PsychAssessmentHistoryScreen extends StatefulWidget {
  const PsychAssessmentHistoryScreen({super.key});

  @override
  State<PsychAssessmentHistoryScreen> createState() =>
      _PsychAssessmentHistoryScreenState();
}

class _PsychAssessmentHistoryScreenState
    extends State<PsychAssessmentHistoryScreen> {
  late Future<List<Map<String, dynamic>>> _future;

  @override
  void initState() {
    super.initState();
    _future = StudentWellbeingService().assessments();
  }

  void _load() {
    setState(() {
      _future = StudentWellbeingService().assessments();
    });
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    backgroundColor: MobilePalette.canvasOf(context),
    appBar: AppBar(title: const Text('我的评测记录')),
    body: FutureBuilder<List<Map<String, dynamic>>>(
      future: _future,
      builder: (context, snapshot) {
        if (snapshot.connectionState != ConnectionState.done) {
          return const Center(child: CircularProgressIndicator());
        }
        if (snapshot.hasError) {
          return Center(
            child: WorkspaceEmpty(
              title: '加载失败',
              description: '请检查网络后重试。',
              icon: Icons.cloud_off_outlined,
              onRetry: _load,
            ),
          );
        }
        final records = snapshot.data ?? const <Map<String, dynamic>>[];
        if (records.isEmpty) {
          return const Center(
            child: WorkspaceEmpty(
              title: '暂无评测记录',
              description: '完成一次心理评测后，这里会显示历史结果。',
              icon: Icons.history_rounded,
            ),
          );
        }
        return ListView.separated(
          padding: const EdgeInsets.fromLTRB(16, 16, 16, 28),
          itemCount: records.length,
          separatorBuilder: (_, _) => const SizedBox(height: 12),
          itemBuilder: (context, index) {
            final item = records[index];
            final riskLevel = jsonAsIntOrNull(item['riskLevel']) ?? 0;
            final risk = _psychRisk(riskLevel);
            final submittedAt = parseServerDateTime(item['submitTime']);
            return MobileSectionCard(
              onTap: () => _showAssessmentDetail(context, item),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  Row(
                    children: <Widget>[
                      CircleAvatar(
                        backgroundColor: risk.color.withValues(alpha: 0.12),
                        child: Icon(
                          Icons.favorite_outline_rounded,
                          color: risk.color,
                        ),
                      ),
                      const SizedBox(width: 12),
                      Expanded(
                        child: Text(
                          item['scaleName']?.toString() ?? '心理评测',
                          style: const TextStyle(
                            color: MobilePalette.ink,
                            fontSize: 16,
                            fontWeight: FontWeight.w800,
                          ),
                        ),
                      ),
                      Container(
                        padding: const EdgeInsets.symmetric(
                          horizontal: 10,
                          vertical: 5,
                        ),
                        decoration: BoxDecoration(
                          color: risk.color.withValues(alpha: 0.11),
                          borderRadius: BorderRadius.circular(14),
                        ),
                        child: Text(
                          risk.label,
                          style: TextStyle(
                            color: risk.color,
                            fontSize: 12,
                            fontWeight: FontWeight.w700,
                          ),
                        ),
                      ),
                    ],
                  ),
                  const SizedBox(height: 13),
                  Text(
                    item['resultSummary']?.toString() ?? '评测结果仅本人可见',
                    style: const TextStyle(
                      color: MobilePalette.muted,
                      height: 1.5,
                    ),
                  ),
                  const SizedBox(height: 13),
                  Wrap(
                    spacing: 8,
                    runSpacing: 6,
                    children: <Widget>[
                      _HistoryTag(
                        icon: item['sourceType'] == 2
                            ? Icons.auto_awesome_rounded
                            : Icons.edit_note_rounded,
                        label: item['sourceType'] == 2
                            ? 'Agent V2 对话生成'
                            : '量表作答',
                      ),
                      if (item['totalScore'] != null)
                        _HistoryTag(
                          icon: Icons.analytics_outlined,
                          label: '总分 ${item['totalScore']}',
                        ),
                      if (submittedAt != null)
                        _HistoryTag(
                          icon: Icons.schedule_rounded,
                          label: DateFormat(
                            'yyyy-MM-dd HH:mm',
                          ).format(submittedAt),
                        ),
                    ],
                  ),
                ],
              ),
            );
          },
        );
      },
    ),
  );

  void _showAssessmentDetail(BuildContext context, Map<String, dynamic> item) {
    final dimensions = item['dimensionScores'] is Map
        ? Map<String, dynamic>.from(item['dimensionScores'] as Map)
        : const <String, dynamic>{};
    showModalBottomSheet<void>(
      context: context,
      showDragHandle: true,
      isScrollControlled: true,
      builder: (context) => SafeArea(
        top: false,
        child: Padding(
          padding: const EdgeInsets.fromLTRB(22, 0, 22, 28),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Text(
                item['scaleName']?.toString() ?? '评测详情',
                style: Theme.of(context).textTheme.titleLarge,
              ),
              const SizedBox(height: 12),
              Text(
                item['resultSummary']?.toString() ?? '暂无结果摘要',
                style: const TextStyle(height: 1.6),
              ),
              if (dimensions.isNotEmpty) ...<Widget>[
                const SizedBox(height: 18),
                const Text(
                  '维度得分',
                  style: TextStyle(fontWeight: FontWeight.w800),
                ),
                const SizedBox(height: 8),
                Wrap(
                  spacing: 8,
                  runSpacing: 8,
                  children: dimensions.entries
                      .map(
                        (entry) => Chip(
                          label: Text(
                            '${_dimensionLabel(entry.key)} ${entry.value}',
                          ),
                          backgroundColor: MobilePalette.sky,
                          side: BorderSide.none,
                        ),
                      )
                      .toList(growable: false),
                ),
              ],
              const SizedBox(height: 18),
              const Text(
                '本结果仅用于自我关怀参考，不构成医学诊断。',
                style: TextStyle(color: MobilePalette.muted, fontSize: 12),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

String _dimensionLabel(String key) => switch (key.toUpperCase()) {
  'PRESSURE' => '压力',
  'SLEEP' => '睡眠',
  'MOOD' => '情绪',
  'FOCUS' => '专注',
  'SUPPORT' => '支持感',
  _ => key,
};

({String label, Color color}) _psychRisk(int level) => switch (level) {
  1 => (label: '建议关注', color: MobilePalette.orange),
  2 => (label: '建议咨询', color: const Color(0xFFE46A50)),
  3 => (label: '请及时求助', color: const Color(0xFFE1445A)),
  _ => (label: '状态平稳', color: MobilePalette.green),
};

class _HistoryTag extends StatelessWidget {
  const _HistoryTag({required this.icon, required this.label});

  final IconData icon;
  final String label;

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.symmetric(horizontal: 9, vertical: 5),
    decoration: BoxDecoration(
      color: MobilePalette.sky,
      borderRadius: BorderRadius.circular(13),
    ),
    child: Row(
      mainAxisSize: MainAxisSize.min,
      children: <Widget>[
        Icon(icon, size: 14, color: MobilePalette.blue),
        const SizedBox(width: 4),
        Text(
          label,
          style: const TextStyle(color: MobilePalette.muted, fontSize: 11),
        ),
      ],
    ),
  );
}

class PsychQuestionsScreen extends StatefulWidget {
  const PsychQuestionsScreen({required this.scaleId, super.key});
  final int scaleId;
  @override
  State<PsychQuestionsScreen> createState() => _PsychQuestionsScreenState();
}

class _PsychQuestionsScreenState extends State<PsychQuestionsScreen> {
  final _service = StudentWellbeingService();
  final _answers = <int, int>{};
  late Future<Map<String, dynamic>> _future;
  bool _saving = false;
  bool _allowPop = false;
  int _currentIndex = 0;

  /// 本次评测的提交令牌。
  ///
  /// 在进入页面时生成一次并全程复用，服务端据此做幂等：
  /// 提交失败后重试仍是同一个 token，不会重复建档或重复触发预警。
  /// 只有"重新开始一份新评测"（重新进入页面）才会换新令牌。
  late final String _submissionToken =
      StudentWellbeingService.newSubmissionToken(widget.scaleId);

  @override
  void initState() {
    super.initState();
    _future = _service.scale(widget.scaleId);
  }

  @override
  Widget build(BuildContext context) => PopScope(
    canPop: _allowPop,
    onPopInvokedWithResult: (didPop, _) {
      if (!didPop) _requestClose();
    },
    child: FutureBuilder<Map<String, dynamic>>(
      future: _future,
      builder: (context, snapshot) {
        final title = snapshot.data?['name']?.toString() ?? '心理评测';
        return Scaffold(
          backgroundColor: MobilePalette.canvasOf(context),
          appBar: AppBar(
            leading: IconButton(
              tooltip: '返回',
              icon: const Icon(Icons.arrow_back_rounded),
              onPressed: _requestClose,
            ),
            title: Text(title, maxLines: 1, overflow: TextOverflow.ellipsis),
          ),
          body: snapshot.connectionState != ConnectionState.done
              ? const Center(child: CircularProgressIndicator())
              : snapshot.hasError
              ? _QuestionLoadError(
                  message: userMessage(snapshot.error, action: '加载'),
                  onRetry: () =>
                      setState(() => _future = _service.scale(widget.scaleId)),
                )
              : _content(snapshot.data ?? const <String, dynamic>{}),
        );
      },
    ),
  );

  Widget _content(Map<String, dynamic> data) {
    final questions = data['questions'] is List
        ? data['questions'] as List
        : const <dynamic>[];
    final validQuestions = questions
        .whereType<Map>()
        .map((item) => Map<String, dynamic>.from(item))
        .where((item) => item['id'] is num)
        .toList(growable: false);
    if (validQuestions.isEmpty) {
      return const Center(child: Text('该量表暂未配置题目'));
    }
    final index = _currentIndex.clamp(0, validQuestions.length - 1);
    final question = validQuestions[index];
    final questionId = jsonAsInt(question['id']);
    final selectedOptionId = _answers[questionId];
    final progress = (index + 1) / validQuestions.length;
    final isLast = index == validQuestions.length - 1;
    final options = question['options'] is List
        ? (question['options'] as List)
              .whereType<Map>()
              .map((item) => Map<String, dynamic>.from(item))
              .where((item) => item['id'] is num)
              .toList(growable: false)
        : const <Map<String, dynamic>>[];

    return Column(
      children: <Widget>[
        Expanded(
          child: SingleChildScrollView(
            padding: const EdgeInsets.fromLTRB(16, 14, 16, 18),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: <Widget>[
                _PsychQuestionProgress(
                  current: index + 1,
                  total: validQuestions.length,
                  progress: progress,
                ),
                const SizedBox(height: 12),
                const _QuestionPrivacyNotice(),
                const SizedBox(height: 14),
                _PsychQuestionCard(
                  title: question['title']?.toString() ?? '请根据真实感受作答',
                  options: options,
                  selectedOptionId: selectedOptionId,
                  onSelected: (optionId) =>
                      setState(() => _answers[questionId] = optionId),
                ),
              ],
            ),
          ),
        ),
        _PsychQuestionActions(
          canGoBack: index > 0,
          canContinue: selectedOptionId != null && !_saving,
          isLast: isLast,
          saving: _saving,
          onPrevious: () => setState(() => _currentIndex = index - 1),
          onContinue: isLast
              ? _submit
              : () => setState(() => _currentIndex = index + 1),
          onLater: _requestClose,
        ),
      ],
    );
  }

  Future<void> _requestClose() async {
    if (_saving) return;
    var shouldClose = _answers.isEmpty;
    if (!shouldClose) {
      shouldClose =
          await showDialog<bool>(
            context: context,
            builder: (context) => AlertDialog(
              title: const Text('稍后继续评测？'),
              content: const Text('本次未提交的答案不会保存，确认离开当前评测吗？'),
              actions: <Widget>[
                TextButton(
                  onPressed: () => Navigator.pop(context, false),
                  child: const Text('继续作答'),
                ),
                FilledButton(
                  onPressed: () => Navigator.pop(context, true),
                  child: const Text('确认离开'),
                ),
              ],
            ),
          ) ??
          false;
    }
    if (!mounted || !shouldClose) return;
    setState(() => _allowPop = true);
    Navigator.pop(context);
  }

  Future<void> _submit() async {
    setState(() => _saving = true);
    try {
      await _service.submitAssessment(
        scaleId: widget.scaleId,
        answers: _answers,
        // 复用页面级令牌：重试不会产生第二条评测记录。
        submissionToken: _submissionToken,
      );
      if (mounted) {
        MobileFeedback.success(context, '评测已提交');
        setState(() => _allowPop = true);
        Navigator.pop(context);
      }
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
}

class _PsychQuestionProgress extends StatelessWidget {
  const _PsychQuestionProgress({
    required this.current,
    required this.total,
    required this.progress,
  });

  final int current;
  final int total;
  final double progress;

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.all(18),
    decoration: BoxDecoration(
      color: Colors.white.withValues(alpha: 0.84),
      borderRadius: BorderRadius.circular(21),
      border: Border.all(color: Colors.white),
    ),
    child: Column(
      children: <Widget>[
        Row(
          children: <Widget>[
            Expanded(
              child: Text(
                '第 $current 题 / 共 $total 题',
                style: const TextStyle(
                  color: MobilePalette.ink,
                  fontSize: 16,
                  fontWeight: FontWeight.w800,
                ),
              ),
            ),
            Text(
              '${(progress * 100).round()}%',
              style: const TextStyle(
                color: MobilePalette.blue,
                fontSize: 17,
                fontWeight: FontWeight.w900,
              ),
            ),
          ],
        ),
        const SizedBox(height: 13),
        ClipRRect(
          borderRadius: BorderRadius.circular(6),
          child: LinearProgressIndicator(
            value: progress,
            minHeight: 8,
            color: MobilePalette.blue,
            backgroundColor: const Color(0xFFDCEBFA),
          ),
        ),
      ],
    ),
  );
}

class _QuestionPrivacyNotice extends StatelessWidget {
  const _QuestionPrivacyNotice();

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.symmetric(horizontal: 15, vertical: 13),
    decoration: BoxDecoration(
      color: const Color(0xFFEAF5FF),
      borderRadius: BorderRadius.circular(18),
      border: Border.all(color: const Color(0xFFD3E9FF)),
    ),
    child: const Row(
      children: <Widget>[
        Icon(Icons.shield_outlined, color: MobilePalette.blue, size: 22),
        SizedBox(width: 10),
        Expanded(
          child: Text(
            '学生端仅你可见 · 评测记录受权限保护',
            style: TextStyle(
              color: Color(0xFF3D5D86),
              fontSize: 13,
              fontWeight: FontWeight.w600,
            ),
          ),
        ),
      ],
    ),
  );
}

class _PsychQuestionCard extends StatelessWidget {
  const _PsychQuestionCard({
    required this.title,
    required this.options,
    required this.selectedOptionId,
    required this.onSelected,
  });

  final String title;
  final List<Map<String, dynamic>> options;
  final int? selectedOptionId;
  final ValueChanged<int> onSelected;

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.all(20),
    decoration: BoxDecoration(
      color: Colors.white,
      borderRadius: BorderRadius.circular(24),
      boxShadow: const <BoxShadow>[
        BoxShadow(
          color: Color(0x0F315F9C),
          blurRadius: 20,
          offset: Offset(0, 7),
        ),
      ],
    ),
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Container(
          padding: const EdgeInsets.symmetric(horizontal: 11, vertical: 6),
          decoration: BoxDecoration(
            gradient: const LinearGradient(
              colors: <Color>[Color(0xFFEAF4FF), Color(0xFFF2ECFF)],
            ),
            borderRadius: BorderRadius.circular(14),
          ),
          child: const Row(
            mainAxisSize: MainAxisSize.min,
            children: <Widget>[
              Icon(
                Icons.calendar_today_outlined,
                color: MobilePalette.blue,
                size: 15,
              ),
              SizedBox(width: 6),
              Text(
                '最近一周',
                style: TextStyle(
                  color: MobilePalette.blue,
                  fontSize: 12,
                  fontWeight: FontWeight.w700,
                ),
              ),
            ],
          ),
        ),
        const SizedBox(height: 19),
        Text(
          title,
          style: const TextStyle(
            color: MobilePalette.ink,
            fontSize: 22,
            height: 1.38,
            fontWeight: FontWeight.w900,
          ),
        ),
        const SizedBox(height: 9),
        const Text(
          '请选择最符合你真实感受的选项，没有标准答案',
          style: TextStyle(
            color: MobilePalette.muted,
            fontSize: 13,
            height: 1.5,
          ),
        ),
        const SizedBox(height: 17),
        if (options.isEmpty)
          const Padding(
            padding: EdgeInsets.symmetric(vertical: 18),
            child: Center(child: Text('该题暂未配置选项')),
          )
        else
          for (var index = 0; index < options.length; index++) ...<Widget>[
            _PsychOptionTile(
              option: options[index],
              selected:
                  selectedOptionId == jsonAsInt(options[index]['id']),
              onTap: () => onSelected(jsonAsInt(options[index]['id'])),
            ),
            if (index < options.length - 1) const SizedBox(height: 10),
          ],
      ],
    ),
  );
}

class _PsychOptionTile extends StatelessWidget {
  const _PsychOptionTile({
    required this.option,
    required this.selected,
    required this.onTap,
  });

  final Map<String, dynamic> option;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final label =
        option['content']?.toString() ?? option['label']?.toString() ?? '选项';
    return Semantics(
      selected: selected,
      button: true,
      label: label,
      child: AnimatedContainer(
        duration: const Duration(milliseconds: 180),
        decoration: BoxDecoration(
          color: selected ? const Color(0xFFEAF4FF) : Colors.white,
          borderRadius: BorderRadius.circular(17),
          border: Border.all(
            color: selected ? MobilePalette.blue : const Color(0xFFDCE5F0),
            width: selected ? 1.7 : 1,
          ),
        ),
        child: Material(
          color: Colors.transparent,
          child: InkWell(
            onTap: onTap,
            borderRadius: BorderRadius.circular(17),
            child: Padding(
              padding: const EdgeInsets.symmetric(horizontal: 17, vertical: 16),
              child: Row(
                children: <Widget>[
                  AnimatedContainer(
                    duration: const Duration(milliseconds: 180),
                    width: 25,
                    height: 25,
                    decoration: BoxDecoration(
                      shape: BoxShape.circle,
                      color: selected ? MobilePalette.blue : Colors.white,
                      border: Border.all(
                        color: selected
                            ? MobilePalette.blue
                            : const Color(0xFFAEBBD0),
                        width: 2,
                      ),
                    ),
                    child: selected
                        ? const Icon(
                            Icons.circle,
                            color: Colors.white,
                            size: 10,
                          )
                        : null,
                  ),
                  const SizedBox(width: 15),
                  Expanded(
                    child: Text(
                      label,
                      style: TextStyle(
                        color: MobilePalette.ink,
                        fontSize: 16,
                        fontWeight: selected
                            ? FontWeight.w800
                            : FontWeight.w600,
                      ),
                    ),
                  ),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}

class _PsychQuestionActions extends StatelessWidget {
  const _PsychQuestionActions({
    required this.canGoBack,
    required this.canContinue,
    required this.isLast,
    required this.saving,
    required this.onPrevious,
    required this.onContinue,
    required this.onLater,
  });

  final bool canGoBack;
  final bool canContinue;
  final bool isLast;
  final bool saving;
  final VoidCallback onPrevious;
  final VoidCallback onContinue;
  final VoidCallback onLater;

  @override
  Widget build(BuildContext context) => SafeArea(
    top: false,
    child: Container(
      padding: const EdgeInsets.fromLTRB(16, 12, 16, 10),
      decoration: const BoxDecoration(
        color: Color(0xFFF7FBFF),
        border: Border(top: BorderSide(color: Color(0xFFE5EEF7))),
      ),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: <Widget>[
          Row(
            children: <Widget>[
              Expanded(
                child: OutlinedButton(
                  onPressed: canGoBack ? onPrevious : null,
                  style: OutlinedButton.styleFrom(
                    minimumSize: const Size.fromHeight(50),
                    shape: const StadiumBorder(),
                    side: BorderSide(
                      color: canGoBack
                          ? const Color(0xFFB9CBE1)
                          : const Color(0xFFDDE6EF),
                    ),
                  ),
                  child: const Text('上一题'),
                ),
              ),
              const SizedBox(width: 12),
              Expanded(
                child: FilledButton(
                  onPressed: canContinue ? onContinue : null,
                  style: FilledButton.styleFrom(
                    minimumSize: const Size.fromHeight(50),
                    shape: const StadiumBorder(),
                    backgroundColor: MobilePalette.blue,
                  ),
                  child: Text(
                    saving ? '提交中…' : (isLast ? '提交评测' : '下一题'),
                    style: const TextStyle(fontWeight: FontWeight.w800),
                  ),
                ),
              ),
            ],
          ),
          TextButton(
            onPressed: saving ? null : onLater,
            child: const Text('稍后继续'),
          ),
        ],
      ),
    ),
  );
}

class _QuestionLoadError extends StatelessWidget {
  const _QuestionLoadError({required this.message, required this.onRetry});

  final String message;
  final VoidCallback onRetry;

  @override
  Widget build(BuildContext context) => Center(
    child: Padding(
      padding: const EdgeInsets.all(24),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: <Widget>[
          const Icon(
            Icons.cloud_off_rounded,
            size: 48,
            color: MobilePalette.muted,
          ),
          const SizedBox(height: 12),
          Text(message, textAlign: TextAlign.center),
          const SizedBox(height: 16),
          FilledButton.tonal(onPressed: onRetry, child: const Text('重新加载')),
        ],
      ),
    ),
  );
}
