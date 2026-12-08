enum UserRole { student, parent, teacher, unsupported }

class User {
  const User({
    required this.id,
    required this.name,
    required this.username,
    required this.role,
    required this.tenantId,
    this.roles = const <String>[],
    this.permissions = const <String>[],
    this.photoUrl,
    this.studentId,
    this.guardianId,
    this.childStudentIds = const <int>[],
    this.agentCode,
    this.allowedTools = const <String>[],
    this.multimodalEnabled = false,
  });

  final String id;
  final String name;
  final String username;
  final UserRole role;
  final int tenantId;
  final List<String> roles;
  final List<String> permissions;
  final String? photoUrl;
  final int? studentId;
  final int? guardianId;
  final List<int> childStudentIds;
  final String? agentCode;
  final List<String> allowedTools;
  final bool multimodalEnabled;

  String get roleLabel => switch (role) {
    UserRole.student => '学生',
    UserRole.parent => '家长',
    UserRole.teacher => '教师',
    UserRole.unsupported => '暂不支持的身份',
  };

  Map<String, dynamic> toJson() => <String, dynamic>{
    'id': id,
    'name': name,
    'username': username,
    'role': role.name,
    'tenantId': tenantId,
    'roles': roles,
    'permissions': permissions,
    'photoUrl': photoUrl,
    'studentId': studentId,
    'guardianId': guardianId,
    'childStudentIds': childStudentIds,
    'agentCode': agentCode,
    'allowedTools': allowedTools,
    'multimodalEnabled': multimodalEnabled,
  };

  factory User.fromJson(Map<String, dynamic> json) {
    return User(
      id: json['id'].toString(),
      name: (json['name'] ?? json['nickname'] ?? json['username'] ?? '用户')
          .toString(),
      username: (json['username'] ?? '').toString(),
      role: UserRole.values.firstWhere(
        (item) => item.name == json['role'],
        orElse: () => UserRole.unsupported,
      ),
      tenantId: _asInt(json['tenantId']) ?? 0,
      roles: _asStrings(json['roles']),
      permissions: _asStrings(json['permissions']),
      photoUrl: json['photoUrl']?.toString(),
      studentId: _asInt(json['studentId']),
      guardianId: _asInt(json['guardianId']),
      childStudentIds: _asInts(json['childStudentIds']),
      agentCode: json['agentCode']?.toString(),
      allowedTools: _asStrings(json['allowedTools']),
      multimodalEnabled: json['multimodalEnabled'] == true,
    );
  }

  static int? _asInt(dynamic value) => switch (value) {
    final int number => number,
    final num number => number.toInt(),
    final String text => int.tryParse(text),
    _ => null,
  };

  static List<int> _asInts(dynamic value) => value is List
      ? value.map(_asInt).whereType<int>().toList(growable: false)
      : const <int>[];

  static List<String> _asStrings(dynamic value) => value is List
      ? value.map((item) => item.toString()).toList(growable: false)
      : const <String>[];
}
