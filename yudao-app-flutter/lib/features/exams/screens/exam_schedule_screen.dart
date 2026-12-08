import 'package:flutter/material.dart';
import 'package:intl/intl.dart';
import 'package:yudao_smart_education_app/core/services/mobile_portal_service.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_dashboard_widgets.dart';
import 'package:yudao_smart_education_app/utils/server_date_time.dart';

class ExamScheduleScreen extends StatefulWidget {
  const ExamScheduleScreen({super.key, this.childId, this.service});

  final int? childId;
  final MobilePortalService? service;

  @override
  State<ExamScheduleScreen> createState() => _ExamScheduleScreenState();
}

class _ExamScheduleScreenState extends State<ExamScheduleScreen> {
  late final MobilePortalService _service;
  late Future<List<Map<String, dynamic>>> _future;
  int _filter = 0;

  @override
  void initState() {
    super.initState();
    _service = widget.service ?? MobilePortalService();
    _load();
  }

  void _load() {
    _future = _service.exams(childId: widget.childId);
  }

  Future<void> _refresh() async {
    setState(_load);
    await _future;
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    backgroundColor: MobilePalette.canvasOf(context),
    appBar: AppBar(title: const Text('考试安排')),
    body: FutureBuilder<List<Map<String, dynamic>>>(
      future: _future,
      builder: (context, snapshot) {
        if (snapshot.connectionState != ConnectionState.done) {
          return const Center(child: CircularProgressIndicator());
        }
        if (snapshot.hasError) {
          return _ExamError(error: snapshot.error, onRetry: _refresh);
        }
        final exams = snapshot.data ?? const <Map<String, dynamic>>[];
        final filtered = exams.where(_matchesFilter).toList(growable: false);
        return RefreshIndicator(
          onRefresh: _refresh,
          child: ListView(
            physics: const AlwaysScrollableScrollPhysics(),
            padding: const EdgeInsets.fromLTRB(16, 10, 16, 28),
            children: <Widget>[
              _ExamFilters(
                selected: _filter,
                counts: <int, int>{
                  0: exams.length,
                  1: exams.where((item) => _status(item) == 1).length,
                  2: exams.where((item) => _status(item) == 2).length,
                },
                onSelected: (value) => setState(() => _filter = value),
              ),
              const SizedBox(height: 18),
              if (filtered.isEmpty)
                _ExamEmpty(text: exams.isEmpty ? '暂无已发布考试安排' : '当前分类下暂无考试')
              else
                for (
                  var index = 0;
                  index < filtered.length;
                  index++
                ) ...<Widget>[
                  _ExamCard(
                    exam: filtered[index],
                    status: _status(filtered[index]),
                    onTap: () => _showExamDetail(filtered[index]),
                  ),
                  if (index != filtered.length - 1) const SizedBox(height: 12),
                ],
            ],
          ),
        );
      },
    ),
  );

  bool _matchesFilter(Map<String, dynamic> exam) =>
      _filter == 0 || _status(exam) == _filter;

  int _status(Map<String, dynamic> exam) {
    final end = parseServerDateTime(exam['endDate']);
    if (end == null) return 1;
    final inclusiveEnd = DateTime(end.year, end.month, end.day, 23, 59, 59);
    return inclusiveEnd.isBefore(DateTime.now()) ? 2 : 1;
  }

  Future<void> _showExamDetail(Map<String, dynamic> exam) {
    final start = parseServerDateTime(exam['startDate']);
    final end = parseServerDateTime(exam['endDate']);
    final room = exam['roomName']?.toString().trim() ?? '';
    final building = exam['building']?.toString().trim() ?? '';
    final seat = exam['seatNo']?.toString().trim() ?? '';
    final status = _status(exam);
    return showModalBottomSheet<void>(
      context: context,
      showDragHandle: true,
      isScrollControlled: true,
      builder: (context) => SafeArea(
        child: Padding(
          padding: const EdgeInsets.fromLTRB(24, 0, 24, 30),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Row(
                children: <Widget>[
                  Container(
                    width: 50,
                    height: 50,
                    decoration: BoxDecoration(
                      color: MobilePalette.sky,
                      borderRadius: BorderRadius.circular(16),
                    ),
                    child: const Icon(
                      Icons.event_seat_rounded,
                      color: MobilePalette.blue,
                      size: 27,
                    ),
                  ),
                  const SizedBox(width: 14),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: <Widget>[
                        Text(
                          exam['name']?.toString() ?? '考试安排',
                          style: const TextStyle(
                            color: MobilePalette.ink,
                            fontSize: 21,
                            fontWeight: FontWeight.w900,
                          ),
                        ),
                        const SizedBox(height: 4),
                        Text(
                          status == 1 ? '待参加' : '已结束',
                          style: TextStyle(
                            color: status == 1
                                ? MobilePalette.orange
                                : MobilePalette.muted,
                            fontWeight: FontWeight.w700,
                          ),
                        ),
                      ],
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 23),
              _DetailRow(
                icon: Icons.menu_book_outlined,
                label: '考试科目',
                value: exam['subjectName']?.toString() ?? '综合考试',
              ),
              _DetailRow(
                icon: Icons.schedule_rounded,
                label: '考试时间',
                value: _dateRange(start, end),
              ),
              _DetailRow(
                icon: Icons.apartment_rounded,
                label: '考场位置',
                value: <String>[
                  if (building.isNotEmpty) building,
                  if (room.isNotEmpty) room,
                ].join(' · ').ifEmpty('待安排'),
              ),
              _DetailRow(
                icon: Icons.chair_alt_outlined,
                label: '座位信息',
                value: seat.isEmpty ? '待安排' : '$seat 号座位',
              ),
              const SizedBox(height: 5),
              Container(
                width: double.infinity,
                padding: const EdgeInsets.all(14),
                decoration: BoxDecoration(
                  color: const Color(0xFFFFF7E8),
                  borderRadius: BorderRadius.circular(14),
                ),
                child: const Row(
                  children: <Widget>[
                    Icon(
                      Icons.info_outline_rounded,
                      color: MobilePalette.orange,
                    ),
                    SizedBox(width: 9),
                    Expanded(
                      child: Text(
                        '请提前 20 分钟到达考场，并携带所需文具。',
                        style: TextStyle(color: Color(0xFF8B6424)),
                      ),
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

class _ExamFilters extends StatelessWidget {
  const _ExamFilters({
    required this.selected,
    required this.counts,
    required this.onSelected,
  });

  final int selected;
  final Map<int, int> counts;
  final ValueChanged<int> onSelected;

  @override
  Widget build(BuildContext context) => Row(
    children: <Widget>[
      for (final option in const <(int, String)>[
        (0, '全部'),
        (1, '待参加'),
        (2, '已结束'),
      ]) ...<Widget>[
        Expanded(
          child: InkWell(
            borderRadius: BorderRadius.circular(14),
            onTap: () => onSelected(option.$1),
            child: AnimatedContainer(
              duration: const Duration(milliseconds: 180),
              padding: const EdgeInsets.symmetric(vertical: 11),
              decoration: BoxDecoration(
                color: selected == option.$1
                    ? MobilePalette.blue
                    : Colors.white,
                borderRadius: BorderRadius.circular(14),
                border: Border.all(
                  color: selected == option.$1
                      ? MobilePalette.blue
                      : MobilePalette.border,
                ),
              ),
              alignment: Alignment.center,
              child: Text(
                '${option.$2} ${counts[option.$1] ?? 0}',
                style: TextStyle(
                  color: selected == option.$1
                      ? Colors.white
                      : MobilePalette.muted,
                  fontWeight: FontWeight.w700,
                ),
              ),
            ),
          ),
        ),
        if (option.$1 != 2) const SizedBox(width: 9),
      ],
    ],
  );
}

class _ExamCard extends StatelessWidget {
  const _ExamCard({
    required this.exam,
    required this.status,
    required this.onTap,
  });

  final Map<String, dynamic> exam;
  final int status;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final start = parseServerDateTime(exam['startDate']);
    final room = exam['roomName']?.toString().trim() ?? '';
    final building = exam['building']?.toString().trim() ?? '';
    final seat = exam['seatNo']?.toString().trim() ?? '';
    return MobileSectionCard(
      onTap: onTap,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Row(
            children: <Widget>[
              Container(
                width: 46,
                height: 46,
                decoration: BoxDecoration(
                  color: status == 1
                      ? MobilePalette.sky
                      : const Color(0xFFF1F3F7),
                  borderRadius: BorderRadius.circular(15),
                ),
                child: Icon(
                  Icons.event_note_rounded,
                  color: status == 1 ? MobilePalette.blue : MobilePalette.muted,
                ),
              ),
              const SizedBox(width: 12),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    Text(
                      exam['name']?.toString() ?? '考试',
                      style: const TextStyle(
                        color: MobilePalette.ink,
                        fontSize: 17,
                        fontWeight: FontWeight.w800,
                      ),
                    ),
                    const SizedBox(height: 4),
                    Text(
                      exam['subjectName']?.toString().trim().isNotEmpty == true
                          ? exam['subjectName'].toString()
                          : '综合考试',
                      style: const TextStyle(
                        color: MobilePalette.muted,
                        fontSize: 13,
                      ),
                    ),
                  ],
                ),
              ),
              Container(
                padding: const EdgeInsets.symmetric(horizontal: 9, vertical: 5),
                decoration: BoxDecoration(
                  color:
                      (status == 1 ? MobilePalette.orange : MobilePalette.muted)
                          .withValues(alpha: 0.12),
                  borderRadius: BorderRadius.circular(99),
                ),
                child: Text(
                  status == 1 ? '待参加' : '已结束',
                  style: TextStyle(
                    color: status == 1
                        ? MobilePalette.orange
                        : MobilePalette.muted,
                    fontSize: 12,
                    fontWeight: FontWeight.w700,
                  ),
                ),
              ),
            ],
          ),
          const SizedBox(height: 15),
          _CardLine(
            icon: Icons.schedule_rounded,
            text: start == null ? '时间待定' : _formatExamDate(start),
          ),
          const SizedBox(height: 9),
          _CardLine(
            icon: Icons.location_on_outlined,
            text: <String>[
              if (building.isNotEmpty) building,
              if (room.isNotEmpty) room,
              if (seat.isNotEmpty) '$seat 号座位',
            ].join(' · ').ifEmpty('考场与座位待安排'),
          ),
        ],
      ),
    );
  }
}

class _CardLine extends StatelessWidget {
  const _CardLine({required this.icon, required this.text});

  final IconData icon;
  final String text;

  @override
  Widget build(BuildContext context) => Row(
    children: <Widget>[
      Icon(icon, size: 18, color: MobilePalette.blue),
      const SizedBox(width: 8),
      Expanded(
        child: Text(text, style: const TextStyle(color: MobilePalette.muted)),
      ),
      const Icon(Icons.chevron_right_rounded, color: MobilePalette.muted),
    ],
  );
}

class _DetailRow extends StatelessWidget {
  const _DetailRow({
    required this.icon,
    required this.label,
    required this.value,
  });

  final IconData icon;
  final String label;
  final String value;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.only(bottom: 16),
    child: Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Icon(icon, size: 20, color: MobilePalette.blue),
        const SizedBox(width: 11),
        SizedBox(
          width: 76,
          child: Text(
            label,
            style: const TextStyle(color: MobilePalette.muted),
          ),
        ),
        Expanded(
          child: Text(
            value,
            style: const TextStyle(
              color: MobilePalette.ink,
              fontWeight: FontWeight.w600,
            ),
          ),
        ),
      ],
    ),
  );
}

class _ExamEmpty extends StatelessWidget {
  const _ExamEmpty({required this.text});

  final String text;

  @override
  Widget build(BuildContext context) => MobileSectionCard(
    child: Padding(
      padding: const EdgeInsets.symmetric(vertical: 30),
      child: Column(
        children: <Widget>[
          const Icon(
            Icons.event_available_rounded,
            color: MobilePalette.blue,
            size: 48,
          ),
          const SizedBox(height: 12),
          Text(text, style: const TextStyle(color: MobilePalette.muted)),
        ],
      ),
    ),
  );
}

class _ExamError extends StatelessWidget {
  const _ExamError({required this.error, required this.onRetry});

  final Object? error;
  final Future<void> Function() onRetry;

  @override
  Widget build(BuildContext context) => Center(
    child: Padding(
      padding: const EdgeInsets.all(24),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: <Widget>[
          Text('加载失败：$error', textAlign: TextAlign.center),
          const SizedBox(height: 12),
          FilledButton(onPressed: onRetry, child: const Text('重试')),
        ],
      ),
    ),
  );
}

String _dateRange(DateTime? start, DateTime? end) {
  if (start == null) return '时间待定';
  if (end == null || DateUtils.isSameDay(start, end)) {
    return _formatExamDate(start);
  }
  return '${DateFormat('M月d日').format(start)} 至 ${DateFormat('M月d日').format(end)}';
}

String _formatExamDate(DateTime value) {
  const weekdays = <String>['一', '二', '三', '四', '五', '六', '日'];
  return '${DateFormat('yyyy年M月d日').format(value)} 周${weekdays[value.weekday - 1]}';
}

extension on String {
  String ifEmpty(String fallback) => trim().isEmpty ? fallback : this;
}
