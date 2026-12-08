import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:yudao_smart_education_app/core/routing/app_router.dart';
import 'package:yudao_smart_education_app/core/platform/mobile_runtime.dart';
import 'package:yudao_smart_education_app/core/services/auth_service.dart';
import 'package:yudao_smart_education_app/core/state/session_providers.dart';
import 'package:yudao_smart_education_app/utils/constants.dart';

class SplashScreen extends ConsumerStatefulWidget {
  const SplashScreen({super.key});

  @override
  ConsumerState<SplashScreen> createState() => _SplashScreenState();
}

class _SplashScreenState extends ConsumerState<SplashScreen>
    with SingleTickerProviderStateMixin {
  late final AnimationController _controller;
  late final Animation<double> _animation;
  bool _restoreFailed = false;
  Timer? _restoreDeadline;
  int _restoreGeneration = 0;

  @override
  void initState() {
    super.initState();
    _controller = AnimationController(
      duration: const Duration(milliseconds: 400),
      vsync: this,
    );
    _animation = CurvedAnimation(parent: _controller, curve: Curves.easeInOut);
    _controller.forward();
    _restoreSession();
  }

  Future<void> _restoreSession() async {
    if (_restoreFailed) setState(() => _restoreFailed = false);
    final generation = ++_restoreGeneration;
    _restoreDeadline?.cancel();
    _restoreDeadline = Timer(const Duration(seconds: 12), () {
      ++_restoreGeneration;
      if (mounted) setState(() => _restoreFailed = true);
    });
    try {
      final user = await AuthService().restoreSession(
        allowRetryOnTransient: true,
        stillCurrent: () => mounted && generation == _restoreGeneration,
      );
      if (!mounted || generation != _restoreGeneration) return;
      ref.read(mobileSessionProvider.notifier).setUser(user);
      if (user == null) {
        context.go('/login');
      } else {
        context.go(homeRouteFor(user), extra: user);
      }
      WidgetsBinding.instance.addPostFrameCallback(
        (_) => MobileRuntime.instance.recordStartup(),
      );
    } on Object {
      if (mounted && generation == _restoreGeneration) {
        setState(() => _restoreFailed = true);
      }
    } finally {
      if (generation == _restoreGeneration) _restoreDeadline?.cancel();
    }
  }

  @override
  void dispose() {
    _restoreDeadline?.cancel();
    _controller.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      body: ColoredBox(
        color: AppColors.splashBackground,
        child: Center(
          child: FadeTransition(
            opacity: _animation,
            child: Column(
              mainAxisAlignment: MainAxisAlignment.center,
              children: <Widget>[
                Container(
                  padding: const EdgeInsets.all(20),
                  decoration: BoxDecoration(
                    color: Colors.white.withValues(alpha: 0.1),
                    shape: BoxShape.circle,
                  ),
                  child: const Icon(
                    Icons.school_rounded,
                    size: 80,
                    color: Colors.white,
                  ),
                ),
                const SizedBox(height: 20),
                const Text(
                  '智慧教育',
                  style: TextStyle(
                    fontSize: 28,
                    fontWeight: FontWeight.w600,
                    color: AppColors.splashText,
                    letterSpacing: 1.2,
                  ),
                ),
                const SizedBox(height: 8),
                if (_restoreFailed) ...[
                  const Text(
                    '暂时无法连接，请检查网络。',
                    style: TextStyle(color: Colors.white70),
                  ),
                  TextButton(
                    onPressed: _restoreSession,
                    child: const Text('重试'),
                  ),
                  TextButton(
                    onPressed: () => context.go('/login'),
                    child: const Text('返回登录'),
                  ),
                ] else
                  const Text('正在加载…', style: TextStyle(color: Colors.white70)),
              ],
            ),
          ),
        ),
      ),
    );
  }
}
