import 'package:yudao_smart_education_app/features/legal/legal_consent_store.dart';
import 'package:yudao_smart_education_app/features/legal/legal_documents.dart';
import 'package:yudao_smart_education_app/features/legal/screens/legal_document_screen.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_feedback.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:yudao_smart_education_app/core/models/auth_models.dart';
import 'package:yudao_smart_education_app/core/models/user.dart';
import 'package:yudao_smart_education_app/core/network/api_exception.dart';
import 'package:yudao_smart_education_app/core/platform/mobile_platform_adapter.dart';
import 'package:yudao_smart_education_app/core/routing/app_router.dart';
import 'package:yudao_smart_education_app/core/services/auth_service.dart';
import 'package:yudao_smart_education_app/core/services/captcha_service.dart';
import 'package:yudao_smart_education_app/core/state/session_providers.dart';
import 'package:yudao_smart_education_app/screens/captcha_slider_dialog.dart';
import 'package:yudao_smart_education_app/utils/constants.dart';

class LoginScreen extends ConsumerStatefulWidget {
  const LoginScreen({super.key});

  @override
  ConsumerState<LoginScreen> createState() => _LoginScreenState();
}

class _LoginScreenState extends ConsumerState<LoginScreen> {
  final _formKey = GlobalKey<FormState>();
  final _usernameController = TextEditingController();
  final _passwordController = TextEditingController();
  final _authService = AuthService();
  final _captchaService = CaptchaService();

  List<TenantOption> _tenants = const <TenantOption>[];
  int? _tenantId;
  String? _tenantError;
  bool _loadingTenants = true;
  bool _submitting = false;
  bool _passwordVisible = false;
  bool _agreed = LegalConsentStore.instance.accepted;
  DateTime? _lastPressedAt;

  @override
  void initState() {
    super.initState();
    _loadTenants();
  }

  Future<void> _loadTenants() async {
    setState(() {
      _loadingTenants = true;
      _tenantError = null;
    });
    try {
      final tenants = await _authService.getTenants();
      if (!mounted) return;
      setState(() {
        _tenants = tenants;
        _tenantId = tenants.length == 1 ? tenants.first.id : null;
        _loadingTenants = false;
        if (tenants.isEmpty) _tenantError = '当前没有可用学校';
      });
    } on Object catch (error) {
      if (!mounted) return;
      setState(() {
        _loadingTenants = false;
        _tenantError = _messageOf(error);
      });
    }
  }

  Future<void> _login() async {
    if (_submitting) return;
    // 键盘提交会绕过禁用按钮，这里再兜一层。
    if (!_agreed) {
      MobileFeedback.showSnackBar(
        context,
        const SnackBar(content: Text('请先阅读并勾选同意《用户协议》和《隐私政策》')),
      );
      return;
    }
    if (!_formKey.currentState!.validate()) return;
    FocusManager.instance.primaryFocus?.unfocus();
    setState(() => _submitting = true);
    try {
      final user = await _loginWithCaptcha();
      if (!LegalConsentStore.instance.accepted) {
        await LegalConsentStore.instance.accept();
      }
      if (!mounted) return;
      ref.read(mobileSessionProvider.notifier).setUser(user);
      ref.read(selectedChildProvider.notifier).select(null);
      context.go(homeRouteFor(user), extra: user);
    } on Object catch (error) {
      if (!mounted) return;
      MobileFeedback.showSnackBar(
        context,
        SnackBar(
          content: Text(_messageOf(error)),
          backgroundColor: AppColors.error,
        ),
      );
    } finally {
      if (mounted) setState(() => _submitting = false);
    }
  }

  Future<User> _loginWithCaptcha() async {
    try {
      return await _authService.login(
        tenantId: _tenantId!,
        username: _usernameController.text.trim(),
        password: _passwordController.text,
      );
    } on ApiException catch (error) {
      if (!_isCaptchaRequired(error)) rethrow;
      final verification = await showDialog<String>(
        context: context,
        barrierDismissible: false,
        builder: (_) => CaptchaSliderDialog(service: _captchaService),
      );
      if (verification == null) {
        throw const ApiException('需要完成安全验证后才能登录');
      }
      return _authService.login(
        tenantId: _tenantId!,
        username: _usernameController.text.trim(),
        password: _passwordController.text,
        captchaVerification: verification,
      );
    }
  }

  bool _isCaptchaRequired(ApiException error) =>
      error.code == 1002000004 || error.message.contains('验证码');

  String _messageOf(Object error) =>
      error is ApiException ? error.message : '登录失败，请检查网络后重试';

  @override
  void dispose() {
    _usernameController.dispose();
    _passwordController.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return PopScope(
      canPop: false,
      onPopInvokedWithResult: (didPop, _) async {
        if (didPop) return;
        final now = DateTime.now();
        if (_lastPressedAt == null ||
            now.difference(_lastPressedAt!) > const Duration(seconds: 2)) {
          _lastPressedAt = now;
          MobileFeedback.showSnackBar(
            context,
            const SnackBar(content: Text('再按一次退出应用')),
          );
          return;
        }
        await MobilePlatformAdapter.sendToBackground();
      },
      child: Scaffold(
        resizeToAvoidBottomInset: true,
        body: GestureDetector(
          onTap: () => FocusManager.instance.primaryFocus?.unfocus(),
          child: ColoredBox(
            color: const Color(0xFFF4F7FE),
            child: LayoutBuilder(
              builder: (context, constraints) => SingleChildScrollView(
                physics: const ClampingScrollPhysics(),
                child: ConstrainedBox(
                  constraints: BoxConstraints(minHeight: constraints.maxHeight),
                  child: Stack(
                    children: <Widget>[
                      const Positioned.fill(child: _LoginBackdrop()),
                      SafeArea(
                        child: Center(
                          child: ConstrainedBox(
                            constraints: const BoxConstraints(maxWidth: 460),
                            child: Padding(
                              padding: const EdgeInsets.fromLTRB(
                                20,
                                32,
                                20,
                                24,
                              ),
                              child: Column(
                                children: <Widget>[
                                  const _BrandHeader(),
                                  const SizedBox(height: 32),
                                  _buildLoginCard(context),
                                  const SizedBox(height: 18),
                                  _ConsentRow(
                                    value: _agreed,
                                    onChanged: (value) =>
                                        setState(() => _agreed = value),
                                  ),
                                ],
                              ),
                            ),
                          ),
                        ),
                      ),
                    ],
                  ),
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }

  Widget _buildLoginCard(BuildContext context) {
    const primary = Color(0xFF2563EB);
    return Container(
      padding: const EdgeInsets.fromLTRB(22, 26, 22, 22),
      decoration: BoxDecoration(
        color: Colors.white,
        borderRadius: BorderRadius.circular(24),
        border: Border.all(color: const Color(0xFFE3EAF5)),
        boxShadow: const <BoxShadow>[
          BoxShadow(
            color: Color(0x0F1E3A8A),
            blurRadius: 24,
            offset: Offset(0, 10),
          ),
        ],
      ),
      child: Form(
        key: _formKey,
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: <Widget>[
            const Text(
              '欢迎回来',
              style: TextStyle(
                color: Color(0xFF10234A),
                fontSize: 25,
                fontWeight: FontWeight.w800,
              ),
            ),
            const SizedBox(height: 7),
            const Text(
              '登录后将按学校档案进入你的专属工作台',
              style: TextStyle(color: Color(0xFF7786A3), fontSize: 14),
            ),
            const SizedBox(height: 24),
            DropdownButtonFormField<int>(
              key: ValueKey<int?>(_tenantId),
              initialValue: _tenantId,
              isExpanded: true,
              icon: const Icon(Icons.keyboard_arrow_down_rounded),
              decoration: _fieldDecoration(
                label: '学校',
                icon: Icons.apartment_rounded,
                suffix: _loadingTenants
                    ? const Padding(
                        padding: EdgeInsets.all(15),
                        child: SizedBox.square(
                          dimension: 17,
                          child: CircularProgressIndicator(strokeWidth: 2),
                        ),
                      )
                    : _tenantError == null
                    ? null
                    : IconButton(
                        tooltip: '重新加载学校',
                        onPressed: _loadTenants,
                        icon: const Icon(Icons.refresh_rounded),
                      ),
              ).copyWith(errorText: _tenantError),
              hint: Text(_loadingTenants ? '正在加载学校…' : '请选择所在学校'),
              items: _tenants
                  .map(
                    (tenant) => DropdownMenuItem<int>(
                      value: tenant.id,
                      child: Text(
                        tenant.name,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                      ),
                    ),
                  )
                  .toList(growable: false),
              onChanged: _loadingTenants
                  ? null
                  : (value) => setState(() => _tenantId = value),
              validator: (value) => value == null ? '请选择学校' : null,
            ),
            const SizedBox(height: 15),
            TextFormField(
              controller: _usernameController,
              textInputAction: TextInputAction.next,
              keyboardType: TextInputType.text,
              autofillHints: const <String>[AutofillHints.username],
              autocorrect: false,
              enableSuggestions: false,
              decoration: _fieldDecoration(
                label: '账号',
                icon: Icons.person_outline_rounded,
              ),
              validator: (value) {
                final text = value?.trim() ?? '';
                if (text.isEmpty) return '请输入账号';
                if (text.length < 4 || text.length > 30) {
                  return '账号长度需为 4-30 位';
                }
                return null;
              },
            ),
            const SizedBox(height: 15),
            TextFormField(
              controller: _passwordController,
              obscureText: !_passwordVisible,
              textInputAction: TextInputAction.done,
              autofillHints: const <String>[AutofillHints.password],
              onFieldSubmitted: (_) => _login(),
              decoration: _fieldDecoration(
                label: '密码',
                icon: Icons.lock_outline_rounded,
                suffix: IconButton(
                  tooltip: _passwordVisible ? '隐藏密码' : '显示密码',
                  onPressed: () =>
                      setState(() => _passwordVisible = !_passwordVisible),
                  icon: Icon(
                    _passwordVisible
                        ? Icons.visibility_off_outlined
                        : Icons.visibility_outlined,
                  ),
                ),
              ),
              validator: (value) {
                final text = value ?? '';
                if (text.isEmpty) return '请输入密码';
                if (text.length < 4 || text.length > 16) {
                  return '密码长度需为 4-16 位';
                }
                return null;
              },
            ),
            const SizedBox(height: 23),
            SizedBox(
              height: 54,
              child: FilledButton(
                style: FilledButton.styleFrom(
                  backgroundColor: primary,
                  disabledBackgroundColor: const Color(0xFFB7C9E8),
                  shape: RoundedRectangleBorder(
                    borderRadius: BorderRadius.circular(16),
                  ),
                ),
                onPressed: _submitting || _loadingTenants || !_agreed
                    ? null
                    : _login,
                child: AnimatedSwitcher(
                  duration: const Duration(milliseconds: 180),
                  child: _submitting
                      ? const SizedBox.square(
                          key: ValueKey<String>('loading'),
                          dimension: 22,
                          child: CircularProgressIndicator(
                            strokeWidth: 2,
                            color: Colors.white,
                          ),
                        )
                      : const Row(
                          key: ValueKey<String>('label'),
                          mainAxisAlignment: MainAxisAlignment.center,
                          children: <Widget>[
                            Text(
                              '安全登录',
                              style: TextStyle(
                                fontSize: 17,
                                fontWeight: FontWeight.w700,
                              ),
                            ),
                            SizedBox(width: 8),
                            Icon(Icons.arrow_forward_rounded, size: 20),
                          ],
                        ),
                ),
              ),
            ),
            const SizedBox(height: 16),
            const Row(
              mainAxisAlignment: MainAxisAlignment.center,
              children: <Widget>[
                Icon(
                  Icons.verified_user_outlined,
                  size: 16,
                  color: Color(0xFF7182A1),
                ),
                SizedBox(width: 6),
                Flexible(
                  child: Text(
                    '账号与权限由学校统一开通',
                    style: TextStyle(color: Color(0xFF7182A1), fontSize: 13),
                  ),
                ),
              ],
            ),
          ],
        ),
      ),
    );
  }

  InputDecoration _fieldDecoration({
    required String label,
    required IconData icon,
    Widget? suffix,
  }) {
    const primary = Color(0xFF2563EB);
    return InputDecoration(
      labelText: label,
      labelStyle: const TextStyle(color: Color(0xFF697895)),
      prefixIcon: Icon(icon, color: const Color(0xFF42638E)),
      suffixIcon: suffix,
      filled: true,
      fillColor: const Color(0xFFF7FAFF),
      contentPadding: const EdgeInsets.symmetric(horizontal: 16, vertical: 17),
      border: OutlineInputBorder(
        borderRadius: BorderRadius.circular(16),
        borderSide: const BorderSide(color: Color(0xFFE3EBF7)),
      ),
      enabledBorder: OutlineInputBorder(
        borderRadius: BorderRadius.circular(16),
        borderSide: const BorderSide(color: Color(0xFFE3EBF7)),
      ),
      focusedBorder: OutlineInputBorder(
        borderRadius: BorderRadius.circular(16),
        borderSide: const BorderSide(color: primary, width: 1.7),
      ),
      errorBorder: OutlineInputBorder(
        borderRadius: BorderRadius.circular(16),
        borderSide: const BorderSide(color: AppColors.error),
      ),
      focusedErrorBorder: OutlineInputBorder(
        borderRadius: BorderRadius.circular(16),
        borderSide: const BorderSide(color: AppColors.error, width: 1.7),
      ),
    );
  }
}

class _BrandHeader extends StatelessWidget {
  const _BrandHeader();

  @override
  Widget build(BuildContext context) {
    return Column(
      children: <Widget>[
        Container(
          width: 76,
          height: 76,
          decoration: BoxDecoration(
            color: Colors.white,
            borderRadius: BorderRadius.circular(24),
            boxShadow: const <BoxShadow>[
              BoxShadow(
                color: Color(0x1F2563EB),
                blurRadius: 18,
                offset: Offset(0, 8),
              ),
            ],
          ),
          child: const Icon(
            Icons.school_rounded,
            color: Color(0xFF2563EB),
            size: 43,
          ),
        ),
        const SizedBox(height: 17),
        const Text(
          '智慧教育',
          style: TextStyle(
            color: Colors.white,
            fontSize: 30,
            height: 1.1,
            fontWeight: FontWeight.w800,
            letterSpacing: 1.5,
          ),
        ),
        const SizedBox(height: 8),
        const Text(
          '连接学校与家庭，陪伴每一次成长',
          style: TextStyle(color: Color(0xFFDCE9FF), fontSize: 14),
        ),
      ],
    );
  }
}

class _ConsentRow extends StatelessWidget {
  const _ConsentRow({required this.value, required this.onChanged});

  final bool value;
  final ValueChanged<bool> onChanged;

  void _open(BuildContext context, LegalDocument document) {
    Navigator.of(context).push(
      MaterialPageRoute<void>(
        builder: (_) => LegalDocumentScreen(document: document),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    const base = TextStyle(color: Color(0xFF8B98AE), fontSize: 12, height: 1.5);
    const link = TextStyle(
      color: Color(0xFF2563EB),
      fontSize: 12,
      height: 1.5,
      fontWeight: FontWeight.w600,
    );
    return Row(
      mainAxisAlignment: MainAxisAlignment.center,
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        SizedBox(
          width: 20,
          height: 20,
          child: Checkbox(
            value: value,
            onChanged: (next) => onChanged(next ?? false),
            visualDensity: VisualDensity.compact,
            materialTapTargetSize: MaterialTapTargetSize.shrinkWrap,
            activeColor: const Color(0xFF2563EB),
            side: const BorderSide(color: Color(0xFF8B98AE), width: 1.4),
          ),
        ),
        const SizedBox(width: 6),
        Flexible(
          child: Wrap(
            alignment: WrapAlignment.center,
            crossAxisAlignment: WrapCrossAlignment.center,
            children: <Widget>[
              const Text('我已阅读并同意', style: base),
              GestureDetector(
                onTap: () => _open(context, userAgreement),
                child: const Text('《用户协议》', style: link),
              ),
              const Text('和', style: base),
              GestureDetector(
                onTap: () => _open(context, privacyPolicy),
                child: const Text('《隐私政策》', style: link),
              ),
            ],
          ),
        ),
      ],
    );
  }
}

class _LoginBackdrop extends StatelessWidget {
  const _LoginBackdrop();

  @override
  Widget build(BuildContext context) {
    return Stack(
      children: <Widget>[
        Container(
          height: 330,
          decoration: const BoxDecoration(
            gradient: LinearGradient(
              begin: Alignment.topLeft,
              end: Alignment.bottomRight,
              colors: <Color>[Color(0xFF2563EB), Color(0xFF1D4ED8)],
            ),
            borderRadius: BorderRadius.only(
              bottomLeft: Radius.circular(44),
              bottomRight: Radius.circular(44),
            ),
          ),
        ),
        const Positioned(
          right: -48,
          top: -34,
          child: _Bubble(size: 176, opacity: 0.08),
        ),
        const Positioned(
          left: -54,
          top: 156,
          child: _Bubble(size: 128, opacity: 0.07),
        ),
        const Positioned(
          right: 34,
          top: 200,
          child: _Bubble(size: 42, opacity: 0.10),
        ),
      ],
    );
  }
}

class _Bubble extends StatelessWidget {
  const _Bubble({required this.size, required this.opacity});

  final double size;
  final double opacity;

  @override
  Widget build(BuildContext context) => Container(
    width: size,
    height: size,
    decoration: BoxDecoration(
      color: Colors.white.withValues(alpha: opacity),
      shape: BoxShape.circle,
    ),
  );
}
