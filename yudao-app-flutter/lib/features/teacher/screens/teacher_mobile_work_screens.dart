import 'dart:async';
import 'package:yudao_smart_education_app/core/widgets/mobile_feedback.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_attachment_preview.dart';
import 'dart:typed_data';

import 'package:fl_chart/fl_chart.dart';
import 'package:flutter/material.dart';
import 'package:intl/intl.dart';
import 'package:yudao_smart_education_app/utils/server_date_time.dart';
import 'package:yudao_smart_education_app/core/services/mobile_portal_service.dart';
import 'package:yudao_smart_education_app/core/platform/mobile_platform_adapter.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_dashboard_widgets.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_workspace_widgets.dart';
import 'package:yudao_smart_education_app/features/teacher/screens/teacher_homework_editor_screen.dart';
import 'package:yudao_smart_education_app/features/teacher/screens/teacher_class_diagnosis_screen.dart';
import 'package:yudao_smart_education_app/core/utils/error_messages.dart';
import 'package:yudao_smart_education_app/core/utils/json_safe.dart';

class TeacherClassesScreen extends StatefulWidget {
  const TeacherClassesScreen({super.key});
  @override
  State<TeacherClassesScreen> createState() => _TeacherClassesScreenState();
}

class _TeacherClassesScreenState extends State<TeacherClassesScreen> {
  final _service = MobilePortalService();
  late Future<List<Map<String, dynamic>>> _future;
  @override
  void initState() {
    super.initState();
    _load();
  }

  void _load() => _future = _service.teacherClasses();

  Future<void> _refresh() async {
    setState(_load);
    await _future;
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    backgroundColor: MobilePalette.canvasOf(context),
    appBar: AppBar(
      title: const Text('我的班级'),
      actions: <Widget>[
        IconButton(
          tooltip: '刷新',
          onPressed: () => _refresh(),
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
          return Center(
            child: WorkspaceEmpty.error(
              title: '加载失败',
              description: '请检查网络后重试。',
              onRetry: _load,
            ),
          );
        }
        final items = snapshot.data ?? const <Map<String, dynamic>>[];
        if (items.isEmpty) return const _TeacherClassesEmpty();
        return RefreshIndicator(
          onRefresh: _refresh,
          child: ListView.separated(
            physics: const AlwaysScrollableScrollPhysics(),
            padding: const EdgeInsets.fromLTRB(16, 16, 16, 30),
            itemCount: items.length + 1,
            separatorBuilder: (_, _) => const SizedBox(height: 12),
            itemBuilder: (_, index) {
              if (index == 0) return _TeacherClassesSummary(items: items);
              final item = items[index - 1];
              return _TeacherClassCard(
                item: item,
                onTap: () => Navigator.push(
                  context,
                  MaterialPageRoute<void>(
                    builder: (_) => TeacherClassDetailScreen(
                      classId: jsonAsInt(item['classId']),
                      className: item['className']?.toString() ?? '班级',
                      gradeName: item['gradeName']?.toString() ?? '',
                      subjectName: item['subjectName']?.toString() ?? '',
                      subjectId: jsonAsIntOrNull(item['subjectId']),
                    ),
                  ),
                ),
              );
            },
          ),
        );
      },
    ),
  );
}

class _TeacherClassesSummary extends StatelessWidget {
  const _TeacherClassesSummary({required this.items});

  final List<Map<String, dynamic>> items;

  @override
  Widget build(BuildContext context) {
    final classes = <int, int>{};
    final subjects = <String>{};
    for (final item in items) {
      final classId = jsonAsIntOrNull(item['classId']);
      if (classId != null) {
        classes[classId] = jsonAsIntOrNull(item['studentCount']) ?? 0;
      }
      final subject = item['subjectName']?.toString().trim() ?? '';
      if (subject.isNotEmpty) subjects.add(subject);
    }
    final studentCount = classes.values.fold<int>(
      0,
      (sum, value) => sum + value,
    );
    return Container(
      padding: const EdgeInsets.all(20),
      decoration: BoxDecoration(
        gradient: const LinearGradient(
          colors: <Color>[Color(0xFF2368E8), Color(0xFF5AA9F8)],
        ),
        borderRadius: BorderRadius.circular(24),
        boxShadow: <BoxShadow>[
          BoxShadow(
            color: MobilePalette.blue.withValues(alpha: 0.18),
            blurRadius: 18,
            offset: const Offset(0, 8),
          ),
        ],
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          const Text(
            '本学期任教概览',
            style: TextStyle(
              color: Colors.white,
              fontSize: 19,
              fontWeight: FontWeight.w900,
            ),
          ),
          const SizedBox(height: 17),
          Row(
            children: <Widget>[
              _TeacherSummaryMetric(value: '${classes.length}', label: '任教班级'),
              const _TeacherSummaryDivider(),
              _TeacherSummaryMetric(value: '$studentCount', label: '覆盖学生'),
              const _TeacherSummaryDivider(),
              _TeacherSummaryMetric(value: '${subjects.length}', label: '任教学科'),
            ],
          ),
          if (subjects.isNotEmpty) ...<Widget>[
            const SizedBox(height: 16),
            Wrap(
              spacing: 8,
              runSpacing: 8,
              children: subjects
                  .map(
                    (subject) => Container(
                      padding: const EdgeInsets.symmetric(
                        horizontal: 10,
                        vertical: 5,
                      ),
                      decoration: BoxDecoration(
                        color: Colors.white.withValues(alpha: 0.18),
                        borderRadius: BorderRadius.circular(99),
                      ),
                      child: Text(
                        subject,
                        style: const TextStyle(
                          color: Colors.white,
                          fontSize: 12,
                          fontWeight: FontWeight.w700,
                        ),
                      ),
                    ),
                  )
                  .toList(growable: false),
            ),
          ],
        ],
      ),
    );
  }
}

class _TeacherSummaryMetric extends StatelessWidget {
  const _TeacherSummaryMetric({required this.value, required this.label});

  final String value;
  final String label;

  @override
  Widget build(BuildContext context) => Expanded(
    child: Column(
      children: <Widget>[
        Text(
          value,
          style: const TextStyle(
            color: Colors.white,
            fontSize: 26,
            fontWeight: FontWeight.w900,
          ),
        ),
        const SizedBox(height: 3),
        Text(
          label,
          style: TextStyle(
            color: Colors.white.withValues(alpha: 0.8),
            fontSize: 12,
          ),
        ),
      ],
    ),
  );
}

class _TeacherSummaryDivider extends StatelessWidget {
  const _TeacherSummaryDivider();

  @override
  Widget build(BuildContext context) => Container(
    width: 1,
    height: 42,
    color: Colors.white.withValues(alpha: 0.25),
  );
}

class _TeacherClassCard extends StatelessWidget {
  const _TeacherClassCard({required this.item, required this.onTap});

  final Map<String, dynamic> item;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final grade = item['gradeName']?.toString().trim() ?? '';
    final campus = item['campusName']?.toString().trim() ?? '';
    final classroom = item['classroomName']?.toString().trim() ?? '';
    final scope = <String>[
      grade,
      campus,
    ].where((value) => value.isNotEmpty).join(' · ');
    return MobileSectionCard(
      onTap: onTap,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Row(
            children: <Widget>[
              Container(
                width: 48,
                height: 48,
                decoration: BoxDecoration(
                  color: MobilePalette.sky,
                  borderRadius: BorderRadius.circular(15),
                ),
                child: const Icon(
                  Icons.groups_rounded,
                  color: MobilePalette.blue,
                  size: 27,
                ),
              ),
              const SizedBox(width: 13),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    Text(
                      item['className']?.toString() ?? '班级',
                      style: const TextStyle(
                        color: MobilePalette.ink,
                        fontSize: 17,
                        fontWeight: FontWeight.w800,
                      ),
                    ),
                    if (scope.isNotEmpty) ...<Widget>[
                      const SizedBox(height: 5),
                      Text(
                        scope,
                        style: const TextStyle(color: MobilePalette.muted),
                      ),
                    ],
                  ],
                ),
              ),
              if (item['mainFlag'] == true)
                Container(
                  padding: const EdgeInsets.symmetric(
                    horizontal: 8,
                    vertical: 4,
                  ),
                  decoration: BoxDecoration(
                    color: MobilePalette.orange.withValues(alpha: 0.12),
                    borderRadius: BorderRadius.circular(99),
                  ),
                  child: const Text(
                    '主授',
                    style: TextStyle(
                      color: MobilePalette.orange,
                      fontSize: 11,
                      fontWeight: FontWeight.w700,
                    ),
                  ),
                ),
              const Icon(
                Icons.chevron_right_rounded,
                color: MobilePalette.muted,
              ),
            ],
          ),
          const SizedBox(height: 15),
          Wrap(
            spacing: 18,
            runSpacing: 8,
            children: <Widget>[
              _TeacherNoticeMeta(
                icon: Icons.menu_book_rounded,
                text: item['subjectName']?.toString() ?? '任教学科',
              ),
              _TeacherNoticeMeta(
                icon: Icons.person_outline_rounded,
                text: '${jsonAsIntOrNull(item['studentCount']) ?? 0} 名学生',
              ),
              if (classroom.isNotEmpty)
                _TeacherNoticeMeta(
                  icon: Icons.meeting_room_outlined,
                  text: classroom,
                ),
            ],
          ),
        ],
      ),
    );
  }
}

class _TeacherClassesEmpty extends StatelessWidget {
  const _TeacherClassesEmpty();

  @override
  Widget build(BuildContext context) => const Center(
    child: Padding(
      padding: EdgeInsets.all(32),
      child: Text('当前没有有效任课安排，请联系学校管理员'),
    ),
  );
}

class TeacherClassDetailScreen extends StatefulWidget {
  const TeacherClassDetailScreen({
    required this.classId,
    required this.className,
    required this.gradeName,
    required this.subjectName,
    this.subjectId,
    super.key,
  });
  final int classId;
  final String className;
  final String gradeName;
  final String subjectName;
  final int? subjectId;
  @override
  State<TeacherClassDetailScreen> createState() =>
      _TeacherClassDetailScreenState();
}

class _TeacherClassDetailScreenState extends State<TeacherClassDetailScreen> {
  late Future<List<Map<String, dynamic>>> _future;
  String _keyword = '';

  /// 搜索防抖定时器。
  ///
  /// 原先 `onChanged: (v) => setState(() => _keyword = v)` 每按一个键就重建
  /// 整个学生名单（含每行的分数输入框），50 人班级连续输入时卡顿明显。
  Timer? _searchDebounce;

  static const Duration _searchDebounceDelay = Duration(milliseconds: 250);

  @override
  void dispose() {
    _searchDebounce?.cancel();
    super.dispose();
  }

  void _onSearchChanged(String value) {
    _searchDebounce?.cancel();
    _searchDebounce = Timer(_searchDebounceDelay, () {
      if (!mounted) return;
      setState(() => _keyword = value);
    });
  }

  @override
  void initState() {
    super.initState();
    _load();
  }

  void _load() {
    _future = MobilePortalService().classStudents(widget.classId);
  }

  Future<void> _refresh() async {
    setState(_load);
    await _future;
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    backgroundColor: MobilePalette.canvasOf(context),
    appBar: AppBar(
      title: Text(widget.className),
      actions: <Widget>[
        IconButton(
          tooltip: '刷新名单',
          onPressed: () => _refresh(),
          icon: const Icon(Icons.refresh_rounded),
        ),
        if (widget.subjectId != null)
          IconButton(
            tooltip: '错题诊断',
            onPressed: () => Navigator.push(
              context,
              MaterialPageRoute<void>(
                builder: (_) => TeacherClassDiagnosisScreen(
                  classId: widget.classId,
                  className: widget.className,
                  subjectId: widget.subjectId!,
                  subjectName: widget.subjectName,
                ),
              ),
            ),
            icon: const Icon(Icons.psychology_alt_outlined),
          ),
        IconButton(
          tooltip: '成绩分析',
          onPressed: () => Navigator.push(
            context,
            MaterialPageRoute<void>(
              builder: (_) => TeacherClassAnalysisScreen(
                classId: widget.classId,
                subjectId: widget.subjectId,
                title: widget.className,
              ),
            ),
          ),
          icon: const Icon(Icons.analytics_outlined),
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
          return Center(
            child: WorkspaceEmpty.error(
              title: '加载失败',
              description: '请检查网络后重试。',
              onRetry: _load,
            ),
          );
        }
        final data = snapshot.data ?? const <Map<String, dynamic>>[];
        final keyword = _keyword.trim().toLowerCase();
        final filtered = keyword.isEmpty
            ? data
            : data
                  .where(
                    (item) =>
                        (item['name']?.toString().toLowerCase().contains(
                              keyword,
                            ) ??
                            false) ||
                        (item['studentNo']?.toString().toLowerCase().contains(
                              keyword,
                            ) ??
                            false),
                  )
                  .toList(growable: false);
        return RefreshIndicator(
          onRefresh: _refresh,
          child: ListView(
            physics: const AlwaysScrollableScrollPhysics(),
            padding: const EdgeInsets.fromLTRB(16, 14, 16, 30),
            children: <Widget>[
              _TeacherRosterSummary(
                className: widget.className,
                gradeName: widget.gradeName,
                subjectName: widget.subjectName,
                studentCount: data.length,
              ),
              const SizedBox(height: 14),
              TextField(
                onChanged: _onSearchChanged,
                decoration: const InputDecoration(
                  hintText: '搜索学生姓名或学号',
                  prefixIcon: Icon(Icons.search_rounded),
                ),
              ),
              const SizedBox(height: 14),
              if (filtered.isEmpty)
                MobileSectionCard(
                  child: Padding(
                    padding: const EdgeInsets.symmetric(vertical: 28),
                    child: Center(
                      child: Text(data.isEmpty ? '班级暂无学生' : '没有匹配的学生'),
                    ),
                  ),
                )
              else
                for (
                  var index = 0;
                  index < filtered.length;
                  index++
                ) ...<Widget>[
                  _TeacherStudentCard(
                    item: filtered[index],
                    index: index,
                    onTap: widget.subjectId == null
                        ? null
                        : () => Navigator.push(
                            context,
                            MaterialPageRoute<void>(
                              builder: (_) => TeacherStudentLearningScreen(
                                classId: widget.classId,
                                studentId: jsonAsInt(filtered[index]['id']),
                                studentName:
                                    filtered[index]['name']?.toString() ?? '学生',
                                subjectId: widget.subjectId!,
                              ),
                            ),
                          ),
                  ),
                  if (index != filtered.length - 1) const SizedBox(height: 10),
                ],
            ],
          ),
        );
      },
    ),
  );
}

class _TeacherRosterSummary extends StatelessWidget {
  const _TeacherRosterSummary({
    required this.className,
    required this.gradeName,
    required this.subjectName,
    required this.studentCount,
  });

  final String className;
  final String gradeName;
  final String subjectName;
  final int studentCount;

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.all(18),
    decoration: BoxDecoration(
      gradient: const LinearGradient(
        colors: <Color>[Color(0xFF183A73), Color(0xFF2F70BF)],
      ),
      borderRadius: BorderRadius.circular(22),
    ),
    child: Row(
      children: <Widget>[
        const CircleAvatar(
          radius: 27,
          backgroundColor: Color(0x33FFFFFF),
          child: Icon(Icons.groups_rounded, color: Colors.white, size: 29),
        ),
        const SizedBox(width: 14),
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Text(
                className,
                style: const TextStyle(
                  color: Colors.white,
                  fontSize: 17,
                  fontWeight: FontWeight.w800,
                ),
              ),
              const SizedBox(height: 5),
              Text(
                <String>[
                  gradeName,
                  subjectName,
                ].where((value) => value.isNotEmpty).join(' · '),
                style: TextStyle(color: Colors.white.withValues(alpha: 0.78)),
              ),
            ],
          ),
        ),
        Column(
          children: <Widget>[
            Text(
              '$studentCount',
              style: const TextStyle(
                color: Colors.white,
                fontSize: 25,
                fontWeight: FontWeight.w900,
              ),
            ),
            Text(
              '名学生',
              style: TextStyle(
                color: Colors.white.withValues(alpha: 0.75),
                fontSize: 12,
              ),
            ),
          ],
        ),
      ],
    ),
  );
}

class _TeacherStudentCard extends StatelessWidget {
  const _TeacherStudentCard({
    required this.item,
    required this.index,
    required this.onTap,
  });

  final Map<String, dynamic> item;
  final int index;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    final name = item['name']?.toString() ?? '学生';
    final colors = <Color>[
      MobilePalette.blue,
      MobilePalette.green,
      MobilePalette.orange,
      MobilePalette.purple,
    ];
    final color = colors[index % colors.length];
    return MobileSectionCard(
      onTap: onTap,
      child: Row(
        children: <Widget>[
          CircleAvatar(
            radius: 23,
            backgroundColor: color.withValues(alpha: 0.13),
            child: Text(
              name.characters.take(1).toString(),
              style: TextStyle(color: color, fontWeight: FontWeight.w800),
            ),
          ),
          const SizedBox(width: 13),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                Text(
                  name,
                  style: const TextStyle(
                    color: MobilePalette.ink,
                    fontSize: 16,
                    fontWeight: FontWeight.w700,
                  ),
                ),
                const SizedBox(height: 5),
                Text(
                  '学号 ${item['studentNo'] ?? '-'}',
                  style: const TextStyle(
                    color: MobilePalette.muted,
                    fontSize: 13,
                  ),
                ),
              ],
            ),
          ),
          if (onTap != null) ...<Widget>[
            const Text(
              '学习详情',
              style: TextStyle(
                color: MobilePalette.blue,
                fontSize: 12,
                fontWeight: FontWeight.w700,
              ),
            ),
            const SizedBox(width: 3),
            const Icon(Icons.chevron_right_rounded, color: MobilePalette.blue),
          ],
        ],
      ),
    );
  }
}

class TeacherStudentLearningScreen extends StatefulWidget {
  const TeacherStudentLearningScreen({
    required this.classId,
    required this.studentId,
    required this.studentName,
    required this.subjectId,
    super.key,
  });

  final int classId;
  final int studentId;
  final String studentName;
  final int subjectId;

  @override
  State<TeacherStudentLearningScreen> createState() =>
      _TeacherStudentLearningScreenState();
}

class _TeacherStudentLearningScreenState
    extends State<TeacherStudentLearningScreen> {
  final _service = MobilePortalService();
  late Future<List<dynamic>> _future;
  final List<Map<String, dynamic>> _extraGrowth = <Map<String, dynamic>>[];
  int _nextGrowthPage = 2;
  bool _loadingMore = false;
  bool _growthExhausted = false;

  @override
  void initState() {
    super.initState();
    _load();
  }

  void _load() {
    _future = Future.wait<dynamic>(<Future<dynamic>>[
      _service.studentClassScores(
        widget.classId,
        widget.studentId,
        subjectId: widget.subjectId,
      ),
      _service.studentClassGrowthPage(
        widget.classId,
        widget.studentId,
        subjectId: widget.subjectId,
      ),
    ]);
  }

  Future<void> _refresh() async {
    setState(() {
      _extraGrowth.clear();
      _nextGrowthPage = 2;
      _growthExhausted = false;
      _load();
    });
    await _future;
  }

  Future<void> _loadMoreGrowth() async {
    if (_loadingMore) return;
    setState(() => _loadingMore = true);
    try {
      final page = await _service.studentClassGrowthPage(
        widget.classId,
        widget.studentId,
        subjectId: widget.subjectId,
        pageNo: _nextGrowthPage,
      );
      if (!mounted) return;
      setState(() {
        _extraGrowth.addAll(page.items);
        if (page.items.isEmpty) _growthExhausted = true;
        _nextGrowthPage++;
        _loadingMore = false;
      });
    } on Object catch (_) {
      if (!mounted) return;
      setState(() => _loadingMore = false);
      MobileFeedback.showSnackBar(
        context,
        const SnackBar(content: Text('加载成长记录失败，请稍后重试')),
      );
    }
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    backgroundColor: MobilePalette.canvasOf(context),
    appBar: AppBar(
      title: Text('${widget.studentName} · 学习详情'),
      actions: <Widget>[
        IconButton(
          tooltip: '刷新',
          onPressed: _refresh,
          icon: const Icon(Icons.refresh_rounded),
        ),
      ],
    ),
    body: FutureBuilder<List<dynamic>>(
      future: _future,
      builder: (context, snapshot) {
        if (snapshot.connectionState != ConnectionState.done) {
          return const Center(child: CircularProgressIndicator());
        }
        if (snapshot.hasError) {
          return Center(
            child: WorkspaceEmpty.error(
              title: '加载失败',
              description: '请检查网络后重试。',
              onRetry: _load,
            ),
          );
        }
        final groups = snapshot.data ?? const <dynamic>[];
        final scores = groups.isEmpty
            ? const <Map<String, dynamic>>[]
            : groups.first;
        final growthPage = groups.length < 2
            ? const MobilePage(items: <Map<String, dynamic>>[], total: 0)
            : groups[1] as MobilePage;
        final growth = <Map<String, dynamic>>[
          ...growthPage.items,
          ..._extraGrowth,
        ];
        final validScores = scores.where((item) {
          return item['absentFlag'] != true && item['score'] is num;
        }).toList();
        final average = validScores.isEmpty
            ? null
            : validScores
                      .map((item) => jsonAsDouble(item['score']))
                      .reduce((left, right) => left + right) /
                  validScores.length;
        final latest = validScores.isEmpty
            ? null
            : jsonAsDouble(validScores.first['score']);
        return RefreshIndicator(
          onRefresh: _refresh,
          child: ListView(
            physics: const AlwaysScrollableScrollPhysics(),
            padding: const EdgeInsets.fromLTRB(16, 16, 16, 24),
            children: <Widget>[
              _TeacherStudentScoreSummary(
                studentName: widget.studentName,
                average: average,
                latest: latest,
                examCount: scores.length,
              ),
              const SizedBox(height: 12),
              _TeacherLearningSection(
                icon: Icons.auto_graph_rounded,
                title: '本任教学科成绩',
                empty: '当前任教学科暂无考试成绩',
                children: scores
                    .map((score) => _TeacherExamScoreCard(score: score))
                    .toList(),
              ),
              const SizedBox(height: 12),
              _TeacherLearningSection(
                icon: Icons.workspace_premium_outlined,
                title: '成长记录（只读）',
                empty: '暂无可查看的成长记录',
                children: growth
                    .map(
                      (item) => ListTile(
                        contentPadding: EdgeInsets.zero,
                        leading: const CircleAvatar(
                          child: Icon(Icons.emoji_events_outlined),
                        ),
                        title: Row(
                          children: <Widget>[
                            Expanded(
                              child: Text(
                                item['recordTitle']?.toString() ?? '成长记录',
                              ),
                            ),
                            const SizedBox(width: 8),
                            _GrowthTypeTag(
                              type: jsonAsIntOrNull(item['recordType']),
                            ),
                          ],
                        ),
                        subtitle: Text(
                          [
                                item['recordDate']?.toString(),
                                item['organizationName']?.toString(),
                                item['recordContent']?.toString(),
                              ]
                              .where((text) => text != null && text.isNotEmpty)
                              .join(' · '),
                          maxLines: 2,
                          overflow: TextOverflow.ellipsis,
                        ),
                      ),
                    )
                    .toList(),
              ),
              if (growth.length < growthPage.total &&
                  !_growthExhausted) ...<Widget>[
                const SizedBox(height: 12),
                Center(
                  child: OutlinedButton.icon(
                    onPressed: _loadingMore ? null : _loadMoreGrowth,
                    icon: _loadingMore
                        ? const SizedBox(
                            width: 16,
                            height: 16,
                            child: CircularProgressIndicator(strokeWidth: 2),
                          )
                        : const Icon(Icons.expand_more_rounded),
                    label: Text(_loadingMore ? '加载中…' : '加载更多成长记录'),
                  ),
                ),
              ],
            ],
          ),
        );
      },
    ),
  );
}

class _TeacherStudentScoreSummary extends StatelessWidget {
  const _TeacherStudentScoreSummary({
    required this.studentName,
    required this.average,
    required this.latest,
    required this.examCount,
  });

  final String studentName;
  final double? average;
  final double? latest;
  final int examCount;

  String _number(double? value) {
    if (value == null) return '--';
    return value == value.roundToDouble()
        ? value.toInt().toString()
        : value.toStringAsFixed(1);
  }

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.all(18),
    decoration: BoxDecoration(
      gradient: const LinearGradient(
        colors: <Color>[Color(0xFF3978F6), Color(0xFF69A5FF)],
        begin: Alignment.topLeft,
        end: Alignment.bottomRight,
      ),
      borderRadius: BorderRadius.circular(20),
      boxShadow: <BoxShadow>[
        BoxShadow(
          color: MobilePalette.blue.withValues(alpha: 0.2),
          blurRadius: 18,
          offset: const Offset(0, 8),
        ),
      ],
    ),
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Row(
          children: <Widget>[
            Container(
              width: 42,
              height: 42,
              decoration: BoxDecoration(
                color: Colors.white.withValues(alpha: 0.18),
                borderRadius: BorderRadius.circular(13),
              ),
              child: const Icon(
                Icons.person_search_rounded,
                color: Colors.white,
              ),
            ),
            const SizedBox(width: 12),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  Text(
                    studentName,
                    style: const TextStyle(
                      color: Colors.white,
                      fontSize: 18,
                      fontWeight: FontWeight.w800,
                    ),
                  ),
                  const SizedBox(height: 3),
                  Text(
                    '仅展示当前任教学科数据',
                    style: TextStyle(
                      color: Colors.white.withValues(alpha: 0.8),
                      fontSize: 12,
                    ),
                  ),
                ],
              ),
            ),
            Container(
              padding: const EdgeInsets.symmetric(horizontal: 9, vertical: 5),
              decoration: BoxDecoration(
                color: Colors.white.withValues(alpha: 0.16),
                borderRadius: BorderRadius.circular(99),
              ),
              child: const Text(
                '只读',
                style: TextStyle(
                  color: Colors.white,
                  fontSize: 11,
                  fontWeight: FontWeight.w700,
                ),
              ),
            ),
          ],
        ),
        const SizedBox(height: 18),
        Row(
          children: <Widget>[
            _TeacherScoreMetric(label: '平均分', value: _number(average)),
            _TeacherScoreMetric(label: '最近成绩', value: _number(latest)),
            _TeacherScoreMetric(label: '考试次数', value: '$examCount'),
          ],
        ),
      ],
    ),
  );
}

class _TeacherScoreMetric extends StatelessWidget {
  const _TeacherScoreMetric({required this.label, required this.value});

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
            fontSize: 23,
            fontWeight: FontWeight.w800,
          ),
        ),
        const SizedBox(height: 3),
        Text(
          label,
          style: TextStyle(
            color: Colors.white.withValues(alpha: 0.76),
            fontSize: 12,
          ),
        ),
      ],
    ),
  );
}

class _TeacherExamScoreCard extends StatelessWidget {
  const _TeacherExamScoreCard({required this.score});

  final Map<String, dynamic> score;

  String _displayDate() {
    final text = score['examStartDate']?.toString();
    if (text == null || text.isEmpty) return '';
    final date = DateTime.tryParse(text);
    return date == null ? text : DateFormat('yyyy年MM月dd日').format(date);
  }

  String _rank(Object? no, Object? total) =>
      no == null || total == null ? '--' : '$no / $total';

  @override
  Widget build(BuildContext context) {
    final absent = score['absentFlag'] == true;
    final examName = score['examName']?.toString().trim();
    final fullScore = score['fullScore'];
    return Container(
      margin: const EdgeInsets.only(top: 10),
      padding: const EdgeInsets.all(14),
      decoration: BoxDecoration(
        color: const Color(0xFFF7F9FC),
        borderRadius: BorderRadius.circular(15),
        border: Border.all(color: const Color(0xFFE8EDF5)),
      ),
      child: Column(
        children: <Widget>[
          Row(
            children: <Widget>[
              Container(
                width: 38,
                height: 38,
                decoration: BoxDecoration(
                  color: absent
                      ? MobilePalette.orange.withValues(alpha: 0.12)
                      : MobilePalette.sky,
                  borderRadius: BorderRadius.circular(12),
                ),
                child: Icon(
                  absent ? Icons.event_busy_rounded : Icons.analytics_rounded,
                  color: absent ? MobilePalette.orange : MobilePalette.blue,
                ),
              ),
              const SizedBox(width: 11),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    Text(
                      examName == null || examName.isEmpty ? '考试成绩' : examName,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: const TextStyle(
                        color: MobilePalette.ink,
                        fontSize: 15,
                        fontWeight: FontWeight.w700,
                      ),
                    ),
                    if (_displayDate().isNotEmpty) ...<Widget>[
                      const SizedBox(height: 3),
                      Text(
                        _displayDate(),
                        style: const TextStyle(
                          color: MobilePalette.muted,
                          fontSize: 12,
                        ),
                      ),
                    ],
                  ],
                ),
              ),
              Text(
                absent ? '缺考' : '${score['score'] ?? '--'}',
                style: TextStyle(
                  color: absent ? MobilePalette.orange : MobilePalette.blue,
                  fontSize: 24,
                  fontWeight: FontWeight.w900,
                ),
              ),
              if (!absent && fullScore != null)
                Text(
                  ' / $fullScore',
                  style: const TextStyle(
                    color: MobilePalette.muted,
                    fontSize: 12,
                  ),
                ),
            ],
          ),
          const SizedBox(height: 12),
          Container(height: 1, color: const Color(0xFFE8EDF5)),
          const SizedBox(height: 11),
          Row(
            children: <Widget>[
              Expanded(
                child: _TeacherRankMetric(
                  label: '班级排名',
                  value: _rank(score['rankNo'], score['rankTotal']),
                ),
              ),
              Container(width: 1, height: 28, color: const Color(0xFFE3E9F2)),
              Expanded(
                child: _TeacherRankMetric(
                  label: '年级排名',
                  value: _rank(score['gradeRankNo'], score['gradeRankTotal']),
                ),
              ),
            ],
          ),
        ],
      ),
    );
  }
}

class _TeacherRankMetric extends StatelessWidget {
  const _TeacherRankMetric({required this.label, required this.value});

  final String label;
  final String value;

  @override
  Widget build(BuildContext context) => Column(
    children: <Widget>[
      Text(
        value,
        style: const TextStyle(
          color: MobilePalette.ink,
          fontSize: 14,
          fontWeight: FontWeight.w800,
        ),
      ),
      const SizedBox(height: 2),
      Text(
        label,
        style: const TextStyle(color: MobilePalette.muted, fontSize: 11),
      ),
    ],
  );
}

class _TeacherLearningSection extends StatelessWidget {
  const _TeacherLearningSection({
    required this.icon,
    required this.title,
    required this.empty,
    required this.children,
  });

  final IconData icon;
  final String title;
  final String empty;
  final List<Widget> children;

  @override
  Widget build(BuildContext context) => MobileSectionCard(
    child: Padding(
      padding: const EdgeInsets.all(16),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Row(
            children: <Widget>[
              Icon(icon, color: MobilePalette.blue),
              const SizedBox(width: 8),
              Text(title, style: Theme.of(context).textTheme.titleMedium),
            ],
          ),
          const SizedBox(height: 8),
          if (children.isEmpty)
            Padding(
              padding: const EdgeInsets.symmetric(vertical: 14),
              child: Center(child: Text(empty)),
            )
          else
            ...children,
        ],
      ),
    ),
  );
}

class _GrowthTypeTag extends StatelessWidget {
  const _GrowthTypeTag({this.type});
  final int? type;

  @override
  Widget build(BuildContext context) {
    final label = switch (type) {
      2 => '荣誉',
      3 => '活动',
      4 => '实践',
      5 => '作品',
      6 => '评价',
      _ => '成长',
    };
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 7, vertical: 3),
      decoration: BoxDecoration(
        color: MobilePalette.sky,
        borderRadius: BorderRadius.circular(7),
      ),
      child: Text(
        label,
        style: const TextStyle(
          color: MobilePalette.blue,
          fontSize: 11,
          fontWeight: FontWeight.w700,
        ),
      ),
    );
  }
}

class TeacherClassAnalysisScreen extends StatefulWidget {
  const TeacherClassAnalysisScreen({
    required this.classId,
    required this.title,
    this.subjectId,
    super.key,
  });
  final int classId;
  final int? subjectId;
  final String title;

  @override
  State<TeacherClassAnalysisScreen> createState() =>
      _TeacherClassAnalysisScreenState();
}

class _TeacherClassAnalysisScreenState
    extends State<TeacherClassAnalysisScreen> {
  late Future<Map<String, dynamic>> _future;

  @override
  void initState() {
    super.initState();
    _load();
  }

  void _load() {
    _future = MobilePortalService().classAnalysis(
      widget.classId,
      subjectId: widget.subjectId,
    );
  }

  Future<void> _reload() async {
    setState(_load);
    await _future;
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    backgroundColor: MobilePalette.canvasOf(context),
    appBar: AppBar(title: Text('${widget.title} · 学情')),
    body: FutureBuilder<Map<String, dynamic>>(
      future: _future,
      builder: (context, snapshot) {
        if (snapshot.connectionState != ConnectionState.done) {
          return const Center(child: CircularProgressIndicator());
        }
        if (snapshot.hasError) {
          return Center(
            child: WorkspaceEmpty.error(
              title: '加载失败',
              description: '请检查网络后重试。',
              onRetry: _load,
            ),
          );
        }
        final data = snapshot.data ?? const <String, dynamic>{};
        final overview = _analysisMap(data['overview']);
        final subjects = _analysisList(data['subjects']);
        final trends = _analysisList(data['trends']);
        final distribution = _analysisList(data['distribution']);
        final students = _analysisList(data['students']);
        if (overview.isEmpty && subjects.isEmpty && students.isEmpty) {
          return const _TeacherAnalysisEmpty();
        }
        final subjectName = subjects.isEmpty
            ? '学科'
            : subjects.first['subjectName']?.toString() ?? '学科';
        return RefreshIndicator(
          onRefresh: _reload,
          child: ListView(
            physics: const AlwaysScrollableScrollPhysics(),
            padding: const EdgeInsets.fromLTRB(16, 16, 16, 28),
            children: <Widget>[
              _TeacherClassOverviewCard(
                overview: overview,
                subjectName: subjectName,
              ),
              const SizedBox(height: 14),
              _TeacherClassTrendCard(trends: trends, subjectName: subjectName),
              const SizedBox(height: 14),
              _TeacherClassDistributionCard(items: distribution),
              const SizedBox(height: 18),
              const MobileSectionTitle(title: '学生成绩排行'),
              const SizedBox(height: 10),
              _TeacherStudentRankingCard(
                students: students,
                classId: widget.classId,
                subjectId: widget.subjectId,
              ),
            ],
          ),
        );
      },
    ),
  );
}

Map<String, dynamic> _analysisMap(dynamic value) =>
    value is Map ? Map<String, dynamic>.from(value) : const <String, dynamic>{};

List<Map<String, dynamic>> _analysisList(dynamic value) => value is List
    ? value
          .whereType<Map>()
          .map((item) => Map<String, dynamic>.from(item))
          .toList(growable: false)
    : const <Map<String, dynamic>>[];

double _analysisRate(dynamic value) {
  final parsed = value is num ? value.toDouble() : double.tryParse('$value');
  return (parsed ?? 0).clamp(0, 100);
}

String _analysisPercent(dynamic value) {
  final number = value is num ? value.toDouble() : double.tryParse('$value');
  if (number == null) return '—';
  return number == number.roundToDouble()
      ? number.toInt().toString()
      : number.toStringAsFixed(1);
}

/// 带单位的百分比；数据缺失时只返回占位符，**不拼 `%`**。
///
/// 原先直接用 `suffix: '%'` 或 `'${_analysisPercent(x)}%'`，
/// 数据缺失时会渲染成 `—%`（孤立的百分号）。
String _analysisPercentSuffix(dynamic value) {
  final text = _analysisPercent(value);
  return text == '—' ? '' : '%';
}

class _TeacherClassOverviewCard extends StatelessWidget {
  const _TeacherClassOverviewCard({
    required this.overview,
    required this.subjectName,
  });

  final Map<String, dynamic> overview;
  final String subjectName;

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.fromLTRB(20, 20, 20, 19),
    decoration: BoxDecoration(
      gradient: const LinearGradient(
        begin: Alignment.topLeft,
        end: Alignment.bottomRight,
        colors: <Color>[Color(0xFF1769F6), Color(0xFF4F91FA)],
      ),
      borderRadius: BorderRadius.circular(22),
      boxShadow: const <BoxShadow>[
        BoxShadow(
          color: Color(0x301769F6),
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
            const Expanded(
              child: Text(
                '班级学习概览',
                style: TextStyle(
                  color: Colors.white,
                  fontSize: 19,
                  fontWeight: FontWeight.w900,
                ),
              ),
            ),
            Container(
              padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 5),
              decoration: BoxDecoration(
                color: Colors.white.withValues(alpha: 0.17),
                borderRadius: BorderRadius.circular(18),
              ),
              child: Text(
                '$subjectName · ${overview['examCount'] ?? 0} 场考试',
                style: const TextStyle(color: Colors.white, fontSize: 12),
              ),
            ),
          ],
        ),
        const SizedBox(height: 22),
        Row(
          children: <Widget>[
            _TeacherOverviewMetric(
              label: '学生人数',
              value: '${overview['studentCount'] ?? 0}',
              suffix: '人',
            ),
            const _TeacherOverviewDivider(),
            _TeacherOverviewMetric(
              label: '平均得分率',
              value: _analysisPercent(overview['averageRate']),
              suffix: _analysisPercentSuffix(overview['averageRate']),
              emphasized: true,
            ),
            const _TeacherOverviewDivider(),
            _TeacherOverviewMetric(
              label: '及格率',
              value: _analysisPercent(overview['passRate']),
              suffix: _analysisPercentSuffix(overview['passRate']),
            ),
          ],
        ),
      ],
    ),
  );
}

class _TeacherOverviewMetric extends StatelessWidget {
  const _TeacherOverviewMetric({
    required this.label,
    required this.value,
    required this.suffix,
    this.emphasized = false,
  });

  final String label;
  final String value;
  final String suffix;
  final bool emphasized;

  @override
  Widget build(BuildContext context) => Expanded(
    child: Column(
      children: <Widget>[
        Text.rich(
          TextSpan(
            children: <InlineSpan>[
              TextSpan(
                text: value,
                style: TextStyle(
                  fontSize: emphasized ? 26 : 22,
                  fontWeight: FontWeight.w900,
                ),
              ),
              TextSpan(text: suffix, style: const TextStyle(fontSize: 12)),
            ],
          ),
          style: const TextStyle(color: Colors.white),
        ),
        const SizedBox(height: 5),
        Text(
          label,
          style: const TextStyle(color: Color(0xFFDDEBFF), fontSize: 11),
        ),
      ],
    ),
  );
}

class _TeacherOverviewDivider extends StatelessWidget {
  const _TeacherOverviewDivider();

  @override
  Widget build(BuildContext context) => Container(
    width: 1,
    height: 40,
    color: Colors.white.withValues(alpha: 0.23),
  );
}

class _TeacherClassTrendCard extends StatelessWidget {
  const _TeacherClassTrendCard({
    required this.trends,
    required this.subjectName,
  });

  final List<Map<String, dynamic>> trends;
  final String subjectName;

  @override
  Widget build(BuildContext context) => MobileSectionCard(
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        MobileSectionTitle(title: '$subjectName成绩趋势'),
        const SizedBox(height: 7),
        const Text(
          '班级历次考试平均得分率',
          style: TextStyle(color: MobilePalette.muted, fontSize: 12),
        ),
        const SizedBox(height: 16),
        if (trends.isEmpty)
          const SizedBox(height: 150, child: Center(child: Text('暂无趋势数据')))
        else
          SizedBox(
            height: 205,
            child: LineChart(
              LineChartData(
                minY: 0,
                maxY: 100,
                minX: 0,
                maxX: (trends.length - 1).toDouble().clamp(1, double.infinity),
                borderData: FlBorderData(show: false),
                gridData: FlGridData(
                  drawVerticalLine: false,
                  horizontalInterval: 20,
                  getDrawingHorizontalLine: (_) =>
                      const FlLine(color: MobilePalette.border, strokeWidth: 1),
                ),
                titlesData: FlTitlesData(
                  topTitles: const AxisTitles(
                    sideTitles: SideTitles(showTitles: false),
                  ),
                  rightTitles: const AxisTitles(
                    sideTitles: SideTitles(showTitles: false),
                  ),
                  leftTitles: AxisTitles(
                    sideTitles: SideTitles(
                      showTitles: true,
                      interval: 20,
                      reservedSize: 34,
                      getTitlesWidget: (value, _) => Text(
                        '${value.toInt()}%',
                        style: const TextStyle(
                          color: MobilePalette.muted,
                          fontSize: 10,
                        ),
                      ),
                    ),
                  ),
                  bottomTitles: AxisTitles(
                    sideTitles: SideTitles(
                      showTitles: true,
                      interval: 1,
                      reservedSize: 31,
                      getTitlesWidget: (value, meta) {
                        final index = value.round();
                        if (index < 0 || index >= trends.length) {
                          return const SizedBox.shrink();
                        }
                        final date =
                            trends[index]['examDate']?.toString() ?? '';
                        final label = date.length >= 7
                            ? '${date.substring(5, 7)}月'
                            : '第${index + 1}次';
                        return SideTitleWidget(
                          meta: meta,
                          child: Text(
                            label,
                            style: const TextStyle(
                              color: MobilePalette.muted,
                              fontSize: 10,
                            ),
                          ),
                        );
                      },
                    ),
                  ),
                ),
                lineTouchData: LineTouchData(
                  touchTooltipData: LineTouchTooltipData(
                    getTooltipItems: (spots) => spots
                        .map(
                          (spot) => LineTooltipItem(
                            '${trends[spot.x.round()]['label'] ?? '考试'}\n${spot.y.toStringAsFixed(1)}%',
                            const TextStyle(
                              color: Colors.white,
                              fontWeight: FontWeight.w700,
                            ),
                          ),
                        )
                        .toList(),
                  ),
                ),
                lineBarsData: <LineChartBarData>[
                  LineChartBarData(
                    spots: <FlSpot>[
                      for (var i = 0; i < trends.length; i++)
                        FlSpot(
                          i.toDouble(),
                          _analysisRate(trends[i]['averageRate']),
                        ),
                    ],
                    color: MobilePalette.blue,
                    barWidth: 3,
                    isCurved: trends.length > 2,
                    dotData: FlDotData(
                      getDotPainter: (_, _, _, _) => FlDotCirclePainter(
                        radius: 4.5,
                        color: Colors.white,
                        strokeWidth: 3,
                        strokeColor: MobilePalette.blue,
                      ),
                    ),
                    belowBarData: BarAreaData(
                      show: true,
                      gradient: LinearGradient(
                        begin: Alignment.topCenter,
                        end: Alignment.bottomCenter,
                        colors: <Color>[
                          MobilePalette.blue.withValues(alpha: 0.16),
                          MobilePalette.blue.withValues(alpha: 0.01),
                        ],
                      ),
                    ),
                  ),
                ],
              ),
            ),
          ),
      ],
    ),
  );
}

class _TeacherClassDistributionCard extends StatelessWidget {
  const _TeacherClassDistributionCard({required this.items});

  final List<Map<String, dynamic>> items;

  @override
  Widget build(BuildContext context) {
    final counts = <String, int>{
      for (final item in items)
        item['label']?.toString() ?? '': jsonAsIntOrNull(item['count']) ?? 0,
    };
    final rows = <({String label, int count, Color color})>[
      (
        label: '优秀（90% 及以上）',
        count: counts['90–100%'] ?? counts['90-100%'] ?? 0,
        color: MobilePalette.blue,
      ),
      (
        label: '良好（80%–89%）',
        count: counts['80–89%'] ?? counts['80-89%'] ?? 0,
        color: MobilePalette.green,
      ),
      (
        label: '及格（60%–79%）',
        count:
            (counts['60–69%'] ?? counts['60-69%'] ?? 0) +
            (counts['70–79%'] ?? counts['70-79%'] ?? 0),
        color: MobilePalette.orange,
      ),
      (
        label: '待提升（60% 以下）',
        count: counts['60% 以下'] ?? 0,
        color: const Color(0xFFEE6684),
      ),
    ];
    final maxCount = rows.fold<int>(
      1,
      (max, row) => row.count > max ? row.count : max,
    );
    return MobileSectionCard(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          const MobileSectionTitle(title: '成绩分布'),
          const SizedBox(height: 16),
          for (final row in rows) ...<Widget>[
            Row(
              children: <Widget>[
                SizedBox(
                  width: 126,
                  child: Text(
                    row.label,
                    style: const TextStyle(
                      color: MobilePalette.muted,
                      fontSize: 12,
                    ),
                  ),
                ),
                Expanded(
                  child: ClipRRect(
                    borderRadius: BorderRadius.circular(6),
                    child: LinearProgressIndicator(
                      value: row.count / maxCount,
                      minHeight: 11,
                      color: row.color,
                      backgroundColor: row.color.withValues(alpha: 0.10),
                    ),
                  ),
                ),
                const SizedBox(width: 10),
                SizedBox(
                  width: 25,
                  child: Text(
                    '${row.count}',
                    textAlign: TextAlign.right,
                    style: const TextStyle(
                      color: MobilePalette.ink,
                      fontWeight: FontWeight.w800,
                    ),
                  ),
                ),
              ],
            ),
            if (row != rows.last) const SizedBox(height: 15),
          ],
        ],
      ),
    );
  }
}

class _TeacherStudentRankingCard extends StatelessWidget {
  const _TeacherStudentRankingCard({
    required this.students,
    required this.classId,
    required this.subjectId,
  });

  final List<Map<String, dynamic>> students;
  final int classId;
  final int? subjectId;

  @override
  Widget build(BuildContext context) => MobileSectionCard(
    padding: EdgeInsets.zero,
    child: students.isEmpty
        ? const Padding(
            padding: EdgeInsets.all(32),
            child: Center(child: Text('暂无学生成绩')),
          )
        : Column(
            children: <Widget>[
              for (var index = 0; index < students.length; index++) ...<Widget>[
                ListTile(
                  contentPadding: const EdgeInsets.symmetric(
                    horizontal: 16,
                    vertical: 6,
                  ),
                  leading: Container(
                    width: 36,
                    height: 36,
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
                      '${index + 1}',
                      style: TextStyle(
                        color: index == 0
                            ? const Color(0xFFB97A00)
                            : MobilePalette.ink,
                        fontWeight: FontWeight.w900,
                      ),
                    ),
                  ),
                  title: Text(
                    students[index]['studentName']?.toString() ?? '学生',
                    style: const TextStyle(
                      color: MobilePalette.ink,
                      fontWeight: FontWeight.w700,
                    ),
                  ),
                  subtitle: Text(
                    '学号 ${students[index]['studentNo'] ?? '-'} · ${students[index]['scoreCount'] ?? 0} 次成绩',
                    style: const TextStyle(fontSize: 12),
                  ),
                  trailing: Row(
                    mainAxisSize: MainAxisSize.min,
                    children: <Widget>[
                      Text(
                        '${_analysisPercent(students[index]['averageRate'])}'
                        '${_analysisPercentSuffix(students[index]['averageRate'])}',
                        style: const TextStyle(
                          color: MobilePalette.blue,
                          fontSize: 17,
                          fontWeight: FontWeight.w900,
                        ),
                      ),
                      const SizedBox(width: 4),
                      const Icon(
                        Icons.chevron_right_rounded,
                        color: MobilePalette.muted,
                      ),
                    ],
                  ),
                  onTap: subjectId == null
                      ? null
                      : () => Navigator.push(
                          context,
                          MaterialPageRoute<void>(
                            builder: (_) => TeacherStudentLearningScreen(
                              classId: classId,
                              studentId: jsonAsInt(students[index]['studentId']),
                              studentName:
                                  students[index]['studentName']?.toString() ??
                                  '学生',
                              subjectId: subjectId!,
                            ),
                          ),
                        ),
                ),
                if (index != students.length - 1)
                  const Divider(height: 1, indent: 68),
              ],
            ],
          ),
  );
}

class _TeacherAnalysisEmpty extends StatelessWidget {
  const _TeacherAnalysisEmpty();

  @override
  Widget build(BuildContext context) => ListView(
    physics: const AlwaysScrollableScrollPhysics(),
    padding: const EdgeInsets.all(24),
    children: <Widget>[
      const SizedBox(height: 90),
      Icon(
        Icons.query_stats_rounded,
        size: 64,
        color: MobilePalette.blue.withValues(alpha: 0.30),
      ),
      const SizedBox(height: 18),
      const Text(
        '暂无可分析成绩',
        textAlign: TextAlign.center,
        style: TextStyle(
          color: MobilePalette.ink,
          fontSize: 18,
          fontWeight: FontWeight.w800,
        ),
      ),
      const SizedBox(height: 8),
      const Text(
        '考试成绩发布后，这里会自动生成班级趋势、分布和学生排行。',
        textAlign: TextAlign.center,
        style: TextStyle(color: MobilePalette.muted),
      ),
    ],
  );
}

class TeacherHomeworkScreen extends StatefulWidget {
  const TeacherHomeworkScreen({this.service, super.key});
  final MobilePortalService? service;
  @override
  State<TeacherHomeworkScreen> createState() => _TeacherHomeworkScreenState();
}

class _TeacherHomeworkScreenState extends State<TeacherHomeworkScreen> {
  late final MobilePortalService _service =
      widget.service ?? MobilePortalService();
  late Future<List<Map<String, dynamic>>> _future;
  int? _statusFilter;
  String _keyword = '';
  @override
  void initState() {
    super.initState();
    _load();
  }

  void _load() {
    _future = _service.homeworks(teacher: true);
  }

  void _reload() => setState(_load);
  Future<void> _refresh() async {
    _reload();
    await _future;
  }

  @override
  Widget build(BuildContext context) => MobileDashboardSystemBars(
    statusBarColor: const Color(0xFFF5F7FB),
    lightIcons: false,
    child: Scaffold(
      backgroundColor: const Color(0xFFF5F7FB),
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
                      (_statusFilter == null ||
                          jsonAsIntOrNull(item['status']) == _statusFilter) &&
                      (item['title']?.toString() ?? '').toLowerCase().contains(
                        _keyword.toLowerCase(),
                      ),
                )
                .toList(growable: false);
            return RefreshIndicator(
              onRefresh: _refresh,
              child: CustomScrollView(
                physics: const AlwaysScrollableScrollPhysics(),
                slivers: [
                  SliverToBoxAdapter(child: _header(all, ready)),
                  if (!ready)
                    SliverFillRemaining(
                      hasScrollBody: false,
                      child: Center(
                        child: snapshot.hasError
                            ? Column(
                                mainAxisSize: MainAxisSize.min,
                                children: [
                                  const Icon(
                                    Icons.cloud_off_outlined,
                                    color: MobilePalette.muted,
                                    size: 40,
                                  ),
                                  const SizedBox(height: 12),
                                  const Text('作业加载失败，请稍后重试'),
                                  TextButton(
                                    onPressed: _reload,
                                    child: const Text('重新加载'),
                                  ),
                                ],
                              )
                            : const CircularProgressIndicator(),
                      ),
                    )
                  else if (data.isEmpty)
                    const SliverFillRemaining(
                      hasScrollBody: false,
                      child: _TeacherHomeworkEmpty(),
                    )
                  else
                    SliverPadding(
                      padding: const EdgeInsets.fromLTRB(20, 0, 20, 24),
                      sliver: SliverList.separated(
                        itemCount: data.length,
                        separatorBuilder: (_, _) => const SizedBox(height: 12),
                        itemBuilder: (_, index) => _TeacherHomeworkCard(
                          item: data[index],
                          onAction: (action) => _action(action, data[index]),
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

  Widget _header(List<Map<String, dynamic>> all, bool ready) {
    int count(int status) =>
        all.where((item) => jsonAsIntOrNull(item['status']) == status).length;
    final pending = all
        .where((item) => jsonAsIntOrNull(item['status']) != 0)
        .fold<int>(
          0,
          (sum, item) =>
              sum +
              ((jsonAsIntOrNull(item['submittedCount']) ?? 0) -
                      (jsonAsIntOrNull(item['gradedCount']) ?? 0))
                  .clamp(0, 1 << 30),
        );
    final filters = <(int?, String)>[
      (null, '全部 ${all.length}'),
      (1, '已发布 ${count(1)}'),
      (0, '草稿 ${count(0)}'),
      (2, '已关闭 ${count(2)}'),
    ];
    return Padding(
      padding: const EdgeInsets.fromLTRB(20, 14, 20, 12),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          const Text(
            '教学工作台',
            style: TextStyle(
              color: MobilePalette.muted,
              fontSize: 13,
              fontWeight: FontWeight.w600,
            ),
          ),
          const SizedBox(height: 6),
          Row(
            children: [
              if (Navigator.of(context).canPop())
                IconButton(
                  tooltip: '返回',
                  onPressed: () => Navigator.pop(context),
                  icon: const Icon(Icons.arrow_back_rounded),
                ),
              const Expanded(
                child: Text(
                  '作业管理',
                  style: TextStyle(
                    color: MobilePalette.ink,
                    fontSize: 28,
                    fontWeight: FontWeight.w800,
                    height: 1.2,
                  ),
                ),
              ),
              FilledButton.icon(
                onPressed: () => _openEditor(),
                icon: const Icon(Icons.add, size: 20),
                label: const Text('发布'),
                style: FilledButton.styleFrom(
                  backgroundColor: const Color(0xFF2563EB),
                  foregroundColor: Colors.white,
                  shape: RoundedRectangleBorder(
                    borderRadius: BorderRadius.circular(12),
                  ),
                  padding: const EdgeInsets.symmetric(
                    horizontal: 16,
                    vertical: 12,
                  ),
                ),
              ),
            ],
          ),
          const SizedBox(height: 6),
          const Text(
            '让每一次练习，都有及时反馈。',
            style: TextStyle(
              color: MobilePalette.muted,
              fontSize: 14,
              height: 1.3,
            ),
          ),
          const SizedBox(height: 14),
          Container(
            padding: const EdgeInsets.symmetric(vertical: 12),
            decoration: BoxDecoration(
              color: Colors.white,
              borderRadius: BorderRadius.circular(16),
              border: Border.all(color: MobilePalette.border),
            ),
            child: IntrinsicHeight(
              child: Row(
                children: [
                  for (int i = 0; i < 3; i++) ...[
                    if (i > 0)
                      const VerticalDivider(
                        width: 1,
                        indent: 4,
                        endIndent: 4,
                        color: MobilePalette.border,
                      ),
                    Expanded(
                      child: Column(
                        children: [
                          Text(
                            ['已发布', '待批改', '草稿'][i],
                            style: const TextStyle(
                              color: MobilePalette.muted,
                              fontSize: 13,
                            ),
                          ),
                          const SizedBox(height: 5),
                          Text(
                            ready
                                ? [count(1), pending, count(0)][i].toString()
                                : '—',
                            style: const TextStyle(
                              color: MobilePalette.ink,
                              fontSize: 25,
                              height: 1.15,
                              fontWeight: FontWeight.w800,
                            ),
                          ),
                        ],
                      ),
                    ),
                  ],
                ],
              ),
            ),
          ),
          const SizedBox(height: 14),
          TextField(
            onChanged: (value) => setState(() => _keyword = value.trim()),
            decoration: InputDecoration(
              hintText: '搜索作业名称',
              hintStyle: const TextStyle(
                color: MobilePalette.muted,
                fontSize: 14,
              ),
              prefixIcon: const Icon(
                Icons.search_rounded,
                color: MobilePalette.muted,
                size: 23,
              ),
              filled: true,
              fillColor: const Color(0xFFEDF1F7),
              isDense: true,
              contentPadding: const EdgeInsets.symmetric(vertical: 12),
              enabledBorder: OutlineInputBorder(
                borderRadius: BorderRadius.circular(12),
                borderSide: const BorderSide(color: MobilePalette.border),
              ),
              border: OutlineInputBorder(
                borderRadius: BorderRadius.circular(12),
              ),
            ),
          ),
          const SizedBox(height: 14),
          SingleChildScrollView(
            scrollDirection: Axis.horizontal,
            child: Row(
              children: filters.map((filter) {
                final selected = _statusFilter == filter.$1;
                return Padding(
                  padding: const EdgeInsets.only(right: 8),
                  child: OutlinedButton(
                    onPressed: ready
                        ? () => setState(() => _statusFilter = filter.$1)
                        : null,
                    style: OutlinedButton.styleFrom(
                      minimumSize: const Size(0, 36),
                      tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                      backgroundColor: selected
                          ? const Color(0xFF2563EB)
                          : Colors.white,
                      foregroundColor: selected
                          ? Colors.white
                          : MobilePalette.ink,
                      side: BorderSide(
                        color: selected
                            ? const Color(0xFF2563EB)
                            : MobilePalette.border,
                      ),
                      padding: const EdgeInsets.symmetric(
                        horizontal: 15,
                        vertical: 10,
                      ),
                      shape: RoundedRectangleBorder(
                        borderRadius: BorderRadius.circular(11),
                      ),
                    ),
                    child: Text(
                      ready ? filter.$2 : filter.$2.split(' ').first,
                      style: const TextStyle(
                        fontSize: 13,
                        fontWeight: FontWeight.w600,
                      ),
                    ),
                  ),
                );
              }).toList(),
            ),
          ),
          const SizedBox(height: 12),
          const Row(
            children: [
              Expanded(
                child: Text(
                  '最近作业',
                  style: TextStyle(
                    color: MobilePalette.ink,
                    fontSize: 19,
                    fontWeight: FontWeight.w800,
                  ),
                ),
              ),
              Icon(
                Icons.swipe_down_rounded,
                size: 15,
                color: MobilePalette.muted,
              ),
              SizedBox(width: 4),
              Text(
                '下拉刷新',
                style: TextStyle(color: MobilePalette.muted, fontSize: 12),
              ),
            ],
          ),
        ],
      ),
    );
  }

  Future<void> _action(String action, Map<String, dynamic> item) async {
    final id = jsonAsInt(item['id']);
    if (action == 'edit') {
      await _openEditor(item: item);
    } else if (action == 'submissions') {
      await Navigator.push(
        context,
        MaterialPageRoute<void>(
          builder: (_) => HomeworkSubmissionsScreen(
            homeworkId: id,
            title: item['title']?.toString() ?? '作业',
          ),
        ),
      );
    } else if (action == 'publish') {
      if (!await _confirm('发布作业', '发布后将通知目标班级学生，且不能再编辑。')) return;
      await _service.publishHomework(id);
    } else if (action == 'close') {
      if (!await _confirm('关闭作业', '关闭后学生将不能继续提交或重新提交。')) return;
      await _service.closeHomework(id);
    }
    if (mounted) _reload();
  }

  Future<bool> _confirm(String title, String content) => MobileFeedback.confirm(
    context,
    title: title,
    message: content,
    destructive: title == '关闭作业',
  );

  Future<void> _openEditor({Map<String, dynamic>? item}) async {
    final saved = await Navigator.of(context).push<bool>(
      MaterialPageRoute<bool>(
        builder: (_) => TeacherHomeworkEditorScreen(item: item),
      ),
    );
    if (saved == true && mounted) _reload();
  }
}

class _TeacherHomeworkCard extends StatelessWidget {
  const _TeacherHomeworkCard({required this.item, required this.onAction});

  final Map<String, dynamic> item;
  final ValueChanged<String> onAction;

  @override
  Widget build(BuildContext context) {
    final status = jsonAsIntOrNull(item['status']) ?? 0;
    final submitted = jsonAsIntOrNull(item['submittedCount']) ?? 0;
    final graded = jsonAsIntOrNull(item['gradedCount']) ?? 0;
    final target = jsonAsIntOrNull(item['targetStudentCount']);
    final classNames =
        (item['classNames'] is List ? item['classNames'] as List : const <dynamic>[])
            .map((value) => value.toString())
            .where((value) => value.isNotEmpty)
            .toList(growable: false);
    final classIds = (item['classIds'] is List ? item['classIds'] as List : const <dynamic>[]);
    final deadline = parseServerDateTime(item['deadline']);
    final statusInfo = switch (status) {
      1 => ('已发布', MobilePalette.green),
      2 => ('已关闭', MobilePalette.muted),
      _ => ('草稿', MobilePalette.orange),
    };
    final progress = target == null || target <= 0
        ? 0.0
        : (submitted / target).clamp(0.0, 1.0);

    return Material(
      color: Colors.white,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(16),
        side: const BorderSide(color: MobilePalette.border),
      ),
      clipBehavior: Clip.antiAlias,
      child: InkWell(
        onTap: () => onAction(status == 0 ? 'edit' : 'submissions'),
        child: Padding(
          padding: const EdgeInsets.fromLTRB(14, 10, 10, 0),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Row(
                children: [
                  Container(
                    width: 28,
                    height: 28,
                    decoration: BoxDecoration(
                      color: const Color(0xFFEDF3FF),
                      borderRadius: BorderRadius.circular(8),
                    ),
                    child: const Center(
                      child: Text(
                        'Σ',
                        style: TextStyle(
                          color: Color(0xFF2563EB),
                          fontSize: 20,
                          fontWeight: FontWeight.w700,
                        ),
                      ),
                    ),
                  ),
                  const SizedBox(width: 9),
                  Expanded(
                    child: Text(
                      '${item['subjectName'] ?? '学科'} · ${classNames.isNotEmpty ? classNames.join('、') : '目标班级 ${classIds.length} 个'}',
                      maxLines: 2,
                      overflow: TextOverflow.ellipsis,
                      style: const TextStyle(
                        color: MobilePalette.ink,
                        fontSize: 13,
                        fontWeight: FontWeight.w600,
                      ),
                    ),
                  ),
                  const SizedBox(width: 6),
                  Container(
                    padding: const EdgeInsets.symmetric(
                      horizontal: 9,
                      vertical: 4,
                    ),
                    decoration: BoxDecoration(
                      color: statusInfo.$2.withValues(alpha: 0.10),
                      borderRadius: BorderRadius.circular(20),
                    ),
                    child: Text(
                      statusInfo.$1,
                      style: TextStyle(
                        color: statusInfo.$2,
                        fontSize: 11,
                        fontWeight: FontWeight.w600,
                      ),
                    ),
                  ),
                  SizedBox(
                    width: 30,
                    height: 34,
                    child: PopupMenuButton<String>(
                      padding: EdgeInsets.zero,
                      iconSize: 19,
                      tooltip: '更多操作',
                      onSelected: onAction,
                      itemBuilder: (_) => [
                        if (status == 0)
                          const PopupMenuItem(
                            value: 'edit',
                            child: Text('编辑草稿'),
                          ),
                        if (status == 0)
                          const PopupMenuItem(
                            value: 'publish',
                            child: Text('发布'),
                          ),
                        if (status != 0)
                          const PopupMenuItem(
                            value: 'submissions',
                            child: Text('查看提交'),
                          ),
                        if (status == 1)
                          const PopupMenuItem(
                            value: 'close',
                            child: Text('关闭'),
                          ),
                      ],
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 6),
              Text(
                item['title']?.toString() ?? '作业',
                style: const TextStyle(
                  color: MobilePalette.ink,
                  fontSize: 17,
                  fontWeight: FontWeight.w800,
                  height: 1.4,
                ),
              ),
              const SizedBox(height: 5),
              Text(
                deadline == null
                    ? '未设置截止时间'
                    : '截止 ${DateFormat('MM月dd日 HH:mm').format(deadline.toLocal())}',
                style: const TextStyle(
                  color: MobilePalette.muted,
                  fontSize: 12,
                ),
              ),
              if (status != 0) ...[
                const SizedBox(height: 12),
                if (target != null && target > 0)
                  ClipRRect(
                    borderRadius: BorderRadius.circular(8),
                    child: LinearProgressIndicator(
                      value: progress,
                      minHeight: 6,
                      backgroundColor: const Color(0xFFEBEFF5),
                      color: const Color(0xFF2563EB),
                    ),
                  ),
                const SizedBox(height: 9),
                Row(
                  children: [
                    Expanded(
                      child: Text(
                        target == null
                            ? '已提交 $submitted 人'
                            : '已提交 $submitted/$target 人',
                        style: const TextStyle(
                          color: MobilePalette.muted,
                          fontSize: 12,
                        ),
                      ),
                    ),
                    Text(
                      submitted == graded
                          ? '已批改 $graded 份'
                          : '待批改 ${(submitted - graded).clamp(0, submitted)} 份',
                      style: const TextStyle(
                        color: MobilePalette.muted,
                        fontSize: 12,
                      ),
                    ),
                    const SizedBox(width: 4),
                  ],
                ),
              ],
              const SizedBox(height: 12),
              const Divider(height: 1, color: MobilePalette.border),
              Padding(
                padding: const EdgeInsets.symmetric(vertical: 10),
                child: Row(
                  children: [
                    Expanded(
                      child: Text(
                        status == 0 ? '继续编辑' : '查看作业',
                        style: const TextStyle(
                          color: MobilePalette.ink,
                          fontSize: 13,
                        ),
                      ),
                    ),
                    const Icon(
                      Icons.chevron_right_rounded,
                      size: 20,
                      color: MobilePalette.muted,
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

class _TeacherHomeworkEmpty extends StatelessWidget {
  const _TeacherHomeworkEmpty();

  @override
  Widget build(BuildContext context) => const Center(
    child: Padding(
      padding: EdgeInsets.all(32),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: <Widget>[
          Icon(Icons.assignment_outlined, size: 58, color: MobilePalette.muted),
          SizedBox(height: 14),
          Text(
            '当前筛选条件下没有作业',
            style: TextStyle(
              color: MobilePalette.ink,
              fontSize: 17,
              fontWeight: FontWeight.w700,
            ),
          ),
          SizedBox(height: 6),
          Text(
            '可以调整搜索条件，或点击右上角发布作业',
            style: TextStyle(color: MobilePalette.muted),
          ),
        ],
      ),
    ),
  );
}

class HomeworkSubmissionsScreen extends StatefulWidget {
  const HomeworkSubmissionsScreen({
    required this.homeworkId,
    required this.title,
    super.key,
  });
  final int homeworkId;
  final String title;
  @override
  State<HomeworkSubmissionsScreen> createState() =>
      _HomeworkSubmissionsScreenState();
}

class _HomeworkSubmissionsScreenState extends State<HomeworkSubmissionsScreen> {
  late Future<List<Map<String, dynamic>>> _future;
  int? _statusFilter;
  String _keyword = '';

  void _load() =>
      _future = MobilePortalService().submissions(widget.homeworkId);

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _refresh() async {
    setState(_load);
    await _future;
  }

  Future<void> _previewAttachment(Map<String, dynamic> attachment) async {
    final fileId = jsonAsIntOrNull(attachment['fileId']);
    if (fileId == null) return;
    final fileName = attachment['fileName']?.toString() ?? '附件';
    // 在 showDialog 之前发起请求：若写在 builder 里，每次重建都会
    // 新建一个 Service 并重复发起下载请求（还会多建 Dio/连接池）。
    final bytesFuture = MobilePortalService().downloadHomeworkAttachmentBytes(
      fileId,
    );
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
            if (snapshot.hasError) return const Text('附件读取失败，请稍后重试');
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

  @override
  Widget build(BuildContext context) => Scaffold(
    backgroundColor: MobilePalette.canvasOf(context),
    appBar: AppBar(
      title: Text(widget.title),
      actions: <Widget>[
        IconButton(
          tooltip: '刷新提交情况',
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
          return Center(
            child: WorkspaceEmpty.error(
              title: '加载失败',
              description: '请检查网络后重试。',
              onRetry: _load,
            ),
          );
        }
        final all = snapshot.data ?? const <Map<String, dynamic>>[];
        final data = all
            .where((item) {
              final status = jsonAsIntOrNull(item['status']) ?? 0;
              if (_statusFilter != null && status != _statusFilter) {
                return false;
              }
              if (_keyword.isEmpty) return true;
              final keyword = _keyword.toLowerCase();
              return (item['studentName']?.toString().toLowerCase() ?? '')
                      .contains(keyword) ||
                  (item['studentNo']?.toString().toLowerCase() ?? '').contains(
                    keyword,
                  );
            })
            .toList(growable: false);
        return RefreshIndicator(
          onRefresh: _refresh,
          child: CustomScrollView(
            physics: const AlwaysScrollableScrollPhysics(),
            slivers: <Widget>[
              SliverToBoxAdapter(
                child: _HomeworkSubmissionOverview(items: all),
              ),
              SliverToBoxAdapter(child: _buildToolbar(all)),
              if (data.isEmpty)
                SliverFillRemaining(
                  hasScrollBody: false,
                  child: Center(
                    child: Padding(
                      padding: const EdgeInsets.all(32),
                      child: Text(
                        all.isEmpty ? '目标班级暂无学生' : '没有符合筛选条件的学生',
                        style: const TextStyle(color: MobilePalette.muted),
                      ),
                    ),
                  ),
                )
              else
                SliverPadding(
                  padding: const EdgeInsets.fromLTRB(16, 2, 16, 28),
                  sliver: SliverList.separated(
                    itemCount: data.length,
                    separatorBuilder: (_, _) => const SizedBox(height: 10),
                    itemBuilder: (_, index) => _HomeworkSubmissionCard(
                      item: data[index],
                      onTap: data[index]['submitted'] == true
                          ? () => _grade(data[index])
                          : null,
                    ),
                  ),
                ),
            ],
          ),
        );
      },
    ),
  );

  Widget _buildToolbar(List<Map<String, dynamic>> all) {
    int count(int status) =>
        all.where((item) => jsonAsIntOrNull(item['status']) == status).length;
    final filters = <(int?, String)>[
      (null, '全部 ${all.length}'),
      (0, '未提交 ${count(0)}'),
      (1, '待批改 ${count(1)}'),
      (2, '已批改 ${count(2)}'),
    ];
    return Padding(
      padding: const EdgeInsets.fromLTRB(16, 12, 16, 12),
      child: Column(
        children: <Widget>[
          TextField(
            onChanged: (value) => setState(() => _keyword = value.trim()),
            decoration: InputDecoration(
              hintText: '搜索学生姓名或学号',
              prefixIcon: const Icon(Icons.search_rounded),
              filled: true,
              fillColor: Colors.white,
              border: OutlineInputBorder(
                borderRadius: BorderRadius.circular(14),
                borderSide: BorderSide.none,
              ),
            ),
          ),
          const SizedBox(height: 10),
          SingleChildScrollView(
            scrollDirection: Axis.horizontal,
            child: Row(
              children: filters
                  .map(
                    (filter) => Padding(
                      padding: const EdgeInsets.only(right: 8),
                      child: ChoiceChip(
                        label: Text(filter.$2),
                        selected: _statusFilter == filter.$1,
                        onSelected: (_) =>
                            setState(() => _statusFilter = filter.$1),
                      ),
                    ),
                  )
                  .toList(growable: false),
            ),
          ),
        ],
      ),
    );
  }

  Future<void> _grade(Map<String, dynamic> item) async {
    final score = TextEditingController(text: item['score']?.toString());
    final comment = TextEditingController(
      text: item['teacherComment']?.toString(),
    );
    Map<String, dynamic>? suggestion;
    bool aiLoading = false;
    // 用 try/finally 保证 controller 一定释放：原先 dispose 写在方法末尾，
    // 若 showDialog（如 AI 建议请求）或 grade 抛异常就会跳过释放。
    try {
      // 返回已校验的分数（num）；null 表示取消。
      final ok = await showDialog<num>(
        context: context,
        builder: (context) => StatefulBuilder(
          builder: (context, setDialogState) => AlertDialog(
            title: const Text('批改作业'),
            content: ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 520, maxHeight: 560),
              child: SingleChildScrollView(
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    Text(
                      item['studentName']?.toString() ?? '学生提交',
                      style: const TextStyle(fontWeight: FontWeight.w800),
                    ),
                    const SizedBox(height: 8),
                    if (item['lateFlag'] == true) const Chip(label: Text('迟交')),
                    if ((item['content']?.toString().trim() ?? '')
                        .isNotEmpty) ...<Widget>[
                      const Text(
                        '提交内容',
                        style: TextStyle(
                          color: MobilePalette.muted,
                          fontSize: 12,
                        ),
                      ),
                      const SizedBox(height: 4),
                      SelectableText(item['content'].toString()),
                      const SizedBox(height: 12),
                    ],
                    if (item['attachments'] is List &&
                        (item['attachments'] is List && (item['attachments'] as List).isNotEmpty)) ...<Widget>[
                      const Text(
                        '学生提交附件',
                        style: TextStyle(
                          color: MobilePalette.muted,
                          fontSize: 12,
                        ),
                      ),
                      const SizedBox(height: 4),
                      for (final raw
                          in (item['attachments'] is List ? (item['attachments'] as List).whereType<Map>() : const <Map>[]))
                        ListTile(
                          dense: true,
                          contentPadding: EdgeInsets.zero,
                          leading: const Icon(Icons.attach_file_rounded),
                          title: Text(raw['fileName']?.toString() ?? '附件'),
                          trailing: const Icon(Icons.visibility_outlined),
                          onTap: () => _previewAttachment(
                            Map<String, dynamic>.from(raw),
                          ),
                        ),
                      const SizedBox(height: 8),
                    ],
                    Align(
                      alignment: Alignment.centerLeft,
                      child: OutlinedButton.icon(
                        onPressed: aiLoading
                            ? null
                            : () async {
                                setDialogState(() => aiLoading = true);
                                try {
                                  final result = await MobilePortalService()
                                      .preGradeHomework(
                                        jsonAsInt(item['id']),
                                      );
                                  setDialogState(() {
                                    suggestion = result;
                                    aiLoading = false;
                                  });
                                } on Object catch (_) {
                                  setDialogState(() => aiLoading = false);
                                  if (context.mounted) {
                                    MobileFeedback.showSnackBar(
                                      context,
                                      const SnackBar(
                                        content: Text('AI 预批改失败，请稍后重试'),
                                      ),
                                    );
                                  }
                                }
                              },
                        icon: aiLoading
                            ? const SizedBox(
                                width: 16,
                                height: 16,
                                child: CircularProgressIndicator(
                                  strokeWidth: 2,
                                ),
                              )
                            : const Icon(Icons.auto_awesome_rounded),
                        label: Text(aiLoading ? 'AI 分析中…' : 'AI 预批改'),
                      ),
                    ),
                    if (suggestion != null) ...<Widget>[
                      const SizedBox(height: 8),
                      Container(
                        width: double.infinity,
                        padding: const EdgeInsets.all(12),
                        decoration: BoxDecoration(
                          color: MobilePalette.sky,
                          borderRadius: BorderRadius.circular(12),
                        ),
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: <Widget>[
                            Row(
                              children: <Widget>[
                                const Icon(
                                  Icons.auto_awesome_rounded,
                                  size: 16,
                                  color: MobilePalette.blue,
                                ),
                                const SizedBox(width: 6),
                                const Text(
                                  'AI 评分建议',
                                  style: TextStyle(
                                    color: MobilePalette.ink,
                                    fontWeight: FontWeight.w800,
                                    fontSize: 13,
                                  ),
                                ),
                                const Spacer(),
                                Text(
                                  suggestion!['suggestedScore'] == null
                                      ? '需人工判分'
                                      : '${suggestion!['suggestedScore']} 分',
                                  style: const TextStyle(
                                    color: MobilePalette.blue,
                                    fontWeight: FontWeight.w800,
                                  ),
                                ),
                              ],
                            ),
                            const SizedBox(height: 6),
                            Text(
                              suggestion!['comment']?.toString() ?? '暂无评分建议',
                              style: const TextStyle(
                                color: MobilePalette.ink,
                                fontSize: 12,
                                height: 1.5,
                              ),
                            ),
                            if (suggestion!['confidence'] != null)
                              Text(
                                '置信度：${suggestion!['confidence']}',
                                style: const TextStyle(
                                  color: MobilePalette.muted,
                                  fontSize: 11,
                                ),
                              ),
                            if (suggestion!['risks'] is List &&
                                (suggestion!['risks'] is List && (suggestion!['risks'] as List).isNotEmpty)) ...[
                              const SizedBox(height: 6),
                              for (final risk
                                  in (suggestion!['risks'] is List ? (suggestion!['risks'] as List) : const <dynamic>[])
                                      .whereType<Object>())
                                Text(
                                  '• $risk',
                                  style: const TextStyle(
                                    color: Color(0xFFD97706),
                                    fontSize: 11,
                                    height: 1.45,
                                  ),
                                ),
                            ],
                            Align(
                              alignment: Alignment.centerRight,
                              child: TextButton(
                                onPressed: () {
                                  final suggested =
                                      suggestion!['suggestedScore'];
                                  if (suggested != null) {
                                    score.text = '$suggested';
                                  }
                                  final aiComment = suggestion!['comment']
                                      ?.toString();
                                  if (aiComment != null &&
                                      aiComment.isNotEmpty) {
                                    comment.text = aiComment;
                                  }
                                  setDialogState(() {});
                                },
                                child: const Text('采用建议'),
                              ),
                            ),
                          ],
                        ),
                      ),
                    ],
                    TextField(
                      controller: score,
                      keyboardType: const TextInputType.numberWithOptions(
                        decimal: true,
                      ),
                      decoration: const InputDecoration(
                        labelText: '评分',
                        hintText: '请输入 0～1000',
                        prefixIcon: Icon(Icons.stars_rounded),
                      ),
                    ),
                    const SizedBox(height: 12),
                    TextField(
                      controller: comment,
                      maxLines: 3,
                      decoration: const InputDecoration(
                        labelText: '评语',
                        prefixIcon: Icon(Icons.rate_review_outlined),
                      ),
                    ),
                    const SizedBox(height: 8),
                    const Text(
                      'AI 建议仅供参考，正式分数以教师确认为准。',
                      style: TextStyle(
                        color: MobilePalette.muted,
                        fontSize: 11,
                      ),
                    ),
                  ],
                ),
              ),
            ),
            actions: <Widget>[
              TextButton(
                onPressed: () => Navigator.pop<num>(context, null),
                child: const Text('取消'),
              ),
              FilledButton(
                // 校验在对话框内完成：分数非法时不关闭对话框，
                // 用户已输入的分数与评语都不会丢失。
                // 原先 `Navigator.pop(context, true)` 后才校验，输错会关掉
                // 对话框，用户必须重新填写整段评语。
                onPressed: () {
                  final parsed = num.tryParse(score.text.trim());
                  if (parsed == null || parsed < 0 || parsed > 1000) {
                    MobileFeedback.failure(context, '请输入 0～1000 之间的有效分数');
                    return;
                  }
                  Navigator.pop<num>(context, parsed);
                },
                child: const Text('确认批改'),
              ),
            ],
          ),
        ),
      );
      // 对话框返回的是已校验过的分数（num），null 表示取消。
      if (ok is num) {
        final parsed = ok;
        {
          try {
            await MobilePortalService().grade(
              submissionId: jsonAsInt(item['id']),
              score: parsed,
              comment: comment.text.trim(),
            );
            if (mounted) {
              setState(_load);
              MobileFeedback.success(context, '批改已保存并通知学生');
            }
          } on Object catch (error) {
            if (mounted) {
              MobileFeedback.failure(context, userMessage(error, action: '批改'));
            }
          }
        }
      }
    } finally {
      score.dispose();
      comment.dispose();
    }
  }
}

class _HomeworkSubmissionOverview extends StatelessWidget {
  const _HomeworkSubmissionOverview({required this.items});

  final List<Map<String, dynamic>> items;

  @override
  Widget build(BuildContext context) {
    int count(int status) => items
        .where((item) => jsonAsIntOrNull(item['status']) == status)
        .length;
    final submitted = count(1) + count(2);
    return Container(
      margin: const EdgeInsets.fromLTRB(16, 16, 16, 0),
      padding: const EdgeInsets.all(18),
      decoration: BoxDecoration(
        gradient: const LinearGradient(
          colors: <Color>[Color(0xFF2869E8), Color(0xFF63A8FA)],
          begin: Alignment.topLeft,
          end: Alignment.bottomRight,
        ),
        borderRadius: BorderRadius.circular(20),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          const Row(
            children: <Widget>[
              Icon(Icons.fact_check_rounded, color: Colors.white),
              SizedBox(width: 8),
              Text(
                '提交与批改概览',
                style: TextStyle(
                  color: Colors.white,
                  fontSize: 18,
                  fontWeight: FontWeight.w800,
                ),
              ),
            ],
          ),
          const SizedBox(height: 17),
          Row(
            children: <Widget>[
              _TeacherScoreMetric(label: '目标学生', value: '${items.length}'),
              _TeacherScoreMetric(label: '已提交', value: '$submitted'),
              _TeacherScoreMetric(label: '待批改', value: '${count(1)}'),
              _TeacherScoreMetric(label: '已批改', value: '${count(2)}'),
            ],
          ),
        ],
      ),
    );
  }
}

class _HomeworkSubmissionCard extends StatelessWidget {
  const _HomeworkSubmissionCard({required this.item, this.onTap});

  final Map<String, dynamic> item;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    final status = jsonAsIntOrNull(item['status']) ?? 0;
    final statusInfo = switch (status) {
      1 => ('待批改', MobilePalette.orange),
      2 => ('已批改', MobilePalette.green),
      _ => ('未提交', MobilePalette.muted),
    };
    final submittedAt = DateTime.tryParse(item['submitTime']?.toString() ?? '');
    final content = item['content']?.toString().trim() ?? '';
    final attachments = (item['attachments'] is List ? (item['attachments'] as List).length : 0);
    final className = item['className']?.toString().trim() ?? '';
    return MobileSectionCard(
      onTap: onTap,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Row(
            children: <Widget>[
              CircleAvatar(
                radius: 22,
                backgroundColor: MobilePalette.sky,
                child: Text(
                  (item['studentName']?.toString().trim().isNotEmpty ?? false)
                      ? item['studentName'].toString().substring(0, 1)
                      : '学',
                  style: const TextStyle(
                    color: MobilePalette.blue,
                    fontWeight: FontWeight.w800,
                  ),
                ),
              ),
              const SizedBox(width: 12),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    Text(
                      item['studentName']?.toString() ?? '学生',
                      style: const TextStyle(
                        color: MobilePalette.ink,
                        fontSize: 16,
                        fontWeight: FontWeight.w800,
                      ),
                    ),
                    const SizedBox(height: 3),
                    Text(
                      <String>[
                        if ((item['studentNo']?.toString() ?? '').isNotEmpty)
                          '学号 ${item['studentNo']}',
                        if (className.isNotEmpty) className,
                      ].join(' · '),
                      style: const TextStyle(
                        color: MobilePalette.muted,
                        fontSize: 12,
                      ),
                    ),
                  ],
                ),
              ),
              Container(
                padding: const EdgeInsets.symmetric(horizontal: 9, vertical: 5),
                decoration: BoxDecoration(
                  color: statusInfo.$2.withValues(alpha: 0.12),
                  borderRadius: BorderRadius.circular(99),
                ),
                child: Text(
                  statusInfo.$1,
                  style: TextStyle(
                    color: statusInfo.$2,
                    fontSize: 12,
                    fontWeight: FontWeight.w700,
                  ),
                ),
              ),
            ],
          ),
          if (status != 0) ...<Widget>[
            const SizedBox(height: 12),
            if (content.isNotEmpty)
              Text(
                content,
                maxLines: 2,
                overflow: TextOverflow.ellipsis,
                style: const TextStyle(color: MobilePalette.ink, height: 1.45),
              ),
            const SizedBox(height: 10),
            Wrap(
              spacing: 14,
              runSpacing: 7,
              children: <Widget>[
                if (submittedAt != null)
                  _TeacherNoticeMeta(
                    icon: Icons.schedule_rounded,
                    text: DateFormat(
                      'MM月dd日 HH:mm',
                    ).format(submittedAt.toLocal()),
                  ),
                if (item['lateFlag'] == true)
                  const _TeacherNoticeMeta(
                    icon: Icons.warning_amber_rounded,
                    text: '迟交',
                  ),
                if (attachments > 0)
                  _TeacherNoticeMeta(
                    icon: Icons.attach_file_rounded,
                    text: '$attachments 个附件',
                  ),
              ],
            ),
            if (status == 2) ...<Widget>[
              const SizedBox(height: 11),
              Row(
                children: <Widget>[
                  Text(
                    '${item['score'] ?? '--'} 分',
                    style: const TextStyle(
                      color: MobilePalette.green,
                      fontSize: 20,
                      fontWeight: FontWeight.w900,
                    ),
                  ),
                  const Spacer(),
                  const Text(
                    '点击可重新批改',
                    style: TextStyle(color: MobilePalette.muted, fontSize: 12),
                  ),
                ],
              ),
            ] else
              const Align(
                alignment: Alignment.centerRight,
                child: Text(
                  '点击批改 ›',
                  style: TextStyle(
                    color: MobilePalette.blue,
                    fontSize: 12,
                    fontWeight: FontWeight.w700,
                  ),
                ),
              ),
          ] else ...<Widget>[
            const SizedBox(height: 10),
            const Text(
              '尚未提交，暂不可批改',
              style: TextStyle(color: MobilePalette.muted, fontSize: 12),
            ),
          ],
        ],
      ),
    );
  }
}

class TeacherNoticesScreen extends StatefulWidget {
  const TeacherNoticesScreen({super.key});
  @override
  State<TeacherNoticesScreen> createState() => _TeacherNoticesScreenState();
}

class _TeacherNoticesScreenState extends State<TeacherNoticesScreen> {
  final _service = MobilePortalService();
  late Future<List<Map<String, dynamic>>> _future;
  int? _statusFilter;
  @override
  void initState() {
    super.initState();
    _load();
  }

  void _load() {
    _future = _service.teacherNotices();
  }

  void _reload() => setState(_load);

  @override
  Widget build(BuildContext context) => Scaffold(
    backgroundColor: MobilePalette.canvasOf(context),
    appBar: AppBar(
      title: const Text('班级通知'),
      actions: <Widget>[
        IconButton(
          tooltip: '刷新',
          onPressed: _reload,
          icon: const Icon(Icons.refresh_rounded),
        ),
      ],
    ),
    floatingActionButton: FloatingActionButton.extended(
      onPressed: _create,
      icon: const Icon(Icons.add_rounded),
      label: const Text('新建通知'),
    ),
    body: FutureBuilder<List<Map<String, dynamic>>>(
      future: _future,
      builder: (context, snapshot) {
        if (snapshot.connectionState != ConnectionState.done) {
          return const Center(child: CircularProgressIndicator());
        }
        if (snapshot.hasError) {
          return Center(
            child: WorkspaceEmpty.error(
              title: '加载失败',
              description: '请检查网络后重试。',
              onRetry: _load,
            ),
          );
        }
        final all = snapshot.data ?? const <Map<String, dynamic>>[];
        final data = _statusFilter == null
            ? all
            : all
                  .where(
                    (item) =>
                        jsonAsIntOrNull(item['status']) == _statusFilter,
                  )
                  .toList(growable: false);
        return RefreshIndicator(
          onRefresh: () async => _reload(),
          child: CustomScrollView(
            physics: const AlwaysScrollableScrollPhysics(),
            slivers: <Widget>[
              SliverToBoxAdapter(child: _buildFilters(all)),
              if (data.isEmpty)
                const SliverFillRemaining(
                  hasScrollBody: false,
                  child: _TeacherNoticeEmpty(),
                )
              else
                SliverPadding(
                  padding: const EdgeInsets.fromLTRB(16, 4, 16, 110),
                  sliver: SliverList.separated(
                    itemCount: data.length,
                    separatorBuilder: (_, _) => const SizedBox(height: 12),
                    itemBuilder: (_, index) => _TeacherNoticeCard(
                      item: data[index],
                      onPublish: () => _publish(
                        jsonAsInt(data[index]['id']),
                        data[index]['title']?.toString() ?? '通知',
                      ),
                    ),
                  ),
                ),
            ],
          ),
        );
      },
    ),
  );

  Widget _buildFilters(List<Map<String, dynamic>> all) {
    int count(int status) =>
        all.where((item) => jsonAsIntOrNull(item['status']) == status).length;
    final filters = <(int?, String)>[
      (null, '全部 ${all.length}'),
      (0, '草稿 ${count(0)}'),
      (1, '已发布 ${count(1)}'),
    ];
    return SingleChildScrollView(
      scrollDirection: Axis.horizontal,
      padding: const EdgeInsets.fromLTRB(16, 14, 16, 12),
      child: Row(
        children: filters
            .map(
              (filter) => Padding(
                padding: const EdgeInsets.only(right: 8),
                child: ChoiceChip(
                  label: Text(filter.$2),
                  selected: _statusFilter == filter.$1,
                  onSelected: (_) => setState(() => _statusFilter = filter.$1),
                ),
              ),
            )
            .toList(growable: false),
      ),
    );
  }

  Future<void> _publish(int id, String title) async {
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('发布班级通知'),
        content: Text('确认发布“$title”吗？发布后将立即通知目标班级的学生和家长，且不能再修改。'),
        actions: <Widget>[
          TextButton(
            onPressed: () => Navigator.pop(context, false),
            child: const Text('取消'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(context, true),
            child: const Text('确认发布'),
          ),
        ],
      ),
    );
    if (confirmed != true) return;
    await _service.publishNotice(id);
    if (mounted) {
      MobileFeedback.success(context, '通知已发布');
      _reload();
    }
  }

  Future<void> _create() async {
    final classes = await _service.teacherClasses();
    if (!mounted || classes.isEmpty) return;
    final uniqueClasses = <int, Map<String, dynamic>>{};
    for (final item in classes) {
      final id = jsonAsIntOrNull(item['classId']);
      if (id != null) uniqueClasses[id] = item;
    }
    final selected = <int>{uniqueClasses.keys.first};
    final title = TextEditingController();
    final content = TextEditingController();
    final attachments = <Map<String, dynamic>>[];
    var uploading = false;
    // 用 try/finally 保证 controller 一定被释放：
    // 原先 dispose 写在方法末尾，一旦中间（showDialog 或 saveNotice）抛异常
    // 就会跳过释放，造成 TextEditingController 泄漏。
    try {
      final save = await showDialog<bool>(
        context: context,
        builder: (context) => StatefulBuilder(
          builder: (context, setDialogState) => AlertDialog(
            title: const Text('新建班级通知'),
            content: SingleChildScrollView(
              child: Column(
                mainAxisSize: MainAxisSize.min,
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  const Text('接收班级'),
                  for (final entry in uniqueClasses.entries)
                    CheckboxListTile(
                      contentPadding: EdgeInsets.zero,
                      value: selected.contains(entry.key),
                      title: Text(entry.value['className']?.toString() ?? '班级'),
                      onChanged: (checked) => setDialogState(() {
                        if (checked == true) {
                          selected.add(entry.key);
                        } else if (selected.length > 1) {
                          selected.remove(entry.key);
                        }
                      }),
                    ),
                  TextField(
                    controller: title,
                    decoration: const InputDecoration(labelText: '通知标题'),
                  ),
                  const SizedBox(height: 12),
                  TextField(
                    controller: content,
                    minLines: 4,
                    maxLines: 8,
                    decoration: const InputDecoration(labelText: '通知内容'),
                  ),
                  const SizedBox(height: 10),
                  Align(
                    alignment: Alignment.centerLeft,
                    child: OutlinedButton.icon(
                      onPressed: uploading
                          ? null
                          : () async {
                              final picked =
                                  await MobilePlatformAdapter.pickFiles();
                              if (picked.isEmpty) return;
                              setDialogState(() => uploading = true);
                              try {
                                for (final file in picked.take(
                                  5 - attachments.length,
                                )) {
                                  final uploaded = await _service.uploadFile(
                                    file.bytes,
                                    file.name,
                                  );
                                  attachments.add(<String, dynamic>{
                                    'fileId': uploaded['id'],
                                    'fileName': uploaded['name'] ?? file.name,
                                  });
                                }
                              } catch (error) {
                                if (context.mounted) {
                                  MobileFeedback.failure(
                                    context,
                                    userMessage(error, action: '附件上传'),
                                  );
                                }
                              } finally {
                                if (context.mounted) {
                                  setDialogState(() => uploading = false);
                                }
                              }
                            },
                      icon: const Icon(Icons.attach_file_rounded),
                      label: Text(uploading ? '上传中…' : '添加附件'),
                    ),
                  ),
                  for (final attachment in attachments)
                    ListTile(
                      contentPadding: EdgeInsets.zero,
                      dense: true,
                      leading: const Icon(Icons.insert_drive_file_outlined),
                      title: Text(attachment['fileName']?.toString() ?? '附件'),
                      trailing: IconButton(
                        icon: const Icon(Icons.close_rounded),
                        onPressed: uploading
                            ? null
                            : () => setDialogState(
                                () => attachments.remove(attachment),
                              ),
                      ),
                    ),
                ],
              ),
            ),
            actions: <Widget>[
              TextButton(
                onPressed: () => Navigator.pop<num>(context, null),
                child: const Text('取消'),
              ),
              FilledButton(
                onPressed: uploading
                    ? null
                    : () => Navigator.pop(context, true),
                child: const Text('保存草稿'),
              ),
            ],
          ),
        ),
      );
      if (save == true &&
          title.text.trim().isNotEmpty &&
          content.text.trim().isNotEmpty) {
        await _service.saveNotice(<String, dynamic>{
          'title': title.text.trim(),
          'content': content.text.trim(),
          'classIds': selected.toList(),
          'attachments': attachments,
        });
        if (mounted) _reload();
      }
    } finally {
      title.dispose();
      content.dispose();
    }
  }
}

class _TeacherNoticeCard extends StatelessWidget {
  const _TeacherNoticeCard({required this.item, required this.onPublish});

  final Map<String, dynamic> item;
  final VoidCallback onPublish;

  @override
  Widget build(BuildContext context) {
    final published = jsonAsIntOrNull(item['status']) == 1;
    final classNames =
        (item['classNames'] is List ? item['classNames'] as List : const <dynamic>[])
            .map((value) => value.toString())
            .where((value) => value.isNotEmpty)
            .toList(growable: false);
    final classIds = (item['classIds'] is List ? item['classIds'] as List : const <dynamic>[]);
    final attachmentCount = (item['attachments'] is List ? (item['attachments'] as List).length : 0);
    final recipients = jsonAsIntOrNull(item['recipientCount']);
    final publishTime = DateTime.tryParse(
      item['publishTime']?.toString() ?? '',
    );

    return MobileSectionCard(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Container(
                width: 44,
                height: 44,
                decoration: BoxDecoration(
                  color: published
                      ? MobilePalette.green.withValues(alpha: 0.12)
                      : MobilePalette.orange.withValues(alpha: 0.12),
                  borderRadius: BorderRadius.circular(13),
                ),
                child: Icon(
                  published ? Icons.campaign_rounded : Icons.edit_note_rounded,
                  color: published ? MobilePalette.green : MobilePalette.orange,
                ),
              ),
              const SizedBox(width: 12),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    Text(
                      item['title']?.toString() ?? '班级通知',
                      style: const TextStyle(
                        color: MobilePalette.ink,
                        fontSize: 17,
                        fontWeight: FontWeight.w800,
                      ),
                    ),
                    const SizedBox(height: 5),
                    Text(
                      classNames.isNotEmpty
                          ? classNames.join('、')
                          : '目标班级 ${classIds.length} 个',
                      maxLines: 2,
                      overflow: TextOverflow.ellipsis,
                      style: const TextStyle(color: MobilePalette.muted),
                    ),
                  ],
                ),
              ),
              Container(
                padding: const EdgeInsets.symmetric(horizontal: 9, vertical: 5),
                decoration: BoxDecoration(
                  color:
                      (published ? MobilePalette.green : MobilePalette.orange)
                          .withValues(alpha: 0.12),
                  borderRadius: BorderRadius.circular(99),
                ),
                child: Text(
                  published ? '已发布' : '草稿',
                  style: TextStyle(
                    color: published
                        ? MobilePalette.green
                        : MobilePalette.orange,
                    fontSize: 12,
                    fontWeight: FontWeight.w700,
                  ),
                ),
              ),
            ],
          ),
          const SizedBox(height: 13),
          Text(
            item['content']?.toString() ?? '',
            maxLines: 3,
            overflow: TextOverflow.ellipsis,
            style: const TextStyle(color: MobilePalette.ink, height: 1.55),
          ),
          const SizedBox(height: 13),
          Wrap(
            spacing: 14,
            runSpacing: 8,
            children: <Widget>[
              _TeacherNoticeMeta(
                icon: Icons.groups_2_outlined,
                text: recipients == null ? '正在统计接收人数' : '预计 $recipients 人接收',
              ),
              if (attachmentCount > 0)
                _TeacherNoticeMeta(
                  icon: Icons.attach_file_rounded,
                  text: '$attachmentCount 个附件',
                ),
              if (published && publishTime != null)
                _TeacherNoticeMeta(
                  icon: Icons.schedule_rounded,
                  text: DateFormat(
                    'MM月dd日 HH:mm',
                  ).format(publishTime.toLocal()),
                ),
            ],
          ),
          if (!published) ...<Widget>[
            const SizedBox(height: 14),
            SizedBox(
              width: double.infinity,
              child: FilledButton.icon(
                onPressed: onPublish,
                icon: const Icon(Icons.send_rounded, size: 18),
                label: const Text('发布通知'),
              ),
            ),
          ],
        ],
      ),
    );
  }
}

class _TeacherNoticeMeta extends StatelessWidget {
  const _TeacherNoticeMeta({required this.icon, required this.text});

  final IconData icon;
  final String text;

  @override
  Widget build(BuildContext context) => Row(
    mainAxisSize: MainAxisSize.min,
    children: <Widget>[
      Icon(icon, size: 16, color: MobilePalette.muted),
      const SizedBox(width: 5),
      Text(
        text,
        style: const TextStyle(color: MobilePalette.muted, fontSize: 12),
      ),
    ],
  );
}

class _TeacherNoticeEmpty extends StatelessWidget {
  const _TeacherNoticeEmpty();

  @override
  Widget build(BuildContext context) => Center(
    child: Padding(
      padding: const EdgeInsets.all(32),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: <Widget>[
          Container(
            width: 72,
            height: 72,
            decoration: const BoxDecoration(
              color: MobilePalette.sky,
              shape: BoxShape.circle,
            ),
            child: const Icon(
              Icons.campaign_outlined,
              color: MobilePalette.blue,
              size: 34,
            ),
          ),
          const SizedBox(height: 16),
          const Text(
            '暂无班级通知',
            style: TextStyle(
              color: MobilePalette.ink,
              fontSize: 17,
              fontWeight: FontWeight.w800,
            ),
          ),
          const SizedBox(height: 6),
          const Text(
            '可向本人任教班级发布通知和附件',
            style: TextStyle(color: MobilePalette.muted),
          ),
        ],
      ),
    ),
  );
}
