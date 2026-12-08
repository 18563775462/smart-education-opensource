import 'package:flutter/material.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_dashboard_widgets.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_feedback.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_workspace_widgets.dart';
import 'package:yudao_smart_education_app/features/leave/leave_service.dart';
import 'package:yudao_smart_education_app/core/utils/error_messages.dart';

class LeaveApplyScreen extends StatefulWidget {
  const LeaveApplyScreen({
    super.key,
    this.childId,
    this.studentName,
    this.service,
  });

  /// 家长代孩子申请时必填；学生本人申请时为空。
  final int? childId;
  final String? studentName;
  final LeaveService? service;

  @override
  State<LeaveApplyScreen> createState() => _LeaveApplyScreenState();
}

class _LeaveApplyScreenState extends State<LeaveApplyScreen> {
  late final _service = widget.service ?? LeaveService();
  final _reasonController = TextEditingController();
  int _leaveType = 1;
  late DateTime _startTime;
  late DateTime _endTime;
  bool _submitting = false;

  @override
  void initState() {
    super.initState();
    final now = DateTime.now();
    _startTime = DateTime(now.year, now.month, now.day, now.hour);
    _endTime = _startTime.add(const Duration(hours: 4));
  }

  @override
  void dispose() {
    _reasonController.dispose();
    super.dispose();
  }

  Future<void> _pickTime({required bool start}) async {
    final initial = start ? _startTime : _endTime;
    final date = await showDatePicker(
      context: context,
      initialDate: initial,
      firstDate: DateTime.now().subtract(const Duration(days: 30)),
      lastDate: DateTime.now().add(const Duration(days: 365)),
      helpText: start ? '选择请假开始日期' : '选择请假结束日期',
    );
    if (date == null || !mounted) return;
    final time = await showTimePicker(
      context: context,
      initialTime: TimeOfDay.fromDateTime(initial),
      helpText: start ? '选择请假开始时间' : '选择请假结束时间',
    );
    if (time == null || !mounted) return;
    final value = DateTime(
      date.year,
      date.month,
      date.day,
      time.hour,
      time.minute,
    );
    setState(() {
      if (start) {
        _startTime = value;
        if (!_endTime.isAfter(value)) {
          _endTime = value.add(const Duration(hours: 2));
        }
      } else {
        _endTime = value;
      }
    });
  }

  Future<void> _submit() async {
    final reason = _reasonController.text.trim();
    if (reason.isEmpty) {
      MobileFeedback.showSnackBar(
        context,
        const SnackBar(content: Text('请填写请假事由')),
      );
      return;
    }
    if (!_startTime.isBefore(_endTime)) {
      MobileFeedback.showSnackBar(
        context,
        const SnackBar(content: Text('开始时间必须早于结束时间')),
      );
      return;
    }
    setState(() => _submitting = true);
    try {
      await _service.apply(
        studentId: widget.childId,
        leaveType: _leaveType,
        startTime: _startTime,
        endTime: _endTime,
        reason: reason,
      );
      if (!mounted) return;
      MobileFeedback.success(context, '请假申请已提交，等待老师审批');
      Navigator.of(context).pop(true);
    } on Object catch (error) {
      if (!mounted) return;
      setState(() => _submitting = false);
      MobileFeedback.failure(
        context,
        userMessage(error, action: '提交'),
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
        child: ListView(
          padding: const EdgeInsets.only(bottom: 32),
          children: [
            WorkspaceHeader(
              eyebrow: '请假服务',
              title: widget.childId == null ? '申请请假' : '为孩子申请请假',
              subtitle: widget.studentName == null
                  ? '填写请假时间与事由，提交后由班主任或任课老师审批。'
                  : '${widget.studentName} · 填写请假时间与事由，提交后由老师审批。',
            ),
            Padding(
              padding: const EdgeInsets.symmetric(horizontal: 20),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  MobileSectionCard(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        const Text(
                          '请假类型',
                          style: TextStyle(
                            color: MobilePalette.ink,
                            fontSize: 15,
                            fontWeight: FontWeight.w700,
                          ),
                        ),
                        const SizedBox(height: 12),
                        Wrap(
                          spacing: 10,
                          children: [
                            for (final item in const <(int, String)>[
                              (1, '病假'),
                              (2, '事假'),
                              (3, '其他'),
                            ])
                              ChoiceChip(
                                label: Text(item.$2),
                                selected: _leaveType == item.$1,
                                onSelected: (_) =>
                                    setState(() => _leaveType = item.$1),
                              ),
                          ],
                        ),
                      ],
                    ),
                  ),
                  const SizedBox(height: 14),
                  MobileSectionCard(
                    child: Column(
                      children: [
                        _TimeRow(
                          icon: Icons.play_circle_outline_rounded,
                          label: '开始时间',
                          value: formatLeaveTime(_startTime),
                          onTap: () => _pickTime(start: true),
                        ),
                        const Divider(height: 24),
                        _TimeRow(
                          icon: Icons.stop_circle_outlined,
                          label: '结束时间',
                          value: formatLeaveTime(_endTime),
                          onTap: () => _pickTime(start: false),
                        ),
                      ],
                    ),
                  ),
                  const SizedBox(height: 14),
                  MobileSectionCard(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        const Text(
                          '请假事由',
                          style: TextStyle(
                            color: MobilePalette.ink,
                            fontSize: 15,
                            fontWeight: FontWeight.w700,
                          ),
                        ),
                        const SizedBox(height: 10),
                        TextField(
                          controller: _reasonController,
                          maxLines: 4,
                          maxLength: 500,
                          decoration: const InputDecoration(
                            hintText: '请说明请假原因，便于老师了解情况',
                          ),
                        ),
                      ],
                    ),
                  ),
                  const SizedBox(height: 22),
                  SizedBox(
                    width: double.infinity,
                    child: FilledButton(
                      onPressed: _submitting ? null : _submit,
                      child: _submitting
                          ? const SizedBox(
                              width: 20,
                              height: 20,
                              child: CircularProgressIndicator(strokeWidth: 2),
                            )
                          : const Text('提交请假申请'),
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

class _TimeRow extends StatelessWidget {
  const _TimeRow({
    required this.icon,
    required this.label,
    required this.value,
    required this.onTap,
  });

  final IconData icon;
  final String label;
  final String value;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) => InkWell(
    onTap: onTap,
    borderRadius: BorderRadius.circular(12),
    child: Padding(
      padding: const EdgeInsets.symmetric(vertical: 4),
      child: Row(
        children: [
          Icon(icon, color: MobilePalette.blue, size: 22),
          const SizedBox(width: 12),
          Text(
            label,
            style: const TextStyle(color: MobilePalette.ink, fontSize: 14),
          ),
          const Spacer(),
          Text(
            value,
            style: const TextStyle(
              color: MobilePalette.blue,
              fontSize: 14,
              fontWeight: FontWeight.w700,
            ),
          ),
          const SizedBox(width: 4),
          const Icon(
            Icons.chevron_right_rounded,
            color: MobilePalette.muted,
            size: 20,
          ),
        ],
      ),
    ),
  );
}
