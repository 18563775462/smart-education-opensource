import 'package:flutter_test/flutter_test.dart';

/// 树洞分页状态机回归测试。
///
/// 背景：P1-2 重构树洞页时，`_loadMore` 在「代次失配」分支直接 `return`，
/// 没有复位 `_loadingMore`；而 `_load()` 的 setState 块也没复位它。
/// 结果是：滑到底部触发加载更多 → 请求在途时切换分类/切「我的」/下拉刷新
/// → 旧响应因代次失配被丢弃 → `_loadingMore` 永久为 true
/// → 之后所有 `_loadMore` 被入口守卫拦截，**分页彻底失效且无法自愈**，
/// 底部还会一直转圈。
///
/// 本测试用与页面一致的状态迁移逻辑复刻该场景，锁定修复后的行为。
/// （页面是 StatefulWidget，直接驱动真实页面需要 mock 网络层，这里用等价
/// 状态机验证不变量：任何路径结束后 `loadingMore` 必须为 false。）
class _TreeholePagingState {
  int generation = 0;
  bool loading = false;
  bool loadingMore = false;
  bool exhausted = false;
  int nextPage = 1;
  int total = 0;
  final List<int> items = <int>[];

  /// 等价于页面 `_load()`。
  void beginLoad() {
    generation++;
    loading = true;
    items.clear();
    nextPage = 1;
    total = 0;
    exhausted = false;
    // 关键修复点：必须复位。
    loadingMore = false;
  }

  /// 等价于页面 `_load()` 的成功分支。
  void completeLoad(int count, int serverTotal, int requestGeneration) {
    if (requestGeneration != generation) return; // 代次失配直接丢弃
    items.addAll(List<int>.generate(count, (i) => i));
    total = serverTotal;
    nextPage = 2;
    exhausted = items.isEmpty || items.length >= total;
    loading = false;
  }

  /// 等价于页面 `_loadMore()` 的入口守卫。
  bool canLoadMore() => !(loading || loadingMore || exhausted);

  void beginLoadMore() {
    if (!canLoadMore()) return;
    loadingMore = true;
  }

  /// 等价于页面 `_loadMore()` 的完成分支（含修复后的代次失配复位）。
  void completeLoadMore(int count, int serverTotal, int requestGeneration) {
    if (requestGeneration != generation) {
      // 关键修复点：失配也要复位，否则永久卡死。
      loadingMore = false;
      return;
    }
    items.addAll(List<int>.generate(count, (i) => i));
    total = serverTotal;
    nextPage++;
    exhausted = items.isEmpty || items.length >= total;
    loadingMore = false;
  }

  void failLoadMore() {
    loadingMore = false;
  }
}

void main() {
  group('树洞分页状态机', () {
    test('代次失配后 loadingMore 必须复位，分页仍可用', () {
      final state = _TreeholePagingState();

      // 首次加载完成：20 条，共 100 条。
      state.beginLoad();
      state.completeLoad(20, 100, state.generation);
      expect(state.loadingMore, isFalse);
      expect(state.canLoadMore(), isTrue);

      // 滑到底部触发加载更多（请求在途）。
      final inFlightGeneration = state.generation;
      state.beginLoadMore();
      expect(state.loadingMore, isTrue);

      // 在途期间用户切换分类 → 重新 _load，代次自增。
      state.beginLoad();
      expect(
        state.loadingMore,
        isFalse,
        reason: '_load() 必须复位 _loadingMore，否则后续分页被永久拦截',
      );
      state.completeLoad(20, 100, state.generation);

      // 旧的 loadMore 响应此刻才回来 → 代次失配被丢弃。
      state.completeLoadMore(20, 100, inFlightGeneration);

      expect(
        state.loadingMore,
        isFalse,
        reason: '失配响应不得让 loadingMore 停留在 true',
      );
      expect(
        state.canLoadMore(),
        isTrue,
        reason: '修复后分页应仍可用；修复前这里会永久为 false',
      );
    });

    test('仅有失配复位（_load 未复位）时也不会卡死', () {
      final state = _TreeholePagingState();
      state.beginLoad();
      state.completeLoad(20, 100, state.generation);

      final inFlight = state.generation;
      state.beginLoadMore();

      // 模拟旧实现：_load 不复位 loadingMore
      state.generation++;
      state.loading = true;
      state.items.clear();
      state.nextPage = 1;
      state.total = 0;
      state.exhausted = false;

      state.completeLoadMore(20, 100, inFlight);
      expect(state.loadingMore, isFalse);
    });

    test('加载更多失败后允许重试', () {
      final state = _TreeholePagingState();
      state.beginLoad();
      state.completeLoad(20, 100, state.generation);

      state.beginLoadMore();
      state.failLoadMore();

      expect(state.loadingMore, isFalse);
      expect(state.canLoadMore(), isTrue);
    });

    test('耗尽后不再加载', () {
      final state = _TreeholePagingState();
      state.beginLoad();
      // 服务端只有 20 条
      state.completeLoad(20, 20, state.generation);

      expect(state.exhausted, isTrue);
      expect(state.canLoadMore(), isFalse);
    });

    test('首次加载期间不会误触发加载更多', () {
      final state = _TreeholePagingState();
      state.beginLoad();
      expect(state.canLoadMore(), isFalse, reason: 'loading 期间应拦截');
    });

    test('多页累加与耗尽判定', () {
      final state = _TreeholePagingState();
      state.beginLoad();
      state.completeLoad(20, 45, state.generation);
      expect(state.exhausted, isFalse);

      state.beginLoadMore();
      state.completeLoadMore(20, 45, state.generation);
      expect(state.exhausted, isFalse);

      state.beginLoadMore();
      state.completeLoadMore(5, 45, state.generation);
      expect(state.exhausted, isTrue);
      expect(state.nextPage, 4);
    });
  });
}
