import 'package:flutter/material.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_dashboard_widgets.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_feedback.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_workspace_widgets.dart';
import 'package:yudao_smart_education_app/features/leave/leave_service.dart';
import 'package:yudao_smart_education_app/features/leave/screens/leave_apply_screen.dart';
import 'package:yudao_smart_education_app/core/utils/error_messages.dart';

/// 学生或家长查看请假记录、提交申请并取消待审批的申请。
class LeaveListScreen extends StatefulWidget {
  const LeaveListScreen({
    super.key,
    this.childId,
    this.studentName,
    this.service,
  });

  final int? childId;
  final String? studentName;
  final LeaveService? service;

  @override
  State<LeaveListScreen> createState() => _LeaveListScreenState();
}

class _LeaveListScreenState extends State<LeaveListScreen> {
  late final _service = widget.service ?? LeaveService();
  List<Map<String, dynamic>> _items = const <Map<String, dynamic>>[];
  int? _status;
  bool _loading = true;
  String? _error;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final page = await _service.myLeavePage(
        studentId: widget.childId,
        status: _status,
      );
      if (!mounted) return;
      setState(() {
        _items = page.items;
        _loading = false;
      });
    } on Object catch (error) {
      if (!mounted) return;
      setState(() {
        _loading = false;
        _error = error.toString();
      });
    }
  }

  Future<void> _openApply() async {
    final saved = await Navigator.of(context).push<bool>(
      MaterialPageRoute<bool>(
        builder: (_) => LeaveApplyScreen(
          childId: widget.childId,
          studentName: widget.studentName,
          service: _service,
        ),
      ),
    );
    if (saved == true) await _load();
  }

  Future<void> _cancel(Map<String, dynamic> item) async {
    final id = (item['id'] as num?)?.toInt();
    if (id == null) return;
    final confirmed = await MobileFeedback.confirm(
      context,
      title: '取消请假申请',
      message: '取消后需要重新提交，确定取消这条请假申请吗？',
      confirmLabel: '确定取消',
      destructive: true,
    );
    if (!confirmed) return;
    try {
      await _service.cancel(id);
      if (!mounted) return;
      MobileFeedback.success(context, '请假申请已取消');
      await _load();
    } on Object catch (error) {
      if (!mounted) return;
      MobileFeedback.failure(
        context,
        userMessage(error, action: '取消'),
      );
    }
  }

  int _count(int status) =>
      _items.where((item) => _int(item['status']) == status).length;

  @override
  Widget build(BuildContext context) => MobileDashboardSystemBars(
    statusBarColor: MobilePalette.canvas,
    lightIcons: false,
    child: Scaffold(
      backgroundColor: MobilePalette.canvasOf(context),
      body: SafeArea(
        bottom: false,
        child: RefreshIndicator(
          onRefresh: _load,
          child: CustomScrollView(
            physics: const AlwaysScrollableScrollPhysics(),
            slivers: [
              SliverToBoxAdapter(
                child: WorkspaceHeader(
                  eyebrow: widget.childId == null ? '请假服务' : '孩子的请假记录',
                  title: widget.childId == null ? '我的请假' : '请假记录',
                  subtitle: widget.studentName == null
                      ? '提交病假、事假申请，随时查看老师的审批进度。'
                      : '${widget.studentName} · 查看请假进度，或为孩子提交新的请假申请。',
                  trailing: TextButton.icon(
                    onPressed: _openApply,
                    icon: const Icon(Icons.add_rounded, size: 18),
                    label: const Text('申请'),
                  ),
                ),
              ),
              SliverToBoxAdapter(
                child: Padding(
                  padding: const EdgeInsets.fromLTRB(20, 0, 20, 16),
                  child: Column(
                    children: [
                      WorkspaceMetrics(
                        items: [
                          ('待审批', _loading ? '—' : '${_count(0)}'),
                          ('已通过', _loading ? '—' : '${_count(1)}'),
                          ('已驳回', _loading ? '—' : '${_count(2)}'),
                        ],
                      ),
                      const SizedBox(height: 14),
                      WorkspaceFilters(
                        labels: const ['全部', '待审批', '已通过', '已驳回', '已取消'],
                        selectedIndex: _status == null ? 0 : _status! + 1,
                        onSelected: (index) {
                          setState(
                            () => _status = index == 0 ? null : index - 1,
                          );
                          _load();
                        },
                      ),
                    ],
                  ),
                ),
              ),
              if (_loading)
                const SliverToBoxAdapter(
                  child: Padding(
                    padding: EdgeInsets.only(top: 40),
                    child: Center(child: CircularProgressIndicator()),
                  ),
                )
              else if (_error != null)
                SliverFillRemaining(
                  hasScrollBody: false,
                  child: WorkspaceEmpty(
                    title: '请假记录加载失败',
                    description: '请检查网络后重试。',
                    icon: Icons.cloud_off_outlined,
                    onRetry: _load,
                  ),
                )
              else if (_items.isEmpty)
                const SliverFillRemaining(
                  hasScrollBody: false,
                  child: WorkspaceEmpty(
                    title: '暂无请假记录',
                    description: '需要请假时，点击右上角“申请”提交请假。',
                    icon: Icons.event_available_outlined,
                  ),
                )
              else
                SliverPadding(
                  padding: const EdgeInsets.fromLTRB(20, 0, 20, 28),
                  sliver: SliverList.separated(
                    itemCount: _items.length,
                    separatorBuilder: (_, _) => const SizedBox(height: 12),
                    itemBuilder: (context, index) {
                      final item = _items[index];
                      return _LeaveCard(
                        item: item,
                        onTap: () => _showDetail(item),
                        onCancel: _int(item['status']) == 0
                            ? () => _cancel(item)
                            : null,
                      );
                    },
                  ),
                ),
            ],
          ),
        ),
      ),
    ),
  );

  void _showDetail(Map<String, dynamic> item) {
    showModalBottomSheet<void>(
      context: context,
      isScrollControlled: true,
      builder: (context) => Padding(
        padding: EdgeInsets.fromLTRB(
          20,
          8,
          20,
          MediaQuery.of(context).viewInsets.bottom + 28,
        ),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                Expanded(
                  child: Text(
                    '${leaveTypeLabel(_int(item['leaveType']))}申请',
                    style: const TextStyle(
                      color: MobilePalette.ink,
                      fontSize: 20,
                      fontWeight: FontWeight.w800,
                    ),
                  ),
                ),
                _StatusChip(status: _int(item['status'])),
              ],
            ),
            const SizedBox(height: 18),
            _DetailRow(
              label: '学生',
              value: item['studentName']?.toString() ?? '—',
            ),
            _DetailRow(
              label: '班级',
              value: item['className']?.toString() ?? '—',
            ),
            _DetailRow(
              label: '开始时间',
              value: formatLeaveTime(item['startTime']),
            ),
            _DetailRow(label: '结束时间', value: formatLeaveTime(item['endTime'])),
            _DetailRow(
              label: '提交人',
              value: leaveApplicantRoleLabel(_int(item['applicantRole'])),
            ),
            _DetailRow(label: '请假事由', value: item['reason']?.toString() ?? '—'),
            if (item['approveRemark'] != null &&
                item['approveRemark'].toString().isNotEmpty)
              _DetailRow(
                label: '审批意见',
                value: item['approveRemark'].toString(),
              ),
            if (item['approveTime'] != null)
              _DetailRow(
                label: '审批时间',
                value: formatLeaveTime(item['approveTime']),
              ),
            const SizedBox(height: 16),
            SizedBox(
              width: double.infinity,
              child: FilledButton(
                onPressed: () => Navigator.of(context).pop(),
                child: const Text('关闭'),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _LeaveCard extends StatelessWidget {
  const _LeaveCard({required this.item, required this.onTap, this.onCancel});

  final Map<String, dynamic> item;
  final VoidCallback onTap;
  final VoidCallback? onCancel;

  @override
  Widget build(BuildContext context) {
    final type = leaveTypeLabel(_int(item['leaveType']));
    return MobileSectionCard(
      onTap: onTap,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              Expanded(
                child: Text(
                  '$type申请',
                  style: const TextStyle(
                    color: MobilePalette.ink,
                    fontSize: 16,
                    fontWeight: FontWeight.w800,
                  ),
                ),
              ),
              _StatusChip(status: _int(item['status'])),
            ],
          ),
          const SizedBox(height: 10),
          Row(
            children: [
              const Icon(
                Icons.schedule_rounded,
                size: 15,
                color: MobilePalette.muted,
              ),
              const SizedBox(width: 6),
              Expanded(
                child: Text(
                  '${formatLeaveTime(item['startTime'])} 至 ${formatLeaveTime(item['endTime'])}',
                  style: const TextStyle(
                    color: MobilePalette.muted,
                    fontSize: 12.5,
                  ),
                ),
              ),
            ],
          ),
          const SizedBox(height: 8),
          Text(
            item['reason']?.toString() ?? '',
            maxLines: 2,
            overflow: TextOverflow.ellipsis,
            style: const TextStyle(
              color: MobilePalette.ink,
              fontSize: 13,
              height: 1.5,
            ),
          ),
          if (onCancel != null) ...[
            const SizedBox(height: 10),
            Row(
              children: [
                const Spacer(),
                TextButton.icon(
                  onPressed: onCancel,
                  icon: const Icon(Icons.close_rounded, size: 16),
                  label: const Text('取消申请'),
                ),
              ],
            ),
          ],
        ],
      ),
    );
  }
}

class _StatusChip extends StatelessWidget {
  const _StatusChip({required this.status});

  final int? status;

  @override
  Widget build(BuildContext context) {
    final (Color color, Color background) = switch (status) {
      0 => (const Color(0xFFF59E0B), const Color(0xFFFFF7E6)),
      1 => (const Color(0xFF0FA97A), const Color(0xFFE8F8F2)),
      2 => (const Color(0xFFE25575), const Color(0xFFFDEEF2)),
      _ => (MobilePalette.muted, const Color(0xFFF1F4F9)),
    };
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 4),
      decoration: BoxDecoration(
        color: background,
        borderRadius: BorderRadius.circular(9),
      ),
      child: Text(
        leaveStatusLabel(status),
        style: TextStyle(
          color: color,
          fontSize: 12,
          fontWeight: FontWeight.w700,
        ),
      ),
    );
  }
}

class _DetailRow extends StatelessWidget {
  const _DetailRow({required this.label, required this.value});

  final String label;
  final String value;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.only(bottom: 12),
    child: Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        SizedBox(
          width: 72,
          child: Text(
            label,
            style: const TextStyle(color: MobilePalette.muted, fontSize: 13),
          ),
        ),
        Expanded(
          child: Text(
            value,
            style: const TextStyle(
              color: MobilePalette.ink,
              fontSize: 13.5,
              height: 1.5,
            ),
          ),
        ),
      ],
    ),
  );
}

int? _int(dynamic value) =>
    value is num ? value.toInt() : int.tryParse('$value');
