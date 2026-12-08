import 'package:yudao_smart_education_app/core/widgets/mobile_feedback.dart';
import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:yudao_smart_education_app/core/services/mobile_message_realtime_manager.dart';
import 'package:yudao_smart_education_app/core/services/mobile_portal_service.dart';

/// Each dashboard section renders as soon as its own request completes.
mixin DashboardSections<T extends StatefulWidget> on State<T> {
  final _loads = <String, Object>{};
  final _failures = <String, Future<void> Function()>{};

  bool sectionLoading(String name) => _loads.containsKey(name);
  bool sectionFailed(String name) => _failures.containsKey(name);

  void invalidateSections(Iterable<String> names) {
    for (final name in names) {
      _loads.remove(name);
      _failures.remove(name);
    }
  }

  Future<void> loadSection<V>(
    String name,
    Future<V> Function() fetch,
    void Function(V) apply, {
    Future<void> Function()? retry,
  }) async {
    final token = Object();
    setState(() {
      _loads[name] = token;
      _failures.remove(name);
    });
    try {
      final value = await fetch();
      if (!mounted || !identical(_loads[name], token)) return;
      setState(() {
        apply(value);
        _loads.remove(name);
      });
    } on Object {
      if (!mounted || !identical(_loads[name], token)) return;
      setState(() {
        _loads.remove(name);
        _failures[name] = retry ?? () => loadSection(name, fetch, apply);
      });
    }
  }

  Widget sectionStatus(String name) {
    if (sectionLoading(name)) {
      return const LinearProgressIndicator(minHeight: 2);
    }
    final retry = _failures[name];
    if (retry == null) return const SizedBox.shrink();
    return TextButton(onPressed: retry, child: Text('$name加载失败，重试'));
  }
}

abstract final class MobilePalette {
  static const Color ink = Color(0xFF17243B);
  static const Color muted = Color(0xFF6E7E99);
  static const Color blue = Color(0xFF2563EB);
  static const Color sky = Color(0xFFEDF5FF);
  static const Color canvas = Color(0xFFF4F7FE);
  static const Color border = Color(0xFFE3EAF5);
  static const Color green = Color(0xFF0FA97A);
  static const Color orange = Color(0xFFF59E0B);
  static const Color purple = Color(0xFF7A61F5);

  // ---------------------------------------------------------------------
  // 主题感知变体
  //
  // 上面那些 const 常量只适用于浅色场景。卡片背景走
  // Theme.of(context).colorScheme.surface 时，深色模式下背景会变成
  // #151515，若文字仍用 ink(#17243B)，对比度只有 1.18:1（WCAG AA 要求
  // ≥4.5:1），标题几乎不可见。凡是"背景随主题、文字写死"的组合都必须
  // 改用下面的 *Of(context) 变体。
  // ---------------------------------------------------------------------

  static bool _isDark(BuildContext context) =>
      Theme.of(context).brightness == Brightness.dark;

  /// 主文字色：浅色 #17243B / 深色 #F5F5F5。
  static Color inkOf(BuildContext context) =>
      _isDark(context) ? const Color(0xFFF5F5F5) : ink;

  /// 次要文字色：浅色 #6E7E99 / 深色 #A8A8A8。
  static Color mutedOf(BuildContext context) =>
      _isDark(context) ? const Color(0xFFA8A8A8) : muted;

  /// 页面画布色，跟随主题的 scaffoldBackgroundColor。
  static Color canvasOf(BuildContext context) =>
      Theme.of(context).scaffoldBackgroundColor;

  /// 卡片描边色：浅色 #E3EAF5 / 深色 #2A2A2A。
  static Color borderOf(BuildContext context) =>
      _isDark(context) ? const Color(0xFF2A2A2A) : border;

  /// 浅色块底色：浅色 #EDF5FF / 深色 #1E1E1E。
  static Color skyOf(BuildContext context) =>
      _isDark(context) ? const Color(0xFF1E1E1E) : sky;

  /// 主色：深色底上 #2563EB 对比度仅 3.53:1，深色模式改用更亮的蓝。
  static Color blueOf(BuildContext context) =>
      _isDark(context) ? const Color(0xFF6E9BFF) : blue;
}

/// Keep each role's system status bar legible while its dashboard scrolls.
/// The visual hero scrolls away; the native status bar must not inherit a
/// transparent/black fallback or cover the first card underneath it.
class MobileDashboardSystemBars extends StatelessWidget {
  const MobileDashboardSystemBars({
    required this.statusBarColor,
    required this.child,
    this.lightIcons = true,
    super.key,
  });

  final Color statusBarColor;
  final bool lightIcons;
  final Widget child;

  @override
  Widget build(BuildContext context) => AnnotatedRegion<SystemUiOverlayStyle>(
    value: SystemUiOverlayStyle(
      statusBarColor: statusBarColor,
      statusBarIconBrightness: lightIcons ? Brightness.light : Brightness.dark,
      statusBarBrightness: lightIcons ? Brightness.dark : Brightness.light,
    ),
    child: child,
  );
}

/// Shared unread-message behavior for student, parent and teacher dashboards.
/// It follows WebSocket events and refreshes after Message Center is closed.
class MobileUnreadMessageButton extends StatefulWidget {
  const MobileUnreadMessageButton({
    required this.onPressed,
    this.foregroundColor = Colors.white,
    super.key,
  });

  final Future<void> Function() onPressed;
  final Color foregroundColor;

  @override
  State<MobileUnreadMessageButton> createState() =>
      _MobileUnreadMessageButtonState();
}

class _MobileUnreadMessageButtonState extends State<MobileUnreadMessageButton> {
  final _service = MobilePortalService();
  StreamSubscription<void>? _subscription;
  int _unreadCount = 0;
  int _requestVersion = 0;

  @override
  void initState() {
    super.initState();
    _refresh();
    // 订阅节流后的刷新信号：多个 WS 消息在 500ms 窗口内只会触发一次刷新，
    // 避免消息风暴时多个仪表盘同时连发未读数请求。
    _subscription = MobileMessageRealtimeManager.instance.refreshSignal.listen(
      (_) => _refresh(),
    );
  }

  @override
  void dispose() {
    _requestVersion++;
    _subscription?.cancel();
    super.dispose();
  }

  Future<void> _refresh() async {
    final requestVersion = ++_requestVersion;
    try {
      final count = await _service.unreadCount();
      if (!mounted || requestVersion != _requestVersion) return;
      setState(() => _unreadCount = count);
    } on Object {
      // A temporarily unavailable counter must not block the dashboard.
    }
  }

  Future<void> _open() async {
    await widget.onPressed();
    if (mounted) await _refresh();
  }

  @override
  Widget build(BuildContext context) => Semantics(
    button: true,
    label: _unreadCount == 0 ? '消息' : '消息，$_unreadCount 条未读',
    child: IconButton(
      tooltip: _unreadCount == 0 ? '消息' : '$_unreadCount 条未读消息',
      onPressed: _open,
      icon: Badge(
        isLabelVisible: _unreadCount > 0,
        label: Text(_unreadCount > 99 ? '99+' : '$_unreadCount'),
        child: Icon(
          Icons.notifications_none_rounded,
          color: widget.foregroundColor,
        ),
      ),
    ),
  );
}

class MobileSectionCard extends StatelessWidget {
  const MobileSectionCard({
    required this.child,
    this.padding,
    this.onTap,
    super.key,
  });

  final Widget child;
  final EdgeInsetsGeometry? padding;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    final content = Padding(
      padding: padding ?? const EdgeInsets.all(18),
      child: child,
    );
    return DecoratedBox(
      decoration: BoxDecoration(
        color: Theme.of(context).colorScheme.surface,
        borderRadius: BorderRadius.circular(16),
        // 描边同样要跟随主题，否则深色卡片配浅色边框会非常刺眼。
        border: Border.all(color: MobilePalette.borderOf(context)),
      ),
      child: onTap == null
          ? content
          : Material(
              color: Colors.transparent,
              child: InkWell(
                borderRadius: BorderRadius.circular(16),
                onTap: onTap,
                child: content,
              ),
            ),
    );
  }
}

class MobileSectionTitle extends StatelessWidget {
  const MobileSectionTitle({
    required this.title,
    this.actionLabel,
    this.onAction,
    super.key,
  });

  final String title;
  final String? actionLabel;
  final VoidCallback? onAction;

  @override
  Widget build(BuildContext context) {
    return Row(
      children: <Widget>[
        Expanded(
          child: Text(
            title,
            style: TextStyle(
              // 卡片背景随主题变化，标题必须同步，否则深色模式下不可读。
              color: MobilePalette.inkOf(context),
              fontSize: 18,
              fontWeight: FontWeight.w800,
            ),
          ),
        ),
        if (actionLabel != null)
          TextButton(
            onPressed: onAction,
            child: Row(
              mainAxisSize: MainAxisSize.min,
              children: <Widget>[
                Text(
                  actionLabel!,
                  style: TextStyle(color: MobilePalette.mutedOf(context)),
                ),
                Icon(
                  Icons.chevron_right_rounded,
                  size: 19,
                  color: MobilePalette.mutedOf(context),
                ),
              ],
            ),
          ),
      ],
    );
  }
}

class MobileQuickAction extends StatelessWidget {
  const MobileQuickAction({
    required this.icon,
    required this.label,
    required this.color,
    this.onTap,
    super.key,
  });

  final IconData icon;
  final String label;
  final Color color;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    return Semantics(
      button: true,
      label: label,
      child: InkWell(
        borderRadius: BorderRadius.circular(16),
        onTap: onTap,
        child: Padding(
          padding: const EdgeInsets.symmetric(vertical: 5),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: <Widget>[
              Container(
                width: 50,
                height: 50,
                decoration: BoxDecoration(
                  color: color.withValues(alpha: 0.10),
                  borderRadius: BorderRadius.circular(14),
                  border: Border.all(color: color.withValues(alpha: 0.18)),
                ),
                child: Icon(icon, color: color, size: 25),
              ),
              const SizedBox(height: 9),
              Text(
                label,
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: TextStyle(
                  color: MobilePalette.inkOf(context),
                  fontSize: 13,
                  fontWeight: FontWeight.w600,
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

class MobileBottomBar extends StatelessWidget {
  const MobileBottomBar({
    required this.items,
    this.selectedIndex = 0,
    this.onSelected,
    super.key,
  });

  final List<MobileBottomItem> items;
  final int selectedIndex;
  final ValueChanged<int>? onSelected;

  @override
  Widget build(BuildContext context) {
    return SafeArea(
      top: false,
      child: Container(
        decoration: BoxDecoration(
          // 深色模式下若仍用白底，选中态/未选中态文字会落在浅色背景上，
          // 对比度反而比修复前更低（2.38:1 / 2.69:1）。必须跟随主题。
          color: Theme.of(context).colorScheme.surface,
          border: Border(top: BorderSide(color: MobilePalette.borderOf(context))),
        ),
        padding: const EdgeInsets.fromLTRB(8, 7, 8, 5),
        child: Row(
          children: List<Widget>.generate(items.length, (index) {
            final item = items[index];
            final selected = index == selectedIndex;
            return Expanded(
              child: Semantics(
                selected: selected,
                button: true,
                child: InkWell(
                  borderRadius: BorderRadius.circular(14),
                  onTap: () => onSelected?.call(index),
                  child: AnimatedContainer(
                    duration: const Duration(milliseconds: 160),
                    margin: const EdgeInsets.symmetric(horizontal: 10),
                    decoration: BoxDecoration(
                      color: selected
                          ? MobilePalette.skyOf(context)
                          : Colors.transparent,
                      borderRadius: BorderRadius.circular(12),
                    ),
                    padding: const EdgeInsets.symmetric(vertical: 5),
                    child: Column(
                      mainAxisSize: MainAxisSize.min,
                      children: <Widget>[
                        Icon(
                          selected ? item.selectedIcon : item.icon,
                          color: selected
                              ? MobilePalette.blueOf(context)
                              : MobilePalette.mutedOf(context),
                          size: 24,
                        ),
                        const SizedBox(height: 2),
                        Text(
                          item.label,
                          style: TextStyle(
                            color: selected
                                ? MobilePalette.blueOf(context)
                                : MobilePalette.mutedOf(context),
                            fontSize: 12,
                            fontWeight: selected
                                ? FontWeight.w700
                                : FontWeight.w500,
                          ),
                        ),
                      ],
                    ),
                  ),
                ),
              ),
            );
          }),
        ),
      ),
    );
  }
}

class MobileBottomItem {
  const MobileBottomItem({
    required this.label,
    required this.icon,
    required this.selectedIcon,
  });

  final String label;
  final IconData icon;
  final IconData selectedIcon;
}

void showFeatureComingSoon(BuildContext context, String feature) {
  MobileFeedback.showSnackBar(
    context,
    SnackBar(content: Text('$feature 正在接入学校业务数据')),
  );
}
