import 'package:yudao_smart_education_app/features/home/role_home_shell.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:yudao_smart_education_app/core/models/user.dart';
import 'package:yudao_smart_education_app/core/services/auth_service.dart';
import 'package:yudao_smart_education_app/core/state/session_providers.dart';

Widget buildUserHome(User user) => user.role == UserRole.unsupported
    ? UnsupportedIdentityScreen(user: user)
    : RoleHomeShell(
        key: ValueKey('${user.tenantId}:${user.id}:${user.role.name}'),
        user: user,
      );

class UnsupportedIdentityScreen extends ConsumerWidget {
  const UnsupportedIdentityScreen({required this.user, super.key});

  final User user;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    return Scaffold(
      body: SafeArea(
        child: Center(
          child: Padding(
            padding: const EdgeInsets.all(32),
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: <Widget>[
                const Icon(Icons.admin_panel_settings_outlined, size: 72),
                const SizedBox(height: 20),
                Text(
                  '请使用电脑端后台',
                  style: Theme.of(context).textTheme.headlineSmall,
                ),
                const SizedBox(height: 12),
                Text(
                  '账号 ${user.username} 未绑定学生、家长或教师移动端身份。'
                  '移动端不接受前端手工选择身份。',
                  textAlign: TextAlign.center,
                ),
                const SizedBox(height: 24),
                FilledButton(
                  onPressed: () async {
                    await AuthService().logout();
                    if (!context.mounted) return;
                    ref.read(mobileSessionProvider.notifier).setUser(null);
                    ref.read(selectedChildProvider.notifier).select(null);
                    context.go('/login');
                  },
                  child: const Text('退出登录'),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}
