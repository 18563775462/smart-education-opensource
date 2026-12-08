import 'package:yudao_smart_education_app/core/widgets/mobile_feedback.dart';
import 'dart:typed_data';

import 'package:flutter/material.dart';
import 'package:intl/intl.dart';
import 'package:video_player/video_player.dart';
import 'package:yudao_smart_education_app/core/services/student_wellbeing_service.dart';
import 'package:yudao_smart_education_app/core/platform/mobile_platform_adapter.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_dashboard_widgets.dart';
import 'package:yudao_smart_education_app/utils/server_date_time.dart';
import 'package:yudao_smart_education_app/core/utils/json_safe.dart';
import 'package:yudao_smart_education_app/core/utils/error_messages.dart';

class TreeholeScreen extends StatefulWidget {
  const TreeholeScreen({super.key});
  @override
  State<TreeholeScreen> createState() => _TreeholeScreenState();
}

class _TreeholeScreenState extends State<TreeholeScreen> {
  final _service = StudentWellbeingService();
  final _items = <Map<String, dynamic>>[];
  final _scrollController = ScrollController();
  bool _mine = false;
  String _category = '最新';
  bool _loading = true;
  bool _loadingMore = false;
  bool _exhausted = false;
  Object? _error;
  int _nextPage = 1;
  int _total = 0;

  /// 请求代次：切换「我的/广场」或分类时自增，丢弃过期响应。
  int _generation = 0;

  static const _pageSize = 20;
  static const _categories = <String>['最新', '心情', '学习', '人际', '成长', '其他'];

  @override
  void initState() {
    super.initState();
    _scrollController.addListener(_onScroll);
    _load();
  }

  @override
  void dispose() {
    _scrollController.removeListener(_onScroll);
    _scrollController.dispose();
    super.dispose();
  }

  void _onScroll() {
    if (!_scrollController.hasClients) return;
    final position = _scrollController.position;
    // 距底部 400px 时预取下一页。
    if (position.pixels >= position.maxScrollExtent - 400) {
      _loadMore();
    }
  }

  /// 分类筛选交给服务端，避免只在已加载部分里过滤。
  String? get _categoryParam => _category == '最新' ? null : _category;

  Future<void> _load() async {
    final generation = ++_generation;
    setState(() {
      _loading = true;
      _error = null;
      _items.clear();
      _nextPage = 1;
      _total = 0;
      _exhausted = false;
      // 必须复位：若上一次 _loadMore 还在途，其响应会因代次失配被丢弃，
      // 不会走到复位分支，导致 _loadingMore 永久为 true、分页彻底失效。
      _loadingMore = false;
    });
    try {
      final page = await _service.treeholePage(
        mine: _mine,
        pageNo: 1,
        pageSize: _pageSize,
        category: _categoryParam,
      );
      if (!mounted || generation != _generation) return;
      setState(() {
        _items.addAll(page.items);
        _total = page.total;
        _nextPage = 2;
        _exhausted = page.items.isEmpty || _items.length >= page.total;
        _loading = false;
      });
    } on Object catch (error) {
      if (!mounted || generation != _generation) return;
      setState(() {
        _error = error;
        _loading = false;
      });
    }
  }

  Future<void> _loadMore() async {
    if (_loading || _loadingMore || _exhausted) return;
    final generation = _generation;
    setState(() => _loadingMore = true);
    try {
      final page = await _service.treeholePage(
        mine: _mine,
        pageNo: _nextPage,
        pageSize: _pageSize,
        category: _categoryParam,
      );
      if (!mounted) return;
      if (generation != _generation) {
        // 代次失配：本次响应已过期，但仍要复位 loading 标志，
        // 否则后续分页会被 `if (_loadingMore) return` 永久拦截。
        setState(() => _loadingMore = false);
        return;
      }
      setState(() {
        _items.addAll(page.items);
        _total = page.total;
        _nextPage++;
        _exhausted = page.items.isEmpty || _items.length >= page.total;
        _loadingMore = false;
      });
    } on Object {
      if (!mounted) return;
      // 加载更多失败不覆盖已有列表，只结束 loading 态，用户可再次滑动重试。
      setState(() => _loadingMore = false);
    }
  }

  void _reload() => _load();
  @override
  Widget build(BuildContext context) => Scaffold(
    backgroundColor: MobilePalette.canvasOf(context),
    appBar: AppBar(
      title: const Text('心灵树洞'),
      actions: <Widget>[
        IconButton(
          tooltip: _mine ? '返回匿名广场' : '查看我的发布',
          onPressed: () {
            _mine = !_mine;
            _category = '最新';
            _reload();
          },
          icon: Icon(
            _mine ? Icons.public_rounded : Icons.account_circle_outlined,
          ),
        ),
      ],
    ),
    floatingActionButton: FloatingActionButton.extended(
      onPressed: _create,
      icon: const Icon(Icons.edit_rounded),
      label: const Text('匿名发布'),
    ),
    body: Builder(
      builder: (context) {
        if (_loading) {
          return const Center(child: CircularProgressIndicator());
        }
        if (_error != null) {
          return _TreeholeLoadError(error: _error, onRetry: _reload);
        }
        return RefreshIndicator(
          onRefresh: _load,
          child: CustomScrollView(
            controller: _scrollController,
            physics: const AlwaysScrollableScrollPhysics(),
            slivers: <Widget>[
              SliverPadding(
                padding: const EdgeInsets.fromLTRB(16, 10, 16, 0),
                sliver: SliverToBoxAdapter(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: <Widget>[
                      _TreeholeHero(showingMine: _mine),
                      const SizedBox(height: 14),
                      SingleChildScrollView(
                        scrollDirection: Axis.horizontal,
                        child: Row(
                          children: _categories
                              .map(
                                (category) => Padding(
                                  padding: const EdgeInsets.only(right: 8),
                                  child: ChoiceChip(
                                    label: Text(category),
                                    selected: _category == category,
                                    showCheckmark: false,
                                    onSelected: (_) {
                                      if (_category == category) return;
                                      _category = category;
                                      // 分类变化需要重新从服务端取第一页。
                                      _load();
                                    },
                                    selectedColor: const Color(0xFFDDF7F3),
                                    backgroundColor: Colors.white,
                                    side: BorderSide.none,
                                    labelStyle: TextStyle(
                                      color: _category == category
                                          ? const Color(0xFF159D91)
                                          : MobilePalette.muted,
                                      fontWeight: _category == category
                                          ? FontWeight.w800
                                          : FontWeight.w500,
                                    ),
                                  ),
                                ),
                              )
                              .toList(growable: false),
                        ),
                      ),
                      const SizedBox(height: 13),
                    ],
                  ),
                ),
              ),
              if (_items.isEmpty)
                SliverToBoxAdapter(
                  child: _TreeholeEmpty(mine: _mine, category: _category),
                )
              else
                // 懒加载：只构建可见条目。此前用 ListView(children:) +
                // for 循环一次性构建全部 50 张卡片，每张还会触发鉴权图片下载。
                SliverPadding(
                  padding: const EdgeInsets.fromLTRB(16, 0, 16, 0),
                  sliver: SliverList.separated(
                    itemCount: _items.length,
                    separatorBuilder: (_, _) => const SizedBox(height: 12),
                    itemBuilder: (context, index) {
                      final item = _items[index];
                      return _TreeholePostCard(
                        item: item,
                        onTap: () async {
                          await Navigator.push(
                            context,
                            MaterialPageRoute<void>(
                              builder: (_) =>
                                  TreeholeDetailScreen(post: item),
                            ),
                          );
                          if (mounted) _reload();
                        },
                        onDelete: item['mine'] == true
                            ? () => _delete(item)
                            : null,
                      );
                    },
                  ),
                ),
              SliverToBoxAdapter(
                child: Padding(
                  padding: const EdgeInsets.fromLTRB(16, 14, 16, 100),
                  child: Center(
                    child: _loadingMore
                        ? const SizedBox(
                            width: 22,
                            height: 22,
                            child: CircularProgressIndicator(strokeWidth: 2.4),
                          )
                        : _exhausted && _items.isNotEmpty
                        ? Text(
                            '已显示全部 $_total 条',
                            style: TextStyle(
                              color: MobilePalette.mutedOf(context),
                              fontSize: 12,
                            ),
                          )
                        : const SizedBox.shrink(),
                  ),
                ),
              ),
            ],
          ),
        );
      },
    ),
  );

  Future<void> _delete(Map<String, dynamic> item) async {
    final confirmed = await MobileFeedback.confirm(
      context,
      title: '删除发布',
      message: '删除后其他学生将无法再查看这条内容，且无法恢复。',
      confirmLabel: '删除',
      destructive: true,
    );
    if (confirmed != true) return;
    try {
      await _service.deletePost(jsonAsInt(item['id']));
      if (mounted) {
        MobileFeedback.success(context, '已删除发布');
        _reload();
      }
    } catch (error) {
      if (mounted) {
        MobileFeedback.failure(
        context,
        userMessage(error, action: '删除'),
      );
      }
    }
  }

  Future<void> _create() async {
    final controller = TextEditingController();
    final media = <Map<String, dynamic>>[];
    var uploading = false;
    var selectedCategory = '心情';
    final draft = await showModalBottomSheet<_TreeholeDraft>(
      context: context,
      isScrollControlled: true,
      useSafeArea: true,
      backgroundColor: Colors.transparent,
      builder: (_) => StatefulBuilder(
        builder: (context, setSheetState) => AnimatedPadding(
          padding: EdgeInsets.only(
            bottom: MediaQuery.viewInsetsOf(context).bottom,
          ),
          duration: const Duration(milliseconds: 180),
          child: Container(
            decoration: const BoxDecoration(
              color: Color(0xFFF7FBFF),
              borderRadius: BorderRadius.vertical(top: Radius.circular(28)),
            ),
            padding: const EdgeInsets.fromLTRB(20, 12, 20, 20),
            child: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: <Widget>[
                Center(
                  child: Container(
                    width: 42,
                    height: 4,
                    decoration: BoxDecoration(
                      color: const Color(0xFFD0DAE6),
                      borderRadius: BorderRadius.circular(3),
                    ),
                  ),
                ),
                const SizedBox(height: 15),
                const Row(
                  children: <Widget>[
                    CircleAvatar(
                      backgroundColor: Color(0xFFDDF7F3),
                      child: Icon(Icons.eco_rounded, color: Color(0xFF20AA98)),
                    ),
                    SizedBox(width: 11),
                    Expanded(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: <Widget>[
                          Text(
                            '匿名发布心情',
                            style: TextStyle(
                              color: MobilePalette.ink,
                              fontSize: 20,
                              fontWeight: FontWeight.w900,
                            ),
                          ),
                          Text(
                            '不会展示你的真实姓名和头像',
                            style: TextStyle(
                              color: MobilePalette.muted,
                              fontSize: 12,
                            ),
                          ),
                        ],
                      ),
                    ),
                  ],
                ),
                const SizedBox(height: 17),
                TextField(
                  controller: controller,
                  minLines: 5,
                  maxLines: 9,
                  maxLength: 5000,
                  onChanged: (_) => setSheetState(() {}),
                  decoration: InputDecoration(
                    hintText: '写下此刻想说的话…',
                    filled: true,
                    fillColor: Colors.white,
                    border: OutlineInputBorder(
                      borderRadius: BorderRadius.circular(18),
                      borderSide: BorderSide.none,
                    ),
                  ),
                ),
                const Text(
                  '选择话题',
                  style: TextStyle(
                    color: MobilePalette.ink,
                    fontWeight: FontWeight.w800,
                  ),
                ),
                const SizedBox(height: 8),
                Wrap(
                  spacing: 8,
                  runSpacing: 8,
                  children: _categories
                      .skip(1)
                      .map(
                        (category) => ChoiceChip(
                          label: Text(category),
                          selected: selectedCategory == category,
                          showCheckmark: false,
                          selectedColor: const Color(0xFFDDF7F3),
                          side: BorderSide.none,
                          onSelected: (_) =>
                              setSheetState(() => selectedCategory = category),
                        ),
                      )
                      .toList(growable: false),
                ),
                const SizedBox(height: 15),
                OutlinedButton.icon(
                  onPressed: uploading || media.length >= 9
                      ? null
                      : () async {
                          final picked = await MobilePlatformAdapter.pickFiles(
                            mediaOnly: true,
                          );
                          if (picked.isEmpty) return;
                          setSheetState(() => uploading = true);
                          try {
                            for (final file in picked.take(9 - media.length)) {
                              final uploaded = await _service
                                  .uploadTreeholeMedia(file.bytes, file.name);
                              media.add(uploaded);
                            }
                          } catch (error) {
                            if (context.mounted) {
                              MobileFeedback.failure(
        context,
        userMessage(error, action: '媒体上传'),
      );
                            }
                          } finally {
                            if (context.mounted) {
                              setSheetState(() => uploading = false);
                            }
                          }
                        },
                  icon: Icon(
                    uploading
                        ? Icons.hourglass_top_rounded
                        : Icons.add_photo_alternate_outlined,
                  ),
                  label: Text(
                    uploading ? '上传中…' : '添加图片或视频（${media.length}/9）',
                  ),
                ),
                if (media.isNotEmpty) ...<Widget>[
                  const SizedBox(height: 8),
                  Wrap(
                    spacing: 7,
                    runSpacing: 7,
                    children: <Widget>[
                      for (var index = 0; index < media.length; index++)
                        InputChip(
                          avatar: const Icon(
                            Icons.insert_drive_file_outlined,
                            size: 17,
                          ),
                          label: ConstrainedBox(
                            constraints: const BoxConstraints(maxWidth: 128),
                            child: Text(
                              media[index]['fileName']?.toString() ?? '媒体',
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                            ),
                          ),
                          onDeleted: uploading
                              ? null
                              : () =>
                                    setSheetState(() => media.removeAt(index)),
                        ),
                    ],
                  ),
                ],
                const SizedBox(height: 16),
                FilledButton.icon(
                  onPressed: uploading || controller.text.trim().isEmpty
                      ? null
                      : () {
                          FocusManager.instance.primaryFocus?.unfocus();
                          Navigator.pop(
                            context,
                            _TreeholeDraft(
                              category: selectedCategory,
                              content: controller.text.trim(),
                              mediaFileIds: media
                                  .map(
                                    (item) => jsonAsIntOrNull(item['fileId']),
                                  )
                                  .whereType<int>()
                                  .toList(growable: false),
                            ),
                          );
                        },
                  icon: const Icon(Icons.lock_outline_rounded),
                  label: const Text('匿名发布'),
                  style: FilledButton.styleFrom(
                    minimumSize: const Size.fromHeight(50),
                    backgroundColor: const Color(0xFF20AA98),
                    shape: const StadiumBorder(),
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
    // showModalBottomSheet 的 Future 会在退出动画完成前返回；输入框仍处于
    // IME 退场阶段时立即 dispose 会让 TextField 的 inherited dependencies
    // 被过早销毁。延后到动画和键盘都完成退场后再释放。
    Future<void>.delayed(const Duration(milliseconds: 450), controller.dispose);
    if (draft == null) return;
    try {
      await _service.createPost(
        draft.category,
        draft.content,
        mediaFileIds: draft.mediaFileIds,
      );
      if (mounted) {
        MobileFeedback.showSnackBar(
          context,
          const SnackBar(content: Text('已匿名发布')),
        );
        _category = '最新';
        _reload();
      }
    } catch (error) {
      if (mounted) {
        MobileFeedback.failure(
        context,
        userMessage(error, action: '发布'),
      );
      }
    }
  }
}

class _TreeholeDraft {
  const _TreeholeDraft({
    required this.category,
    required this.content,
    required this.mediaFileIds,
  });

  final String category;
  final String content;
  final List<int> mediaFileIds;
}

class _TreeholeHero extends StatelessWidget {
  const _TreeholeHero({required this.showingMine});

  final bool showingMine;

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.all(19),
    decoration: BoxDecoration(
      gradient: const LinearGradient(
        begin: Alignment.topLeft,
        end: Alignment.bottomRight,
        colors: <Color>[Color(0xFFDDF6F3), Color(0xFFE9F6FF)],
      ),
      borderRadius: BorderRadius.circular(24),
      border: Border.all(color: Colors.white),
    ),
    child: Column(
      children: <Widget>[
        Row(
          children: <Widget>[
            Container(
              width: 62,
              height: 62,
              decoration: const BoxDecoration(
                color: Colors.white,
                shape: BoxShape.circle,
              ),
              child: const Icon(
                Icons.park_rounded,
                color: Color(0xFF26A691),
                size: 38,
              ),
            ),
            const SizedBox(width: 13),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  Text(
                    showingMine ? '我的匿名发布' : '放心说出你的心事',
                    style: const TextStyle(
                      color: MobilePalette.ink,
                      fontSize: 20,
                      fontWeight: FontWeight.w900,
                    ),
                  ),
                  const SizedBox(height: 4),
                  Text(
                    showingMine ? '只有你能管理自己发布的内容' : '每一种情绪，都值得被温柔看见',
                    style: const TextStyle(
                      color: MobilePalette.muted,
                      fontSize: 12,
                    ),
                  ),
                ],
              ),
            ),
          ],
        ),
        const SizedBox(height: 15),
        Container(
          padding: const EdgeInsets.symmetric(vertical: 11),
          decoration: BoxDecoration(
            color: Colors.white.withValues(alpha: 0.78),
            borderRadius: BorderRadius.circular(17),
          ),
          child: const Row(
            children: <Widget>[
              Expanded(
                child: _TreeholePrivacyItem(
                  icon: Icons.school_outlined,
                  title: '仅同校学生可见',
                ),
              ),
              SizedBox(height: 28, child: VerticalDivider(width: 1)),
              Expanded(
                child: _TreeholePrivacyItem(
                  icon: Icons.visibility_off_outlined,
                  title: '全程匿名',
                ),
              ),
            ],
          ),
        ),
      ],
    ),
  );
}

class _TreeholePrivacyItem extends StatelessWidget {
  const _TreeholePrivacyItem({required this.icon, required this.title});

  final IconData icon;
  final String title;

  @override
  Widget build(BuildContext context) => Row(
    mainAxisAlignment: MainAxisAlignment.center,
    children: <Widget>[
      Icon(icon, color: const Color(0xFF26A691), size: 19),
      const SizedBox(width: 6),
      Flexible(
        child: Text(
          title,
          style: const TextStyle(
            color: Color(0xFF396D68),
            fontSize: 11,
            fontWeight: FontWeight.w700,
          ),
        ),
      ),
    ],
  );
}

class _TreeholePostCard extends StatelessWidget {
  const _TreeholePostCard({
    required this.item,
    required this.onTap,
    required this.onDelete,
  });

  final Map<String, dynamic> item;
  final VoidCallback onTap;
  final VoidCallback? onDelete;

  @override
  Widget build(BuildContext context) {
    final media = item['media'] is List ? item['media'] as List : const [];
    return MobileSectionCard(
      padding: EdgeInsets.zero,
      onTap: onTap,
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            Row(
              children: <Widget>[
                Container(
                  width: 42,
                  height: 42,
                  decoration: BoxDecoration(
                    color: const Color(0xFFDDF7F3),
                    borderRadius: BorderRadius.circular(14),
                  ),
                  child: const Icon(
                    Icons.eco_rounded,
                    color: Color(0xFF20AA98),
                  ),
                ),
                const SizedBox(width: 10),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: <Widget>[
                      Text(
                        item['anonymousCode']?.toString() ?? '匿名同学',
                        style: const TextStyle(
                          color: MobilePalette.ink,
                          fontWeight: FontWeight.w800,
                        ),
                      ),
                      const SizedBox(height: 2),
                      Text(
                        _treeholeTime(item['postedTime']),
                        style: const TextStyle(
                          color: MobilePalette.muted,
                          fontSize: 11,
                        ),
                      ),
                    ],
                  ),
                ),
                Container(
                  padding: const EdgeInsets.symmetric(
                    horizontal: 9,
                    vertical: 5,
                  ),
                  decoration: BoxDecoration(
                    color: const Color(0xFFF2EEFF),
                    borderRadius: BorderRadius.circular(13),
                  ),
                  child: Text(
                    '#${item['category'] ?? '心情'}',
                    style: const TextStyle(
                      color: MobilePalette.purple,
                      fontSize: 11,
                      fontWeight: FontWeight.w700,
                    ),
                  ),
                ),
                if (onDelete != null)
                  PopupMenuButton<String>(
                    tooltip: '更多操作',
                    onSelected: (value) {
                      if (value == 'delete') onDelete!();
                    },
                    itemBuilder: (_) => const <PopupMenuEntry<String>>[
                      PopupMenuItem(value: 'delete', child: Text('删除发布')),
                    ],
                  ),
              ],
            ),
            const SizedBox(height: 13),
            Text(
              item['content']?.toString() ?? '',
              style: const TextStyle(
                color: MobilePalette.ink,
                fontSize: 15,
                height: 1.65,
              ),
            ),
            if (media.isNotEmpty) ...<Widget>[
              const SizedBox(height: 12),
              _TreeholeMediaStrip(media: media),
            ],
            const SizedBox(height: 12),
            Row(
              children: <Widget>[
                const Icon(
                  Icons.chat_bubble_outline_rounded,
                  color: MobilePalette.muted,
                  size: 18,
                ),
                const SizedBox(width: 6),
                Text(
                  '${item['commentCount'] ?? 0} 条匿名评论',
                  style: const TextStyle(
                    color: MobilePalette.muted,
                    fontSize: 12,
                  ),
                ),
                const Spacer(),
                const Text(
                  '查看详情',
                  style: TextStyle(
                    color: Color(0xFF20AA98),
                    fontSize: 12,
                    fontWeight: FontWeight.w700,
                  ),
                ),
                const Icon(
                  Icons.chevron_right_rounded,
                  color: Color(0xFF20AA98),
                  size: 18,
                ),
              ],
            ),
          ],
        ),
      ),
    );
  }
}

class _TreeholeEmpty extends StatelessWidget {
  const _TreeholeEmpty({required this.mine, required this.category});

  final bool mine;
  final String category;

  @override
  Widget build(BuildContext context) => MobileSectionCard(
    child: Padding(
      padding: const EdgeInsets.symmetric(vertical: 34),
      child: Column(
        children: <Widget>[
          const Icon(Icons.park_outlined, color: Color(0xFF83BEB5), size: 50),
          const SizedBox(height: 10),
          Text(
            mine ? '你还没有发布内容' : '$category分类暂时还没有内容',
            style: const TextStyle(
              color: MobilePalette.ink,
              fontWeight: FontWeight.w700,
            ),
          ),
          const SizedBox(height: 4),
          const Text(
            '每一种感受都值得被温柔对待',
            style: TextStyle(color: MobilePalette.muted, fontSize: 12),
          ),
        ],
      ),
    ),
  );
}

class _TreeholeLoadError extends StatelessWidget {
  const _TreeholeLoadError({required this.error, required this.onRetry});

  final Object? error;
  final VoidCallback onRetry;

  @override
  Widget build(BuildContext context) => Center(
    child: Padding(
      padding: const EdgeInsets.all(24),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: <Widget>[
          const Icon(
            Icons.cloud_off_rounded,
            size: 48,
            color: MobilePalette.muted,
          ),
          const SizedBox(height: 12),
          Text('加载失败：$error', textAlign: TextAlign.center),
          const SizedBox(height: 14),
          FilledButton.tonal(onPressed: onRetry, child: const Text('重新加载')),
        ],
      ),
    ),
  );
}

String _treeholeTime(dynamic value) {
  final time = parseServerDateTime(value);
  if (time == null) return '刚刚';
  final difference = DateTime.now().difference(time);
  if (!difference.isNegative && difference.inMinutes < 1) return '刚刚';
  if (!difference.isNegative && difference.inMinutes < 60) {
    return '${difference.inMinutes} 分钟前';
  }
  if (!difference.isNegative && difference.inHours < 24) {
    return '${difference.inHours} 小时前';
  }
  // 超过 24 小时显示绝对时间。这里用 serverWallClock 还原"服务端墙上时间"，
  // 避免非 UTC+8 设备上显示偏移的小时数（相对时间的 difference 比较
  // 用的是绝对时刻，无需转换）。
  return DateFormat('MM-dd HH:mm').format(serverWallClock(time) ?? time);
}

class _TreeholeMediaStrip extends StatelessWidget {
  const _TreeholeMediaStrip({required this.media});
  final List media;

  @override
  Widget build(BuildContext context) => SizedBox(
    height: 92,
    child: ListView.separated(
      scrollDirection: Axis.horizontal,
      itemCount: media.length,
      separatorBuilder: (_, _) => const SizedBox(width: 8),
      itemBuilder: (_, index) {
        final item = media[index] is Map
            ? Map<String, dynamic>.from(media[index] as Map)
            : <String, dynamic>{};
        final id = jsonAsIntOrNull(item['id']);
        final isVideo = item['mediaType'] == 2;
        if (id == null) return const SizedBox.shrink();
        if (isVideo) {
          return _ProtectedVideoTile(
            mediaId: id,
            fileName: item['fileName']?.toString() ?? '视频',
          );
        }
        return _ProtectedImageTile(mediaId: id);
      },
    ),
  );
}

class _ProtectedImageTile extends StatefulWidget {
  const _ProtectedImageTile({required this.mediaId});

  final int mediaId;

  @override
  State<_ProtectedImageTile> createState() => _ProtectedImageTileState();
}

class _ProtectedImageTileState extends State<_ProtectedImageTile> {
  late Future<Uint8List> _image;

  @override
  void initState() {
    super.initState();
    _load();
  }

  @override
  void didUpdateWidget(covariant _ProtectedImageTile oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.mediaId != widget.mediaId) _load();
  }

  void _load() {
    _image = StudentWellbeingService().treeholeMediaBytes(widget.mediaId);
  }

  @override
  Widget build(BuildContext context) => FutureBuilder<Uint8List>(
    future: _image,
    builder: (context, snapshot) {
      if (snapshot.hasError) {
        return InkWell(
          onTap: () => setState(_load),
          child: Container(
            width: 92,
            decoration: BoxDecoration(
              color: const Color(0xFFEAF4FF),
              borderRadius: BorderRadius.circular(10),
            ),
            child: const Center(
              child: Icon(Icons.refresh_rounded, color: MobilePalette.blue),
            ),
          ),
        );
      }
      if (!snapshot.hasData) {
        return Container(
          width: 92,
          decoration: BoxDecoration(
            color: const Color(0xFFF0F2F5),
            borderRadius: BorderRadius.circular(10),
          ),
          child: const Center(
            child: SizedBox(
              width: 22,
              height: 22,
              child: CircularProgressIndicator(strokeWidth: 2),
            ),
          ),
        );
      }
      final bytes = snapshot.data!;
      return ClipRRect(
        borderRadius: BorderRadius.circular(10),
        child: Material(
          child: InkWell(
            onTap: () => showDialog<void>(
              context: context,
              builder: (dialogContext) => Dialog(
                backgroundColor: Colors.black,
                insetPadding: const EdgeInsets.all(16),
                child: SizedBox(
                  height: MediaQuery.sizeOf(dialogContext).height * 0.7,
                  width: double.infinity,
                  child: Stack(
                    children: <Widget>[
                      Center(
                        child: InteractiveViewer(
                          minScale: 0.8,
                          maxScale: 5,
                          child: Builder(
                            builder: (context) {
                              // 大图预览按弹窗宽度 × DPR 解码，避免整张原图进内存。
                              final dpr =
                                  MediaQuery.devicePixelRatioOf(context);
                              final displayWidth =
                                  MediaQuery.sizeOf(dialogContext).width - 32;
                              return Image.memory(
                                bytes,
                                cacheWidth: (displayWidth * dpr).round(),
                                semanticLabel: '树洞图片大图',
                                width: displayWidth,
                                height:
                                    MediaQuery.sizeOf(dialogContext).height * 0.7,
                                fit: BoxFit.contain,
                              );
                            },
                          ),
                        ),
                      ),
                      Positioned(
                        top: 4,
                        right: 4,
                        child: IconButton.filledTonal(
                          tooltip: '关闭图片',
                          onPressed: () => Navigator.pop(dialogContext),
                          style: IconButton.styleFrom(
                            backgroundColor: Colors.white,
                            foregroundColor: MobilePalette.ink,
                          ),
                          icon: const Icon(Icons.close_rounded),
                        ),
                      ),
                    ],
                  ),
                ),
              ),
            ),
            child: Builder(
              builder: (context) {
                // width/height 只影响布局，不影响解码分辨率。缩略图必须按
                // 显示尺寸 × DPR 解码，否则一张 4000x3000 原图会占约 48MB 内存。
                final dpr = MediaQuery.devicePixelRatioOf(context);
                final target = (92 * dpr).round();
                return Image.memory(
                  bytes,
                  cacheWidth: target,
                  cacheHeight: target,
                  semanticLabel: '树洞图片',
                  width: 92,
                  height: 92,
                  fit: BoxFit.cover,
                );
              },
            ),
          ),
        ),
      );
    },
  );
}

class _ProtectedVideoTile extends StatefulWidget {
  const _ProtectedVideoTile({required this.mediaId, required this.fileName});

  final int mediaId;
  final String fileName;

  @override
  State<_ProtectedVideoTile> createState() => _ProtectedVideoTileState();
}

class _ProtectedVideoTileState extends State<_ProtectedVideoTile> {
  VideoPlayerController? _controller;
  Object? _error;

  @override
  void initState() {
    super.initState();
    _initialize();
  }

  Future<void> _initialize() async {
    try {
      final resource = await StudentWellbeingService().treeholeMediaResource(
        widget.mediaId,
      );
      final controller = VideoPlayerController.networkUrl(
        resource.uri,
        httpHeaders: resource.headers,
      );
      await controller.initialize();
      controller.addListener(_onChanged);
      if (mounted) {
        setState(() => _controller = controller);
      } else {
        controller.removeListener(_onChanged);
        await controller.dispose();
      }
    } catch (error) {
      if (mounted) setState(() => _error = error);
    }
  }

  void _onChanged() {
    if (mounted) setState(() {});
  }

  @override
  void dispose() {
    _controller?.removeListener(_onChanged);
    _controller?.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final controller = _controller;
    if (_error != null) return _fallback('视频暂不可播放');
    if (controller == null || !controller.value.isInitialized) {
      return Container(
        width: 138,
        color: Colors.black87,
        child: const Center(
          child: SizedBox(
            width: 24,
            height: 24,
            child: CircularProgressIndicator(color: Colors.white),
          ),
        ),
      );
    }
    return SizedBox(
      width: 138,
      child: ClipRRect(
        borderRadius: BorderRadius.circular(10),
        child: Stack(
          fit: StackFit.expand,
          children: <Widget>[
            FittedBox(
              fit: BoxFit.cover,
              child: SizedBox(
                width: controller.value.size.width,
                height: controller.value.size.height,
                child: VideoPlayer(controller),
              ),
            ),
            Material(
              color: Colors.transparent,
              child: InkWell(
                onTap: () {
                  if (controller.value.isPlaying) {
                    controller.pause();
                  } else {
                    controller.play();
                  }
                },
                child: Center(
                  child: Icon(
                    controller.value.isPlaying
                        ? Icons.pause_circle_filled_rounded
                        : Icons.play_circle_fill_rounded,
                    size: 38,
                    color: Colors.white,
                  ),
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _fallback(String label) => Container(
    width: 138,
    padding: const EdgeInsets.all(10),
    decoration: BoxDecoration(
      color: Colors.black87,
      borderRadius: BorderRadius.circular(10),
    ),
    child: Column(
      mainAxisAlignment: MainAxisAlignment.center,
      children: <Widget>[
        const Icon(Icons.video_file_outlined, color: Colors.white, size: 30),
        const SizedBox(height: 4),
        Text(
          label,
          maxLines: 1,
          overflow: TextOverflow.ellipsis,
          style: const TextStyle(color: Colors.white),
        ),
      ],
    ),
  );
}

class TreeholeDetailScreen extends StatefulWidget {
  const TreeholeDetailScreen({required this.post, super.key});
  final Map<String, dynamic> post;
  @override
  State<TreeholeDetailScreen> createState() => _TreeholeDetailScreenState();
}

class _TreeholeDetailScreenState extends State<TreeholeDetailScreen> {
  final _service = StudentWellbeingService();
  final _comment = TextEditingController();
  late Future<List<Map<String, dynamic>>> _future;
  bool _sending = false;
  @override
  void initState() {
    super.initState();
    _load();
  }

  void _load() =>
      // 详情页在 initState 里同步取 id，硬转型失败会直接红屏。
      _future = _service.comments(jsonAsInt(widget.post['id']));
  @override
  void dispose() {
    _comment.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    backgroundColor: MobilePalette.canvasOf(context),
    appBar: AppBar(title: const Text('树洞详情')),
    body: Column(
      children: <Widget>[
        Expanded(
          child: FutureBuilder<List<Map<String, dynamic>>>(
            future: _future,
            builder: (context, snapshot) {
              final comments = snapshot.data ?? const <Map<String, dynamic>>[];
              return RefreshIndicator(
                onRefresh: () async {
                  setState(_load);
                  await _future;
                },
                child: ListView(
                  physics: const AlwaysScrollableScrollPhysics(),
                  padding: const EdgeInsets.fromLTRB(16, 12, 16, 24),
                  children: <Widget>[
                    MobileSectionCard(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: <Widget>[
                          Row(
                            children: <Widget>[
                              Container(
                                width: 44,
                                height: 44,
                                decoration: BoxDecoration(
                                  color: const Color(0xFFDDF7F3),
                                  borderRadius: BorderRadius.circular(14),
                                ),
                                child: const Icon(
                                  Icons.eco_rounded,
                                  color: Color(0xFF20AA98),
                                ),
                              ),
                              const SizedBox(width: 10),
                              Expanded(
                                child: Column(
                                  crossAxisAlignment: CrossAxisAlignment.start,
                                  children: <Widget>[
                                    Text(
                                      widget.post['anonymousCode']
                                              ?.toString() ??
                                          '匿名同学',
                                      style: const TextStyle(
                                        color: MobilePalette.ink,
                                        fontWeight: FontWeight.w800,
                                      ),
                                    ),
                                    Text(
                                      _treeholeTime(widget.post['postedTime']),
                                      style: const TextStyle(
                                        color: MobilePalette.muted,
                                        fontSize: 11,
                                      ),
                                    ),
                                  ],
                                ),
                              ),
                              Chip(
                                label: Text(
                                  '#${widget.post['category'] ?? '心情'}',
                                ),
                                backgroundColor: const Color(0xFFF2EEFF),
                                side: BorderSide.none,
                                labelStyle: const TextStyle(
                                  color: MobilePalette.purple,
                                  fontSize: 11,
                                  fontWeight: FontWeight.w700,
                                ),
                              ),
                            ],
                          ),
                          const SizedBox(height: 14),
                          Text(
                            widget.post['content']?.toString() ?? '',
                            style: const TextStyle(
                              color: MobilePalette.ink,
                              fontSize: 16,
                              height: 1.65,
                            ),
                          ),
                          if (widget.post['media'] is List &&
                              (widget.post['media'] as List)
                                  .isNotEmpty) ...<Widget>[
                            const SizedBox(height: 13),
                            _TreeholeMediaStrip(
                              media: widget.post['media'] as List,
                            ),
                          ],
                        ],
                      ),
                    ),
                    const SizedBox(height: 18),
                    Row(
                      children: <Widget>[
                        const Icon(
                          Icons.chat_bubble_outline_rounded,
                          color: Color(0xFF20AA98),
                          size: 20,
                        ),
                        const SizedBox(width: 7),
                        Text(
                          '匿名评论 · ${comments.length}',
                          style: const TextStyle(
                            color: MobilePalette.ink,
                            fontSize: 17,
                            fontWeight: FontWeight.w900,
                          ),
                        ),
                      ],
                    ),
                    const SizedBox(height: 10),
                    if (snapshot.connectionState != ConnectionState.done)
                      const Padding(
                        padding: EdgeInsets.all(28),
                        child: Center(child: CircularProgressIndicator()),
                      )
                    else if (snapshot.hasError)
                      _TreeholeLoadError(
                        error: snapshot.error,
                        onRetry: () => setState(_load),
                      )
                    else if (comments.isEmpty)
                      const MobileSectionCard(
                        child: Padding(
                          padding: EdgeInsets.symmetric(vertical: 24),
                          child: Center(
                            child: Text(
                              '还没有评论，送上一句温柔的话吧',
                              style: TextStyle(color: MobilePalette.muted),
                            ),
                          ),
                        ),
                      )
                    else
                      for (
                        var index = 0;
                        index < comments.length;
                        index++
                      ) ...<Widget>[
                        _TreeholeCommentCard(comment: comments[index]),
                        if (index < comments.length - 1)
                          const SizedBox(height: 9),
                      ],
                  ],
                ),
              );
            },
          ),
        ),
        Container(
          decoration: const BoxDecoration(
            color: Colors.white,
            border: Border(top: BorderSide(color: Color(0xFFE7EEF5))),
          ),
          child: SafeArea(
            top: false,
            child: Padding(
              padding: const EdgeInsets.fromLTRB(12, 10, 12, 10),
              child: Row(
                children: <Widget>[
                  Expanded(
                    child: TextField(
                      controller: _comment,
                      minLines: 1,
                      maxLines: 4,
                      maxLength: 1000,
                      buildCounter:
                          (
                            _, {
                            required currentLength,
                            required isFocused,
                            required maxLength,
                          }) => null,
                      textInputAction: TextInputAction.send,
                      onSubmitted: (_) => _send(),
                      decoration: InputDecoration(
                        hintText: '友善地匿名评论…',
                        filled: true,
                        fillColor: MobilePalette.canvas,
                        contentPadding: const EdgeInsets.symmetric(
                          horizontal: 16,
                          vertical: 11,
                        ),
                        border: OutlineInputBorder(
                          borderRadius: BorderRadius.circular(24),
                          borderSide: BorderSide.none,
                        ),
                      ),
                    ),
                  ),
                  const SizedBox(width: 8),
                  IconButton.filled(
                    tooltip: '发送匿名评论',
                    onPressed: _sending ? null : _send,
                    style: IconButton.styleFrom(
                      backgroundColor: const Color(0xFF20AA98),
                    ),
                    icon: _sending
                        ? const SizedBox(
                            width: 18,
                            height: 18,
                            child: CircularProgressIndicator(
                              strokeWidth: 2,
                              color: Colors.white,
                            ),
                          )
                        : const Icon(Icons.send_rounded),
                  ),
                ],
              ),
            ),
          ),
        ),
      ],
    ),
  );

  Future<void> _send() async {
    final content = _comment.text.trim();
    if (content.isEmpty || _sending) return;
    setState(() => _sending = true);
    try {
      await _service.comment(jsonAsInt(widget.post['id']), content);
      _comment.clear();
      if (mounted) {
        FocusScope.of(context).unfocus();
        setState(_load);
      }
    } catch (error) {
      if (mounted) {
        MobileFeedback.failure(
        context,
        userMessage(error, action: '评论'),
      );
      }
    } finally {
      if (mounted) setState(() => _sending = false);
    }
  }
}

class _TreeholeCommentCard extends StatelessWidget {
  const _TreeholeCommentCard({required this.comment});

  final Map<String, dynamic> comment;

  @override
  Widget build(BuildContext context) => MobileSectionCard(
    child: Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        const CircleAvatar(
          radius: 18,
          backgroundColor: Color(0xFFEAF6FF),
          child: Icon(
            Icons.person_outline_rounded,
            color: MobilePalette.blue,
            size: 20,
          ),
        ),
        const SizedBox(width: 10),
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Row(
                children: <Widget>[
                  Expanded(
                    child: Text(
                      comment['anonymousCode']?.toString() ?? '匿名同学',
                      style: const TextStyle(
                        color: MobilePalette.ink,
                        fontSize: 13,
                        fontWeight: FontWeight.w800,
                      ),
                    ),
                  ),
                  Text(
                    _treeholeTime(comment['createTime']),
                    style: const TextStyle(
                      color: MobilePalette.muted,
                      fontSize: 10,
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 5),
              Text(
                comment['content']?.toString() ?? '',
                style: const TextStyle(
                  color: MobilePalette.ink,
                  fontSize: 14,
                  height: 1.55,
                ),
              ),
            ],
          ),
        ),
      ],
    ),
  );
}
