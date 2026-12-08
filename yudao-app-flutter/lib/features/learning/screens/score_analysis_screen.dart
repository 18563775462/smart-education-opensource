import 'package:fl_chart/fl_chart.dart';
import 'package:flutter/material.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_workspace_widgets.dart';
import 'package:yudao_smart_education_app/core/services/mobile_portal_service.dart';
import 'package:yudao_smart_education_app/core/services/report_export_service.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_dashboard_widgets.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_feedback.dart';
import 'package:yudao_smart_education_app/features/learning/screens/exam_report_screen.dart';
import 'package:yudao_smart_education_app/core/utils/json_safe.dart';

class ScoreAnalysisScreen extends StatefulWidget {
  const ScoreAnalysisScreen({super.key, this.childId});
  final int? childId;
  @override
  State<ScoreAnalysisScreen> createState() => _ScoreAnalysisScreenState();
}

class _ScoreAnalysisScreenState extends State<ScoreAnalysisScreen> {
  final _service = MobilePortalService();
  late Future<(List<Map<String, dynamic>>, Map<String, dynamic>)> _future;
  @override
  void initState() {
    super.initState();
    _load();
  }

  void _load() {
    _future = (() async => (
      await _service.scores(childId: widget.childId),
      await _service.analysis(childId: widget.childId),
    ))();
  }

  Future<void> _export(
    List<Map<String, dynamic>> scores,
    Map<String, dynamic> analysis,
  ) async {
    final opened = await ReportExportService.exportScoreReport(
      scores: scores,
      analysis: analysis,
    );
    if (!mounted) return;
    if (!opened) {
      MobileFeedback.showSnackBar(
        context,
        const SnackBar(content: Text('当前设备无法打开报告，请在桌面端查看')),
      );
    }
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    backgroundColor: MobilePalette.canvasOf(context),
    appBar: AppBar(title: const Text('成绩与学情')),
    body: FutureBuilder<(List<Map<String, dynamic>>, Map<String, dynamic>)>(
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
        final scores = snapshot.data?.$1 ?? const <Map<String, dynamic>>[];
        final analysis = snapshot.data?.$2 ?? const <String, dynamic>{};
        final subjects = analysis['subjects'] is List
            ? analysis['subjects'] as List
            : const <dynamic>[];
        final overview = analysis['overview'] is Map
            ? Map<String, dynamic>.from(analysis['overview'] as Map)
            : const <String, dynamic>{};
        final trends = analysis['trends'] is List
            ? analysis['trends'] as List
            : const <dynamic>[];
        return RefreshIndicator(
          onRefresh: () async {
            setState(_load);
            await _future;
          },
          child: ListView(
            physics: const AlwaysScrollableScrollPhysics(),
            padding: const EdgeInsets.fromLTRB(16, 16, 16, 24),
            children: <Widget>[
              Align(
                alignment: Alignment.centerRight,
                child: TextButton.icon(
                  onPressed: () => _export(scores, analysis),
                  icon: const Icon(Icons.file_download_outlined, size: 18),
                  label: const Text('导出成绩单'),
                ),
              ),
              if (overview.isNotEmpty) ...<Widget>[
                _OverviewCard(overview: overview),
                const SizedBox(height: 14),
              ],
              if (subjects.isNotEmpty) ...<Widget>[
                MobileSectionCard(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: <Widget>[
                      const MobileSectionTitle(title: '各科表现'),
                      const SizedBox(height: 12),
                      SizedBox(
                        height: 200,
                        child: BarChart(
                          BarChartData(
                            maxY: 100,
                            borderData: FlBorderData(show: false),
                            gridData: FlGridData(
                              drawVerticalLine: false,
                              horizontalInterval: 20,
                              getDrawingHorizontalLine: (_) => const FlLine(
                                color: MobilePalette.border,
                                strokeWidth: 1,
                              ),
                            ),
                            titlesData: FlTitlesData(
                              leftTitles: AxisTitles(
                                sideTitles: SideTitles(
                                  showTitles: true,
                                  reservedSize: 34,
                                  getTitlesWidget: (value, meta) => Text(
                                    '${value.toInt()}%',
                                    style: const TextStyle(
                                      color: MobilePalette.muted,
                                      fontSize: 10,
                                    ),
                                  ),
                                ),
                              ),
                              rightTitles: const AxisTitles(
                                sideTitles: SideTitles(showTitles: false),
                              ),
                              topTitles: const AxisTitles(
                                sideTitles: SideTitles(showTitles: false),
                              ),
                              bottomTitles: AxisTitles(
                                sideTitles: SideTitles(
                                  showTitles: true,
                                  reservedSize: 28,
                                  getTitlesWidget: (value, meta) {
                                    final index = value.toInt();
                                    if (index < 0 || index >= subjects.length) {
                                      return const SizedBox.shrink();
                                    }
                                    final name =
                                        jsonAsMap(subjects[index])['subjectName']
                                            ?.toString() ??
                                        '学科';
                                    return SideTitleWidget(
                                      meta: meta,
                                      child: Text(
                                        name.length > 4
                                            ? name.substring(0, 4)
                                            : name,
                                        style: const TextStyle(
                                          color: MobilePalette.muted,
                                          fontSize: 11,
                                        ),
                                      ),
                                    );
                                  },
                                ),
                              ),
                            ),
                            barGroups: <BarChartGroupData>[
                              for (var i = 0; i < subjects.length; i++)
                                BarChartGroupData(
                                  x: i,
                                  barRods: <BarChartRodData>[
                                    BarChartRodData(
                                      toY:
                                          (jsonAsMap(subjects[i])['averageRate']
                                                  as num?)
                                              ?.toDouble() ??
                                          0,
                                      width: 18,
                                      borderRadius: BorderRadius.circular(5),
                                      color: Theme.of(
                                        context,
                                      ).colorScheme.primary,
                                    ),
                                  ],
                                ),
                            ],
                          ),
                        ),
                      ),
                    ],
                  ),
                ),
                const SizedBox(height: 14),
              ],
              if (trends.isNotEmpty) ...<Widget>[
                _TrendCard(trends: trends),
                const SizedBox(height: 18),
              ],
              Row(
                children: <Widget>[
                  const Expanded(
                    child: Text(
                      '成绩记录',
                      style: TextStyle(
                        color: MobilePalette.ink,
                        fontSize: 20,
                        fontWeight: FontWeight.w800,
                      ),
                    ),
                  ),
                  Text('${scores.length} 条'),
                ],
              ),
              const SizedBox(height: 10),
              if (scores.isEmpty)
                const Padding(
                  padding: EdgeInsets.all(40),
                  child: Center(child: Text('暂无已发布成绩')),
                ),
              for (final item in scores) ...<Widget>[
                MobileSectionCard(
                  padding: EdgeInsets.zero,
                  onTap: () => _openExamReport(item, scores),
                  child: ListTile(
                    contentPadding: const EdgeInsets.symmetric(
                      horizontal: 16,
                      vertical: 7,
                    ),
                    leading: CircleAvatar(
                      backgroundColor: MobilePalette.sky,
                      child: Text(
                        item['subjectName']
                                ?.toString()
                                .characters
                                .take(1)
                                .toString() ??
                            '科',
                      ),
                    ),
                    title: Text(
                      '${item['examName'] ?? '考试'} · ${item['subjectName'] ?? ''}',
                    ),
                    subtitle: Text(
                      '班级排名 ${item['classRank'] ?? '-'} / ${item['classRankTotal'] ?? '-'}  ·  年级排名 ${item['gradeRank'] ?? '-'} / ${item['gradeRankTotal'] ?? '-'}',
                    ),
                    trailing: InkWell(
                      onTap: () => _showScoreDetail(item),
                      child: Column(
                        mainAxisAlignment: MainAxisAlignment.center,
                        children: <Widget>[
                          Text(
                            item['absent'] == true
                                ? '缺考'
                                : '${item['score'] ?? '-'}',
                            style: Theme.of(context).textTheme.titleLarge,
                          ),
                          const Text(
                            '单科详情',
                            style: TextStyle(
                              fontSize: 10,
                              color: MobilePalette.blue,
                            ),
                          ),
                        ],
                      ),
                    ),
                  ),
                ),
                const SizedBox(height: 12),
              ],
            ],
          ),
        );
      },
    ),
  );

  Future<void> _showScoreDetail(Map<String, dynamic> item) =>
      showModalBottomSheet<void>(
        context: context,
        isScrollControlled: true,
        backgroundColor: Colors.transparent,
        builder: (_) => _ScoreDetailSheet(item: item),
      );

  Future<void> _openExamReport(
    Map<String, dynamic> item,
    List<Map<String, dynamic>> scores,
  ) async {
    final examId = jsonAsIntOrNull(item['examId']);
    if (examId == null) return _showScoreDetail(item);
    await Navigator.of(context).push<void>(
      MaterialPageRoute<void>(
        builder: (_) => ExamReportScreen(examId: examId, scores: scores),
      ),
    );
  }
}

class _OverviewCard extends StatelessWidget {
  const _OverviewCard({required this.overview});

  final Map<String, dynamic> overview;

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.fromLTRB(18, 20, 18, 18),
    decoration: BoxDecoration(
      gradient: const LinearGradient(
        begin: Alignment.topLeft,
        end: Alignment.bottomRight,
        colors: <Color>[Color(0xFF1769F6), Color(0xFF4B8CF7)],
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
                '学习概览',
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
                color: Colors.white.withValues(alpha: 0.16),
                borderRadius: BorderRadius.circular(20),
              ),
              child: Text(
                '${overview['examCount'] ?? 0} 场考试',
                style: const TextStyle(color: Colors.white, fontSize: 12),
              ),
            ),
          ],
        ),
        const SizedBox(height: 20),
        Row(
          children: <Widget>[
            _OverviewMetric(
              label: '平均得分率',
              value: overview['averageRate'],
              emphasized: true,
            ),
            const _OverviewDivider(),
            _OverviewMetric(label: '及格率', value: overview['passRate']),
            const _OverviewDivider(),
            _OverviewMetric(label: '优秀率', value: overview['excellentRate']),
          ],
        ),
      ],
    ),
  );
}

class _OverviewMetric extends StatelessWidget {
  const _OverviewMetric({
    required this.label,
    required this.value,
    this.emphasized = false,
  });

  final String label;
  final dynamic value;
  final bool emphasized;

  @override
  Widget build(BuildContext context) => Expanded(
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.center,
      children: <Widget>[
        Text(
          // 数据缺失时 `_percent` 返回占位符 "—"，此时不能再拼 "%"，
          // 否则会显示成 "—%"（原先就是这样）。
          _percentWithSuffix(value),
          style: TextStyle(
            color: Colors.white,
            fontSize: emphasized ? 24 : 20,
            fontWeight: FontWeight.w900,
          ),
        ),
        const SizedBox(height: 5),
        Text(
          label,
          style: const TextStyle(color: Color(0xFFDDEBFF), fontSize: 11),
        ),
      ],
    ),
  );

  /// 带单位的百分比文案；数据缺失时只显示占位符，不拼 `%`。
  static String _percentWithSuffix(dynamic value) {
    final text = _percent(value);
    return text == '—' ? text : '$text%';
  }

  static String _percent(dynamic value) {
    final number = value is num ? value.toDouble() : double.tryParse('$value');
    if (number == null) return '—';
    return number == number.roundToDouble()
        ? number.toInt().toString()
        : number.toStringAsFixed(1);
  }
}

class _OverviewDivider extends StatelessWidget {
  const _OverviewDivider();

  @override
  Widget build(BuildContext context) => Container(
    width: 1,
    height: 38,
    color: Colors.white.withValues(alpha: 0.22),
  );
}

class _TrendCard extends StatelessWidget {
  const _TrendCard({required this.trends});

  final List<dynamic> trends;

  static const _colors = <Color>[
    MobilePalette.blue,
    MobilePalette.orange,
    MobilePalette.green,
    MobilePalette.purple,
    Color(0xFFE75E8D),
  ];

  @override
  Widget build(BuildContext context) {
    final grouped = <String, List<Map<String, dynamic>>>{};
    for (final raw in trends) {
      if (raw is! Map) continue;
      final item = Map<String, dynamic>.from(raw);
      final name = item['subjectName']?.toString() ?? '学科';
      grouped.putIfAbsent(name, () => <Map<String, dynamic>>[]).add(item);
    }
    if (grouped.isEmpty) return const SizedBox.shrink();
    final maxPoints = grouped.values.fold<int>(
      1,
      (current, items) => items.length > current ? items.length : current,
    );
    final entries = grouped.entries.toList();
    return MobileSectionCard(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          const MobileSectionTitle(title: '成绩趋势'),
          const SizedBox(height: 9),
          Wrap(
            spacing: 14,
            runSpacing: 6,
            children: <Widget>[
              for (var i = 0; i < entries.length; i++)
                Row(
                  mainAxisSize: MainAxisSize.min,
                  children: <Widget>[
                    Container(
                      width: 8,
                      height: 8,
                      decoration: BoxDecoration(
                        color: _colors[i % _colors.length],
                        shape: BoxShape.circle,
                      ),
                    ),
                    const SizedBox(width: 5),
                    Text(
                      entries[i].key,
                      style: const TextStyle(
                        color: MobilePalette.muted,
                        fontSize: 12,
                      ),
                    ),
                  ],
                ),
            ],
          ),
          const SizedBox(height: 12),
          SizedBox(
            height: 190,
            child: LineChart(
              LineChartData(
                minY: 0,
                maxY: 100,
                minX: 0,
                maxX: (maxPoints - 1).toDouble().clamp(1, double.infinity),
                borderData: FlBorderData(show: false),
                gridData: FlGridData(
                  drawVerticalLine: false,
                  horizontalInterval: 20,
                  getDrawingHorizontalLine: (_) =>
                      const FlLine(color: MobilePalette.border, strokeWidth: 1),
                ),
                titlesData: FlTitlesData(
                  rightTitles: const AxisTitles(
                    sideTitles: SideTitles(showTitles: false),
                  ),
                  topTitles: const AxisTitles(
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
                      reservedSize: 26,
                      getTitlesWidget: (value, meta) => SideTitleWidget(
                        meta: meta,
                        child: Text(
                          '第${value.toInt() + 1}次',
                          style: const TextStyle(
                            color: MobilePalette.muted,
                            fontSize: 10,
                          ),
                        ),
                      ),
                    ),
                  ),
                ),
                lineTouchData: LineTouchData(
                  touchTooltipData: LineTouchTooltipData(
                    getTooltipItems: (spots) => spots
                        .map(
                          (spot) => LineTooltipItem(
                            '${entries[spot.barIndex].key} ${spot.y.toStringAsFixed(1)}%',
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
                  for (var i = 0; i < entries.length; i++)
                    LineChartBarData(
                      spots: <FlSpot>[
                        for (var j = 0; j < entries[i].value.length; j++)
                          FlSpot(
                            j.toDouble(),
                            _rate(entries[i].value[j]['averageRate']),
                          ),
                      ],
                      color: _colors[i % _colors.length],
                      barWidth: 3,
                      isCurved: true,
                      dotData: FlDotData(
                        getDotPainter: (_, _, _, _) => FlDotCirclePainter(
                          radius: 4,
                          color: Colors.white,
                          strokeWidth: 2.5,
                          strokeColor: _colors[i % _colors.length],
                        ),
                      ),
                      belowBarData: BarAreaData(
                        show: true,
                        color: _colors[i % _colors.length].withValues(
                          alpha: 0.06,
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

  static double _rate(dynamic value) {
    final number = value is num ? value.toDouble() : double.tryParse('$value');
    return (number ?? 0).clamp(0, 100);
  }
}

class _ScoreDetailSheet extends StatelessWidget {
  const _ScoreDetailSheet({required this.item});

  final Map<String, dynamic> item;

  @override
  Widget build(BuildContext context) {
    final score = jsonAsDoubleOrNull(item['score']);
    final fullScore = jsonAsDoubleOrNull(item['fullScore']);
    final rate = score == null || fullScore == null || fullScore <= 0
        ? null
        : score / fullScore * 100;
    final absent = item['absent'] == true;
    return Container(
      padding: EdgeInsets.fromLTRB(
        20,
        10,
        20,
        MediaQuery.paddingOf(context).bottom + 24,
      ),
      decoration: const BoxDecoration(
        color: MobilePalette.canvas,
        borderRadius: BorderRadius.vertical(top: Radius.circular(28)),
      ),
      child: SafeArea(
        top: false,
        child: SingleChildScrollView(
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: <Widget>[
              Container(
                width: 42,
                height: 5,
                decoration: BoxDecoration(
                  color: MobilePalette.border,
                  borderRadius: BorderRadius.circular(3),
                ),
              ),
              const SizedBox(height: 22),
              Text(
                item['examName']?.toString().trim().isNotEmpty == true
                    ? item['examName'].toString()
                    : '考试成绩',
                textAlign: TextAlign.center,
                style: const TextStyle(
                  color: MobilePalette.ink,
                  fontSize: 20,
                  fontWeight: FontWeight.w900,
                ),
              ),
              const SizedBox(height: 7),
              Text(
                item['subjectName']?.toString().trim().isNotEmpty == true
                    ? item['subjectName'].toString()
                    : '学科',
                style: const TextStyle(color: MobilePalette.muted),
              ),
              const SizedBox(height: 20),
              Container(
                width: double.infinity,
                padding: const EdgeInsets.symmetric(vertical: 24),
                decoration: BoxDecoration(
                  gradient: const LinearGradient(
                    colors: <Color>[Color(0xFF2E73E8), Color(0xFF639DFA)],
                  ),
                  borderRadius: BorderRadius.circular(22),
                  boxShadow: const <BoxShadow>[
                    BoxShadow(
                      color: Color(0x332E73E8),
                      blurRadius: 18,
                      offset: Offset(0, 8),
                    ),
                  ],
                ),
                child: Column(
                  children: <Widget>[
                    Text(
                      absent ? '缺考' : _numberText(score),
                      style: const TextStyle(
                        color: Colors.white,
                        fontSize: 46,
                        fontWeight: FontWeight.w900,
                      ),
                    ),
                    const SizedBox(height: 3),
                    Text(
                      fullScore == null
                          ? '本次得分'
                          : '满分 ${_numberText(fullScore)}',
                      style: const TextStyle(color: Color(0xFFDDEBFF)),
                    ),
                    if (rate != null && !absent) ...<Widget>[
                      const SizedBox(height: 14),
                      Padding(
                        padding: const EdgeInsets.symmetric(horizontal: 28),
                        child: ClipRRect(
                          borderRadius: BorderRadius.circular(8),
                          child: LinearProgressIndicator(
                            value: (rate / 100).clamp(0, 1),
                            minHeight: 8,
                            backgroundColor: Colors.white24,
                            valueColor: const AlwaysStoppedAnimation<Color>(
                              Colors.white,
                            ),
                          ),
                        ),
                      ),
                      const SizedBox(height: 8),
                      Text(
                        '得分率 ${rate.toStringAsFixed(1)}%',
                        style: const TextStyle(
                          color: Colors.white,
                          fontWeight: FontWeight.w700,
                        ),
                      ),
                    ],
                  ],
                ),
              ),
              const SizedBox(height: 14),
              Row(
                children: <Widget>[
                  Expanded(
                    child: _RankCard(
                      label: '班级排名',
                      rank: item['classRank'],
                      total: item['classRankTotal'],
                      icon: Icons.groups_rounded,
                    ),
                  ),
                  const SizedBox(width: 12),
                  Expanded(
                    child: _RankCard(
                      label: '年级排名',
                      rank: item['gradeRank'],
                      total: item['gradeRankTotal'],
                      icon: Icons.school_rounded,
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 18),
              SizedBox(
                width: double.infinity,
                child: FilledButton(
                  onPressed: () => Navigator.pop(context),
                  child: const Text('知道了'),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  static String _numberText(num? value) {
    if (value == null) return '—';
    final number = value.toDouble();
    return number == number.roundToDouble()
        ? number.toInt().toString()
        : number.toStringAsFixed(1);
  }
}

class _RankCard extends StatelessWidget {
  const _RankCard({
    required this.label,
    required this.rank,
    required this.total,
    required this.icon,
  });

  final String label;
  final dynamic rank;
  final dynamic total;
  final IconData icon;

  @override
  Widget build(BuildContext context) => MobileSectionCard(
    child: Column(
      children: <Widget>[
        Icon(icon, color: MobilePalette.blue),
        const SizedBox(height: 9),
        Text(
          rank == null ? '暂无' : '第 $rank 名',
          style: const TextStyle(
            color: MobilePalette.ink,
            fontSize: 18,
            fontWeight: FontWeight.w900,
          ),
        ),
        const SizedBox(height: 4),
        Text(
          total == null ? label : '$label · 共 $total 人',
          textAlign: TextAlign.center,
          style: const TextStyle(color: MobilePalette.muted, fontSize: 12),
        ),
      ],
    ),
  );
}
