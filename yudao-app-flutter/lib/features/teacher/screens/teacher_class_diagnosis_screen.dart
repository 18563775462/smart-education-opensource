import 'package:flutter/material.dart';
import 'package:intl/intl.dart';
import 'package:yudao_smart_education_app/core/services/mobile_portal_service.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_dashboard_widgets.dart';
import 'package:yudao_smart_education_app/features/teacher/screens/teacher_mobile_work_screens.dart';
import 'package:yudao_smart_education_app/utils/server_date_time.dart';
import 'package:yudao_smart_education_app/core/utils/json_safe.dart';

class TeacherClassDiagnosisScreen extends StatefulWidget {
  const TeacherClassDiagnosisScreen({
    required this.classId,
    required this.className,
    required this.subjectId,
    required this.subjectName,
    this.service,
    super.key,
  });

  final int classId;
  final String className;
  final int subjectId;
  final String subjectName;
  final MobilePortalService? service;

  @override
  State<TeacherClassDiagnosisScreen> createState() =>
      _TeacherClassDiagnosisScreenState();
}

class _TeacherClassDiagnosisScreenState
    extends State<TeacherClassDiagnosisScreen> {
  late final _service = widget.service ?? MobilePortalService();
  late Future<Map<String, dynamic>> _future;

  @override
  void initState() {
    super.initState();
    _load();
  }

  void _load() {
    _future = _service.teacherClassDiagnosis(
      widget.classId,
      subjectId: widget.subjectId,
    );
  }

  Future<void> _refresh() async {
    setState(_load);
    await _future;
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    backgroundColor: MobilePalette.canvasOf(context),
    appBar: AppBar(
      title: Text('${widget.className} · 错题诊断'),
      actions: <Widget>[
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
                  const Text('诊断数据加载失败'),
                  const SizedBox(height: 8),
                  const Text(
                    '加载失败，请检查网络后重试。',
                    textAlign: TextAlign.center,
                    style: TextStyle(color: MobilePalette.muted, fontSize: 12),
                  ),
                  const SizedBox(height: 12),
                  OutlinedButton(onPressed: _refresh, child: const Text('重试')),
                ],
              ),
            ),
          );
        }
        final data = snapshot.data ?? const <String, dynamic>{};
        final points = _list(data['knowledgePoints']);
        final students = _list(data['students']);
        final totalWrong = jsonAsInt(data['totalWrongCount'], fallback: 0);
        return RefreshIndicator(
          onRefresh: _refresh,
          child: ListView(
            physics: const AlwaysScrollableScrollPhysics(),
            padding: const EdgeInsets.fromLTRB(16, 14, 16, 28),
            children: <Widget>[
              _DiagnosisOverview(
                className: data['className']?.toString() ?? widget.className,
                subjectName:
                    data['subjectName']?.toString() ?? widget.subjectName,
                totalWrong: totalWrong,
                studentCount: jsonAsInt(data['studentCount'], fallback: 0),
                questionCount: jsonAsInt(data['questionCount'], fallback: 0),
              ),
              const SizedBox(height: 14),
              _DiagnosisSection(
                icon: Icons.track_changes_rounded,
                title: '薄弱知识点',
                subtitle: '按历史错题次数排序',
                empty: '暂无关联知识点的错题',
                children: points
                    .map(
                      (item) => _KnowledgePointRow(
                        item: item,
                        maxWrong: points.isEmpty
                            ? 1
                            : jsonAsInt(points.first['wrongCount'], fallback: 1),
                      ),
                    )
                    .toList(growable: false),
              ),
              const SizedBox(height: 14),
              _DiagnosisSection(
                icon: Icons.groups_2_outlined,
                title: '需要关注的学生',
                subtitle: '点击查看该生学习详情',
                empty: '当前班级暂无错题记录',
                children: students
                    .map(
                      (item) => _StudentDiagnosisRow(
                        item: item,
                        onTap: () => Navigator.push<void>(
                          context,
                          MaterialPageRoute<void>(
                            builder: (_) => TeacherStudentLearningScreen(
                              classId: widget.classId,
                              studentId: jsonAsInt(item['studentId']),
                              studentName: item['name']?.toString() ?? '学生',
                              subjectId: widget.subjectId,
                            ),
                          ),
                        ),
                      ),
                    )
                    .toList(growable: false),
              ),
              const SizedBox(height: 14),
              Text(
                data['note']?.toString() ?? '',
                style: const TextStyle(
                  color: MobilePalette.muted,
                  fontSize: 12,
                  height: 1.5,
                ),
              ),
            ],
          ),
        );
      },
    ),
  );
}

class _DiagnosisOverview extends StatelessWidget {
  const _DiagnosisOverview({
    required this.className,
    required this.subjectName,
    required this.totalWrong,
    required this.studentCount,
    required this.questionCount,
  });

  final String className;
  final String subjectName;
  final int totalWrong;
  final int studentCount;
  final int questionCount;

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.all(18),
    decoration: BoxDecoration(
      gradient: const LinearGradient(
        colors: <Color>[Color(0xFF1F5FD6), Color(0xFF4C9AF8)],
        begin: Alignment.topLeft,
        end: Alignment.bottomRight,
      ),
      borderRadius: BorderRadius.circular(22),
    ),
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Text(
          '$className · $subjectName',
          style: const TextStyle(
            color: Colors.white,
            fontSize: 20,
            fontWeight: FontWeight.w900,
          ),
        ),
        const SizedBox(height: 5),
        Text(
          '历史错题累计诊断',
          style: TextStyle(
            color: Colors.white.withValues(alpha: 0.82),
            fontSize: 12,
          ),
        ),
        const SizedBox(height: 18),
        Row(
          children: <Widget>[
            _OverviewMetric(label: '错题次数', value: '$totalWrong'),
            _OverviewMetric(label: '涉及学生', value: '$studentCount'),
            _OverviewMetric(label: '涉及题目', value: '$questionCount'),
          ],
        ),
      ],
    ),
  );
}

class _OverviewMetric extends StatelessWidget {
  const _OverviewMetric({required this.label, required this.value});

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
            fontSize: 24,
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

class _DiagnosisSection extends StatelessWidget {
  const _DiagnosisSection({
    required this.icon,
    required this.title,
    required this.subtitle,
    required this.empty,
    required this.children,
  });

  final IconData icon;
  final String title;
  final String subtitle;
  final String empty;
  final List<Widget> children;

  @override
  Widget build(BuildContext context) => MobileSectionCard(
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Row(
          children: <Widget>[
            Icon(icon, color: MobilePalette.blue),
            const SizedBox(width: 8),
            Expanded(
              child: Text(
                title,
                style: const TextStyle(
                  color: MobilePalette.ink,
                  fontSize: 16,
                  fontWeight: FontWeight.w800,
                ),
              ),
            ),
            Text(
              subtitle,
              style: const TextStyle(color: MobilePalette.muted, fontSize: 11),
            ),
          ],
        ),
        const SizedBox(height: 12),
        if (children.isEmpty)
          Padding(
            padding: const EdgeInsets.symmetric(vertical: 24),
            child: Center(
              child: Text(
                empty,
                style: const TextStyle(color: MobilePalette.muted),
              ),
            ),
          )
        else
          for (var index = 0; index < children.length; index++) ...<Widget>[
            children[index],
            if (index != children.length - 1)
              const Divider(height: 18, color: MobilePalette.border),
          ],
      ],
    ),
  );
}

class _KnowledgePointRow extends StatelessWidget {
  const _KnowledgePointRow({required this.item, required this.maxWrong});

  final Map<String, dynamic> item;
  final int maxWrong;

  @override
  Widget build(BuildContext context) {
    final wrong = jsonAsInt(item['wrongCount'], fallback: 0);
    final ratio = maxWrong <= 0 ? 0.0 : (wrong / maxWrong).clamp(0.0, 1.0);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Row(
          children: <Widget>[
            Expanded(
              child: Text(
                item['name']?.toString() ?? '知识点',
                style: const TextStyle(
                  color: MobilePalette.ink,
                  fontWeight: FontWeight.w700,
                ),
              ),
            ),
            Text(
              '错 $wrong 次 · ${item['studentCount'] ?? 0} 人',
              style: const TextStyle(color: MobilePalette.muted, fontSize: 11),
            ),
          ],
        ),
        const SizedBox(height: 7),
        ClipRRect(
          borderRadius: BorderRadius.circular(6),
          child: LinearProgressIndicator(
            value: ratio,
            minHeight: 8,
            backgroundColor: MobilePalette.sky,
            color: const Color(0xFFE25575),
          ),
        ),
      ],
    );
  }
}

class _StudentDiagnosisRow extends StatelessWidget {
  const _StudentDiagnosisRow({required this.item, required this.onTap});

  final Map<String, dynamic> item;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final latest = parseServerDateTime(item['latestWrongTime']);
    return InkWell(
      onTap: onTap,
      borderRadius: BorderRadius.circular(10),
      child: Padding(
        padding: const EdgeInsets.symmetric(vertical: 6),
        child: Row(
          children: <Widget>[
            CircleAvatar(
              radius: 19,
              backgroundColor: MobilePalette.sky,
              child: Text(
                (item['name']?.toString() ?? '学').characters.take(1).toString(),
                style: const TextStyle(
                  color: MobilePalette.blue,
                  fontWeight: FontWeight.w800,
                ),
              ),
            ),
            const SizedBox(width: 10),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  Text(
                    item['name']?.toString() ?? '学生',
                    style: const TextStyle(
                      color: MobilePalette.ink,
                      fontWeight: FontWeight.w700,
                    ),
                  ),
                  const SizedBox(height: 3),
                  Text(
                    '学号 ${item['studentNo'] ?? '-'}'
                    '${latest == null ? '' : ' · ${DateFormat('MM-dd HH:mm').format(latest)}'}',
                    style: const TextStyle(
                      color: MobilePalette.muted,
                      fontSize: 11,
                    ),
                  ),
                ],
              ),
            ),
            Text(
              '${item['wrongCount'] ?? 0} 次',
              style: const TextStyle(
                color: Color(0xFFE25575),
                fontWeight: FontWeight.w800,
              ),
            ),
            const SizedBox(width: 4),
            const Icon(Icons.chevron_right_rounded, color: MobilePalette.muted),
          ],
        ),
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
