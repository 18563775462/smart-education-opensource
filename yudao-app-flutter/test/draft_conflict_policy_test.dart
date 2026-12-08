import 'package:flutter_test/flutter_test.dart';

/// 草稿冲突策略（服务端优先）的判定逻辑测试。
///
/// 策略（经用户确认）：服务端已提交的内容优先，但**边界要精确**——
/// 只有"草稿是提交之前留下的旧内容"才丢弃；若草稿晚于提交时间，
/// 说明用户在提交后又改了（作业支持"重新提交"），此时必须保留草稿，
/// 否则用户的修改会静默丢失。
///
/// 本文件用等价判定函数锁定该规则。页面侧实现在
/// `homework_list_screen.dart` 的 `_restoreDraft()`。
enum DraftDecision {
  /// 服务端已有提交且草稿更旧 → 丢弃草稿
  discardStaleDraft,

  /// 服务端已有提交但草稿更新 → 保留草稿
  keepNewerDraft,

  /// 草稿超过 7 天 → 丢弃
  discardExpiredDraft,

  /// 服务端无提交 → 正常恢复
  restoreDraft,

  /// 无草稿
  noDraft,
}

/// 与页面 `_restoreDraft()` 保持一致的判定顺序。
DraftDecision decide({
  required bool hasDraft,
  required bool hasServerSubmission,
  DateTime? draftSavedAt,
  DateTime? serverSubmitTime,
  DateTime? now,
}) {
  if (!hasDraft) return DraftDecision.noDraft;
  final current = now ?? DateTime.now();

  // 规则 1：7 天过期（优先于其他判断）
  if (draftSavedAt != null &&
      current.difference(draftSavedAt) > const Duration(days: 7)) {
    return DraftDecision.discardExpiredDraft;
  }

  // 规则 2：服务端已有提交
  if (hasServerSubmission) {
    // 无法判定时间时，保守地按"草稿更旧"处理（服务端优先）
    if (draftSavedAt == null || serverSubmitTime == null) {
      return DraftDecision.discardStaleDraft;
    }
    if (draftSavedAt.isAfter(serverSubmitTime)) {
      return DraftDecision.keepNewerDraft;
    }
    return DraftDecision.discardStaleDraft;
  }

  // 规则 3：服务端无提交 → 正常恢复
  return DraftDecision.restoreDraft;
}

void main() {
  final now = DateTime(2026, 12, 8, 10, 0);

  group('无草稿', () {
    test('无草稿时无需任何处理', () {
      expect(
        decide(hasDraft: false, hasServerSubmission: true, now: now),
        DraftDecision.noDraft,
      );
      expect(
        decide(hasDraft: false, hasServerSubmission: false, now: now),
        DraftDecision.noDraft,
      );
    });
  });

  group('服务端无提交', () {
    test('正常恢复草稿（草稿的主要使用场景）', () {
      expect(
        decide(
          hasDraft: true,
          hasServerSubmission: false,
          draftSavedAt: now.subtract(const Duration(hours: 2)),
          now: now,
        ),
        DraftDecision.restoreDraft,
      );
    });

    test('但超过 7 天的草稿仍被丢弃', () {
      expect(
        decide(
          hasDraft: true,
          hasServerSubmission: false,
          draftSavedAt: now.subtract(const Duration(days: 8)),
          now: now,
        ),
        DraftDecision.discardExpiredDraft,
      );
    });
  });

  group('服务端已有提交（核心策略）', () {
    test('草稿早于提交时间 → 丢弃草稿（服务端优先）', () {
      expect(
        decide(
          hasDraft: true,
          hasServerSubmission: true,
          draftSavedAt: now.subtract(const Duration(days: 1)),
          serverSubmitTime: now.subtract(const Duration(hours: 1)),
          now: now,
        ),
        DraftDecision.discardStaleDraft,
      );
    });

    test('草稿晚于提交时间 → 保留草稿（用户在重新提交前的修改）', () {
      expect(
        decide(
          hasDraft: true,
          hasServerSubmission: true,
          draftSavedAt: now.subtract(const Duration(minutes: 5)),
          serverSubmitTime: now.subtract(const Duration(hours: 3)),
          now: now,
        ),
        DraftDecision.keepNewerDraft,
        reason: '作业支持重新提交，提交后的修改不能被丢弃',
      );
    });

    test('时间相同 → 视为草稿更旧，服务端优先', () {
      final sameTime = now.subtract(const Duration(hours: 1));
      expect(
        decide(
          hasDraft: true,
          hasServerSubmission: true,
          draftSavedAt: sameTime,
          serverSubmitTime: sameTime,
          now: now,
        ),
        DraftDecision.discardStaleDraft,
      );
    });

    test('缺少时间信息 → 保守按服务端优先', () {
      expect(
        decide(
          hasDraft: true,
          hasServerSubmission: true,
          draftSavedAt: null,
          serverSubmitTime: now.subtract(const Duration(hours: 1)),
          now: now,
        ),
        DraftDecision.discardStaleDraft,
      );
      expect(
        decide(
          hasDraft: true,
          hasServerSubmission: true,
          draftSavedAt: now.subtract(const Duration(hours: 1)),
          serverSubmitTime: null,
          now: now,
        ),
        DraftDecision.discardStaleDraft,
      );
    });

    test('7 天过期优先于服务端优先判断', () {
      expect(
        decide(
          hasDraft: true,
          hasServerSubmission: true,
          draftSavedAt: now.subtract(const Duration(days: 10)),
          serverSubmitTime: now.subtract(const Duration(days: 20)),
          now: now,
        ),
        DraftDecision.discardExpiredDraft,
        reason: '过期检查应先于冲突判断，避免恢复极旧内容',
      );
    });
  });

  group('未来时间（设备时钟回拨）', () {
    test('savedAt 在未来时不会误判为过期', () {
      expect(
        decide(
          hasDraft: true,
          hasServerSubmission: false,
          draftSavedAt: now.add(const Duration(days: 30)),
          now: now,
        ),
        DraftDecision.restoreDraft,
        reason: 'difference 为负不应触发过期',
      );
    });
  });
}
