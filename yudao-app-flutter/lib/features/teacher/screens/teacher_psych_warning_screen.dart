import 'package:flutter/material.dart';
import 'package:intl/intl.dart';
import 'package:yudao_smart_education_app/core/services/mobile_portal_service.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_dashboard_widgets.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_feedback.dart';
import 'package:yudao_smart_education_app/utils/server_date_time.dart';
import 'package:yudao_smart_education_app/core/utils/error_messages.dart';
import 'package:yudao_smart_education_app/core/utils/json_safe.dart';

class TeacherPsychWarningsScreen extends StatefulWidget {
  const TeacherPsychWarningsScreen({super.key, this.service});

  final MobilePortalService? service;

  @override
  State<TeacherPsychWarningsScreen> createState() =>
      _TeacherPsychWarningsScreenState();
}

class _TeacherPsychWarningsScreenState
    extends State<TeacherPsychWarningsScreen> {
  late final _service = widget.service ?? MobilePortalService();
  late Future<MobilePage> _future;
  int? _statusFilter;
  int? _levelFilter;

  @override
  void initState() {
    super.initState();
    _load();
  }

  void _load() {
    _future = _service.teacherPsychWarnings(
      warningStatus: _statusFilter,
      warningLevel: _levelFilter,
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
      title: const Text('心理预警'),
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
                  const Text('心理预警加载失败'),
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
        return RefreshIndicator(
          onRefresh: _refresh,
          child: ListView(
            physics: const AlwaysScrollableScrollPhysics(),
            padding: const EdgeInsets.fromLTRB(16, 14, 16, 28),
            children: <Widget>[
              _WarningPrivacyNotice(),
              const SizedBox(height: 12),
              _WarningFilters(
                status: _statusFilter,
                level: _levelFilter,
                onStatusChanged: (value) {
                  setState(() {
                    _statusFilter = value;
                    _load();
                  });
                },
                onLevelChanged: (value) {
                  setState(() {
                    _levelFilter = value;
                    _load();
                  });
                },
              ),
              const SizedBox(height: 14),
              if (page.items.isEmpty)
                const MobileSectionCard(
                  child: Padding(
                    padding: EdgeInsets.symmetric(vertical: 36),
                    child: Center(
                      child: Text(
                        '当前筛选条件下没有心理预警',
                        style: TextStyle(color: MobilePalette.muted),
                      ),
                    ),
                  ),
                )
              else
                for (final item in page.items) ...<Widget>[
                  _WarningCard(
                    item: item,
                    onTap: () async {
                      await Navigator.push<void>(
                        context,
                        MaterialPageRoute<void>(
                          builder: (_) => TeacherPsychWarningDetailScreen(
                            warningId: jsonAsInt(item['id']),
                            service: _service,
                          ),
                        ),
                      );
                      if (mounted) setState(_load);
                    },
                  ),
                  const SizedBox(height: 10),
                ],
              if (page.total > page.items.length)
                Padding(
                  padding: const EdgeInsets.only(top: 8),
                  child: Center(
                    child: Text(
                      '共 ${page.total} 条，当前展示 ${page.items.length} 条',
                      style: const TextStyle(
                        color: MobilePalette.muted,
                        fontSize: 12,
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
}

class TeacherPsychWarningDetailScreen extends StatefulWidget {
  const TeacherPsychWarningDetailScreen({
    required this.warningId,
    this.service,
    super.key,
  });

  final int warningId;
  final MobilePortalService? service;

  @override
  State<TeacherPsychWarningDetailScreen> createState() =>
      _TeacherPsychWarningDetailScreenState();
}

class _TeacherPsychWarningDetailScreenState
    extends State<TeacherPsychWarningDetailScreen> {
  late final _service = widget.service ?? MobilePortalService();
  late Future<Map<String, dynamic>> _future;
  bool _busy = false;

  @override
  void initState() {
    super.initState();
    _load();
  }

  void _load() {
    _future = _service.teacherPsychWarning(widget.warningId);
  }

  Future<void> _handle(int status) async {
    final remark = TextEditingController();
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: Text(status == 1 ? '开始跟进预警' : '关闭预警'),
        content: TextField(
          controller: remark,
          minLines: 3,
          maxLines: 6,
          maxLength: 1000,
          decoration: InputDecoration(
            labelText: status == 1 ? '跟进措施' : '关闭原因与处置结果',
            hintText: '请填写可追溯的处置说明',
          ),
        ),
        actions: <Widget>[
          TextButton(
            onPressed: () => Navigator.pop(context, false),
            child: const Text('取消'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(context, true),
            child: const Text('确认提交'),
          ),
        ],
      ),
    );
    if (confirmed != true) {
      remark.dispose();
      return;
    }
    if (!mounted) {
      remark.dispose();
      return;
    }
    if (remark.text.trim().isEmpty) {
      remark.dispose();
      MobileFeedback.showSnackBar(
        context,
        const SnackBar(content: Text('请填写处置说明')),
      );
      return;
    }
    setState(() => _busy = true);
    try {
      await _service.handleTeacherPsychWarning(
        id: widget.warningId,
        status: status,
        remark: remark.text.trim(),
      );
      if (!mounted) return;
      MobileFeedback.showSnackBar(
        context,
        SnackBar(content: Text(status == 1 ? '已开始跟进并留痕' : '预警已关闭并留痕')),
      );
      setState(_load);
    } on Object catch (error) {
      if (mounted) {
        MobileFeedback.failure(
        context,
        userMessage(error, action: '处置'),
      );
      }
    } finally {
      remark.dispose();
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    backgroundColor: MobilePalette.canvasOf(context),
    appBar: AppBar(title: const Text('预警详情')),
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
        final status = jsonAsInt(data['warningStatus'], fallback: 0);
        final logs = data['handleLogs'] is List
            ? (data['handleLogs'] as List)
                  .whereType<Map>()
                  .map((item) => Map<String, dynamic>.from(item))
                  .toList()
            : const <Map<String, dynamic>>[];
        return ListView(
          padding: const EdgeInsets.fromLTRB(16, 16, 16, 28),
          children: <Widget>[
            _WarningDetailHeader(data: data),
            const SizedBox(height: 14),
            MobileSectionCard(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  const MobileSectionTitle(title: '预警依据'),
                  const SizedBox(height: 10),
                  Text(
                    data['warningReason']?.toString() ?? '暂无预警说明',
                    style: const TextStyle(
                      color: MobilePalette.ink,
                      height: 1.6,
                    ),
                  ),
                  const SizedBox(height: 14),
                  Wrap(
                    spacing: 16,
                    runSpacing: 8,
                    children: <Widget>[
                      _MetaLine(
                        icon: Icons.source_outlined,
                        text: _sourceLabel(data['sourceType']),
                      ),
                      _MetaLine(
                        icon: Icons.schedule_rounded,
                        text: _timeLabel(
                          data['followTime'] ?? data['closeTime'],
                        ),
                      ),
                      _MetaLine(
                        icon: Icons.flag_outlined,
                        text: _statusLabel(status),
                      ),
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
                  const MobileSectionTitle(title: '处置记录'),
                  const SizedBox(height: 8),
                  if (logs.isEmpty)
                    const Padding(
                      padding: EdgeInsets.symmetric(vertical: 16),
                      child: Text(
                        '暂无处置记录',
                        style: TextStyle(color: MobilePalette.muted),
                      ),
                    )
                  else
                    for (
                      var index = 0;
                      index < logs.length;
                      index++
                    ) ...<Widget>[
                      _HandleLogRow(log: logs[index]),
                      if (index != logs.length - 1)
                        const Divider(height: 20, color: MobilePalette.border),
                    ],
                ],
              ),
            ),
            if (status != 2) ...<Widget>[
              const SizedBox(height: 18),
              if (status == 0)
                FilledButton.icon(
                  onPressed: _busy ? null : () => _handle(1),
                  icon: const Icon(Icons.play_arrow_rounded),
                  label: const Text('开始跟进'),
                ),
              if (status == 0) const SizedBox(height: 10),
              OutlinedButton.icon(
                onPressed: _busy ? null : () => _handle(2),
                icon: const Icon(Icons.check_circle_outline_rounded),
                label: const Text('关闭预警'),
              ),
            ],
          ],
        );
      },
    ),
  );
}

class _WarningPrivacyNotice extends StatelessWidget {
  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.all(16),
    decoration: BoxDecoration(
      color: const Color(0xFFFFF4F7),
      borderRadius: BorderRadius.circular(16),
      border: Border.all(color: const Color(0xFFFFDCE5)),
    ),
    child: const Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Icon(Icons.lock_outline_rounded, color: Color(0xFFE25575), size: 21),
        SizedBox(width: 10),
        Expanded(
          child: Text(
            '心理预警仅对授权教师开放。处置必须基于事实记录，不得在班级群、家长群传播学生心理信息。',
            style: TextStyle(
              color: Color(0xFF9C4258),
              fontSize: 12,
              height: 1.5,
            ),
          ),
        ),
      ],
    ),
  );
}

class _WarningFilters extends StatelessWidget {
  const _WarningFilters({
    required this.status,
    required this.level,
    required this.onStatusChanged,
    required this.onLevelChanged,
  });

  final int? status;
  final int? level;
  final ValueChanged<int?> onStatusChanged;
  final ValueChanged<int?> onLevelChanged;

  @override
  Widget build(BuildContext context) => Column(
    crossAxisAlignment: CrossAxisAlignment.start,
    children: <Widget>[
      SingleChildScrollView(
        scrollDirection: Axis.horizontal,
        child: Row(
          children: <Widget>[
            for (final item in <(int?, String)>[
              (null, '全部状态'),
              (0, '待跟进'),
              (1, '跟进中'),
              (2, '已关闭'),
            ])
              Padding(
                padding: const EdgeInsets.only(right: 8),
                child: ChoiceChip(
                  label: Text(item.$2),
                  selected: status == item.$1,
                  onSelected: (_) => onStatusChanged(item.$1),
                ),
              ),
          ],
        ),
      ),
      const SizedBox(height: 8),
      SingleChildScrollView(
        scrollDirection: Axis.horizontal,
        child: Row(
          children: <Widget>[
            for (final item in <(int?, String)>[
              (null, '全部等级'),
              (1, '一般'),
              (2, '关注'),
              (3, '高风险'),
            ])
              Padding(
                padding: const EdgeInsets.only(right: 8),
                child: ChoiceChip(
                  label: Text(item.$2),
                  selected: level == item.$1,
                  onSelected: (_) => onLevelChanged(item.$1),
                ),
              ),
          ],
        ),
      ),
    ],
  );
}

class _WarningCard extends StatelessWidget {
  const _WarningCard({required this.item, required this.onTap});

  final Map<String, dynamic> item;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final level = jsonAsInt(item['warningLevel'], fallback: 1);
    final status = jsonAsInt(item['warningStatus'], fallback: 0);
    final color = _levelColor(level);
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
                  color: color.withValues(alpha: 0.12),
                  borderRadius: BorderRadius.circular(14),
                ),
                child: Icon(Icons.psychology_alt_rounded, color: color),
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
                      '学号 ${item['studentNo'] ?? '-'}',
                      style: const TextStyle(
                        color: MobilePalette.muted,
                        fontSize: 12,
                      ),
                    ),
                  ],
                ),
              ),
              _Chip(label: _levelLabel(level), color: color),
              const SizedBox(width: 6),
              _Chip(label: _statusLabel(status), color: _statusColor(status)),
            ],
          ),
          const SizedBox(height: 12),
          Text(
            item['warningReason']?.toString() ?? '暂无预警说明',
            maxLines: 3,
            overflow: TextOverflow.ellipsis,
            style: const TextStyle(color: MobilePalette.ink, height: 1.5),
          ),
          const SizedBox(height: 10),
          Row(
            children: <Widget>[
              _MetaLine(
                icon: Icons.source_outlined,
                text: _sourceLabel(item['sourceType']),
              ),
              const Spacer(),
              const Text(
                '查看处置 ›',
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

class _WarningDetailHeader extends StatelessWidget {
  const _WarningDetailHeader({required this.data});

  final Map<String, dynamic> data;

  @override
  Widget build(BuildContext context) {
    final level = jsonAsInt(data['warningLevel'], fallback: 1);
    final status = jsonAsInt(data['warningStatus'], fallback: 0);
    final color = _levelColor(level);
    return Container(
      padding: const EdgeInsets.all(20),
      decoration: BoxDecoration(
        gradient: LinearGradient(
          colors: <Color>[color, color.withValues(alpha: 0.72)],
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
                  '学生心理预警',
                  style: TextStyle(
                    color: Colors.white,
                    fontSize: 20,
                    fontWeight: FontWeight.w900,
                  ),
                ),
              ),
              _Chip(
                label: _levelLabel(level),
                color: Colors.white.withValues(alpha: 0.2),
                textColor: Colors.white,
              ),
            ],
          ),
          const SizedBox(height: 16),
          Text(
            data['studentName']?.toString() ?? '学生',
            style: const TextStyle(
              color: Colors.white,
              fontSize: 24,
              fontWeight: FontWeight.w900,
            ),
          ),
          const SizedBox(height: 4),
          Text(
            '学号 ${data['studentNo'] ?? '-'} · ${_statusLabel(status)}',
            style: TextStyle(
              color: Colors.white.withValues(alpha: 0.82),
              fontSize: 13,
            ),
          ),
        ],
      ),
    );
  }
}

class _HandleLogRow extends StatelessWidget {
  const _HandleLogRow({required this.log});

  final Map<String, dynamic> log;

  @override
  Widget build(BuildContext context) => Column(
    crossAxisAlignment: CrossAxisAlignment.start,
    children: <Widget>[
      Row(
        children: <Widget>[
          Text(
            '${_statusLabel(jsonAsIntOrNull(log['beforeStatus']))} → '
            '${_statusLabel(jsonAsIntOrNull(log['afterStatus']))}',
            style: const TextStyle(
              color: MobilePalette.ink,
              fontWeight: FontWeight.w700,
            ),
          ),
          const Spacer(),
          Text(
            _timeLabel(log['handleTime']),
            style: const TextStyle(color: MobilePalette.muted, fontSize: 12),
          ),
        ],
      ),
      const SizedBox(height: 6),
      Text(
        log['handleRemark']?.toString() ?? '',
        style: const TextStyle(color: MobilePalette.ink, height: 1.5),
      ),
    ],
  );
}

class _Chip extends StatelessWidget {
  const _Chip({required this.label, required this.color, this.textColor});

  final String label;
  final Color color;
  final Color? textColor;

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 4),
    decoration: BoxDecoration(
      color: color.withValues(alpha: 0.12),
      borderRadius: BorderRadius.circular(99),
    ),
    child: Text(
      label,
      style: TextStyle(
        color: textColor ?? color,
        fontSize: 11,
        fontWeight: FontWeight.w700,
      ),
    ),
  );
}

class _MetaLine extends StatelessWidget {
  const _MetaLine({required this.icon, required this.text});

  final IconData icon;
  final String text;

  @override
  Widget build(BuildContext context) => Row(
    mainAxisSize: MainAxisSize.min,
    children: <Widget>[
      Icon(icon, size: 15, color: MobilePalette.muted),
      const SizedBox(width: 5),
      Text(
        text,
        style: const TextStyle(color: MobilePalette.muted, fontSize: 12),
      ),
    ],
  );
}

String _levelLabel(int? level) => switch (level) {
  3 => '高风险',
  2 => '关注',
  _ => '一般',
};

Color _levelColor(int? level) => switch (level) {
  3 => const Color(0xFFE0455F),
  2 => const Color(0xFFF08A24),
  _ => const Color(0xFF4C8DF6),
};

String _statusLabel(int? status) => switch (status) {
  1 => '跟进中',
  2 => '已关闭',
  _ => '待跟进',
};

Color _statusColor(int? status) => switch (status) {
  1 => const Color(0xFFF08A24),
  2 => MobilePalette.green,
  _ => MobilePalette.blue,
};

String _sourceLabel(Object? sourceType) {
  final type = sourceType is num ? sourceType.toInt() : null;
  return switch (type) {
    1 => '心理测评',
    2 => '匿名树洞',
    3 => '心理咨询',
    4 => '人工上报',
    _ => '系统预警',
  };
}

String _timeLabel(Object? value) {
  final time = parseServerDateTime(value);
  return time == null ? '时间待记录' : DateFormat('MM-dd HH:mm').format(time);
}
