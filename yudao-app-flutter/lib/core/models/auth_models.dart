import 'package:yudao_smart_education_app/core/models/user.dart';
import 'package:yudao_smart_education_app/core/utils/json_safe.dart';

class TenantOption {
  const TenantOption({required this.id, required this.name});

  final int id;
  final String name;

  factory TenantOption.fromJson(Map<String, dynamic> json) => TenantOption(
    id: jsonAsInt(json['id']),
    name: json['name']?.toString() ?? '',
  );
}

class AuthToken {
  const AuthToken({
    required this.userId,
    required this.accessToken,
    required this.refreshToken,
    this.expiresTime,
  });

  final int userId;
  final String accessToken;
  final String refreshToken;
  final String? expiresTime;

  factory AuthToken.fromJson(Map<String, dynamic> json) => AuthToken(
    userId: jsonAsInt(json['userId']),
    // 不能用 .toString()：字段缺失时会得到字符串 "null"，
    // 进而发出 `Bearer null` 请求头，鉴权静默失败且极难排查。
    accessToken: jsonAsString(json['accessToken']),
    refreshToken: jsonAsString(json['refreshToken']),
    expiresTime: json['expiresTime']?.toString(),
  );
}

class PermissionInfo {
  const PermissionInfo({
    required this.user,
    required this.roles,
    required this.permissions,
  });

  final Map<String, dynamic> user;
  final List<String> roles;
  final List<String> permissions;

  factory PermissionInfo.fromJson(Map<String, dynamic> json) => PermissionInfo(
    // 无守卫硬转型：user 字段缺失/漂移会让整个权限信息解析失败。
    user: jsonAsMap(json['user']),
    roles: _strings(json['roles']),
    permissions: _strings(json['permissions']),
  );

  static List<String> _strings(dynamic value) => value is List
      ? value.map((item) => item.toString()).toList(growable: false)
      : const <String>[];
}

class AgentIdentity {
  const AgentIdentity({
    required this.audience,
    required this.agentCode,
    required this.childStudentIds,
    required this.allowedTools,
    required this.multimodalEnabled,
    this.studentId,
    this.guardianId,
  });

  final String audience;
  final String agentCode;
  final int? studentId;
  final int? guardianId;
  final List<int> childStudentIds;
  final List<String> allowedTools;
  final bool multimodalEnabled;

  factory AgentIdentity.fromJson(Map<String, dynamic> json) => AgentIdentity(
    audience: json['audience']?.toString().toUpperCase() ?? 'STAFF',
    agentCode: json['agentCode']?.toString() ?? 'coordinator',
    studentId: _integer(json['studentId']),
    guardianId: _integer(json['guardianId']),
    childStudentIds: json['childStudentIds'] is List
        ? (json['childStudentIds'] as List)
              .map(_integer)
              .whereType<int>()
              .toList(growable: false)
        : const <int>[],
    allowedTools: json['allowedTools'] is List
        ? (json['allowedTools'] as List)
              .map((item) => item.toString())
              .toList(growable: false)
        : const <String>[],
    multimodalEnabled: json['multimodalEnabled'] == true,
  );

  static int? _integer(dynamic value) => switch (value) {
    final int number => number,
    final num number => number.toInt(),
    final String text => int.tryParse(text),
    _ => null,
  };
}

UserRole resolveServerRole({
  required PermissionInfo permissionInfo,
  AgentIdentity? identity,
}) {
  if (identity?.audience == 'STUDENT') return UserRole.student;
  if (identity?.audience == 'PARENT') return UserRole.parent;
  if (identity?.audience == 'TEACHER') return UserRole.teacher;

  final normalizedRoles = permissionInfo.roles
      .map((role) => role.toLowerCase())
      .toList(growable: false);
  final isTeacher = normalizedRoles.any(
    (role) => role == 'teacher' || role.contains('teacher'),
  );
  return isTeacher ? UserRole.teacher : UserRole.unsupported;
}
