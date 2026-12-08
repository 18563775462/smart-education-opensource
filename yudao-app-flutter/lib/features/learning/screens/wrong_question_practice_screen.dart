import 'package:flutter/material.dart';
import 'package:intl/intl.dart';
import 'package:yudao_smart_education_app/core/services/mobile_portal_service.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_dashboard_widgets.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_feedback.dart';
import 'package:yudao_smart_education_app/features/agent/scenario_agent.dart';
import 'package:yudao_smart_education_app/features/learning/models/wrong_question_snapshot.dart';
import 'package:yudao_smart_education_app/utils/server_date_time.dart';
import 'package:yudao_smart_education_app/core/utils/error_messages.dart';
import 'package:yudao_smart_education_app/core/utils/json_safe.dart';

class WrongQuestionPracticeScreen extends StatefulWidget {
  const WrongQuestionPracticeScreen({
    required this.wrongQuestion,
    this.service,
    super.key,
  });

  final Map<String, dynamic> wrongQuestion;
  final MobilePortalService? service;

  @override
  State<WrongQuestionPracticeScreen> createState() =>
      _WrongQuestionPracticeScreenState();
}

class _WrongQuestionPracticeScreenState
    extends State<WrongQuestionPracticeScreen> {
  late final _service = widget.service ?? MobilePortalService();
  late final WrongQuestionSnapshot _snapshot = WrongQuestionSnapshot.fromMap(
    widget.wrongQuestion,
  );
  final TextEditingController _answer = TextEditingController();
  late Future<List<Map<String, dynamic>>> _attemptsFuture;
  late bool _mastered = widget.wrongQuestion['masterStatus'] == 1;
  bool _saving = false;
  bool _showReference = false;
  DateTime _startedAt = DateTime.now();

  /// 错题 ID。
  ///
  /// 返回可空：该 getter 在 `initState` 内被同步调用（`:44`），
  /// 若 id 字段缺失或类型漂移，硬转型会直接让整页红屏。
  int? get _wrongQuestionId => jsonAsIntOrNull(widget.wrongQuestion['id']);

  @override
  void initState() {
    super.initState();
    // id 缺失时给一个已完成的空列表，页面仍可打开（不红屏）。
    final id = _wrongQuestionId;
    _attemptsFuture = id == null
        ? Future<List<Map<String, dynamic>>>.value(
            const <Map<String, dynamic>>[],
          )
        : _service.wrongQuestionAttempts(id);
  }

  @override
  void dispose() {
    _answer.dispose();
    super.dispose();
  }

  Future<void> _submit(bool correct) async {
    if (_saving) return;
    final text = _answer.text.trim();
    if (text.isEmpty) {
      MobileFeedback.showSnackBar(
        context,
        const SnackBar(content: Text('请先写下你的解答或关键步骤')),
      );
      return;
    }
    final questionId = _wrongQuestionId;
    if (questionId == null) {
      if (mounted) {
        MobileFeedback.failure(context, '题目数据异常，无法保存记录');
      }
      return;
    }
    setState(() => _saving = true);
    try {
      await _service.saveWrongQuestionAttempt(
        id: questionId,
        answerResult: text,
        correctFlag: correct,
        durationSeconds: DateTime.now().difference(_startedAt).inSeconds,
      );
      if (!mounted) return;
      MobileFeedback.showSnackBar(
        context,
        SnackBar(content: Text(correct ? '已记录本次答对' : '已记录本次未掌握')),
      );
      _answer.clear();
      _startedAt = DateTime.now();
      setState(() {
        final id = _wrongQuestionId;
        if (id != null) {
          _attemptsFuture = _service.wrongQuestionAttempts(id);
        }
      });
    } on Object catch (error) {
      if (mounted) {
        MobileFeedback.failure(
        context,
        userMessage(error, action: '保存复练记录'),
      );
      }
    } finally {
      if (mounted) setState(() => _saving = false);
    }
  }

  Future<void> _toggleMastered() async {
    if (!_mastered && !_hasCorrectAttempt) {
      MobileFeedback.showSnackBar(
        context,
        const SnackBar(content: Text('至少完成一次答对复练后，才能标记掌握')),
      );
      return;
    }
    final questionId = _wrongQuestionId;
    if (questionId == null) {
      if (mounted) {
        MobileFeedback.failure(context, '题目数据异常，无法更新掌握状态');
      }
      return;
    }
    final next = !_mastered;
    try {
      await _service.updateWrongQuestionMasterStatus(
        id: questionId,
        masterStatus: next ? 1 : 0,
      );
      if (!mounted) return;
      setState(() => _mastered = next);
      MobileFeedback.showSnackBar(
        context,
        SnackBar(content: Text(next ? '已标记为掌握' : '已取消掌握标记')),
      );
    } on Object catch (error) {
      if (mounted) {
        MobileFeedback.failure(
        context,
        userMessage(error, action: '更新掌握状态'),
      );
      }
    }
  }

  bool _hasCorrectAttempt = false;

  void _askAi() {
    final buffer = StringBuffer()
      ..writeln('我在错题复练中遇到一道题，请帮我真正弄懂它。')
      ..writeln('题目：${_snapshot.content}');
    if (_snapshot.answer != null) buffer.writeln('参考答案：${_snapshot.answer}');
    if (_snapshot.analysis != null) {
      buffer.writeln('已有解析：${_snapshot.analysis}');
    }
    buffer.writeln(
      '要求：1. 指出这道题考查的知识点和我可能的易错点；'
      '2. 分步骤讲解思路，不要只重复参考答案；'
      '3. 生成 2 道同类变式题，先不要给答案，等我作答后再批改。',
    );
    openScenarioAgent(context, prompt: buffer.toString());
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    backgroundColor: MobilePalette.canvasOf(context),
    appBar: AppBar(
      title: const Text('错题重练'),
      actions: <Widget>[
        IconButton(
          tooltip: _showReference ? '隐藏参考答案' : '查看参考答案',
          onPressed: () => setState(() => _showReference = !_showReference),
          icon: Icon(
            _showReference
                ? Icons.visibility_off_outlined
                : Icons.visibility_outlined,
          ),
        ),
      ],
    ),
    body: FutureBuilder<List<Map<String, dynamic>>>(
      future: _attemptsFuture,
      builder: (context, snapshot) {
        final attempts = snapshot.data ?? const <Map<String, dynamic>>[];
        _hasCorrectAttempt = attempts.any(
          (item) => item['correctFlag'] == true,
        );
        return ListView(
          padding: const EdgeInsets.fromLTRB(16, 14, 16, 28),
          children: <Widget>[
            _PracticeHeader(snapshot: _snapshot),
            const SizedBox(height: 14),
            MobileSectionCard(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  const MobileSectionTitle(title: '题目'),
                  const SizedBox(height: 10),
                  SelectableText(
                    _snapshot.content,
                    style: const TextStyle(
                      color: MobilePalette.ink,
                      fontSize: 16,
                      height: 1.6,
                    ),
                  ),
                  if (_snapshot.isVerified) ...[
                    const SizedBox(height: 12),
                    OutlinedButton.icon(
                      onPressed: _askAi,
                      icon: const Icon(Icons.auto_awesome_rounded, size: 18),
                      label: const Text('问 AI 讲解这道错题'),
                    ),
                  ],
                  if (_showReference) ...<Widget>[
                    const SizedBox(height: 16),
                    const Divider(height: 1, color: MobilePalette.border),
                    const SizedBox(height: 14),
                    const Text(
                      '参考答案',
                      style: TextStyle(
                        color: MobilePalette.ink,
                        fontWeight: FontWeight.w800,
                      ),
                    ),
                    const SizedBox(height: 8),
                    SelectableText(
                      _snapshot.answer ?? '当前错题未沉淀参考答案',
                      style: const TextStyle(
                        color: MobilePalette.ink,
                        height: 1.5,
                      ),
                    ),
                    if (_snapshot.analysis != null) ...<Widget>[
                      const SizedBox(height: 14),
                      const Text(
                        '解析',
                        style: TextStyle(
                          color: MobilePalette.ink,
                          fontWeight: FontWeight.w800,
                        ),
                      ),
                      const SizedBox(height: 8),
                      SelectableText(
                        _snapshot.analysis!,
                        style: const TextStyle(
                          color: MobilePalette.muted,
                          height: 1.5,
                        ),
                      ),
                    ],
                  ],
                ],
              ),
            ),
            const SizedBox(height: 14),
            MobileSectionCard(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  const MobileSectionTitle(title: '再次作答'),
                  const SizedBox(height: 10),
                  TextField(
                    controller: _answer,
                    enabled: !_saving,
                    minLines: 4,
                    maxLines: 8,
                    decoration: const InputDecoration(
                      hintText: '写下你的解答、关键步骤或仍卡住的地方',
                      border: OutlineInputBorder(),
                    ),
                  ),
                  const SizedBox(height: 12),
                  Row(
                    children: <Widget>[
                      Expanded(
                        child: FilledButton.icon(
                          onPressed: _saving ? null : () => _submit(true),
                          icon: const Icon(Icons.check_circle_outline_rounded),
                          label: const Text('这次答对了'),
                        ),
                      ),
                      const SizedBox(width: 10),
                      Expanded(
                        child: OutlinedButton.icon(
                          onPressed: _saving ? null : () => _submit(false),
                          icon: const Icon(Icons.refresh_rounded),
                          label: const Text('还是不会'),
                        ),
                      ),
                    ],
                  ),
                  const SizedBox(height: 10),
                  const Text(
                    '复练结果由你自己确认，系统不会自动改写考试成绩；一次答对也不等于已经掌握。',
                    style: TextStyle(
                      color: MobilePalette.muted,
                      fontSize: 12,
                      height: 1.5,
                    ),
                  ),
                ],
              ),
            ),
            const SizedBox(height: 14),
            MobileSectionCard(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  Row(
                    children: <Widget>[
                      const Expanded(child: MobileSectionTitle(title: '复练记录')),
                      Text(
                        '${attempts.length} 次',
                        style: const TextStyle(
                          color: MobilePalette.muted,
                          fontSize: 12,
                        ),
                      ),
                    ],
                  ),
                  const SizedBox(height: 8),
                  if (attempts.isEmpty)
                    const Padding(
                      padding: EdgeInsets.symmetric(vertical: 16),
                      child: Text(
                        '还没有复练记录，先完成一次再次作答。',
                        style: TextStyle(color: MobilePalette.muted),
                      ),
                    )
                  else
                    for (var index = 0; index < attempts.length; index++) ...[
                      _AttemptRow(attempt: attempts[index]),
                      if (index != attempts.length - 1)
                        const Divider(height: 20, color: MobilePalette.border),
                    ],
                ],
              ),
            ),
            const SizedBox(height: 16),
            FilledButton.tonalIcon(
              onPressed: _toggleMastered,
              icon: Icon(
                _mastered
                    ? Icons.bookmark_remove_outlined
                    : Icons.bookmark_add_outlined,
              ),
              label: Text(_mastered ? '取消掌握标记' : '标记已掌握'),
            ),
            const SizedBox(height: 8),
            const Text(
              '掌握标记仅用于个人复练进度，不代表系统已验证你已掌握该知识点。',
              textAlign: TextAlign.center,
              style: TextStyle(color: MobilePalette.muted, fontSize: 12),
            ),
          ],
        );
      },
    ),
  );
}

class _PracticeHeader extends StatelessWidget {
  const _PracticeHeader({required this.snapshot});

  final WrongQuestionSnapshot snapshot;

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.all(18),
    decoration: BoxDecoration(
      gradient: const LinearGradient(
        colors: <Color>[Color(0xFF2B6EF4), Color(0xFF67ADFB)],
        begin: Alignment.topLeft,
        end: Alignment.bottomRight,
      ),
      borderRadius: BorderRadius.circular(22),
    ),
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Row(
          children: <Widget>[
            const Expanded(
              child: Text(
                '把错题变成得分点',
                style: TextStyle(
                  color: Colors.white,
                  fontSize: 21,
                  fontWeight: FontWeight.w900,
                ),
              ),
            ),
            Container(
              padding: const EdgeInsets.symmetric(horizontal: 9, vertical: 5),
              decoration: BoxDecoration(
                color: Colors.white.withValues(alpha: 0.18),
                borderRadius: BorderRadius.circular(99),
              ),
              child: Text(
                snapshot.countLabel,
                style: const TextStyle(
                  color: Colors.white,
                  fontSize: 11,
                  fontWeight: FontWeight.w700,
                ),
              ),
            ),
          ],
        ),
        const SizedBox(height: 8),
        Text(
          snapshot.sourceLabel,
          style: TextStyle(
            color: Colors.white.withValues(alpha: 0.82),
            fontSize: 12,
          ),
        ),
      ],
    ),
  );
}

class _AttemptRow extends StatelessWidget {
  const _AttemptRow({required this.attempt});

  final Map<String, dynamic> attempt;

  @override
  Widget build(BuildContext context) {
    final correct = attempt['correctFlag'] == true;
    final time = parseServerDateTime(attempt['attemptTime']);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Row(
          children: <Widget>[
            Icon(
              correct ? Icons.check_circle_rounded : Icons.cancel_rounded,
              size: 18,
              color: correct ? MobilePalette.green : const Color(0xFFDC4C4C),
            ),
            const SizedBox(width: 6),
            Text(
              correct ? '本次答对' : '本次未掌握',
              style: TextStyle(
                color: correct ? MobilePalette.green : const Color(0xFFDC4C4C),
                fontWeight: FontWeight.w700,
                fontSize: 13,
              ),
            ),
            const Spacer(),
            if (time != null)
              Text(
                DateFormat('MM-dd HH:mm').format(time),
                style: const TextStyle(
                  color: MobilePalette.muted,
                  fontSize: 11,
                ),
              ),
          ],
        ),
        const SizedBox(height: 6),
        Text(
          attempt['answerResult']?.toString() ?? '',
          style: const TextStyle(color: MobilePalette.ink, height: 1.5),
        ),
      ],
    );
  }
}
