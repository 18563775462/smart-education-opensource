import 'package:yudao_smart_education_app/core/network/api_client.dart';
import 'package:yudao_smart_education_app/core/services/mobile_portal_service.dart';
import 'package:yudao_smart_education_app/core/storage/session_storage.dart';
import 'package:yudao_smart_education_app/utils/server_date_time.dart';

String leaveTypeLabel(int? value) => switch (value) {
  1 => '病假',
  2 => '事假',
  _ => '其他',
};

String leaveStatusLabel(int? value) => switch (value) {
  0 => '待审批',
  1 => '已通过',
  2 => '已驳回',
  _ => '已取消',
};

String leaveApplicantRoleLabel(int? value) => value == 2 ? '家长提交' : '学生提交';

String formatLeaveTime(dynamic value) {
  final time = parseServerDateTime(value);
  if (time == null) return '—';
  String two(int v) => v.toString().padLeft(2, '0');
  return '${two(time.month)}-${two(time.day)} ${two(time.hour)}:${two(time.minute)}';
}

/// 后端 LocalDateTime 使用不带时区的 ISO 文本，避免 toIso8601String 的 Z 后缀时区偏移。
String _localDateTimeText(DateTime value) {
  String two(int v) => v.toString().padLeft(2, '0');
  return '${value.year}-${two(value.month)}-${two(value.day)}'
      'T${two(value.hour)}:${two(value.minute)}:${two(value.second)}';
}

class LeaveService {
  LeaveService({ApiClient? apiClient, SessionStorage? storage})
    // 未注入自定义 storage 时复用进程级共享实例，避免各 Service 各建一个 Dio。
    : _api = apiClient ??
          (storage == null
              ? ApiClient.shared
              : ApiClient(storage: storage));

  final ApiClient _api;

  Future<MobilePage> myLeavePage({
    int? studentId,
    int? status,
    int pageNo = 1,
    int pageSize = 50,
  }) => _page(
    '/education/mobile/leave/my/page',
    pageNo: pageNo,
    pageSize: pageSize,
    extra: <String, dynamic>{'studentId': studentId, 'status': status},
  );

  Future<int> apply({
    int? studentId,
    required int leaveType,
    required DateTime startTime,
    required DateTime endTime,
    required String reason,
  }) async =>
      (await _api.post(
                '/education/mobile/leave/apply',
                body: <String, dynamic>{
                  'studentId': studentId,
                  'leaveType': leaveType,
                  'startTime': _localDateTimeText(startTime),
                  'endTime': _localDateTimeText(endTime),
                  'reason': reason,
                },
              )
              as num)
          .toInt();

  Future<void> cancel(int id) =>
      _api.post('/education/mobile/leave/$id/cancel');

  Future<MobilePage> teacherLeavePage({
    int? status,
    int pageNo = 1,
    int pageSize = 50,
  }) => _page(
    '/education/mobile/teacher/leaves/page',
    pageNo: pageNo,
    pageSize: pageSize,
    extra: <String, dynamic>{'status': status},
  );

  Future<void> approve({
    required int id,
    required int status,
    String? remark,
  }) => _api.post(
    '/education/mobile/teacher/leaves/$id/approve',
    body: <String, dynamic>{'status': status, 'remark': remark},
  );

  Future<MobilePage> _page(
    String path, {
    required int pageNo,
    required int pageSize,
    required Map<String, dynamic> extra,
  }) async {
    final data = await _api.get(
      path,
      query: <String, dynamic>{
        'pageNo': pageNo,
        'pageSize': pageSize,
        ...extra,
      },
    );
    final map = data is Map
        ? Map<String, dynamic>.from(data)
        : const <String, dynamic>{};
    final items =
        (map['list'] is List ? map['list'] as List : const <dynamic>[])
            .whereType<Map>()
            .map((item) => Map<String, dynamic>.from(item))
            .toList(growable: false);
    return MobilePage(
      items: items,
      total: (map['total'] as num?)?.toInt() ?? items.length,
    );
  }
}
