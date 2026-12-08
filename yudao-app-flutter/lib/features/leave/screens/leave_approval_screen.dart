import 'package:flutter/material.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_dashboard_widgets.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_feedback.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_workspace_widgets.dart';
import 'package:yudao_smart_education_app/features/leave/leave_service.dart';
import 'package:yudao_smart_education_app/core/utils/error_messages.dart';

/// 教师审批本人班主任班级或任教班级的学生请假。
class LeaveApprovalScreen extends StatefulWidget {
  const LeaveApprovalScreen({super.key, this.service});

  final LeaveService? service;

  @override
  State<LeaveApprovalScreen> createState() => _LeaveApprovalScreenState();
}

class _LeaveApprovalScreenState extends State<LeaveApprovalScreen> {
  late final _service = widget.service ?? LeaveService();
  List<Map<String, dynamic>> _items = const <Map<String, dynamic>>[];
  int? _status = 0;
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
      final page = await _service.teacherLeavePage(status: _status);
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

  Future<void> _handle(Map<String, dynamic> item, bool approved) async {
    final id = (item['id'] as num?)?.toInt();
    if (id == null) return;
    final remarkController = TextEditingController();
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (dialogContext) => AlertDialog(
        title: Text(approved ? '通过请假申请' : '驳回请假申请'),
        content: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(
              '${item['studentName'] ?? '学生'} · ${leaveTypeLabel(_int(item['leaveType']))}',
            ),
            const SizedBox(height: 12),
            TextField(
              controller: remarkController,
              maxLines: 3,
              maxLength: 200,
              decoration: InputDecoration(
                hintText: approved ? '可填写审批意见（选填）' : '请说明驳回原因',
              ),
            ),
          ],
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(dialogContext).pop(false),
            child: const Text('取消'),
          ),
          FilledButton(
            onPressed: () => Navigator.of(dialogContext).pop(true),
            style: approved
                ? null
                : FilledButton.styleFrom(
                    backgroundColor: Theme.of(context).colorScheme.error,
                  ),
            child: Text(approved ? '确认通过' : '确认驳回'),
          ),
        ],
      ),
    );
    if (confirmed != true) {
      remarkController.dispose();
      return;
    }
    try {
      await _service.approve(
        id: id,
        status: approved ? 1 : 2,
        remark: remarkController.text.trim().isEmpty
            ? null
            : remarkController.text.trim(),
      );
      remarkController.dispose();
      if (!mounted) return;
      MobileFeedback.showSnackBar(
        context,
        SnackBar(content: Text(approved ? '已通过该请假申请' : '已驳回该请假申请')),
      );
      await _load();
    } on Object catch (error) {
      remarkController.dispose();
      if (!mounted) return;
      MobileFeedback.failure(
        context,
        userMessage(error, action: '审批'),
      );
    }
  }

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
              const SliverToBoxAdapter(
                child: WorkspaceHeader(
                  eyebrow: '请假服务',
                  title: '请假审批',
                  subtitle: '审批本人班级学生的病假、事假申请，审批结果会通知申请人。',
                ),
              ),
              SliverToBoxAdapter(
                child: Padding(
                  padding: const EdgeInsets.fromLTRB(20, 0, 20, 16),
                  child: WorkspaceFilters(
                    labels: const ['待审批', '全部', '已通过', '已驳回', '已取消'],
                    selectedIndex: switch (_status) {
                      0 => 0,
                      null => 1,
                      1 => 2,
                      2 => 3,
                      _ => 4,
                    },
                    onSelected: (index) {
                      setState(() {
                        _status = switch (index) {
                          0 => 0,
                          1 => null,
                          2 => 1,
                          3 => 2,
                          _ => 3,
                        };
                      });
                      _load();
                    },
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
                SliverFillRemaining(
                  hasScrollBody: false,
                  child: WorkspaceEmpty(
                    title: _status == 0 ? '暂无待审批请假' : '暂无请假记录',
                    description: _status == 0
                        ? '学生或家长提交请假后会出现在这里。'
                        : '当前筛选条件下没有请假记录。',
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
                      final pending = _int(item['status']) == 0;
                      return MobileSectionCard(
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Row(
                              children: [
                                Expanded(
                                  child: Text(
                                    item['studentName']?.toString() ?? '学生',
                                    style: const TextStyle(
                                      color: MobilePalette.ink,
                                      fontSize: 16,
                                      fontWeight: FontWeight.w800,
                                    ),
                                  ),
                                ),
                                _TypeBadge(
                                  type: leaveTypeLabel(_int(item['leaveType'])),
                                ),
                              ],
                            ),
                            const SizedBox(height: 6),
                            Text(
                              [
                                    item['className']?.toString(),
                                    leaveApplicantRoleLabel(
                                      _int(item['applicantRole']),
                                    ),
                                  ]
                                  .whereType<String>()
                                  .where((v) => v.isNotEmpty)
                                  .join(' · '),
                              style: const TextStyle(
                                color: MobilePalette.muted,
                                fontSize: 12.5,
                              ),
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
                              style: const TextStyle(
                                color: MobilePalette.ink,
                                fontSize: 13,
                                height: 1.5,
                              ),
                            ),
                            if (!pending &&
                                item['approveRemark'] != null &&
                                item['approveRemark']
                                    .toString()
                                    .isNotEmpty) ...[
                              const SizedBox(height: 8),
                              Text(
                                '审批意见：${item['approveRemark']}',
                                style: const TextStyle(
                                  color: MobilePalette.muted,
                                  fontSize: 12.5,
                                ),
                              ),
                            ],
                            if (pending) ...[
                              const SizedBox(height: 12),
                              Row(
                                children: [
                                  Expanded(
                                    child: OutlinedButton(
                                      onPressed: () => _handle(item, false),
                                      child: const Text('驳回'),
                                    ),
                                  ),
                                  const SizedBox(width: 12),
                                  Expanded(
                                    child: FilledButton(
                                      onPressed: () => _handle(item, true),
                                      child: const Text('通过'),
                                    ),
                                  ),
                                ],
                              ),
                            ],
                          ],
                        ),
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
}

class _TypeBadge extends StatelessWidget {
  const _TypeBadge({required this.type});

  final String type;

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 4),
    decoration: BoxDecoration(
      color: const Color(0xFFEEF6FF),
      borderRadius: BorderRadius.circular(9),
    ),
    child: Text(
      type,
      style: const TextStyle(
        color: MobilePalette.blue,
        fontSize: 12,
        fontWeight: FontWeight.w700,
      ),
    ),
  );
}

int? _int(dynamic value) =>
    value is num ? value.toInt() : int.tryParse('$value');
