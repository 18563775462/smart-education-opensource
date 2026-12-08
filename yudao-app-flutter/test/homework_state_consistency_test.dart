library;

import 'package:flutter_test/flutter_test.dart';
import 'package:yudao_smart_education_app/utils/server_date_time.dart';

/// 作业状态口径一致性测试。
///
/// 背景：同一份"已过截止时间但允许迟交"的作业，曾出现三处口径不一致：
/// - 作业列表页 `_homeworkState` 一刀切"过期即已逾期"
/// - 作业详情页 `canSubmit = !expired || allowLate`（允许迟交）
/// - 家长首页 `pending = 总数 - 已提交`（把逾期也算待完成）
///
/// 结果是家长与孩子在两个页面看到的数字互相矛盾。本文件锁定统一后的口径：
/// **`allowLate == true` 的作业过期后仍算"待完成"，不算"已逾期"**。
/// 作业 4 态（与 `homework_list_screen.dart` 的 `_homeworkState` 一致）。
enum HomeworkState {
  /// 0：待完成（未提交且未逾期，或已逾期但允许迟交）
  pending,

  /// 1：已提交
  submitted,

  /// 2：已批改
  graded,

  /// 3：已逾期（未提交、已过截止、且不允许迟交）
  overdue,
}

/// 与页面实现保持一致的判定。
HomeworkState homeworkState(
  Map<String, dynamic> item, {
  DateTime? now,
}) {
  final submission = item['submission'];
  if (submission is Map) {
    return (submission['status'] as num?)?.toInt() == 2
        ? HomeworkState.graded
        : HomeworkState.submitted;
  }
  final deadline = parseServerDateTime(item['deadline']);
  final current = now ?? DateTime.now();
  if (deadline == null || !deadline.isBefore(current)) {
    return HomeworkState.pending;
  }
  return item['allowLate'] == true
      ? HomeworkState.pending
      : HomeworkState.overdue;
}

/// 与家长首页一致的 pending/overdue 统计。
({int pending, int overdue, int submitted, int graded}) countHomeworks(
  List<Map<String, dynamic>> items, {
  DateTime? now,
}) {
  var pending = 0, overdue = 0, submitted = 0, graded = 0;
  for (final item in items) {
    switch (homeworkState(item, now: now)) {
      case HomeworkState.pending:
        pending++;
      case HomeworkState.overdue:
        overdue++;
      case HomeworkState.submitted:
        submitted++;
      case HomeworkState.graded:
        graded++;
    }
  }
  return (
    pending: pending,
    overdue: overdue,
    submitted: submitted,
    graded: graded,
  );
}

void main() {
  final now = DateTime(2026, 12, 8, 10, 0);
  // 服务端 LocalDateTime → epoch（按 UTC+8 折算）
  int epochOf(DateTime local) =>
      DateTime.utc(local.year, local.month, local.day, local.hour,
              local.minute)
          .subtract(const Duration(hours: 8))
          .millisecondsSinceEpoch;

  Map<String, dynamic> homework({
    DateTime? deadline,
    bool allowLate = false,
    Map<String, dynamic>? submission,
  }) => <String, dynamic>{
    'id': 1,
    'deadline': deadline == null ? null : epochOf(deadline),
    'allowLate': allowLate,
    'submission': submission,
  };

  group('作业状态判定', () {
    test('未到截止 → 待完成', () {
      final item = homework(deadline: now.add(const Duration(hours: 5)));
      expect(homeworkState(item, now: now), HomeworkState.pending);
    });

    test('已过截止且不允许迟交 → 已逾期', () {
      final item = homework(deadline: now.subtract(const Duration(hours: 5)));
      expect(homeworkState(item, now: now), HomeworkState.overdue);
    });

    test('已过截止但允许迟交 → 待完成（不是已逾期）', () {
      final item = homework(
        deadline: now.subtract(const Duration(hours: 5)),
        allowLate: true,
      );
      expect(
        homeworkState(item, now: now),
        HomeworkState.pending,
        reason: 'allowLate 的作业过期后仍可提交，不应算逾期',
      );
    });

    test('已提交 → 已提交', () {
      final item = homework(
        deadline: now.add(const Duration(hours: 5)),
        submission: <String, dynamic>{'status': 1},
      );
      expect(homeworkState(item, now: now), HomeworkState.submitted);
    });

    test('已批改 → 已批改', () {
      final item = homework(
        deadline: now.subtract(const Duration(days: 1)),
        submission: <String, dynamic>{'status': 2},
      );
      expect(homeworkState(item, now: now), HomeworkState.graded);
    });

    test('无截止时间 → 待完成', () {
      expect(homeworkState(homework(), now: now), HomeworkState.pending);
    });
  });

  group('家长首页统计', () {
    test('逾期与待完成分开计数', () {
      final items = <Map<String, dynamic>>[
        homework(deadline: now.add(const Duration(hours: 5))), // 待完成
        homework(deadline: now.add(const Duration(hours: 2))), // 待完成
        homework(deadline: now.subtract(const Duration(hours: 3))), // 逾期
        homework(
          deadline: now.subtract(const Duration(hours: 1)),
          submission: <String, dynamic>{'status': 1},
        ), // 已提交
        homework(
          deadline: now.subtract(const Duration(days: 2)),
          submission: <String, dynamic>{'status': 2},
        ), // 已批改
      ];

      final counts = countHomeworks(items, now: now);
      expect(counts.pending, 2);
      expect(counts.overdue, 1);
      expect(counts.submitted, 1);
      expect(counts.graded, 1);
      // 关键：待完成 + 逾期 + 已提交 + 已批改 == 总数
      expect(
        counts.pending + counts.overdue + counts.submitted + counts.graded,
        items.length,
      );
    });

    test('允许迟交的逾期作业计入待完成而非逾期', () {
      final items = <Map<String, dynamic>>[
        homework(
          deadline: now.subtract(const Duration(hours: 3)),
          allowLate: true,
        ),
      ];
      final counts = countHomeworks(items, now: now);
      expect(counts.pending, 1);
      expect(counts.overdue, 0, reason: 'allowLate 不应计入逾期');
    });

    test('全部逾期时待完成为 0', () {
      final items = <Map<String, dynamic>>[
        homework(deadline: now.subtract(const Duration(days: 1))),
        homework(deadline: now.subtract(const Duration(days: 2))),
        homework(deadline: now.subtract(const Duration(days: 3))),
      ];
      final counts = countHomeworks(items, now: now);
      expect(counts.pending, 0, reason: '修复前这里会是 3（把逾期也算待完成）');
      expect(counts.overdue, 3);
    });
  });
}
