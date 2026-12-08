import 'package:flutter_test/flutter_test.dart';
import 'package:yudao_smart_education_app/core/models/auth_models.dart';
import 'package:yudao_smart_education_app/core/models/user.dart';
import 'package:yudao_smart_education_app/features/home/user_home.dart';
import 'package:yudao_smart_education_app/features/home/role_home_shell.dart';

void main() {
  const profile = <String, dynamic>{
    'id': 1001,
    'nickname': '测试用户',
    'username': 'tester',
  };

  test('学生档案身份优先于后台角色名', () {
    final role = resolveServerRole(
      permissionInfo: const PermissionInfo(
        user: profile,
        roles: <String>['edu_test_teacher'],
        permissions: <String>['edu:agent:use'],
      ),
      identity: const AgentIdentity(
        audience: 'STUDENT',
        agentCode: 'student',
        studentId: 2001,
        guardianId: null,
        childStudentIds: <int>[],
        allowedTools: <String>['education_query_my_scores'],
        multimodalEnabled: true,
      ),
    );

    expect(role, UserRole.student);
  });

  test('家长身份由服务端绑定关系确定', () {
    final role = resolveServerRole(
      permissionInfo: const PermissionInfo(
        user: profile,
        roles: <String>['edu_test_parent'],
        permissions: <String>['edu:agent:use'],
      ),
      identity: const AgentIdentity(
        audience: 'PARENT',
        agentCode: 'parent',
        studentId: null,
        guardianId: 3001,
        childStudentIds: <int>[2001, 2002],
        allowedTools: <String>['education_parent_list_my_children'],
        multimodalEnabled: true,
      ),
    );

    expect(role, UserRole.parent);
  });

  test('普通后台管理员不会被误识别为家长', () {
    final role = resolveServerRole(
      permissionInfo: const PermissionInfo(
        user: profile,
        roles: <String>['super_admin'],
        permissions: <String>['*:*:*'],
      ),
    );

    expect(role, UserRole.unsupported);
  });

  test('教师角色只从服务端角色编码推导', () {
    final role = resolveServerRole(
      permissionInfo: const PermissionInfo(
        user: profile,
        roles: <String>['edu_test_teacher'],
        permissions: <String>[],
      ),
    );

    expect(role, UserRole.teacher);
  });

  test('登录后按服务端身份进入对应移动端工作台', () {
    User user(UserRole role) => User(
      id: '1001',
      name: '测试用户',
      username: 'tester',
      role: role,
      tenantId: 1,
    );

    for (final role in [UserRole.student, UserRole.parent, UserRole.teacher]) {
      final home = buildUserHome(user(role));
      expect(home, isA<RoleHomeShell>());
      expect((home as RoleHomeShell).user.role, role);
    }
    expect(
      buildUserHome(user(UserRole.student)).key,
      isNot(buildUserHome(user(UserRole.parent)).key),
    );
    expect(
      buildUserHome(user(UserRole.unsupported)),
      isA<UnsupportedIdentityScreen>(),
    );
  });
}
