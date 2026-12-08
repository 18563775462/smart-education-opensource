import 'package:yudao_smart_education_app/features/legal/legal_documents.dart';
import 'package:yudao_smart_education_app/features/legal/screens/legal_document_screen.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_workspace_widgets.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_feedback.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:provider/provider.dart' as legacy_provider;
import 'package:yudao_smart_education_app/core/services/auth_service.dart';
import 'package:yudao_smart_education_app/core/services/mobile_portal_service.dart';
import 'package:yudao_smart_education_app/core/platform/mobile_platform_adapter.dart';
import 'package:yudao_smart_education_app/core/state/session_providers.dart';
import 'package:yudao_smart_education_app/core/theme/theme_manager.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_dashboard_widgets.dart';
import 'package:yudao_smart_education_app/core/utils/error_messages.dart';

class MobileProfileScreen extends ConsumerStatefulWidget {
  const MobileProfileScreen({super.key});
  @override
  ConsumerState<MobileProfileScreen> createState() =>
      _MobileProfileScreenState();
}

class _MobileProfileScreenState extends ConsumerState<MobileProfileScreen> {
  final _service = MobilePortalService();
  late Future<Map<String, dynamic>> _future;
  final _mobile = TextEditingController();
  final _email = TextEditingController();
  bool _uploadingAvatar = false;
  @override
  void initState() {
    super.initState();
    _future = _service.profile();
  }

  Future<void> _changeAvatar() async {
    final result = await MobilePlatformAdapter.pickFiles(
      allowMultiple: false,
      imagesOnly: true,
    );
    if (result.isEmpty || !mounted) {
      return;
    }
    setState(() => _uploadingAvatar = true);
    try {
      await _service.uploadAvatar(result.first.bytes, result.first.name);
      if (!mounted) return;
      setState(() => _future = _service.profile());
      MobileFeedback.success(context, '头像已更新');
    } on Object catch (error) {
      if (mounted) {
        MobileFeedback.failure(
        context,
        userMessage(error, action: '头像上传'),
      );
      }
    } finally {
      if (mounted) setState(() => _uploadingAvatar = false);
    }
  }

  Future<void> _logout() async {
    final confirmed = await MobileFeedback.confirm(
      context,
      title: '退出登录',
      message: '退出后需要重新登录才能查看学习与教学数据。',
      confirmLabel: '确认退出',
    );
    if (confirmed != true) return;
    await AuthService().logout();
    if (!mounted) return;
    ref.read(mobileSessionProvider.notifier).setUser(null);
    ref.read(selectedChildProvider.notifier).select(null);
    context.go('/login');
  }

  void _openLegal(LegalDocument document) {
    Navigator.of(context).push(
      MaterialPageRoute<void>(
        builder: (_) => LegalDocumentScreen(document: document),
      ),
    );
  }

  Future<void> _showPrivacy() => showModalBottomSheet<void>(
    context: context,
    showDragHandle: true,
    builder: (context) => const SafeArea(
      child: Padding(
        padding: EdgeInsets.fromLTRB(24, 0, 24, 30),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            Text(
              '隐私与数据权限',
              style: TextStyle(
                color: MobilePalette.ink,
                fontSize: 21,
                fontWeight: FontWeight.w900,
              ),
            ),
            SizedBox(height: 18),
            _PrivacyLine(
              icon: Icons.school_outlined,
              title: '教育档案只读',
              content: '姓名、学号、学校、班级和监护关系由学校统一维护。',
            ),
            _PrivacyLine(
              icon: Icons.shield_outlined,
              title: '按身份隔离数据',
              content: '学生只能访问本人数据；家长只能访问已绑定孩子；教师只能访问任教班级与学科。',
            ),
            _PrivacyLine(
              icon: Icons.folder_outlined,
              title: '附件受保护',
              content: '作业和通知附件下载时会再次校验当前账号权限。',
            ),
          ],
        ),
      ),
    ),
  );

  Future<void> _showSchoolProfile(
    Map<String, dynamic> data,
    String identityLabel,
    String? identityNo,
  ) => showModalBottomSheet<void>(
    context: context,
    showDragHandle: true,
    builder: (context) => SafeArea(
      child: Padding(
        padding: const EdgeInsets.fromLTRB(24, 0, 24, 30),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            const Text(
              '学校与档案',
              style: TextStyle(
                color: MobilePalette.ink,
                fontSize: 21,
                fontWeight: FontWeight.w900,
              ),
            ),
            const SizedBox(height: 18),
            _ProfileDetail(label: '身份', value: identityLabel),
            _ProfileDetail(label: '编号', value: identityNo ?? '未设置'),
            _ProfileDetail(
              label: '学校',
              value: data['schoolName']?.toString() ?? '未设置',
            ),
            _ProfileDetail(
              label: '校区',
              value: data['campusName']?.toString() ?? '未设置',
            ),
            _ProfileDetail(
              label: '年级',
              value: data['gradeName']?.toString() ?? '未设置',
            ),
            _ProfileDetail(
              label: '班级',
              value: data['className']?.toString() ?? '未设置',
            ),
            const SizedBox(height: 5),
            Container(
              width: double.infinity,
              padding: const EdgeInsets.all(13),
              decoration: BoxDecoration(
                color: MobilePalette.sky,
                borderRadius: BorderRadius.circular(14),
              ),
              child: const Text(
                '核心档案由学校后台维护，移动端仅提供查看。',
                style: TextStyle(color: MobilePalette.blue),
              ),
            ),
          ],
        ),
      ),
    ),
  );

  Future<void> _changePassword() async {
    final oldPassword = TextEditingController();
    final newPassword = TextEditingController();
    final confirmedPassword = TextEditingController();
    final save = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('修改登录密码'),
        content: Column(
          mainAxisSize: MainAxisSize.min,
          children: <Widget>[
            TextField(
              controller: oldPassword,
              obscureText: true,
              decoration: const InputDecoration(labelText: '当前密码'),
            ),
            const SizedBox(height: 12),
            TextField(
              controller: newPassword,
              obscureText: true,
              decoration: const InputDecoration(labelText: '新密码（4-16 位）'),
            ),
            const SizedBox(height: 12),
            TextField(
              controller: confirmedPassword,
              obscureText: true,
              decoration: const InputDecoration(labelText: '确认新密码'),
            ),
          ],
        ),
        actions: <Widget>[
          TextButton(
            onPressed: () => Navigator.pop(context, false),
            child: const Text('取消'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(context, true),
            child: const Text('保存'),
          ),
        ],
      ),
    );
    if (save != true) {
      oldPassword.dispose();
      newPassword.dispose();
      confirmedPassword.dispose();
      return;
    }
    final next = newPassword.text;
    if (next.length < 4 || next.length > 16 || next != confirmedPassword.text) {
      if (mounted) {
        MobileFeedback.showSnackBar(
          context,
          const SnackBar(content: Text('请确认新密码长度和两次输入一致')),
        );
      }
    } else {
      try {
        await _service.updatePassword(
          oldPassword: oldPassword.text,
          newPassword: next,
        );
        if (mounted) {
          MobileFeedback.success(context, '密码已修改，请使用新密码登录');
        }
      } catch (error) {
        if (mounted) {
          MobileFeedback.failure(
        context,
        userMessage(error, action: '密码修改'),
      );
        }
      }
    }
    oldPassword.dispose();
    newPassword.dispose();
    confirmedPassword.dispose();
  }

  @override
  void dispose() {
    _mobile.dispose();
    _email.dispose();
    super.dispose();
  }

  Future<void> _edit(Map<String, dynamic> profile) async {
    _mobile.text = profile['mobile']?.toString() ?? '';
    _email.text = profile['email']?.toString() ?? '';
    final save = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('修改联系方式'),
        content: Column(
          mainAxisSize: MainAxisSize.min,
          children: <Widget>[
            TextField(
              controller: _mobile,
              keyboardType: TextInputType.phone,
              decoration: const InputDecoration(labelText: '手机号'),
            ),
            const SizedBox(height: 12),
            TextField(
              controller: _email,
              keyboardType: TextInputType.emailAddress,
              decoration: const InputDecoration(labelText: '邮箱'),
            ),
          ],
        ),
        actions: <Widget>[
          TextButton(
            onPressed: () => Navigator.pop(context, false),
            child: const Text('取消'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(context, true),
            child: const Text('保存'),
          ),
        ],
      ),
    );
    if (save != true) return;
    try {
      await _service.updateContact(
        mobile: _mobile.text.trim(),
        email: _email.text.trim(),
        avatar: profile['avatar']?.toString(),
      );
      if (!mounted) return;
      setState(() => _future = _service.profile());
      MobileFeedback.success(context, '联系方式已更新');
    } catch (error) {
      if (mounted) {
        MobileFeedback.failure(
        context,
        userMessage(error, action: '保存'),
      );
      }
    }
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    backgroundColor: MobilePalette.canvasOf(context),
    appBar: AppBar(title: const Text('个人中心')),
    body: FutureBuilder<Map<String, dynamic>>(
      future: _future,
      builder: (context, snapshot) {
        if (snapshot.connectionState != ConnectionState.done) {
          return const Center(child: CircularProgressIndicator());
        }
        if (snapshot.hasError) {
          return Center(
            child: WorkspaceEmpty(
              title: '加载失败',
              description: '请检查网络后重试。',
              icon: Icons.cloud_off_outlined,
              onRetry: () => setState(() => _future = _service.profile()),
            ),
          );
        }
        final data = snapshot.data ?? const <String, dynamic>{};
        final audience = data['audience']?.toString();
        final identityLabel = switch (audience) {
          'STUDENT' => '学生',
          'TEACHER' => '教师',
          'PARENT' => '家长',
          _ => '用户',
        };
        final identityNo = switch (audience) {
          'STUDENT' => data['studentNo']?.toString(),
          'TEACHER' => data['teacherNo']?.toString(),
          _ => data['username']?.toString(),
        };
        final schoolNames = <String>[
          data['schoolName']?.toString() ?? '',
          data['campusName']?.toString() ?? '',
          data['gradeName']?.toString() ?? '',
          data['className']?.toString() ?? '',
        ].where((value) => value.trim().isNotEmpty).toList(growable: false);
        return ListView(
          padding: const EdgeInsets.fromLTRB(16, 10, 16, 28),
          children: <Widget>[
            MobileSectionCard(
              child: Row(
                children: <Widget>[
                  Semantics(
                    button: true,
                    label: '更换头像',
                    child: GestureDetector(
                      onTap: _uploadingAvatar ? null : _changeAvatar,
                      child: Stack(
                        clipBehavior: Clip.none,
                        children: <Widget>[
                          CircleAvatar(
                            radius: 36,
                            backgroundColor: MobilePalette.sky,
                            backgroundImage:
                                (data['avatar']?.toString() ?? '').isEmpty
                                ? null
                                // CircleAvatar 半径 36 → 显示 72 逻辑像素，
                                // 按 3x DPR 解码上限 216，避免原图全尺寸进内存。
                                : ResizeImage(
                                    NetworkImage(data['avatar'].toString()),
                                    width: 216,
                                    height: 216,
                                  ),
                            child: (data['avatar']?.toString() ?? '').isNotEmpty
                                ? (_uploadingAvatar
                                      ? const CircularProgressIndicator()
                                      : null)
                                : Text(
                                    data['name']
                                            ?.toString()
                                            .characters
                                            .take(1)
                                            .toString() ??
                                        '我',
                                    style: const TextStyle(
                                      color: MobilePalette.blue,
                                      fontSize: 27,
                                      fontWeight: FontWeight.w800,
                                    ),
                                  ),
                          ),
                          Positioned(
                            right: -2,
                            bottom: -2,
                            child: Container(
                              width: 24,
                              height: 24,
                              decoration: const BoxDecoration(
                                color: MobilePalette.blue,
                                shape: BoxShape.circle,
                                border: Border.fromBorderSide(
                                  BorderSide(color: Colors.white, width: 2),
                                ),
                              ),
                              child: const Icon(
                                Icons.photo_camera_rounded,
                                color: Colors.white,
                                size: 13,
                              ),
                            ),
                          ),
                        ],
                      ),
                    ),
                  ),
                  const SizedBox(width: 16),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: <Widget>[
                        Row(
                          children: <Widget>[
                            Flexible(
                              child: Text(
                                data['name']?.toString() ?? '',
                                style: const TextStyle(
                                  color: MobilePalette.ink,
                                  fontSize: 21,
                                  fontWeight: FontWeight.w900,
                                ),
                              ),
                            ),
                            const SizedBox(width: 8),
                            Container(
                              padding: const EdgeInsets.symmetric(
                                horizontal: 9,
                                vertical: 4,
                              ),
                              decoration: BoxDecoration(
                                color: MobilePalette.sky,
                                borderRadius: BorderRadius.circular(99),
                              ),
                              child: Text(
                                identityLabel,
                                style: const TextStyle(
                                  color: MobilePalette.blue,
                                  fontSize: 12,
                                  fontWeight: FontWeight.w700,
                                ),
                              ),
                            ),
                          ],
                        ),
                        const SizedBox(height: 7),
                        Text(
                          identityNo == null || identityNo.isEmpty
                              ? data['username']?.toString() ?? ''
                              : identityNo,
                          style: const TextStyle(color: MobilePalette.muted),
                        ),
                      ],
                    ),
                  ),
                  const Icon(
                    Icons.chevron_right_rounded,
                    color: MobilePalette.muted,
                  ),
                ],
              ),
            ),
            const SizedBox(height: 12),
            MobileSectionCard(
              padding: EdgeInsets.zero,
              child: Column(
                children: <Widget>[
                  _ProfileMenuTile(
                    icon: Icons.phone_iphone_rounded,
                    title: '手机号',
                    value: data['mobile']?.toString() ?? '未填写',
                    onTap: () => _edit(data),
                  ),
                  _ProfileMenuTile(
                    icon: Icons.alternate_email_rounded,
                    title: '邮箱',
                    value: data['email']?.toString() ?? '未填写',
                    onTap: () => _edit(data),
                  ),
                ],
              ),
            ),
            const SizedBox(height: 12),
            MobileSectionCard(
              padding: EdgeInsets.zero,
              child: Column(
                children: <Widget>[
                  _ProfileMenuTile(
                    icon: Icons.school_rounded,
                    title: const Text('学校档案'),
                    value: schoolNames.isEmpty
                        ? '学校统一维护'
                        : schoolNames.join(' · '),
                    onTap: () =>
                        _showSchoolProfile(data, identityLabel, identityNo),
                  ),
                  _ProfileMenuTile(
                    icon: Icons.edit_note_rounded,
                    title: '修改联系方式',
                    onTap: () => _edit(data),
                  ),
                  _ProfileMenuTile(
                    icon: Icons.security_rounded,
                    title: '账号安全',
                    onTap: _changePassword,
                  ),
                  _ProfileMenuTile(
                    icon: Icons.privacy_tip_outlined,
                    title: '隐私与数据权限',
                    onTap: _showPrivacy,
                  ),
                  _ProfileMenuTile(
                    icon: Icons.dark_mode_outlined,
                    title: '外观',
                    value: legacy_provider.Provider.of<ThemeManager>(context).isDark
                        ? '深色'
                        : '浅色',
                    onTap: () => legacy_provider.Provider.of<ThemeManager>(
                      context,
                      listen: false,
                    ).toggleTheme(),
                  ),
                  _ProfileMenuTile(
                    icon: Icons.article_outlined,
                    title: '用户协议',
                    onTap: () => _openLegal(userAgreement),
                  ),
                  _ProfileMenuTile(
                    icon: Icons.policy_outlined,
                    title: '隐私政策',
                    onTap: () => _openLegal(privacyPolicy),
                  ),
                ],
              ),
            ),
            const SizedBox(height: 18),
            OutlinedButton(
              onPressed: _logout,
              style: OutlinedButton.styleFrom(
                foregroundColor: const Color(0xFFE83D4F),
                side: const BorderSide(color: Color(0xFFFFAAB3)),
                minimumSize: const Size.fromHeight(52),
                shape: RoundedRectangleBorder(
                  borderRadius: BorderRadius.circular(15),
                ),
              ),
              child: const Row(
                mainAxisAlignment: MainAxisAlignment.center,
                children: <Widget>[
                  Icon(Icons.logout_rounded),
                  SizedBox(width: 8),
                  Text('退出登录', style: TextStyle(fontWeight: FontWeight.w700)),
                ],
              ),
            ),
          ],
        );
      },
    ),
  );
}

class _ProfileMenuTile extends StatelessWidget {
  const _ProfileMenuTile({
    required this.icon,
    required this.title,
    this.value,
    this.onTap,
  });

  final IconData icon;
  final Object title;
  final String? value;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) => ListTile(
    contentPadding: const EdgeInsets.symmetric(horizontal: 17, vertical: 3),
    leading: Container(
      width: 38,
      height: 38,
      decoration: BoxDecoration(
        color: MobilePalette.skyOf(context),
        borderRadius: BorderRadius.circular(12),
      ),
      child: Icon(icon, color: MobilePalette.blueOf(context), size: 21),
    ),
    title: title is Widget
        ? title as Widget
        : Text(
            title.toString(),
            style: TextStyle(
              color: MobilePalette.inkOf(context),
              fontWeight: FontWeight.w600,
            ),
          ),
    trailing: ConstrainedBox(
      constraints: const BoxConstraints(maxWidth: 190),
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: <Widget>[
          if (value != null)
            Flexible(
              child: Text(
                value!,
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: TextStyle(color: MobilePalette.mutedOf(context)),
              ),
            ),
          const SizedBox(width: 5),
          Icon(
            Icons.chevron_right_rounded,
            color: MobilePalette.mutedOf(context),
          ),
        ],
      ),
    ),
    onTap: onTap,
  );
}

class _ProfileDetail extends StatelessWidget {
  const _ProfileDetail({required this.label, required this.value});

  final String label;
  final String value;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.only(bottom: 14),
    child: Row(
      children: <Widget>[
        SizedBox(
          width: 72,
          child: Text(
            label,
            style: const TextStyle(color: MobilePalette.muted),
          ),
        ),
        Expanded(
          child: Text(
            value,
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

class _PrivacyLine extends StatelessWidget {
  const _PrivacyLine({
    required this.icon,
    required this.title,
    required this.content,
  });

  final IconData icon;
  final String title;
  final String content;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.only(bottom: 17),
    child: Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Container(
          width: 42,
          height: 42,
          decoration: BoxDecoration(
            color: MobilePalette.sky,
            borderRadius: BorderRadius.circular(13),
          ),
          child: Icon(icon, color: MobilePalette.blue),
        ),
        const SizedBox(width: 12),
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Text(
                title,
                style: const TextStyle(
                  color: MobilePalette.ink,
                  fontWeight: FontWeight.w800,
                ),
              ),
              const SizedBox(height: 4),
              Text(
                content,
                style: const TextStyle(
                  color: MobilePalette.muted,
                  height: 1.45,
                ),
              ),
            ],
          ),
        ),
      ],
    ),
  );
}
