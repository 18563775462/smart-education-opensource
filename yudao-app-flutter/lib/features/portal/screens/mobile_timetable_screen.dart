import 'package:flutter/material.dart';
import 'package:yudao_smart_education_app/core/services/mobile_portal_service.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_dashboard_widgets.dart';
import 'package:yudao_smart_education_app/core/utils/json_safe.dart';

class MobileTimetableScreen extends StatefulWidget {
  const MobileTimetableScreen({super.key, this.childId, this.service});

  final int? childId;
  final MobilePortalService? service;

  @override
  State<MobileTimetableScreen> createState() => _MobileTimetableScreenState();
}

class _MobileTimetableScreenState extends State<MobileTimetableScreen> {
  static const _days = <String>['周一', '周二', '周三', '周四', '周五', '周六', '周日'];
  late final MobilePortalService _service;
  late Future<List<Map<String, dynamic>>> _future;
  late int _selectedDay;

  @override
  void initState() {
    super.initState();
    _service = widget.service ?? MobilePortalService();
    _selectedDay = DateTime.now().weekday.clamp(1, 7);
    _load();
  }

  void _load() {
    _future = _service.timetable(childId: widget.childId);
  }

  Future<void> _refresh() async {
    setState(_load);
    await _future;
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    backgroundColor: MobilePalette.canvasOf(context),
    appBar: AppBar(
      title: const Text('本周课表'),
      actions: <Widget>[
        IconButton(
          tooltip: '回到今天',
          onPressed: () =>
              setState(() => _selectedDay = DateTime.now().weekday.clamp(1, 7)),
          icon: const Icon(Icons.today_rounded),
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
          return _Error(error: snapshot.error, retry: _refresh);
        }
        final data = snapshot.data ?? const <Map<String, dynamic>>[];
        final selected =
            data
                .where(
                  (item) =>
                      (jsonAsInt(item['weekDay'], fallback: 1)) == _selectedDay,
                )
                .toList(growable: false)
              ..sort(
                (a, b) => (jsonAsInt(a['lessonNo'], fallback: 0)).compareTo(
                  jsonAsInt(b['lessonNo'], fallback: 0),
                ),
              );
        final lessonDays = <int>{
          for (final item in data) jsonAsInt(item['weekDay'], fallback: 1),
        };
        return RefreshIndicator(
          onRefresh: _refresh,
          child: ListView(
            physics: const AlwaysScrollableScrollPhysics(),
            padding: const EdgeInsets.fromLTRB(16, 10, 16, 28),
            children: <Widget>[
              _WeekSelector(
                selectedDay: _selectedDay,
                lessonDays: lessonDays,
                onSelected: (day) => setState(() => _selectedDay = day),
              ),
              const SizedBox(height: 18),
              Row(
                children: <Widget>[
                  Expanded(
                    child: Text(
                      '${_days[_selectedDay - 1]}课程',
                      style: const TextStyle(
                        color: MobilePalette.ink,
                        fontSize: 20,
                        fontWeight: FontWeight.w900,
                      ),
                    ),
                  ),
                  Container(
                    padding: const EdgeInsets.symmetric(
                      horizontal: 11,
                      vertical: 6,
                    ),
                    decoration: BoxDecoration(
                      color: MobilePalette.sky,
                      borderRadius: BorderRadius.circular(99),
                    ),
                    child: Text(
                      '${selected.length} 节',
                      style: const TextStyle(
                        color: MobilePalette.blue,
                        fontWeight: FontWeight.w700,
                      ),
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 12),
              if (data.isEmpty)
                const _TimetableEmpty(text: '暂无已发布课程')
              else if (selected.isEmpty)
                const _TimetableEmpty(text: '当天没有安排课程')
              else
                for (
                  var index = 0;
                  index < selected.length;
                  index++
                ) ...<Widget>[
                  _LessonCard(
                    item: selected[index],
                    color: _lessonColor(index),
                    onTap: () => _showDetail(selected[index]),
                  ),
                  if (index != selected.length - 1) const SizedBox(height: 12),
                ],
            ],
          ),
        );
      },
    ),
  );

  Color _lessonColor(int index) => const <Color>[
    MobilePalette.blue,
    MobilePalette.green,
    MobilePalette.orange,
    MobilePalette.purple,
  ][index % 4];

  Future<void> _showDetail(
    Map<String, dynamic> item,
  ) => showModalBottomSheet<void>(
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
                  width: 48,
                  height: 48,
                  decoration: BoxDecoration(
                    color: MobilePalette.sky,
                    borderRadius: BorderRadius.circular(15),
                  ),
                  child: const Icon(
                    Icons.menu_book_rounded,
                    color: MobilePalette.blue,
                  ),
                ),
                const SizedBox(width: 13),
                Expanded(
                  child: Text(
                    item['subjectName']?.toString() ?? '课程详情',
                    style: const TextStyle(
                      color: MobilePalette.ink,
                      fontSize: 22,
                      fontWeight: FontWeight.w900,
                    ),
                  ),
                ),
              ],
            ),
            const SizedBox(height: 22),
            _DetailLine(
              icon: Icons.schedule_rounded,
              label: '上课时间',
              value:
                  '${item['timeSlotName'] ?? ''} ${item['startTime'] ?? ''}-${item['endTime'] ?? ''}',
            ),
            _DetailLine(
              icon: Icons.person_outline_rounded,
              label: '任课教师',
              value: item['teacherName']?.toString() ?? '待安排',
            ),
            _DetailLine(
              icon: Icons.location_on_outlined,
              label: '上课教室',
              value: item['classroom']?.toString() ?? '待安排',
            ),
            _DetailLine(
              icon: Icons.format_list_numbered_rounded,
              label: '课程节次',
              value: '第 ${item['lessonNo'] ?? '-'} 节',
            ),
          ],
        ),
      ),
    ),
  );
}

class _WeekSelector extends StatelessWidget {
  const _WeekSelector({
    required this.selectedDay,
    required this.lessonDays,
    required this.onSelected,
  });

  final int selectedDay;
  final Set<int> lessonDays;
  final ValueChanged<int> onSelected;

  @override
  Widget build(BuildContext context) => MobileSectionCard(
    padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 12),
    child: Row(
      children: List<Widget>.generate(7, (index) {
        final day = index + 1;
        final selected = day == selectedDay;
        final label = const <String>['一', '二', '三', '四', '五', '六', '日'][index];
        return Expanded(
          child: InkWell(
            borderRadius: BorderRadius.circular(14),
            onTap: () => onSelected(day),
            child: AnimatedContainer(
              duration: const Duration(milliseconds: 180),
              padding: const EdgeInsets.symmetric(vertical: 10),
              decoration: BoxDecoration(
                color: selected ? MobilePalette.blue : Colors.transparent,
                borderRadius: BorderRadius.circular(14),
              ),
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: <Widget>[
                  Text(
                    '周$label',
                    style: TextStyle(
                      color: selected ? Colors.white : MobilePalette.ink,
                      fontSize: 12,
                      fontWeight: FontWeight.w700,
                    ),
                  ),
                  const SizedBox(height: 7),
                  Container(
                    width: 5,
                    height: 5,
                    decoration: BoxDecoration(
                      color: lessonDays.contains(day)
                          ? selected
                                ? Colors.white
                                : MobilePalette.blue
                          : Colors.transparent,
                      shape: BoxShape.circle,
                    ),
                  ),
                ],
              ),
            ),
          ),
        );
      }),
    ),
  );
}

class _LessonCard extends StatelessWidget {
  const _LessonCard({
    required this.item,
    required this.color,
    required this.onTap,
  });

  final Map<String, dynamic> item;
  final Color color;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) => MobileSectionCard(
    onTap: onTap,
    padding: const EdgeInsets.all(16),
    child: Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Container(
          width: 48,
          padding: const EdgeInsets.symmetric(vertical: 10),
          decoration: BoxDecoration(
            color: color.withValues(alpha: 0.12),
            borderRadius: BorderRadius.circular(15),
          ),
          child: Column(
            children: <Widget>[
              Text(
                '${item['lessonNo'] ?? '-'}',
                style: TextStyle(
                  color: color,
                  fontSize: 21,
                  fontWeight: FontWeight.w900,
                ),
              ),
              Text(
                '节',
                style: TextStyle(
                  color: color.withValues(alpha: 0.85),
                  fontSize: 11,
                ),
              ),
            ],
          ),
        ),
        const SizedBox(width: 14),
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Text(
                item['subjectName']?.toString() ?? '课程',
                style: const TextStyle(
                  color: MobilePalette.ink,
                  fontSize: 17,
                  fontWeight: FontWeight.w800,
                ),
              ),
              const SizedBox(height: 7),
              Text(
                '${item['startTime'] ?? ''}-${item['endTime'] ?? ''}  ${item['teacherName'] ?? '教师待定'}',
                style: const TextStyle(
                  color: MobilePalette.muted,
                  fontSize: 13,
                ),
              ),
              const SizedBox(height: 7),
              Row(
                children: <Widget>[
                  const Icon(
                    Icons.location_on_outlined,
                    size: 16,
                    color: MobilePalette.muted,
                  ),
                  const SizedBox(width: 4),
                  Expanded(
                    child: Text(
                      item['classroom']?.toString() ?? '教室待定',
                      style: const TextStyle(
                        color: MobilePalette.muted,
                        fontSize: 13,
                      ),
                    ),
                  ),
                ],
              ),
            ],
          ),
        ),
        const Icon(Icons.chevron_right_rounded, color: MobilePalette.muted),
      ],
    ),
  );
}

class _TimetableEmpty extends StatelessWidget {
  const _TimetableEmpty({required this.text});

  final String text;

  @override
  Widget build(BuildContext context) => MobileSectionCard(
    child: Padding(
      padding: const EdgeInsets.symmetric(vertical: 28),
      child: Column(
        children: <Widget>[
          Container(
            width: 58,
            height: 58,
            decoration: const BoxDecoration(
              color: MobilePalette.sky,
              shape: BoxShape.circle,
            ),
            child: const Icon(
              Icons.calendar_today_outlined,
              color: MobilePalette.blue,
              size: 28,
            ),
          ),
          const SizedBox(height: 13),
          Text(text, style: const TextStyle(color: MobilePalette.muted)),
        ],
      ),
    ),
  );
}

class _DetailLine extends StatelessWidget {
  const _DetailLine({
    required this.icon,
    required this.label,
    required this.value,
  });

  final IconData icon;
  final String label;
  final String value;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.only(bottom: 15),
    child: Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Icon(icon, size: 20, color: MobilePalette.blue),
        const SizedBox(width: 12),
        SizedBox(
          width: 76,
          child: Text(
            label,
            style: const TextStyle(color: MobilePalette.muted),
          ),
        ),
        Expanded(
          child: Text(
            value.trim().isEmpty ? '待安排' : value,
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

class _Error extends StatelessWidget {
  const _Error({required this.error, required this.retry});

  final Object? error;
  final Future<void> Function() retry;

  @override
  Widget build(BuildContext context) => Center(
    child: Padding(
      padding: const EdgeInsets.all(24),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: <Widget>[
          Text('加载失败：$error', textAlign: TextAlign.center),
          const SizedBox(height: 12),
          FilledButton(onPressed: retry, child: const Text('重试')),
        ],
      ),
    ),
  );
}
