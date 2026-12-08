import 'package:flutter/material.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_dashboard_widgets.dart';

class WorkspaceHeader extends StatelessWidget {
  const WorkspaceHeader({
    required this.title,
    required this.subtitle,
    this.eyebrow,
    this.trailing,
    this.showBack = true,
    super.key,
  });
  final String title, subtitle;
  final String? eyebrow;
  final Widget? trailing;
  final bool showBack;
  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.fromLTRB(20, 16, 20, 18),
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        if (eyebrow != null) ...[
          Text(
            eyebrow!,
            style: TextStyle(
              color: MobilePalette.mutedOf(context),
              fontSize: 12,
              fontWeight: FontWeight.w600,
            ),
          ),
          const SizedBox(height: 6),
        ],
        Row(
          children: [
            if (showBack && Navigator.of(context).canPop())
              Padding(
                padding: const EdgeInsets.only(right: 8),
                child: IconButton.filledTonal(
                  tooltip: '返回',
                  onPressed: () => Navigator.pop(context),
                  icon: const Icon(Icons.arrow_back_rounded, size: 21),
                  style: IconButton.styleFrom(
                    backgroundColor: Theme.of(context).colorScheme.surface,
                    foregroundColor: MobilePalette.inkOf(context),
                  ),
                ),
              ),
            Expanded(
              child: Text(
                title,
                style: TextStyle(
                  color: MobilePalette.inkOf(context),
                  fontSize: 27,
                  fontWeight: FontWeight.w800,
                  height: 1.2,
                ),
              ),
            ),
            ?trailing,
          ],
        ),
        const SizedBox(height: 8),
        Text(
          subtitle,
          style: TextStyle(
            color: MobilePalette.mutedOf(context),
            fontSize: 13,
            height: 1.5,
          ),
        ),
      ],
    ),
  );
}

class WorkspaceMetrics extends StatelessWidget {
  const WorkspaceMetrics({required this.items, super.key});
  final List<(String, String)> items;
  @override
  Widget build(BuildContext context) => MobileSectionCard(
    padding: const EdgeInsets.symmetric(vertical: 16),
    child: IntrinsicHeight(
      child: Row(
        children: [
          for (var i = 0; i < items.length; i++) ...[
            if (i > 0)
              VerticalDivider(
                width: 1,
                indent: 4,
                endIndent: 4,
                color: MobilePalette.borderOf(context),
              ),
            Expanded(
              child: Column(
                children: [
                  Text(
                    items[i].$1,
                    style: TextStyle(
                      color: MobilePalette.mutedOf(context),
                      fontSize: 12,
                      height: 1.3,
                    ),
                  ),
                  const SizedBox(height: 7),
                  Text(
                    items[i].$2,
                    // 指标值位于 MobileSectionCard 内（深色背景 #151515），
                    // 写死 ink(#17243B) 时对比度仅 1.18:1，必须主题感知。
                    style: TextStyle(
                      color: MobilePalette.inkOf(context),
                      fontSize: 25,
                      fontWeight: FontWeight.w800,
                      height: 1.2,
                    ),
                  ),
                ],
              ),
            ),
          ],
        ],
      ),
    ),
  );
}

class WorkspaceFilters extends StatelessWidget {
  const WorkspaceFilters({
    required this.labels,
    required this.selectedIndex,
    required this.onSelected,
    super.key,
  });
  final List<String> labels;
  final int selectedIndex;
  final ValueChanged<int> onSelected;
  @override
  Widget build(BuildContext context) => SingleChildScrollView(
    scrollDirection: Axis.horizontal,
    child: Row(
      children: [
        for (var i = 0; i < labels.length; i++)
          Padding(
            padding: const EdgeInsets.only(right: 8),
            child: OutlinedButton(
              onPressed: () => onSelected(i),
              style: OutlinedButton.styleFrom(
                backgroundColor: i == selectedIndex
                    ? MobilePalette.blueOf(context)
                    : Theme.of(context).colorScheme.surface,
                foregroundColor: i == selectedIndex
                    ? Colors.white
                    : MobilePalette.inkOf(context),
                side: BorderSide(
                  color: i == selectedIndex
                      ? MobilePalette.blueOf(context)
                      : MobilePalette.borderOf(context),
                ),
                minimumSize: const Size(0, 36),
                tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                padding: const EdgeInsets.symmetric(
                  horizontal: 15,
                  vertical: 9,
                ),
                shape: RoundedRectangleBorder(
                  borderRadius: BorderRadius.circular(11),
                ),
              ),
              child: Text(
                labels[i],
                style: const TextStyle(
                  fontSize: 13,
                  fontWeight: FontWeight.w600,
                ),
              ),
            ),
          ),
      ],
    ),
  );
}

class WorkspaceSearch extends StatelessWidget {
  const WorkspaceSearch({
    required this.hint,
    required this.onChanged,
    super.key,
  });
  final String hint;
  final ValueChanged<String> onChanged;
  @override
  Widget build(BuildContext context) => TextField(
    onChanged: onChanged,
    style: TextStyle(fontSize: 14, color: MobilePalette.inkOf(context)),
    decoration: InputDecoration(
      hintText: hint,
      hintStyle: TextStyle(color: MobilePalette.mutedOf(context)),
      prefixIcon: Icon(
        Icons.search_rounded,
        size: 22,
        color: MobilePalette.mutedOf(context),
      ),
      filled: true,
      fillColor: MobilePalette.skyOf(context),
      isDense: true,
      contentPadding: const EdgeInsets.symmetric(vertical: 12),
      enabledBorder: OutlineInputBorder(
        borderRadius: BorderRadius.circular(12),
        borderSide: BorderSide(color: MobilePalette.borderOf(context)),
      ),
      border: OutlineInputBorder(borderRadius: BorderRadius.circular(12)),
    ),
  );
}

class WorkspaceEmpty extends StatelessWidget {
  /// 通用空态/错误态。
  ///
  /// 优先使用 [WorkspaceEmpty.error] 表示加载失败——它把 [onRetry] 设为必填，
  /// 从类型层面杜绝"提示了重试却不给重试入口"的写法。
  const WorkspaceEmpty({
    required this.title,
    required this.description,
    this.icon = Icons.inbox_outlined,
    this.onRetry,
    super.key,
  });

  /// 加载失败态：[onRetry] 必填，保证用户始终有出路。
  const WorkspaceEmpty.error({
    required this.title,
    required this.description,
    required VoidCallback this.onRetry,
    this.icon = Icons.cloud_off_outlined,
    super.key,
  });

  final String title, description;
  final IconData icon;
  final VoidCallback? onRetry;
  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.all(28),
    child: Column(
      mainAxisSize: MainAxisSize.min,
      children: [
        Container(
          padding: const EdgeInsets.all(16),
          decoration: BoxDecoration(
            color: MobilePalette.skyOf(context),
            borderRadius: BorderRadius.circular(20),
          ),
          child: Icon(icon, size: 30, color: MobilePalette.blueOf(context)),
        ),
        const SizedBox(height: 16),
        Text(
          title,
          textAlign: TextAlign.center,
          style: TextStyle(
            color: MobilePalette.inkOf(context),
            fontSize: 17,
            fontWeight: FontWeight.w700,
          ),
        ),
        const SizedBox(height: 8),
        Text(
          description,
          textAlign: TextAlign.center,
          style: TextStyle(
            color: MobilePalette.mutedOf(context),
            fontSize: 13,
            height: 1.6,
          ),
        ),
        if (onRetry != null)
          Padding(
            padding: const EdgeInsets.only(top: 12),
            child: OutlinedButton.icon(
              onPressed: onRetry,
              icon: const Icon(Icons.refresh_rounded, size: 18),
              label: const Text('重试'),
            ),
          ),
      ],
    ),
  );
}
