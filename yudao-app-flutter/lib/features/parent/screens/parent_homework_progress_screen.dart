import 'package:yudao_smart_education_app/core/widgets/mobile_workspace_widgets.dart';
import 'package:flutter/material.dart';
import 'package:intl/intl.dart';
import 'package:yudao_smart_education_app/core/services/mobile_portal_service.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_dashboard_widgets.dart';
import 'package:yudao_smart_education_app/features/homework/screens/homework_list_screen.dart';
import 'package:yudao_smart_education_app/utils/server_date_time.dart';
import 'package:yudao_smart_education_app/core/utils/json_safe.dart';

class ParentHomeworkProgressScreen extends StatefulWidget {
  const ParentHomeworkProgressScreen({
    required this.childId,
    super.key,
    this.service,
  });

  final int childId;
  final MobilePortalService? service;

  @override
  State<ParentHomeworkProgressScreen> createState() =>
      _ParentHomeworkProgressScreenState();
}

class _ParentHomeworkProgressScreenState
    extends State<ParentHomeworkProgressScreen> {
  late final MobilePortalService _service;
  late Future<List<Map<String, dynamic>>> _future;
  late DateTime _month;
  late DateTime _selectedDay;

  @override
  void initState() {
    super.initState();
    _service = widget.service ?? MobilePortalService();
    final now = DateTime.now();
    _month = DateTime(now.year, now.month);
    _selectedDay = DateTime(now.year, now.month, now.day);
    _load();
  }

  void _load() {
    _future = _service.homeworks(childId: widget.childId);
  }

  void _shiftMonth(int offset) {
    setState(() {
      _month = DateTime(_month.year, _month.month + offset);
      _selectedDay = _month;
    });
  }

  List<Map<String, dynamic>> _forDay(
    List<Map<String, dynamic>> items,
    DateTime day,
  ) => items
      .where((item) {
        final deadline = parseServerDateTime(item['deadline']);
        return deadline != null && DateUtils.isSameDay(deadline, day);
      })
      .toList(growable: false);

  Color _statusColor(Map<String, dynamic> item) {
    final submission = item['submission'];
    if (submission is! Map) return MobilePalette.orange;
    return jsonAsIntOrNull(submission['status']) == 2
        ? MobilePalette.blue
        : MobilePalette.green;
  }

  Future<void> _openHomework(Map<String, dynamic> item) async {
    await Navigator.of(context).push<void>(
      MaterialPageRoute<void>(
        builder: (_) => HomeworkDetailScreen(item: item, readOnly: true),
      ),
    );
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    backgroundColor: MobilePalette.canvasOf(context),
    appBar: AppBar(
      title: const Text('作业进度'),
      backgroundColor: MobilePalette.canvasOf(context),
      surfaceTintColor: Colors.transparent,
    ),
    body: FutureBuilder<List<Map<String, dynamic>>>(
      future: _future,
      builder: (context, snapshot) {
        if (snapshot.connectionState != ConnectionState.done) {
          return const Center(child: CircularProgressIndicator());
        }
        if (snapshot.hasError) {
          return Center(
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: <Widget>[
                const Text('作业进度加载失败'),
                TextButton(
                  onPressed: () => setState(_load),
                  child: const Text('重试'),
                ),
              ],
            ),
          );
        }
        final items = snapshot.data ?? const <Map<String, dynamic>>[];
        final monthlyItems = items
            .where((item) {
              final deadline = parseServerDateTime(item['deadline']);
              return deadline != null &&
                  deadline.year == _month.year &&
                  deadline.month == _month.month;
            })
            .toList(growable: false);
        final submitted = monthlyItems
            .where((item) => item['submission'] is Map)
            .length;
        final gradedCount = monthlyItems.where((item) {
          final submission = item['submission'];
          return submission is Map &&
              jsonAsIntOrNull(submission['status']) == 2;
        }).length;
        final selectedItems = _forDay(items, _selectedDay);
        final graded = items
            .where((item) {
              final submission = item['submission'];
              return submission is Map &&
                  jsonAsIntOrNull(submission['status']) == 2 &&
                  (submission['teacherComment']?.toString() ?? '').isNotEmpty;
            })
            .toList(growable: false);
        graded.sort((a, b) {
          final aTime = parseServerDateTime(a['deadline']);
          final bTime = parseServerDateTime(b['deadline']);
          return (bTime ?? DateTime(1970)).compareTo(aTime ?? DateTime(1970));
        });
        return RefreshIndicator(
          onRefresh: () async {
            setState(_load);
            await _future;
          },
          child: ListView(
            physics: const AlwaysScrollableScrollPhysics(),
            padding: const EdgeInsets.fromLTRB(20, 12, 20, 28),
            children: <Widget>[
              _HomeworkProgressSummary(
                total: monthlyItems.length,
                submitted: submitted,
                graded: gradedCount,
              ),
              const SizedBox(height: 14),
              MobileSectionCard(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    Row(
                      children: <Widget>[
                        Expanded(
                          child: Text(
                            DateFormat('yyyy年M月').format(_month),
                            style: const TextStyle(
                              color: MobilePalette.ink,
                              fontSize: 19,
                              fontWeight: FontWeight.w800,
                            ),
                          ),
                        ),
                        IconButton(
                          tooltip: '上个月',
                          onPressed: () => _shiftMonth(-1),
                          icon: const Icon(Icons.chevron_left_rounded),
                        ),
                        IconButton(
                          tooltip: '下个月',
                          onPressed: () => _shiftMonth(1),
                          icon: const Icon(Icons.chevron_right_rounded),
                        ),
                      ],
                    ),
                    const SizedBox(height: 10),
                    Row(
                      children: <Widget>[
                        for (final day in <String>[
                          '一',
                          '二',
                          '三',
                          '四',
                          '五',
                          '六',
                          '日',
                        ])
                          Expanded(
                            child: Center(
                              child: Text(
                                day,
                                style: const TextStyle(
                                  color: MobilePalette.muted,
                                ),
                              ),
                            ),
                          ),
                      ],
                    ),
                    const SizedBox(height: 6),
                    _calendar(items),
                    const SizedBox(height: 12),
                    const Wrap(
                      spacing: 15,
                      runSpacing: 7,
                      children: <Widget>[
                        _Legend(color: MobilePalette.green, label: '已提交'),
                        _Legend(color: MobilePalette.blue, label: '已批改'),
                        _Legend(color: MobilePalette.orange, label: '待完成'),
                      ],
                    ),
                  ],
                ),
              ),
              const SizedBox(height: 14),
              MobileSectionCard(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    MobileSectionTitle(
                      title:
                          '${DateFormat('M月d日').format(_selectedDay)} · 作业情况',
                      actionLabel: '${selectedItems.length} 份',
                    ),
                    const SizedBox(height: 10),
                    if (selectedItems.isEmpty)
                      const Padding(
                        padding: EdgeInsets.symmetric(vertical: 12),
                        child: Text(
                          '当天没有截止作业',
                          style: TextStyle(color: MobilePalette.muted),
                        ),
                      )
                    else
                      for (final item in selectedItems)
                        ListTile(
                          contentPadding: EdgeInsets.zero,
                          leading: CircleAvatar(
                            backgroundColor: _statusColor(
                              item,
                            ).withValues(alpha: 0.12),
                            child: Icon(
                              Icons.assignment_rounded,
                              color: _statusColor(item),
                            ),
                          ),
                          title: Text(item['title']?.toString() ?? '作业'),
                          subtitle: Text(
                            '${item['subjectName'] ?? '学科'} · 截止 ${DateFormat('HH:mm').format(parseServerDateTime(item['deadline']) ?? _selectedDay)}',
                          ),
                          trailing: const Icon(Icons.chevron_right_rounded),
                          onTap: () => _openHomework(item),
                        ),
                  ],
                ),
              ),
              const SizedBox(height: 14),
              MobileSectionCard(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    const MobileSectionTitle(title: '本月完成情况'),
                    const SizedBox(height: 10),
                    LinearProgressIndicator(
                      value: monthlyItems.isEmpty
                          ? 0
                          : submitted / monthlyItems.length,
                      minHeight: 8,
                      borderRadius: BorderRadius.circular(8),
                      backgroundColor: MobilePalette.sky,
                      color: MobilePalette.green,
                    ),
                    const SizedBox(height: 8),
                    Text('已提交 $submitted / ${monthlyItems.length} 份'),
                  ],
                ),
              ),
              if (graded.isNotEmpty) ...<Widget>[
                const SizedBox(height: 14),
                MobileSectionCard(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: <Widget>[
                      const MobileSectionTitle(title: '最近教师反馈'),
                      const SizedBox(height: 10),
                      Text(
                        graded.first['title']?.toString() ?? '已批改作业',
                        style: const TextStyle(fontWeight: FontWeight.w700),
                      ),
                      const SizedBox(height: 6),
                      Text(
                        jsonAsMap(graded.first['submission'])['teacherComment']
                            .toString(),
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
      },
    ),
  );

  Widget _calendar(List<Map<String, dynamic>> items) {
    final first = DateTime(_month.year, _month.month);
    final leading = first.weekday - 1;
    final dayCount = DateTime(_month.year, _month.month + 1, 0).day;
    final cellCount = ((leading + dayCount + 6) ~/ 7) * 7;
    return GridView.builder(
      shrinkWrap: true,
      physics: const NeverScrollableScrollPhysics(),
      itemCount: cellCount,
      gridDelegate: const SliverGridDelegateWithFixedCrossAxisCount(
        crossAxisCount: 7,
        childAspectRatio: 0.90,
      ),
      itemBuilder: (context, index) {
        final day = DateTime(_month.year, _month.month, index - leading + 1);
        final inMonth = day.month == _month.month;
        final selected = DateUtils.isSameDay(day, _selectedDay);
        final dayItems = _forDay(items, day);
        final colors = dayItems.map(_statusColor).toSet().take(3).toList();
        return Semantics(
          label:
              '${DateFormat('yyyy-MM-dd').format(day)}，${dayItems.length}份作业',
          button: true,
          child: InkWell(
            onTap: inMonth ? () => setState(() => _selectedDay = day) : null,
            borderRadius: BorderRadius.circular(12),
            child: Container(
              margin: const EdgeInsets.all(2),
              decoration: BoxDecoration(
                color: selected ? MobilePalette.blue : null,
                borderRadius: BorderRadius.circular(12),
              ),
              child: Column(
                mainAxisAlignment: MainAxisAlignment.center,
                children: <Widget>[
                  Text(
                    '${day.day}',
                    style: TextStyle(
                      color: selected
                          ? Colors.white
                          : inMonth
                          ? MobilePalette.ink
                          : MobilePalette.muted.withValues(alpha: 0.55),
                      fontWeight: selected ? FontWeight.w800 : FontWeight.w500,
                    ),
                  ),
                  const SizedBox(height: 3),
                  Row(
                    mainAxisAlignment: MainAxisAlignment.center,
                    children: <Widget>[
                      for (final color in colors)
                        Container(
                          width: 5,
                          height: 5,
                          margin: const EdgeInsets.symmetric(horizontal: 1),
                          decoration: BoxDecoration(
                            color: selected ? Colors.white : color,
                            shape: BoxShape.circle,
                          ),
                        ),
                    ],
                  ),
                ],
              ),
            ),
          ),
        );
      },
    );
  }
}

class _HomeworkProgressSummary extends StatelessWidget {
  const _HomeworkProgressSummary({
    required this.total,
    required this.submitted,
    required this.graded,
  });

  final int total;
  final int submitted;
  final int graded;

  @override
  Widget build(BuildContext context) => Column(
    crossAxisAlignment: CrossAxisAlignment.start,
    children: [
      const Text(
        '本月作业完成情况',
        style: TextStyle(
          color: MobilePalette.ink,
          fontSize: 22,
          fontWeight: FontWeight.w800,
        ),
      ),
      const SizedBox(height: 6),
      const Text(
        '按截止日期查看安排，及时了解教师反馈。',
        style: TextStyle(color: MobilePalette.muted, fontSize: 13),
      ),
      const SizedBox(height: 16),
      WorkspaceMetrics(
        items: [
          ('本月', '$total'),
          ('已提交', '$submitted'),
          ('待完成', '${(total - submitted).clamp(0, total)}'),
          ('已批改', '$graded'),
        ],
      ),
    ],
  );
}

class _Legend extends StatelessWidget {
  const _Legend({required this.color, required this.label});
  final Color color;
  final String label;

  @override
  Widget build(BuildContext context) => Row(
    mainAxisSize: MainAxisSize.min,
    children: <Widget>[
      Container(
        width: 8,
        height: 8,
        decoration: BoxDecoration(color: color, shape: BoxShape.circle),
      ),
      const SizedBox(width: 5),
      Text(
        label,
        style: const TextStyle(color: MobilePalette.muted, fontSize: 12),
      ),
    ],
  );
}
