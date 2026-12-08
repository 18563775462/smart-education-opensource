import 'package:flutter/material.dart';
import 'package:flutter/foundation.dart';

class AppColors {
  // Light Mode Colors（蓝白扁平主题）
  static const Color lightBackground = Color(0xFFF4F7FE);
  static const Color lightSurface = Color(0xFFFFFFFF);
  static const Color lightSurfaceAlt = Color(0xFFF6F9FF);
  static const Color lightTextPrimary = Color(0xFF17243B);
  static const Color lightTextSecondary = Color(0xFF5F6F8A);
  static const Color lightTextTertiary = Color(0xFF93A1B8);
  static const Color lightPrimary = Color(0xFF2563EB);
  static const Color lightSecondary = Color(0xFF3B82F6);
  static const Color lightSilver = Color(0xFFB8C4D8);
  static const Color lightBorder = Color(0xFFE3EAF5);
  static const Color lightDivider = Color(0xFFEEF3FA);

  // Dark Mode Colors
  static const Color darkBackground = Color(0xFF0A0A0A);
  static const Color darkSurface = Color(0xFF151515);
  static const Color darkSurfaceAlt = Color(0xFF1E1E1E);
  static const Color darkSurfaceElevated = Color(0xFF282828);
  static const Color darkTextPrimary = Color(0xFFF5F5F5);
  static const Color darkTextSecondary = Color(0xFFA8A8A8);
  static const Color darkTextTertiary = Color(0xFF6B6B6B);
  static const Color darkPrimary = Color(0xFF5C6BC0);
  static const Color darkSecondary = Color(0xFFE04868);
  static const Color darkSilver = Color(0xFFC0C0C0);
  static const Color darkBorder = Color(0xFF2A2A2A);
  static const Color darkDivider = Color(0xFF1F1F1F);

  // Shared Status Colors
  static const Color success = Color(0xFF0FA97A);
  static const Color warning = Color(0xFFF59E0B);
  static const Color error = Color(0xFFDC4C4C);

  // Splash Screen
  static const Color splashBackground = Color(0xFF2563EB);
  static const Color splashText = Color(0xFFFFFFFF);

  // Backward Compatibility (light mode defaults)
  static const Color primary = lightPrimary;
  static const Color secondary = lightSecondary;
  static const Color background = lightBackground;
  static const Color surface = lightSurface;
  static const Color textPrimary = lightTextPrimary;
  static const Color textSecondary = lightTextSecondary;

  // Theme-Aware Getters (use these when you have BuildContext)
  static Color backgroundOf(BuildContext context) =>
      Theme.of(context).scaffoldBackgroundColor;
  static Color surfaceOf(BuildContext context) =>
      Theme.of(context).colorScheme.surface;
  static Color surfaceAltOf(BuildContext context) =>
      Theme.of(context).brightness == Brightness.dark
      ? darkSurfaceAlt
      : lightSurfaceAlt;
  static Color surfaceElevatedOf(BuildContext context) =>
      Theme.of(context).brightness == Brightness.dark
      ? darkSurfaceElevated
      : lightSurface;
  static Color textPrimaryOf(BuildContext context) =>
      Theme.of(context).brightness == Brightness.dark
      ? darkTextPrimary
      : lightTextPrimary;
  static Color textSecondaryOf(BuildContext context) =>
      Theme.of(context).brightness == Brightness.dark
      ? darkTextSecondary
      : lightTextSecondary;
  static Color textTertiaryOf(BuildContext context) =>
      Theme.of(context).brightness == Brightness.dark
      ? darkTextTertiary
      : lightTextTertiary;
  static Color primaryOf(BuildContext context) =>
      Theme.of(context).colorScheme.primary;
  static Color secondaryOf(BuildContext context) =>
      Theme.of(context).colorScheme.secondary;
  static Color silverOf(BuildContext context) =>
      Theme.of(context).brightness == Brightness.dark
      ? darkSilver
      : lightSilver;
  static Color borderOf(BuildContext context) =>
      Theme.of(context).brightness == Brightness.dark
      ? darkBorder
      : lightBorder;
  static Color dividerOf(BuildContext context) =>
      Theme.of(context).brightness == Brightness.dark
      ? darkDivider
      : lightDivider;
}

class ApiConstants {
  static const String _configuredUrl = String.fromEnvironment(
    'API_BASE_URL',
    defaultValue: '',
  );
  static const String _configuredAgentV2Url = String.fromEnvironment(
    'AGENT_V2_BASE_URL',
    defaultValue: '',
  );

  static String get baseUrl {
    if (_configuredUrl.isNotEmpty) {
      return _configuredUrl;
    }
    if (kReleaseMode) {
      throw StateError('发布包必须通过 --dart-define=API_BASE_URL 配置教育后端地址');
    }
    return 'http://127.0.0.1:48080/admin-api';
  }

  static String get agentV2BaseUrl {
    if (_configuredAgentV2Url.isNotEmpty) return _configuredAgentV2Url;
    if (!kReleaseMode) return 'http://127.0.0.1:48090';

    final apiUri = Uri.parse(baseUrl);
    return apiUri.replace(path: '/agent-v2-api').toString();
  }
}

class AppTextStyles {
  // Theme-aware (use these when you have context)
  static TextStyle heading1(BuildContext context) => TextStyle(
    fontFamily: 'Outfit',
    fontSize: 28,
    fontWeight: FontWeight.bold,
    color: AppColors.textPrimaryOf(context),
  );
  static TextStyle heading2(BuildContext context) => TextStyle(
    fontFamily: 'Outfit',
    fontSize: 24,
    fontWeight: FontWeight.w600,
    color: AppColors.textPrimaryOf(context),
  );
  static TextStyle body(BuildContext context) => TextStyle(
    fontFamily: 'Outfit',
    fontSize: 16,
    color: AppColors.textSecondaryOf(context),
  );
  static TextStyle button(BuildContext context) => const TextStyle(
    fontFamily: 'Outfit',
    fontSize: 16,
    fontWeight: FontWeight.bold,
    color: Colors.white,
  );

  // Backward-compatible statics (light mode defaults)
  static TextStyle get heading1Static => const TextStyle(
    fontFamily: 'Outfit',
    fontSize: 28,
    fontWeight: FontWeight.bold,
    color: AppColors.lightTextPrimary,
  );
  static TextStyle get heading2Static => const TextStyle(
    fontFamily: 'Outfit',
    fontSize: 24,
    fontWeight: FontWeight.w600,
    color: AppColors.lightTextPrimary,
  );
  static TextStyle get bodyStatic => const TextStyle(
    fontFamily: 'Outfit',
    fontSize: 16,
    color: AppColors.lightTextSecondary,
  );
  static TextStyle get buttonStatic => const TextStyle(
    fontFamily: 'Outfit',
    fontSize: 16,
    fontWeight: FontWeight.bold,
    color: Colors.white,
  );
}
