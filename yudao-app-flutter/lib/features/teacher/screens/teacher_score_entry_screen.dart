import 'package:flutter/material.dart';
import 'package:intl/intl.dart';
import 'package:yudao_smart_education_app/core/services/mobile_portal_service.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_dashboard_widgets.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_feedback.dart';
import 'package:yudao_smart_education_app/utils/server_date_time.dart';
import 'package:yudao_smart_education_app/core/utils/error_messages.dart';
import 'package:yudao_smart_education_app/core/utils/json_safe.dart';

class TeacherScoreEntryScreen extends StatefulWidget {
  const TeacherScoreEntryScreen({super.key, this.service});

  final MobilePortalService? service;

  @override
  State<TeacherScoreEntryScreen> createState() =>
      _TeacherScoreEntryScreenState();
}

class _TeacherScoreEntryScreenState extends State<TeacherScoreEntryScreen> {
  late final _service = widget.service ?? MobilePortalService();
  late Future<MobilePage> _future;
  String _keyword = '';

  @override
  void initState() {
    super.initState();
    _load();
  }

  void _load() {
    _future = _service.teacherExamsPage(pageSize: 100);
  }

  Future<void> _refresh() async {
    setState(_load);
    await _future;
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    backgroundColor: MobilePalette.canvasOf(context),
    appBar: AppBar(
      title: const Text('成绩录入'),
      actions: <Widget>[
        IconButton(
          tooltip: '刷新',
          onPressed: _refresh,
          icon: const Icon(Icons.refresh_rounded),
        ),
      ],
    ),
    body: FutureBuilder<MobilePage>(
      future: _future,
      builder: (context, snapshot) {
        if (snapshot.connectionState != ConnectionState.done) {
          return const Center(child: CircularProgressIndicator());
        }
        if (snapshot.hasError) {
          return Center(
            child: Padding(
              padding: const EdgeInsets.all(28),
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: <Widget>[
                  const Icon(
                    Icons.cloud_off_outlined,
                    size: 52,
                    color: MobilePalette.muted,
                  ),
                  const SizedBox(height: 12),
                  const Text('考试列表加载失败'),
                  const SizedBox(height: 8),
                  Text(
                    '${snapshot.error}',
                    textAlign: TextAlign.center,
                    style: const TextStyle(
                      color: MobilePalette.muted,
                      fontSize: 12,
                    ),
                  ),
                  const SizedBox(height: 12),
                  OutlinedButton(onPressed: _refresh, child: const Text('重试')),
                ],
              ),
            ),
          );
        }
        final page =
            snapshot.data ??
            const MobilePage(items: <Map<String, dynamic>>[], total: 0);
        final keyword = _keyword.trim().toLowerCase();
        final exams = page.items
            .where((item) {
              if (keyword.isEmpty) return true;
              return <String>[
                item['name']?.toString() ?? '',
                item['subjectName']?.toString() ?? '',
                item['className']?.toString() ?? '',
                item['gradeName']?.toString() ?? '',
              ].join(' ').toLowerCase().contains(keyword);
            })
            .toList(growable: false);
        return RefreshIndicator(
          onRefresh: _refresh,
          child: ListView(
            physics: const AlwaysScrollableScrollPhysics(),
            padding: const EdgeInsets.fromLTRB(16, 14, 16, 28),
            children: <Widget>[
              TextField(
                onChanged: (value) => setState(() => _keyword = value),
                decoration: const InputDecoration(
                  hintText: '搜索考试、学科或班级',
                  prefixIcon: Icon(Icons.search_rounded),
                ),
              ),
              const SizedBox(height: 14),
              if (exams.isEmpty)
                const MobileSectionCard(
                  child: Padding(
                    padding: EdgeInsets.symmetric(vertical: 36),
                    child: Center(
                      child: Text(
                        '当前没有可录入成绩的考试',
                        style: TextStyle(color: MobilePalette.muted),
                      ),
                    ),
                  ),
                )
              else
                for (final exam in exams) ...<Widget>[
                  _ExamCard(
                    exam: exam,
                    onTap: () async {
                      await Navigator.push<void>(
                        context,
                        MaterialPageRoute<void>(
                          builder: (_) => TeacherExamScoreEntryScreen(
                            examId: jsonAsInt(exam['id']),
                            examName: exam['name']?.toString() ?? '考试',
                            service: _service,
                          ),
                        ),
                      );
                      if (mounted) setState(_load);
                    },
                  ),
                  const SizedBox(height: 10),
                ],
            ],
          ),
        );
      },
    ),
  );
}

class TeacherExamScoreEntryScreen extends StatefulWidget {
  const TeacherExamScoreEntryScreen({
    required this.examId,
    required this.examName,
    this.service,
    super.key,
  });

  final int examId;
  final String examName;
  final MobilePortalService? service;

  @override
  State<TeacherExamScoreEntryScreen> createState() =>
      _TeacherExamScoreEntryScreenState();
}

class _TeacherExamScoreEntryScreenState
    extends State<TeacherExamScoreEntryScreen> {
  late final _service = widget.service ?? MobilePortalService();
  late Future<Map<String, dynamic>> _future;
  final Map<int, TextEditingController> _controllers =
      <int, TextEditingController>{};
  final Map<int, bool> _absent = <int, bool>{};
  bool _saving = false;

  @override
  void initState() {
    super.initState();
    _load();
  }

  @override
  void dispose() {
    for (final controller in _controllers.values) {
      controller.dispose();
    }
    super.dispose();
  }

  void _load() {
    _future = _service.teacherExamScoreEntry(widget.examId).then((data) {
      if (!mounted) return data;
      final students = _list(data['students']);
      final scores = _list(data['scores']);
      final scoreByStudent = <int, Map<String, dynamic>>{
        // 原写法 `(score['studentId'] as num?) != null` 是**伪守卫**：
        // 值若为 String 会直接抛 TypeError（实测验证），起不到防护作用。
        // 改为安全取值后判空，语义正确且不抛异常。
        for (final score in scores)
          if (jsonAsIntOrNull(score['studentId']) case final int id)
            id: score,
      };
      for (final student in students) {
        final id = jsonAsInt(student['id']);
        final existing = scoreByStudent[id];
        final controller = _controllers.putIfAbsent(
          id,
          () => TextEditingController(),
        );
        if (controller.text.isEmpty && existing != null) {
          final absent = existing['absentFlag'] == true;
          _absent[id] = absent;
          controller.text = absent ? '' : (existing['score']?.toString() ?? '');
        }
      }
      return data;
    });
    // 不用 `.ignore()`：它会把异常彻底吞掉，页面只表现为"静默空白"，
    // 线上无从排查。这里显式记录，用户仍看到空态但开发者有线索。
    _future.catchError((Object error, StackTrace stack) {
      debugPrint('[ScoreEntry] 加载成绩数据失败: $error');
      return <String, dynamic>{};
    });
  }

  Future<void> _refresh() async {
    setState(_load);
    await _future;
  }

  Future<void> _save() async {
    final data = await _future;
    if (!mounted) return;
    final students = _list(data['students']);
    final items = <Map<String, dynamic>>[];
    // 后端 saveScoreBatch 在一个事务里循环写入，且对每行做 0 <= score <= fullScore
    // 的严格校验（EduAssessmentService.SCORE_VALUE_INVALID）。任一行越界会让
    // 整批回滚，已录的其余学生成绩全部丢失。这里先在本地拦下越界行。
    final fullScore = _resolveFullScore(data);
    final invalidNames = <String>[];
    for (final student in students) {
      final id = jsonAsIntOrNull(student['id']);
      if (id == null) continue;
      final absent = _absent[id] ?? false;
      final text = _controllers[id]?.text.trim() ?? '';
      if (!absent && text.isEmpty) continue;
      num? score;
      if (!absent) {
        score = num.tryParse(text);
        if (score == null || score < 0) {
          MobileFeedback.showSnackBar(
            context,
            SnackBar(content: Text('${student['name'] ?? '学生'}的分数格式不正确')),
          );
          return;
        }
        if (fullScore != null && score > fullScore) {
          invalidNames.add('${student['name'] ?? '学生'}（$score）');
          continue;
        }
      }
      items.add(<String, dynamic>{
        'studentId': id,
        'score': score,
        'scoreStatus': absent ? 1 : 0,
      });
    }
    if (invalidNames.isNotEmpty) {
      MobileFeedback.showSnackBar(
        context,
        SnackBar(
          content: Text(
            '以下学生分数超过满分 $fullScore，请修正后再保存：${invalidNames.join('、')}',
          ),
        ),
      );
      return;
    }
    if (items.isEmpty) {
      MobileFeedback.showSnackBar(
        context,
        const SnackBar(content: Text('请先填写至少一名学生的成绩或缺考状态')),
      );
      return;
    }
    setState(() => _saving = true);
    try {
      await _service.saveTeacherExamScores(widget.examId, items);
      if (!mounted) return;
      MobileFeedback.success(context, '已保存 ${items.length} 名学生的成绩');
      for (final controller in _controllers.values) {
        controller.dispose();
      }
      _controllers.clear();
      _absent.clear();
      setState(_load);
    } on Object catch (error) {
      if (mounted) {
        MobileFeedback.failure(
        context,
        userMessage(error, action: '保存'),
      );
      }
    } finally {
      if (mounted) setState(() => _saving = false);
    }
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    backgroundColor: MobilePalette.canvasOf(context),
    appBar: AppBar(
      title: Text(
        widget.examName,
        maxLines: 1,
        overflow: TextOverflow.ellipsis,
      ),
      actions: <Widget>[
        IconButton(
          tooltip: '排名',
          onPressed: () => Navigator.push<void>(
            context,
            MaterialPageRoute<void>(
              builder: (_) => TeacherExamRanksScreen(
                examId: widget.examId,
                examName: widget.examName,
                service: _service,
              ),
            ),
          ),
          icon: const Icon(Icons.leaderboard_outlined),
        ),
        IconButton(
          tooltip: '刷新',
          onPressed: _refresh,
          icon: const Icon(Icons.refresh_rounded),
        ),
      ],
    ),
    body: FutureBuilder<Map<String, dynamic>>(
      future: _future,
      builder: (context, snapshot) {
        if (snapshot.connectionState != ConnectionState.done) {
          return const Center(child: CircularProgressIndicator());
        }
        if (snapshot.hasError) {
          return Center(child: Text(userMessage(snapshot.error, action: '加载')));
        }
        final data = snapshot.data ?? const <String, dynamic>{};
        final exam = data['exam'] is Map
            ? Map<String, dynamic>.from(data['exam'] as Map)
            : const <String, dynamic>{};
        final students = _list(data['students']);
        final scores = _list(data['scores']);
        final filled = scores
            .where(
              (item) => item['score'] != null || item['absentFlag'] == true,
            )
            .length;
        // 用 ListView.builder 懒构建：原先 ListView(children:) + for 循环
        // 会一次性构建全部 50 个 _StudentScoreRow（每行含 TextField），
        // 首帧就要建 50 个输入框 + 50 个 FocusNode，明显拖慢进页速度。
        // 头部信息与底部说明各占一个条目（index 0 与末尾）。
        final hasStudents = students.isNotEmpty;
        final itemCount = hasStudents ? students.length + 2 : 2;
        return ListView.builder(
          padding: const EdgeInsets.fromLTRB(16, 14, 16, 110),
          itemCount: itemCount,
          itemBuilder: (context, index) {
            if (index == 0) {
              return Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: <Widget>[
                  _ExamHeader(
                    exam: exam,
                    examName: widget.examName,
                    studentCount: students.length,
                    filledCount: filled,
                  ),
                  const SizedBox(height: 14),
                  if (!hasStudents)
                    const MobileSectionCard(
                      child: Padding(
                        padding: EdgeInsets.symmetric(vertical: 34),
                        child: Center(
                          child: Text(
                            '这场考试没有可录分的学生',
                            style: TextStyle(color: MobilePalette.muted),
                          ),
                        ),
                      ),
                    ),
                ],
              );
            }
            // 末尾条目：说明文案
            if (index == itemCount - 1) {
              return const Padding(
                padding: EdgeInsets.only(top: 12),
                child: Text(
                  '保存后只记录成绩，不会自动向学生或家长发布通知；'
                  '成绩发布仍由教务管理员在电脑端完成。',
                  style: TextStyle(
                    color: MobilePalette.muted,
                    fontSize: 12,
                    height: 1.5,
                  ),
                ),
              );
            }
            final student = students[index - 1];
            // 用 jsonAsIntOrNull：id 缺失时 _controllers 里没有对应 key，
            // 用 jsonAsInt 会得到 0 并让下面的 `!` 抛 null check 异常。
            final studentId = jsonAsIntOrNull(student['id']);
            if (studentId == null) {
              // 数据异常条目跳过渲染，而不是让整页崩掉。
              return const SizedBox.shrink();
            }
            return Padding(
              padding: const EdgeInsets.only(bottom: 8),
              child: _StudentScoreRow(
                student: student,
                controller: _controllers[studentId]!,
                absent: _absent[studentId] ?? false,
                onAbsentChanged: (value) =>
                    setState(() => _absent[studentId] = value),
              ),
            );
          },
        );
      },
    ),
    bottomNavigationBar: SafeArea(
      child: Padding(
        padding: const EdgeInsets.fromLTRB(16, 8, 16, 12),
        child: FilledButton.icon(
          onPressed: _saving ? null : _save,
          icon: _saving
              ? const SizedBox(
                  width: 18,
                  height: 18,
                  child: CircularProgressIndicator(strokeWidth: 2),
                )
              : const Icon(Icons.save_rounded),
          label: Text(_saving ? '保存中…' : '保存本次成绩'),
        ),
      ),
    ),
  );
}

class TeacherExamRanksScreen extends StatefulWidget {
  const TeacherExamRanksScreen({
    required this.examId,
    required this.examName,
    this.service,
    super.key,
  });

  final int examId;
  final String examName;
  final MobilePortalService? service;

  @override
  State<TeacherExamRanksScreen> createState() => _TeacherExamRanksScreenState();
}

class _TeacherExamRanksScreenState extends State<TeacherExamRanksScreen> {
  late final _service = widget.service ?? MobilePortalService();
  late Future<List<Map<String, dynamic>>> _future;

  @override
  void initState() {
    super.initState();
    _future = _service.teacherExamRanks(widget.examId);
  }

  Future<void> _refresh() async {
    setState(() => _future = _service.teacherExamRanks(widget.examId));
    await _future;
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    backgroundColor: MobilePalette.canvasOf(context),
    appBar: AppBar(
      title: Text('${widget.examName} · 排名'),
      actions: <Widget>[
        IconButton(
          tooltip: '刷新',
          onPressed: _refresh,
          icon: const Icon(Icons.refresh_rounded),
        ),
      ],
    ),
    body: FutureBuilder<List<Map<String, dynamic>>>(
      future: _future,
      builder: (context, snapshot) {
        if (snapshot.connectionState != ConnectionState.done) {
          return const Center(child: CircularProgressIndicator());
        }
        if (snapshot.hasError) {
          return Center(child: Text(userMessage(snapshot.error, action: '加载')));
        }
        final rows = snapshot.data ?? const <Map<String, dynamic>>[];
        if (rows.isEmpty) {
          return const Center(
            child: Padding(
              padding: EdgeInsets.all(28),
              child: Text(
                '保存成绩后显示排名',
                style: TextStyle(color: MobilePalette.muted),
              ),
            ),
          );
        }
        final sorted = <Map<String, dynamic>>[...rows];
        sorted.sort((left, right) {
          final rankA = jsonAsIntOrNull(left['rankNo']) ?? 999999;
          final rankB = jsonAsIntOrNull(right['rankNo']) ?? 999999;
          return rankA.compareTo(rankB);
        });
        return RefreshIndicator(
          onRefresh: _refresh,
          child: ListView.separated(
            physics: const AlwaysScrollableScrollPhysics(),
            padding: const EdgeInsets.fromLTRB(16, 14, 16, 28),
            itemCount: sorted.length,
            separatorBuilder: (_, _) => const SizedBox(height: 8),
            itemBuilder: (_, index) =>
                _RankRow(row: sorted[index], index: index),
          ),
        );
      },
    ),
  );
}

class _ExamCard extends StatelessWidget {
  const _ExamCard({required this.exam, required this.onTap});

  final Map<String, dynamic> exam;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final status = jsonAsIntOrNull(exam['status']) ?? 0;
    final date = parseServerDateTime(exam['startDate']);
    return MobileSectionCard(
      onTap: onTap,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Row(
            children: <Widget>[
              Container(
                width: 44,
                height: 44,
                decoration: BoxDecoration(
                  color: MobilePalette.sky,
                  borderRadius: BorderRadius.circular(13),
                ),
                child: const Icon(
                  Icons.fact_check_outlined,
                  color: MobilePalette.blue,
                ),
              ),
              const SizedBox(width: 12),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    Text(
                      exam['name']?.toString() ?? '考试',
                      maxLines: 2,
                      overflow: TextOverflow.ellipsis,
                      style: const TextStyle(
                        color: MobilePalette.ink,
                        fontSize: 16,
                        fontWeight: FontWeight.w800,
                      ),
                    ),
                    const SizedBox(height: 4),
                    Text(
                      <String>[
                        exam['subjectName']?.toString() ?? '',
                        exam['gradeName']?.toString() ?? '',
                        exam['className']?.toString() ?? '',
                      ].where((item) => item.isNotEmpty).join(' · '),
                      style: const TextStyle(
                        color: MobilePalette.muted,
                        fontSize: 12,
                      ),
                    ),
                  ],
                ),
              ),
              Container(
                padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 4),
                decoration: BoxDecoration(
                  color:
                      (status == 1 ? MobilePalette.green : MobilePalette.orange)
                          .withValues(alpha: 0.12),
                  borderRadius: BorderRadius.circular(99),
                ),
                child: Text(
                  status == 1 ? '已发布' : '草稿',
                  style: TextStyle(
                    color: status == 1
                        ? MobilePalette.green
                        : MobilePalette.orange,
                    fontSize: 11,
                    fontWeight: FontWeight.w700,
                  ),
                ),
              ),
            ],
          ),
          const SizedBox(height: 10),
          Row(
            children: <Widget>[
              const Icon(
                Icons.schedule_rounded,
                size: 15,
                color: MobilePalette.muted,
              ),
              const SizedBox(width: 5),
              Text(
                date == null ? '考试时间待定' : DateFormat('yyyy-MM-dd').format(date),
                style: const TextStyle(
                  color: MobilePalette.muted,
                  fontSize: 12,
                ),
              ),
              const Spacer(),
              const Text(
                '录入成绩 ›',
                style: TextStyle(
                  color: MobilePalette.blue,
                  fontSize: 12,
                  fontWeight: FontWeight.w700,
                ),
              ),
            ],
          ),
        ],
      ),
    );
  }
}

class _ExamHeader extends StatelessWidget {
  const _ExamHeader({
    required this.exam,
    required this.examName,
    required this.studentCount,
    required this.filledCount,
  });

  final Map<String, dynamic> exam;
  final String examName;
  final int studentCount;
  final int filledCount;

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.all(18),
    decoration: BoxDecoration(
      gradient: const LinearGradient(
        colors: <Color>[Color(0xFF2368E8), Color(0xFF5AA9F8)],
        begin: Alignment.topLeft,
        end: Alignment.bottomRight,
      ),
      borderRadius: BorderRadius.circular(20),
    ),
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Text(
          examName,
          style: const TextStyle(
            color: Colors.white,
            fontSize: 20,
            fontWeight: FontWeight.w900,
          ),
        ),
        const SizedBox(height: 6),
        Text(
          <String>[
            exam['subjectName']?.toString() ?? '',
            exam['gradeName']?.toString() ?? '',
            exam['className']?.toString() ?? '',
          ].where((item) => item.isNotEmpty).join(' · '),
          style: TextStyle(
            color: Colors.white.withValues(alpha: 0.82),
            fontSize: 12,
          ),
        ),
        const SizedBox(height: 16),
        Row(
          children: <Widget>[
            _HeaderMetric(label: '应录学生', value: '$studentCount'),
            _HeaderMetric(label: '已录成绩', value: '$filledCount'),
            _HeaderMetric(
              label: '完成率',
              value: studentCount == 0
                  ? '—'
                  : '${(filledCount / studentCount * 100).round()}%',
            ),
          ],
        ),
      ],
    ),
  );
}

class _HeaderMetric extends StatelessWidget {
  const _HeaderMetric({required this.label, required this.value});

  final String label;
  final String value;

  @override
  Widget build(BuildContext context) => Expanded(
    child: Column(
      children: <Widget>[
        Text(
          value,
          style: const TextStyle(
            color: Colors.white,
            fontSize: 22,
            fontWeight: FontWeight.w900,
          ),
        ),
        const SizedBox(height: 3),
        Text(
          label,
          style: TextStyle(
            color: Colors.white.withValues(alpha: 0.78),
            fontSize: 11,
          ),
        ),
      ],
    ),
  );
}

class _StudentScoreRow extends StatelessWidget {
  const _StudentScoreRow({
    required this.student,
    required this.controller,
    required this.absent,
    required this.onAbsentChanged,
  });

  final Map<String, dynamic> student;
  final TextEditingController controller;
  final bool absent;
  final ValueChanged<bool> onAbsentChanged;

  @override
  Widget build(BuildContext context) => MobileSectionCard(
    child: Row(
      children: <Widget>[
        CircleAvatar(
          radius: 19,
          backgroundColor: MobilePalette.sky,
          child: Text(
            (student['name']?.toString() ?? '学').characters.take(1).toString(),
            style: const TextStyle(
              color: MobilePalette.blue,
              fontWeight: FontWeight.w800,
              fontSize: 13,
            ),
          ),
        ),
        const SizedBox(width: 10),
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Text(
                student['name']?.toString() ?? '学生',
                style: const TextStyle(
                  color: MobilePalette.ink,
                  fontWeight: FontWeight.w700,
                ),
              ),
              const SizedBox(height: 3),
              Text(
                '学号 ${student['studentNo'] ?? '-'}',
                style: const TextStyle(
                  color: MobilePalette.muted,
                  fontSize: 11,
                ),
              ),
            ],
          ),
        ),
        SizedBox(
          width: 82,
          child: TextField(
            controller: controller,
            enabled: !absent,
            keyboardType: const TextInputType.numberWithOptions(decimal: true),
            textAlign: TextAlign.right,
            decoration: const InputDecoration(
              hintText: '分数',
              isDense: true,
              contentPadding: EdgeInsets.symmetric(horizontal: 8, vertical: 9),
            ),
          ),
        ),
        const SizedBox(width: 4),
        IconButton(
          tooltip: absent ? '取消缺考' : '标记缺考',
          onPressed: () => onAbsentChanged(!absent),
          icon: Icon(
            absent ? Icons.person_off_rounded : Icons.person_off_outlined,
            color: absent ? MobilePalette.orange : MobilePalette.muted,
          ),
        ),
      ],
    ),
  );
}

class _RankRow extends StatelessWidget {
  const _RankRow({required this.row, required this.index});

  final Map<String, dynamic> row;
  final int index;

  @override
  Widget build(BuildContext context) {
    final rank = row['rankNo'] ?? index + 1;
    final total = row['participantCount'] ?? '—';
    final score = row['scoreValue'];
    return MobileSectionCard(
      child: Row(
        children: <Widget>[
          Container(
            width: 34,
            height: 34,
            alignment: Alignment.center,
            decoration: BoxDecoration(
              color: index < 3
                  ? <Color>[
                      const Color(0xFFFFE9A6),
                      const Color(0xFFE7EDF7),
                      const Color(0xFFFFDFC9),
                    ][index]
                  : MobilePalette.sky,
              shape: BoxShape.circle,
            ),
            child: Text(
              '$rank',
              style: const TextStyle(
                color: MobilePalette.ink,
                fontWeight: FontWeight.w900,
                fontSize: 13,
              ),
            ),
          ),
          const SizedBox(width: 12),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                Text(
                  row['studentName']?.toString() ?? '学生',
                  style: const TextStyle(
                    color: MobilePalette.ink,
                    fontWeight: FontWeight.w700,
                  ),
                ),
                const SizedBox(height: 3),
                Text(
                  '学号 ${row['studentNo'] ?? '-'} · '
                  '${row['subjectName'] ?? '总分'} · 参与 $total 人',
                  style: const TextStyle(
                    color: MobilePalette.muted,
                    fontSize: 11,
                  ),
                ),
              ],
            ),
          ),
          Text(
            score == null ? '—' : '$score',
            style: const TextStyle(
              color: MobilePalette.blue,
              fontSize: 18,
              fontWeight: FontWeight.w900,
            ),
          ),
        ],
      ),
    );
  }
}

List<Map<String, dynamic>> _list(Object? value) => value is List
    ? value
          .whereType<Map>()
          .map((item) => Map<String, dynamic>.from(item))
          .toList(growable: false)
    : const <Map<String, dynamic>>[];

/// 从录分接口返回体里解析本场考试的满分。
///
/// 优先级：`exam.fullScore` → `exam.examSubject.fullScore` →
/// `students[].fullScore` → `scores[].fullScore`。
/// 解析不到时返回 null，调用方跳过上限校验（退化为后端兜底）。
num? _resolveFullScore(Map<String, dynamic> data) {
  num? asPositive(Object? value) {
    final parsed = value is num ? value : num.tryParse('$value');
    return parsed != null && parsed > 0 ? parsed : null;
  }

  final exam = data['exam'];
  if (exam is Map) {
    final direct = asPositive(exam['fullScore']);
    if (direct != null) return direct;
    final subject = exam['examSubject'];
    if (subject is Map) {
      final nested = asPositive(subject['fullScore']);
      if (nested != null) return nested;
    }
  }
  for (final key in const <String>['students', 'scores']) {
    for (final row in _list(data[key])) {
      final candidate = asPositive(row['fullScore']);
      if (candidate != null) return candidate;
    }
  }
  return null;
}
