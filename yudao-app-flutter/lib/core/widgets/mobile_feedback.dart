import 'package:flutter/material.dart';

/// One presentation policy for transient feedback. Replace the current message
/// instead of queuing repeated failures, while retaining actions and durations.
/// 反馈的语义类型。决定图标与强调色，让用户一眼区分成功与失败。
enum MobileFeedbackTone {
  /// 中性提示（默认）
  info,

  /// 操作成功
  success,

  /// 操作失败
  failure,
}

abstract final class MobileFeedback {
  /// 成功提示。
  static ScaffoldFeatureController<SnackBar, SnackBarClosedReason> success(
    BuildContext context,
    String message,
  ) => showSnackBar(
    context,
    SnackBar(content: Text(message)),
    tone: MobileFeedbackTone.success,
  );

  /// 失败提示。
  static ScaffoldFeatureController<SnackBar, SnackBarClosedReason> failure(
    BuildContext context,
    String message,
  ) => showSnackBar(
    context,
    SnackBar(content: Text(message)),
    tone: MobileFeedbackTone.failure,
  );

  /// 中性提示。
  static ScaffoldFeatureController<SnackBar, SnackBarClosedReason> info(
    BuildContext context,
    String message,
  ) => showSnackBar(context, SnackBar(content: Text(message)));

  static ScaffoldFeatureController<SnackBar, SnackBarClosedReason> showSnackBar(
    BuildContext context,
    SnackBar message, {
    MobileFeedbackTone tone = MobileFeedbackTone.info,
  }) {
    final messenger = ScaffoldMessenger.of(context);
    messenger.clearSnackBars();
    final Color? background = message.backgroundColor;
    final bool onDark =
        background != null &&
        ThemeData.estimateBrightnessForColor(background) == Brightness.dark;
    final Color foreground = onDark ? Colors.white : const Color(0xFF17243B);
    return messenger.showSnackBar(
      SnackBar(
        content: Row(
          children: [
            Container(
              width: 28,
              height: 28,
              decoration: BoxDecoration(
                color: onDark
                    ? Colors.white.withValues(alpha: 0.16)
                    : switch (tone) {
                        MobileFeedbackTone.success => const Color(0xFFE7F7ED),
                        MobileFeedbackTone.failure => const Color(0xFFFDECEA),
                        MobileFeedbackTone.info => const Color(0xFFEAF1FF),
                      },
                borderRadius: BorderRadius.circular(9),
              ),
              child: Icon(
                // 成功/失败用不同图标，避免"提交成功"和"提交失败"长得一样。
                switch (tone) {
                  MobileFeedbackTone.success => Icons.check_circle_outline_rounded,
                  MobileFeedbackTone.failure => Icons.error_outline_rounded,
                  MobileFeedbackTone.info => Icons.info_outline_rounded,
                },
                size: 17,
                color: onDark
                    ? Colors.white
                    : switch (tone) {
                        MobileFeedbackTone.success => const Color(0xFF15803D),
                        MobileFeedbackTone.failure => const Color(0xFFB42318),
                        MobileFeedbackTone.info => const Color(0xFF2563EB),
                      },
              ),
            ),
            const SizedBox(width: 10),
            Expanded(
              child: DefaultTextStyle.merge(
                style: TextStyle(color: foreground, fontSize: 13, height: 1.45),
                child: message.content,
              ),
            ),
          ],
        ),
        action: message.action,
        duration: message.duration,
        backgroundColor: background,
        elevation: 0,
        behavior: SnackBarBehavior.floating,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(16),
          side: BorderSide(
            color: onDark ? Colors.transparent : const Color(0xFFE3EAF5),
          ),
        ),
        margin: const EdgeInsets.fromLTRB(16, 0, 16, 16),
        showCloseIcon: true,
        closeIconColor: foreground,
      ),
    );
  }

  static Future<bool> confirm(
    BuildContext context, {
    required String title,
    required String message,
    String confirmLabel = '确认',
    bool destructive = false,
  }) async =>
      await showDialog<bool>(
        context: context,
        builder: (dialogContext) {
          final scheme = Theme.of(dialogContext).colorScheme;
          final accent = destructive ? scheme.error : scheme.primary;
          return AlertDialog(
            title: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                Container(
                  width: 46,
                  height: 46,
                  decoration: BoxDecoration(
                    color: accent.withValues(alpha: 0.10),
                    borderRadius: BorderRadius.circular(14),
                    border: Border.all(color: accent.withValues(alpha: 0.22)),
                  ),
                  child: Icon(
                    destructive
                        ? Icons.warning_amber_rounded
                        : Icons.help_outline_rounded,
                    color: accent,
                    size: 24,
                  ),
                ),
                const SizedBox(height: 12),
                Text(title, textAlign: TextAlign.center),
              ],
            ),
            content: Text(message, textAlign: TextAlign.center),
            actionsAlignment: MainAxisAlignment.center,
            actions: [
              TextButton(
                onPressed: () => Navigator.pop(dialogContext, false),
                child: const Text('取消'),
              ),
              FilledButton(
                onPressed: () => Navigator.pop(dialogContext, true),
                style: destructive
                    ? FilledButton.styleFrom(backgroundColor: scheme.error)
                    : null,
                child: Text(confirmLabel),
              ),
            ],
          );
        },
      ) ??
      false;
}

ThemeData applyMobileSurfaceTheme(ThemeData theme) {
  final bool dark = theme.brightness == Brightness.dark;
  final Color surface = dark ? theme.colorScheme.surface : Colors.white;
  final Color canvas = dark
      ? theme.scaffoldBackgroundColor
      : const Color(0xFFF4F7FE);
  final Color ink = dark
      ? theme.colorScheme.onSurface
      : const Color(0xFF17243B);
  final Color muted = dark
      ? theme.colorScheme.onSurfaceVariant
      : const Color(0xFF6E7E99);
  final Color line = dark ? const Color(0xFF2A2A2A) : const Color(0xFFE3EAF5);
  final Color inputFill = dark
      ? theme.colorScheme.surfaceContainerHighest.withValues(alpha: 0.3)
      : const Color(0xFFF7FAFF);
  const Color blue = Color(0xFF2563EB);

  return theme.copyWith(
    scaffoldBackgroundColor: canvas,
    colorScheme: theme.colorScheme.copyWith(
      primary: blue,
      onPrimary: Colors.white,
      secondary: blue,
      surface: surface,
    ),
    appBarTheme: AppBarTheme(
      backgroundColor: surface,
      foregroundColor: ink,
      elevation: 0,
      scrolledUnderElevation: 0,
      surfaceTintColor: Colors.transparent,
      titleTextStyle: TextStyle(
        color: ink,
        fontSize: 18,
        fontWeight: FontWeight.w800,
      ),
      iconTheme: IconThemeData(color: ink),
    ),
    cardTheme: CardThemeData(
      color: surface,
      elevation: 0,
      margin: EdgeInsets.zero,
      surfaceTintColor: Colors.transparent,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(16),
        side: BorderSide(color: line),
      ),
    ),
    textButtonTheme: TextButtonThemeData(
      style: TextButton.styleFrom(
        foregroundColor: blue,
        textStyle: const TextStyle(fontSize: 14, fontWeight: FontWeight.w600),
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(12)),
      ),
    ),
    outlinedButtonTheme: OutlinedButtonThemeData(
      style: OutlinedButton.styleFrom(
        foregroundColor: blue,
        side: BorderSide(color: line),
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(14)),
      ),
    ),
    filledButtonTheme: FilledButtonThemeData(
      style: FilledButton.styleFrom(
        backgroundColor: blue,
        foregroundColor: Colors.white,
        elevation: 0,
        minimumSize: const Size(0, 44),
        padding: const EdgeInsets.symmetric(horizontal: 20),
        textStyle: const TextStyle(fontSize: 14, fontWeight: FontWeight.w700),
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(14)),
      ),
    ),
    elevatedButtonTheme: ElevatedButtonThemeData(
      style: ElevatedButton.styleFrom(
        backgroundColor: blue,
        foregroundColor: Colors.white,
        elevation: 0,
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(14)),
      ),
    ),
    dialogTheme: DialogThemeData(
      backgroundColor: surface,
      surfaceTintColor: Colors.transparent,
      elevation: 0,
      insetPadding: const EdgeInsets.symmetric(horizontal: 28, vertical: 24),
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(20),
        side: BorderSide(color: line),
      ),
      iconColor: blue,
      titleTextStyle: TextStyle(
        color: ink,
        fontSize: 18,
        fontWeight: FontWeight.w800,
      ),
      contentTextStyle: TextStyle(color: muted, fontSize: 13.5, height: 1.55),
      actionsPadding: const EdgeInsets.fromLTRB(20, 2, 20, 16),
    ),
    bottomSheetTheme: BottomSheetThemeData(
      backgroundColor: surface,
      modalBackgroundColor: surface,
      surfaceTintColor: Colors.transparent,
      elevation: 0,
      modalElevation: 0,
      showDragHandle: true,
      clipBehavior: Clip.antiAlias,
      shape: const RoundedRectangleBorder(
        borderRadius: BorderRadius.vertical(top: Radius.circular(20)),
      ),
      constraints: const BoxConstraints(maxWidth: 640),
    ),
    snackBarTheme: SnackBarThemeData(
      backgroundColor: surface,
      elevation: 0,
      behavior: SnackBarBehavior.floating,
      contentTextStyle: TextStyle(color: ink, fontSize: 13, height: 1.45),
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(16),
        side: BorderSide(color: line),
      ),
      insetPadding: const EdgeInsets.fromLTRB(16, 0, 16, 16),
      actionTextColor: blue,
      closeIconColor: ink,
    ),
    inputDecorationTheme: InputDecorationTheme(
      filled: true,
      fillColor: inputFill,
      hintStyle: TextStyle(color: muted, fontSize: 13),
      contentPadding: const EdgeInsets.symmetric(horizontal: 14, vertical: 12),
      border: OutlineInputBorder(
        borderRadius: BorderRadius.circular(14),
        borderSide: BorderSide(color: line),
      ),
      enabledBorder: OutlineInputBorder(
        borderRadius: BorderRadius.circular(14),
        borderSide: BorderSide(color: line),
      ),
      focusedBorder: OutlineInputBorder(
        borderRadius: BorderRadius.circular(14),
        borderSide: const BorderSide(color: blue, width: 1.5),
      ),
      errorBorder: OutlineInputBorder(
        borderRadius: BorderRadius.circular(14),
        borderSide: BorderSide(color: theme.colorScheme.error),
      ),
      focusedErrorBorder: OutlineInputBorder(
        borderRadius: BorderRadius.circular(14),
        borderSide: BorderSide(color: theme.colorScheme.error, width: 1.5),
      ),
    ),
    dividerTheme: DividerThemeData(
      // 深色模式必须换深色分割线，浅色 #EEF3FA 在 #151515 上过于刺眼。
      color: dark ? const Color(0xFF1F1F1F) : const Color(0xFFEEF3FA),
      thickness: 1,
      space: 1,
    ),
    chipTheme: ChipThemeData(
      backgroundColor: dark ? const Color(0xFF1E1E1E) : const Color(0xFFF3F7FE),
      side: BorderSide(color: line),
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(10)),
      labelStyle: TextStyle(color: ink, fontSize: 12),
      padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 4),
    ),
    popupMenuTheme: PopupMenuThemeData(
      color: surface,
      elevation: 0,
      textStyle: TextStyle(color: ink, fontSize: 14),
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(14),
        side: BorderSide(color: line),
      ),
    ),
    progressIndicatorTheme: ProgressIndicatorThemeData(
      color: blue,
      // 深色轨道改用深灰，避免浅蓝轨道在深色底上过亮。
      circularTrackColor: dark
          ? const Color(0xFF282828)
          : const Color(0xFFEAF1FF),
    ),
    floatingActionButtonTheme: FloatingActionButtonThemeData(
      backgroundColor: blue,
      foregroundColor: Colors.white,
      elevation: 0,
      focusElevation: 0,
      hoverElevation: 0,
      highlightElevation: 0,
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(16)),
    ),
    textSelectionTheme: TextSelectionThemeData(
      cursorColor: blue,
      selectionColor: blue.withValues(alpha: 0.22),
      selectionHandleColor: blue,
    ),
    datePickerTheme: DatePickerThemeData(
      backgroundColor: surface,
      surfaceTintColor: Colors.transparent,
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(20)),
    ),
    timePickerTheme: TimePickerThemeData(
      backgroundColor: surface,
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(20)),
    ),
  );
}
