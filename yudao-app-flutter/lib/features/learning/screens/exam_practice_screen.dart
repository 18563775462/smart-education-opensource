import 'package:yudao_smart_education_app/core/widgets/mobile_feedback.dart';
import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:yudao_smart_education_app/core/network/api_client.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_dashboard_widgets.dart';
import 'package:yudao_smart_education_app/utils/formula_text.dart';
import 'package:yudao_smart_education_app/core/utils/json_safe.dart';

/// 不执行HTML，不自动请求题干中的外部媒体。当前移动练习采用可选择的文字阅读模式。
String practiceReadableText(String content) => formatFormulaText(
  content
      .replaceAll(
        RegExp(
          r'<(script|style)\b[^>]*>[\s\S]*?</\1\s*>',
          caseSensitive: false,
        ),
        '',
      )
      .replaceAll(
        RegExp(r'<img\b[^>]*>', caseSensitive: false),
        '[图片，请向老师确认文字说明]',
      )
      .replaceAll(RegExp(r'<\s*br\s*/?\s*>', caseSensitive: false), '\n')
      .replaceAll(RegExp(r'</\s*(p|div|li|tr)\s*>', caseSensitive: false), '\n')
      .replaceAll(RegExp(r'<[^>]*>'), '')
      .replaceAll('&nbsp;', ' ')
      .replaceAll('&lt;', '<')
      .replaceAll('&gt;', '>')
      .replaceAll('&quot;', '"')
      .replaceAll('&#39;', "'")
      .replaceAll('&amp;', '&')
      .trim(),
);

List<String> practiceOptionLabels(String? json) {
  if (json == null || json.trim().isEmpty) return const <String>[];
  try {
    final values = jsonDecode(json);
    if (values is! List || values.isEmpty) throw const FormatException();
    return values
        .map((item) {
          if (item is! Map ||
              item['key'] is! String ||
              item['content'] is! String) {
            throw const FormatException();
          }
          return '${item['key']}. ${practiceReadableText(item['content'] as String)}';
        })
        .toList(growable: false);
  } on FormatException {
    return const <String>['选项格式无法识别，请联系老师核查。'];
  }
}

String practiceRateLabel(dynamic value, String noEvidence) =>
    value is num ? '$value%' : noEvidence;

class PracticeQuestion {
  /// 解析单道题目。
  ///
  /// **必须全部用安全取值**：`jsonAsList` 的单项容错只捕获 `Exception`，
  /// 而硬转型抛的是 `TypeError`（属 `Error`，不被捕获）。只要这里保留
  /// 任何一处 `as num` / `as String`，一道题字段缺失就会让**整页练习打不开**，
  /// 外层"单题容错"完全失效（已实测验证）。
  PracticeQuestion.fromJson(Map<String, dynamic> value)
    : id = jsonAsInt(value['questionId']),
      stem = jsonAsString(value['stem']),
      fullScore = jsonAsDouble(value['fullScore']),
      options = jsonAsStringOrNull(value['optionsJson']),
      answer = jsonAsStringOrNull(value['answer']),
      analysis = jsonAsStringOrNull(value['analysis']);
  final int id;
  final String stem;
  final num fullScore;
  final String? options, answer, analysis;
}

class ExamPractice {
  /// 解析练习任务。
  ///
  /// 全部字段改用安全取值：原先 `json['title'] as String`、
  /// `(json['questions'] as List)` 等 5 处硬转型，任一字段缺失或类型漂移
  /// 都会抛 TypeError，导致**整页练习无法打开**（用户看到的是空白/报错）。
  /// 单个题目解析失败会被跳过，不影响其余题目。
  ExamPractice.fromJson(this.json)
    : id = jsonAsInt(json['id']),
      title = jsonAsString(json['title']),
      state = jsonAsString(json['state']),
      stage = jsonAsString(json['stage']),
      deadline = switch (jsonAsIntOrNull(json['deadline'])) {
        final int ms => DateTime.fromMillisecondsSinceEpoch(ms),
        // 缺失时保持 null 而非 1970：`canSubmit` 用
        // `deadline.isAfter(now)` 判断，若降级为 0 会**永远不可提交**，
        // 把"数据缺失"变成"学生无法交作业"的功能性缺陷。
        null => null,
      },
      questions = jsonAsList(
        json['questions'],
        (q) => PracticeQuestion.fromJson(q),
      );
  final Map<String, dynamic> json;
  final int id;
  final String title, state, stage;
  final DateTime? deadline;
  final List<PracticeQuestion> questions;
  /// 最近一次提交（无提交时为 null）。
  ///
  /// 该 getter 在**列表页 build 路径**被调用 4 次，原先的
  /// `json['submissions'] as List` 一旦遇到字段缺失或 null（Jackson 对
  /// null 集合序列化为 null 而非 []），会让**整个练习列表页红屏**。
  Map<String, dynamic>? get submission {
    final rows = jsonAsMapList(json['submissions']);
    return rows.isEmpty ? null : rows.first;
  }

  bool get canSubmit =>
      state == 'PUBLISHED' &&
      // deadline 缺失（后端未下发）时按"不限时"处理，允许提交：
      // 宁可让学生多交一次，也不要因数据缺失直接封死提交通道。
      (deadline == null || deadline!.isAfter(DateTime.now())) &&
      submission?['state'] != 'REVIEWED';

  bool get isReviewed => submission?['state'] == 'REVIEWED';
  bool get canSeeReference =>
      isReviewed &&
      (stage == 'PRACTICE' ||
          state == 'CLOSED' ||
          // deadline 缺失时视为"未截止"，与 canSubmit 保持一致口径。
          (deadline != null && !deadline!.isAfter(DateTime.now())));
}

class ExamPracticeService {
  ExamPracticeService({ApiClient? api}) : _api = api ?? ApiClient.shared;
  final ApiClient _api;
  static const base = '/education/exam-practice/student';
  Future<List<ExamPractice>> list() async =>
      // 用 jsonAsList 兜底：接口返回非数组时降级为空列表而非抛 TypeError。
      // 单个任务解析失败会被跳过（jsonAsList 的 mapper 异常隔离）。
      jsonAsList(
        await _api.get('$base/list'),
        (v) => ExamPractice.fromJson(v),
      );
  Future<ExamPractice> get(int id) async => ExamPractice.fromJson(
    // 无守卫硬转型：详情接口返回非 Map 时会让整页练习打不开。
    jsonAsMap(await _api.get('$base/get', query: <String, dynamic>{'id': id})),
  );
  Future<ExamPractice> submit(
    ExamPractice practice,
    Map<int, String> answers,
  ) async => ExamPractice.fromJson(
    Map<String, dynamic>.from(
      await _api.post(
            '$base/submit',
            body: <String, dynamic>{
              'id': practice.id,
              'expectedRevision': practice.submission?['revision'] ?? 0,
              'answers': practice.questions
                  .map(
                    (q) => <String, dynamic>{
                      'questionId': q.id,
                      'text': answers[q.id]?.trim() ?? '',
                    },
                  )
                  .toList(),
            },
          ),
    ),
  );
}

class ExamPracticeScreen extends StatefulWidget {
  const ExamPracticeScreen({super.key, this.service});
  final ExamPracticeService? service;
  @override
  State<ExamPracticeScreen> createState() => _ExamPracticeScreenState();
}

class _ExamPracticeScreenState extends State<ExamPracticeScreen> {
  late final service = widget.service ?? ExamPracticeService();
  late Future<List<ExamPractice>> future;
  @override
  void initState() {
    super.initState();
    future = service.list();
  }

  void reload() => setState(() {
    future = service.list();
    // 与详情相同：Builder下一帧接管前先监听，不改变失败结果。
    future.ignore();
  });
  @override
  Widget build(BuildContext context) => Scaffold(
    backgroundColor: MobilePalette.canvasOf(context),
    appBar: AppBar(
      title: const Text('分层练习与再测'),
      actions: <Widget>[
        IconButton(onPressed: reload, icon: const Icon(Icons.refresh)),
      ],
    ),
    body: FutureBuilder<List<ExamPractice>>(
      future: future,
      builder: (context, snapshot) {
        if (snapshot.connectionState != ConnectionState.done) {
          return const Center(child: CircularProgressIndicator());
        }
        if (snapshot.hasError) {
          return Center(
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: <Widget>[
                const Text('练习加载失败，请检查网络后重试'),
                TextButton(onPressed: reload, child: const Text('重试')),
              ],
            ),
          );
        }
        final items = snapshot.data!;
        if (items.isEmpty) return const Center(child: Text('暂无老师发布给你的练习'));
        return ListView(
          padding: const EdgeInsets.all(16),
          children: <Widget>[
            const Text('最近100条本人任务。结果由老师人工复核，不自动修改考试成绩。'),
            for (final item in items)
              Padding(
                padding: const EdgeInsets.only(top: 12),
                child: Card(
                  child: ListTile(
                    title: Text(item.title),
                    subtitle: Text(
                      '${item.stage == 'RETEST' ? '再测' : '巩固练习'} · ${item.submission?['state'] == 'REVIEWED'
                          ? '已复核'
                          : item.submission != null
                          ? '已提交'
                          : item.canSubmit
                          ? '待完成'
                          : '已关闭 / 截止'}\n截止 ${item.deadline?.toLocal().toString() ?? '不限时'}',
                    ),
                    trailing: const Icon(Icons.chevron_right),
                    onTap: () async {
                      await Navigator.of(context).push<void>(
                        MaterialPageRoute<void>(
                          builder: (_) => ExamPracticeDetailScreen(
                            id: item.id,
                            service: service,
                          ),
                        ),
                      );
                      if (mounted) reload();
                    },
                  ),
                ),
              ),
          ],
        );
      },
    ),
  );
}

class ExamPracticeDetailScreen extends StatefulWidget {
  const ExamPracticeDetailScreen({
    super.key,
    required this.id,
    required this.service,
  });
  final int id;
  final ExamPracticeService service;
  @override
  State<ExamPracticeDetailScreen> createState() =>
      _ExamPracticeDetailScreenState();
}

class _ExamPracticeDetailScreenState extends State<ExamPracticeDetailScreen> {
  late Future<ExamPractice> future;
  final controllers = <int, TextEditingController>{};
  bool busy = false;
  @override
  void initState() {
    super.initState();
    reload();
  }

  void reload() {
    future = widget.service.get(widget.id).then((task) {
      if (!mounted) return task;
      final rows = jsonAsMapList(task.submission?['answers']);
      for (final question in task.questions) {
        final previous = rows.where(
          (a) => jsonAsIntOrNull(a['questionId']) == question.id,
        );
        controllers.putIfAbsent(
          question.id,
          () => TextEditingController(
            // 原先 `previous.first['text'] as String` 无守卫：
            // 历史答案字段缺失或类型漂移会让整页练习预填失败。
            text: previous.isEmpty
                ? ''
                : jsonAsString(previous.first['text']),
          ),
        );
      }
      return task;
    });
    // 重试的Future可能在下一帧FutureBuilder更新前就失败。提前注册错误监听以避免
    // 未处理异步异常；ignore不改变原Future，Builder仍收到真实失败并显示重试状态。
    future.ignore();
  }

  @override
  void dispose() {
    for (final value in controllers.values) {
      value.dispose();
    }
    super.dispose();
  }

  Future<void> submit(ExamPractice task) async {
    if (busy) return;
    if (task.questions.any((q) => controllers[q.id]!.text.trim().isEmpty)) {
      MobileFeedback.showSnackBar(
        context,
        const SnackBar(content: Text('请完成每一道题，不能用空答案替代作答')),
      );
      return;
    }
    setState(() => busy = true);
    try {
      final saved = await widget.service.submit(
        task,
        controllers.map((id, ctrl) => MapEntry(id, ctrl.text)),
      );
      if (!mounted) return;
      setState(() {
        future = Future<ExamPractice>.value(saved);
      });
      MobileFeedback.success(context, '已提交，等待老师人工批改');
    } on Object {
      if (mounted) {
        MobileFeedback.showSnackBar(
          context,
          const SnackBar(content: Text('提交还没成功，作答已保留，请点右上角刷新后重试')),
        );
      }
    } finally {
      if (mounted) setState(() => busy = false);
    }
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    appBar: AppBar(
      title: const Text('练习作答与反馈'),
      actions: <Widget>[
        IconButton(
          tooltip: '刷新（保留作答）',
          onPressed: busy ? null : () => setState(reload),
          icon: const Icon(Icons.refresh),
        ),
      ],
    ),
    body: FutureBuilder<ExamPractice>(
      future: future,
      builder: (context, snapshot) {
        if (snapshot.connectionState != ConnectionState.done) {
          return const Center(child: CircularProgressIndicator());
        }
        if (snapshot.hasError) {
          return Center(
            child: TextButton(
              onPressed: () => setState(reload),
              child: const Text('加载失败，点击重试'),
            ),
          );
        }
        final task = snapshot.data!;
        final marks = task.isReviewed
            ? (task.submission?['marks'] as List? ?? const <dynamic>[])
            : const <dynamic>[];
        final feedback = task.json['feedback'] as List? ?? const <dynamic>[];
        return ListView(
          padding: const EdgeInsets.all(16),
          children: <Widget>[
            Text(task.title, style: Theme.of(context).textTheme.titleLarge),
            const SizedBox(height: 12),
            const Text('以本练习冻结题目为准。答案不会提前返回；再测参考答案在你被复核且截止或老师关闭后显示。'),
            const SizedBox(height: 8),
            const Text('文字阅读模式；图片、复杂公式或表格显示不完整时，请向老师确认，不会自动打开外部媒体。'),
            if (task.submission != null)
              Text(
                task.isReviewed
                    ? '老师复核总分：${task.submission?['earnedScore'] ?? '未提供'} / ${task.submission?['fullScore'] ?? '未提供'}'
                    : '已提交，等待老师复核；暂不展示得分或参考答案。',
              ),
            for (final question in task.questions)
              Card(
                child: Padding(
                  padding: const EdgeInsets.all(16),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: <Widget>[
                      Text('满分 ${question.fullScore}'),
                      SelectableText(practiceReadableText(question.stem)),
                      for (final option in practiceOptionLabels(
                        question.options,
                      ))
                        Padding(
                          padding: const EdgeInsets.only(top: 6),
                          child: SelectableText(option),
                        ),
                      const SizedBox(height: 12),
                      TextField(
                        controller: controllers[question.id],
                        enabled: task.canSubmit && !busy,
                        maxLines: 4,
                        maxLength: 10000,
                        decoration: const InputDecoration(
                          labelText: '你的解答（文字 / 步骤）',
                          border: OutlineInputBorder(),
                        ),
                      ),
                      for (final mark in marks.where(
                        (m) => m['questionId'] == question.id,
                      ))
                        Text(
                          '老师评分 ${mark['score'] ?? '未提供'} / ${question.fullScore}\n评语：${mark['comment'] ?? '暂无评语'}',
                        ),
                      if (task.canSeeReference && question.answer != null)
                        SelectableText(
                          '参考答案：${practiceReadableText(question.answer!)}',
                        ),
                      if (task.canSeeReference && question.analysis != null)
                        SelectableText(
                          '解析：${practiceReadableText(question.analysis!)}',
                        ),
                    ],
                  ),
                ),
              ),
            if (task.canSubmit)
              FilledButton(
                onPressed: busy ? null : () => submit(task),
                child: Text(
                  busy
                      ? '提交中…'
                      : task.submission == null
                      ? '提交作答'
                      : '重新提交（未复核且截止前）',
                ),
              ),
            for (final item in feedback)
              Card(
                child: Padding(
                  padding: const EdgeInsets.all(16),
                  child: Text(
                    '原考试关联题：${practiceRateLabel(item['sourceRate'], '暂无数据')}\n练习：${practiceRateLabel(item['practiceRate'], '暂无记录')}\n再测：${practiceRateLabel(item['retestRate'], '暂无记录')}\n${item['description'] ?? ''}',
                  ),
                ),
              ),
          ],
        );
      },
    ),
  );
}
