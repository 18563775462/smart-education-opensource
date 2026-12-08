import 'package:fl_chart/fl_chart.dart';
import 'package:flutter/material.dart';
import 'package:intl/intl.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_dashboard_widgets.dart';
import 'package:yudao_smart_education_app/utils/server_date_time.dart';
import 'package:yudao_smart_education_app/core/utils/json_safe.dart';

/// 只展示从本人或已绑定孩子的受保护成绩接口取得的数据，不接受任意学生编号。
class ExamReportScreen extends StatelessWidget {
  const ExamReportScreen({
    required this.examId,
    required this.scores,
    super.key,
  });

  final int examId;
  final List<Map<String, dynamic>> scores;

  static double? _number(dynamic value) => value is num
      ? value.toDouble()
      : double.tryParse(value?.toString() ?? '');

  static String _displayNumber(double? value) {
    if (value == null) return '—';
    return value == value.roundToDouble()
        ? value.toInt().toString()
        : value.toStringAsFixed(1);
  }

  static double? _sum(List<Map<String, dynamic>> rows, String field) {
    if (rows.isEmpty) return null;
    final numbers = rows.map((row) => _number(row[field])).whereType<double>();
    if (numbers.isEmpty) return null;
    return numbers.reduce((a, b) => a + b);
  }

  @override
  Widget build(BuildContext context) {
    final rows = scores
        .where((item) => jsonAsIntOrNull(item['examId']) == examId)
        .toList(growable: false);
    if (rows.isEmpty) {
      return const Scaffold(body: Center(child: Text('暂无可查看的考试成绩')));
    }
    final first = rows.first;
    final complete = first['examComplete'] != false;
    final total = _number(first['examTotalScore']) ?? _sum(rows, 'score');
    final full =
        _number(first['examTotalFullScore']) ?? _sum(rows, 'fullScore');
    final rate = total == null || full == null || full <= 0
        ? null
        : (total / full * 100).clamp(0.0, 100.0);
    final examName = first['examName']?.toString() ?? '考试';
    final examDate = parseServerDateTime(first['examStartDate']);
    final subjectRates = <({String name, double rate})>[
      for (final row in rows)
        if (_number(row['score']) != null &&
            _number(row['fullScore']) != null &&
            _number(row['fullScore'])! > 0)
          (
            name: row['subjectName']?.toString() ?? '学科',
            rate: (_number(row['score'])! / _number(row['fullScore'])! * 100)
                .clamp(0.0, 100.0),
          ),
    ]..sort((a, b) => a.rate.compareTo(b.rate));
    final trend = _recentExamTrend(scores);
    return Scaffold(
      backgroundColor: MobilePalette.canvasOf(context),
      appBar: AppBar(title: const Text('成绩详情')),
      body: ListView(
        padding: const EdgeInsets.fromLTRB(16, 16, 16, 28),
        children: <Widget>[
          Container(
            padding: const EdgeInsets.all(20),
            decoration: BoxDecoration(
              gradient: const LinearGradient(
                colors: <Color>[Color(0xFFEAF3FF), Colors.white],
                begin: Alignment.topLeft,
                end: Alignment.bottomRight,
              ),
              borderRadius: BorderRadius.circular(22),
            ),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                Text(
                  examName,
                  style: const TextStyle(
                    color: MobilePalette.ink,
                    fontSize: 21,
                    fontWeight: FontWeight.w900,
                  ),
                ),
                if (examDate != null) ...<Widget>[
                  const SizedBox(height: 5),
                  Text(
                    DateFormat('yyyy年M月d日').format(examDate),
                    style: const TextStyle(color: MobilePalette.muted),
                  ),
                ],
                const SizedBox(height: 18),
                Row(
                  crossAxisAlignment: CrossAxisAlignment.end,
                  children: <Widget>[
                    Text(
                      _displayNumber(total),
                      style: const TextStyle(
                        color: MobilePalette.ink,
                        fontSize: 43,
                        fontWeight: FontWeight.w900,
                      ),
                    ),
                    Padding(
                      padding: const EdgeInsets.only(bottom: 8, left: 5),
                      child: Text(
                        '/ ${_displayNumber(full)} 分',
                        style: const TextStyle(color: MobilePalette.muted),
                      ),
                    ),
                  ],
                ),
                if (rate != null) ...<Widget>[
                  const SizedBox(height: 4),
                  Text(
                    '得分率 ${rate.toStringAsFixed(1)}%',
                    style: const TextStyle(
                      color: MobilePalette.blue,
                      fontWeight: FontWeight.w800,
                    ),
                  ),
                ],
                if (!complete) ...<Widget>[
                  const SizedBox(height: 7),
                  const Text(
                    '部分科目成绩尚未录入，以上为当前已录入科目合计；总排名待成绩完整后生成。',
                    style: TextStyle(color: MobilePalette.muted, fontSize: 12),
                  ),
                ],
              ],
            ),
          ),
          const SizedBox(height: 14),
          MobileSectionCard(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                const MobileSectionTitle(title: '各学科成绩'),
                const SizedBox(height: 15),
                for (final row in rows) ...<Widget>[
                  _SubjectScoreLine(row: row),
                  const SizedBox(height: 13),
                ],
              ],
            ),
          ),
          const SizedBox(height: 14),
          Row(
            children: <Widget>[
              Expanded(
                child: _ExamRankCard(
                  title: '班级总排名',
                  rank: complete ? first['examClassRank'] : null,
                  total: complete ? first['examClassRankTotal'] : null,
                  icon: Icons.groups_rounded,
                ),
              ),
              const SizedBox(width: 12),
              Expanded(
                child: _ExamRankCard(
                  title: '年级总排名',
                  rank: complete ? first['examGradeRank'] : null,
                  total: complete ? first['examGradeRankTotal'] : null,
                  icon: Icons.school_rounded,
                ),
              ),
            ],
          ),
          if (trend.length >= 2) ...<Widget>[
            const SizedBox(height: 14),
            MobileSectionCard(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  const MobileSectionTitle(title: '近几次考试趋势'),
                  const SizedBox(height: 15),
                  SizedBox(
                    height: 190,
                    child: LineChart(
                      LineChartData(
                        minY: 0,
                        maxY: 100,
                        minX: 0,
                        maxX: (trend.length - 1).toDouble(),
                        borderData: FlBorderData(show: false),
                        gridData: FlGridData(
                          drawVerticalLine: false,
                          horizontalInterval: 25,
                          getDrawingHorizontalLine: (_) => const FlLine(
                            color: MobilePalette.border,
                            strokeWidth: 1,
                          ),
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
                              interval: 25,
                              reservedSize: 34,
                              getTitlesWidget: (value, _) => Text(
                                '${value.toInt()}%',
                                style: const TextStyle(
                                  fontSize: 10,
                                  color: MobilePalette.muted,
                                ),
                              ),
                            ),
                          ),
                          bottomTitles: AxisTitles(
                            sideTitles: SideTitles(
                              showTitles: true,
                              interval: 1,
                              reservedSize: 26,
                              getTitlesWidget: (value, meta) {
                                final index = value.toInt();
                                if (index < 0 || index >= trend.length) {
                                  return const SizedBox.shrink();
                                }
                                return SideTitleWidget(
                                  meta: meta,
                                  child: Text(
                                    trend[index].name.characters
                                        .take(4)
                                        .toString(),
                                    style: const TextStyle(
                                      fontSize: 10,
                                      color: MobilePalette.muted,
                                    ),
                                  ),
                                );
                              },
                            ),
                          ),
                        ),
                        lineBarsData: <LineChartBarData>[
                          LineChartBarData(
                            spots: <FlSpot>[
                              for (var i = 0; i < trend.length; i++)
                                FlSpot(i.toDouble(), trend[i].rate),
                            ],
                            color: MobilePalette.blue,
                            barWidth: 3,
                            isCurved: true,
                            dotData: const FlDotData(show: true),
                            belowBarData: BarAreaData(
                              show: true,
                              color: MobilePalette.blue.withValues(alpha: 0.08),
                            ),
                          ),
                        ],
                      ),
                    ),
                  ),
                ],
              ),
            ),
          ],
          if (subjectRates.isNotEmpty) ...<Widget>[
            const SizedBox(height: 14),
            MobileSectionCard(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  const MobileSectionTitle(title: '学习提示'),
                  const SizedBox(height: 9),
                  Text(
                    subjectRates.first.rate < 60
                        ? '${subjectRates.first.name}本次得分率较低，建议优先整理错题并复习对应知识点。'
                        : '本次各科得分较稳定，可结合错题继续巩固薄弱知识点。',
                    style: const TextStyle(
                      color: MobilePalette.muted,
                      height: 1.5,
                    ),
                  ),
                ],
              ),
            ),
          ],
        ],
      ),
    );
  }

  static List<({String name, double rate, DateTime? date, int id})>
  _recentExamTrend(List<Map<String, dynamic>> scores) {
    final groups = <int, List<Map<String, dynamic>>>{};
    for (final row in scores) {
      final id = jsonAsIntOrNull(row['examId']);
      if (id != null) {
        groups.putIfAbsent(id, () => <Map<String, dynamic>>[]).add(row);
      }
    }
    final points = <({String name, double rate, DateTime? date, int id})>[];
    for (final entry in groups.entries) {
      final first = entry.value.first;
      if (first['examComplete'] == false) continue;
      final total =
          _number(first['examTotalScore']) ?? _sum(entry.value, 'score');
      final full =
          _number(first['examTotalFullScore']) ??
          _sum(entry.value, 'fullScore');
      if (total == null || full == null || full <= 0) continue;
      points.add((
        id: entry.key,
        name: first['examName']?.toString() ?? '考试',
        date: parseServerDateTime(first['examStartDate']),
        rate: (total / full * 100).clamp(0.0, 100.0),
      ));
    }
    points.sort((a, b) {
      final dateOrder = (a.date ?? DateTime(1970)).compareTo(
        b.date ?? DateTime(1970),
      );
      return dateOrder != 0 ? dateOrder : a.id.compareTo(b.id);
    });
    return points.length > 4 ? points.sublist(points.length - 4) : points;
  }
}

class _SubjectScoreLine extends StatelessWidget {
  const _SubjectScoreLine({required this.row});
  final Map<String, dynamic> row;

  @override
  Widget build(BuildContext context) {
    final score = ExamReportScreen._number(row['score']);
    final full = ExamReportScreen._number(row['fullScore']);
    final rate = score == null || full == null || full <= 0
        ? 0.0
        : (score / full).clamp(0.0, 1.0);
    return InkWell(
      onTap: () => showModalBottomSheet<void>(
        context: context,
        showDragHandle: true,
        builder: (_) => SafeArea(
          child: Padding(
            padding: const EdgeInsets.fromLTRB(22, 0, 22, 28),
            child: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                Text(
                  row['subjectName']?.toString() ?? '学科',
                  style: Theme.of(context).textTheme.titleLarge,
                ),
                const SizedBox(height: 12),
                Text(
                  '分数：${ExamReportScreen._displayNumber(score)} / ${ExamReportScreen._displayNumber(full)}',
                ),
                const SizedBox(height: 7),
                Text(
                  '班级排名：${row['classRank'] ?? '-'} / ${row['classRankTotal'] ?? '-'}',
                ),
                const SizedBox(height: 7),
                Text(
                  '年级排名：${row['gradeRank'] ?? '-'} / ${row['gradeRankTotal'] ?? '-'}',
                ),
              ],
            ),
          ),
        ),
      ),
      child: Row(
        children: <Widget>[
          SizedBox(
            width: 58,
            child: Text(
              row['subjectName']?.toString() ?? '学科',
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: const TextStyle(fontWeight: FontWeight.w700),
            ),
          ),
          const SizedBox(width: 8),
          Expanded(
            child: LinearProgressIndicator(
              value: rate,
              minHeight: 10,
              borderRadius: BorderRadius.circular(8),
              backgroundColor: MobilePalette.sky,
              color: MobilePalette.blue,
            ),
          ),
          const SizedBox(width: 9),
          SizedBox(
            width: 70,
            child: Text(
              row['absent'] == true
                  ? '缺考'
                  : '${ExamReportScreen._displayNumber(score)}/${ExamReportScreen._displayNumber(full)}',
              textAlign: TextAlign.end,
              style: const TextStyle(fontWeight: FontWeight.w700),
            ),
          ),
        ],
      ),
    );
  }
}

class _ExamRankCard extends StatelessWidget {
  const _ExamRankCard({
    required this.title,
    required this.rank,
    required this.total,
    required this.icon,
  });
  final String title;
  final dynamic rank;
  final dynamic total;
  final IconData icon;

  @override
  Widget build(BuildContext context) => MobileSectionCard(
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Row(
          children: <Widget>[
            Icon(icon, color: MobilePalette.blue, size: 20),
            const SizedBox(width: 6),
            Expanded(
              child: Text(
                title,
                style: const TextStyle(fontWeight: FontWeight.w700),
              ),
            ),
          ],
        ),
        const SizedBox(height: 12),
        Text(
          '${rank ?? '—'} / ${total ?? '—'}',
          style: const TextStyle(
            color: MobilePalette.ink,
            fontSize: 21,
            fontWeight: FontWeight.w900,
          ),
        ),
      ],
    ),
  );
}
