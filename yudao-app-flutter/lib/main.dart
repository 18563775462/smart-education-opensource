import 'dart:async';
import 'dart:ui';

import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_feedback.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart' show ProviderScope;
import 'package:provider/provider.dart';
import 'package:yudao_smart_education_app/core/routing/app_router.dart';
import 'package:yudao_smart_education_app/core/session/auth_session_events.dart';
import 'package:yudao_smart_education_app/core/platform/mobile_runtime.dart';
import 'package:yudao_smart_education_app/core/services/mobile_notification_service.dart';
import 'package:yudao_smart_education_app/core/theme/theme_manager.dart';
import 'package:yudao_smart_education_app/features/legal/legal_consent_store.dart';
import 'package:yudao_smart_education_app/utils/constants.dart';

/// 登录态过期时用于全局提示的脚手架 key。
final GlobalKey<ScaffoldMessengerState> appScaffoldMessengerKey =
    GlobalKey<ScaffoldMessengerState>();

Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();
  MobileRuntime.instance.initialize();
  // 首启同意状态需要在路由守卫判断前就绪，否则会闪一下登录页再被拦回。
  await LegalConsentStore.instance.load();
  FlutterError.onError = FlutterError.presentError;
  PlatformDispatcher.instance.onError = (error, stack) {
    FlutterError.reportError(
      FlutterErrorDetails(exception: error, stack: stack),
    );
    return true;
  };
  ErrorWidget.builder = (_) => Material(
    child: SafeArea(
      child: Center(
        child: TextButton(
          onPressed: () => appRouter.go('/splash'),
          child: const Text('页面暂时无法显示，返回首页'),
        ),
      ),
    ),
  );
  unawaited(MobileNotificationService.instance.initialize());
  AuthSessionEvents.instance.onExpired.listen((_) {
    final location = appRouter.routerDelegate.currentConfiguration.uri.path;
    if (location == '/login') return;
    appRouter.go('/login');
    appScaffoldMessengerKey.currentState?.showSnackBar(
      const SnackBar(content: Text('登录已过期，请重新登录')),
    );
  });
  runApp(const SmartEducationApp());
}

class SmartEducationApp extends StatelessWidget {
  const SmartEducationApp({super.key});

  @override
  Widget build(BuildContext context) {
    return ProviderScope(
      child: ChangeNotifierProvider(
        create: (_) => ThemeManager(),
        child: Consumer<ThemeManager>(
          builder: (context, themeManager, _) {
            return MaterialApp.router(
              scaffoldMessengerKey: appScaffoldMessengerKey,
              title: '智慧教育',
              debugShowCheckedModeBanner: false,
              // 中文本地化：不配置时 showDatePicker / showTimePicker 等
              // Material 内置组件会显示英文文案。
              localizationsDelegates: const <LocalizationsDelegate<dynamic>>[
                GlobalMaterialLocalizations.delegate,
                GlobalWidgetsLocalizations.delegate,
                GlobalCupertinoLocalizations.delegate,
              ],
              supportedLocales: const <Locale>[
                Locale('zh', 'CN'),
                Locale('en', 'US'),
              ],
              locale: const Locale('zh', 'CN'),
              themeMode: themeManager.mode,
              theme: applyMobileSurfaceTheme(
                ThemeData(
                  brightness: Brightness.light,
                  primaryColor: AppColors.lightPrimary,
                  scaffoldBackgroundColor: AppColors.lightBackground,
                  fontFamily: 'Outfit',
                  colorScheme: const ColorScheme.light(
                    primary: AppColors.lightPrimary,
                    secondary: AppColors.lightSecondary,
                    surface: AppColors.lightSurface,
                    error: AppColors.error,
                  ),
                  appBarTheme: const AppBarTheme(
                    backgroundColor: AppColors.lightSurface,
                    foregroundColor: AppColors.lightTextPrimary,
                    elevation: 0,
                    surfaceTintColor: Colors.transparent,
                  ),
                  cardTheme: CardThemeData(
                    color: AppColors.lightSurface,
                    elevation: 0,
                    shape: RoundedRectangleBorder(
                      borderRadius: BorderRadius.circular(12),
                      side: const BorderSide(color: AppColors.lightBorder),
                    ),
                  ),
                  elevatedButtonTheme: ElevatedButtonThemeData(
                    style: ElevatedButton.styleFrom(
                      backgroundColor: AppColors.lightPrimary,
                      foregroundColor: Colors.white,
                      shape: RoundedRectangleBorder(
                        borderRadius: BorderRadius.circular(12),
                      ),
                    ),
                  ),
                  inputDecorationTheme: InputDecorationTheme(
                    filled: true,
                    fillColor: AppColors.lightSurfaceAlt,
                    border: OutlineInputBorder(
                      borderRadius: BorderRadius.circular(12),
                      borderSide: const BorderSide(
                        color: AppColors.lightBorder,
                      ),
                    ),
                    enabledBorder: OutlineInputBorder(
                      borderRadius: BorderRadius.circular(12),
                      borderSide: const BorderSide(
                        color: AppColors.lightBorder,
                      ),
                    ),
                    focusedBorder: OutlineInputBorder(
                      borderRadius: BorderRadius.circular(12),
                      borderSide: const BorderSide(
                        color: AppColors.lightPrimary,
                        width: 2,
                      ),
                    ),
                  ),
                  dividerTheme: const DividerThemeData(
                    color: AppColors.lightDivider,
                    thickness: 1,
                  ),
                  pageTransitionsTheme: const PageTransitionsTheme(
                    builders: {
                      TargetPlatform.android: ZoomPageTransitionsBuilder(),
                      TargetPlatform.iOS: CupertinoPageTransitionsBuilder(),
                      TargetPlatform.windows: ZoomPageTransitionsBuilder(),
                      TargetPlatform.macOS: ZoomPageTransitionsBuilder(),
                    },
                  ),
                ),
              ),
              darkTheme: applyMobileSurfaceTheme(
                ThemeData(
                  brightness: Brightness.dark,
                  primaryColor: AppColors.darkPrimary,
                  scaffoldBackgroundColor: AppColors.darkBackground,
                  fontFamily: 'Outfit',
                  colorScheme: const ColorScheme.dark(
                    primary: AppColors.darkPrimary,
                    secondary: AppColors.darkSecondary,
                    surface: AppColors.darkSurface,
                    error: AppColors.error,
                  ),
                  appBarTheme: const AppBarTheme(
                    backgroundColor: AppColors.darkBackground,
                    foregroundColor: AppColors.darkTextPrimary,
                    elevation: 0,
                    surfaceTintColor: Colors.transparent,
                  ),
                  cardTheme: CardThemeData(
                    color: AppColors.darkSurface,
                    elevation: 0,
                    shape: RoundedRectangleBorder(
                      borderRadius: BorderRadius.circular(12),
                      side: const BorderSide(color: AppColors.darkBorder),
                    ),
                  ),
                  elevatedButtonTheme: ElevatedButtonThemeData(
                    style: ElevatedButton.styleFrom(
                      backgroundColor: AppColors.darkPrimary,
                      foregroundColor: Colors.white,
                      shape: RoundedRectangleBorder(
                        borderRadius: BorderRadius.circular(12),
                      ),
                    ),
                  ),
                  inputDecorationTheme: InputDecorationTheme(
                    filled: true,
                    fillColor: AppColors.darkSurfaceAlt,
                    border: OutlineInputBorder(
                      borderRadius: BorderRadius.circular(12),
                      borderSide: const BorderSide(color: AppColors.darkBorder),
                    ),
                    enabledBorder: OutlineInputBorder(
                      borderRadius: BorderRadius.circular(12),
                      borderSide: const BorderSide(color: AppColors.darkBorder),
                    ),
                    focusedBorder: OutlineInputBorder(
                      borderRadius: BorderRadius.circular(12),
                      borderSide: const BorderSide(
                        color: AppColors.darkPrimary,
                        width: 2,
                      ),
                    ),
                  ),
                  dividerTheme: const DividerThemeData(
                    color: AppColors.darkDivider,
                    thickness: 1,
                  ),
                  pageTransitionsTheme: const PageTransitionsTheme(
                    builders: {
                      TargetPlatform.android: ZoomPageTransitionsBuilder(),
                      TargetPlatform.iOS: CupertinoPageTransitionsBuilder(),
                      TargetPlatform.windows: ZoomPageTransitionsBuilder(),
                      TargetPlatform.macOS: ZoomPageTransitionsBuilder(),
                    },
                  ),
                ),
              ),
              routerConfig: appRouter,
            );
          },
        ),
      ),
    );
  }
}
