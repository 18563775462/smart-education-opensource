import { describe, expect, it } from 'vitest';

import { scanGradingBlockReason, scanGradingSelectionChanged } from './grading-readiness';

describe('扫描自动判卷前置校验', () => {
  it('未选题、选题仍在加载或指向不同题目均不能调用自动判卷', () => {
    expect(scanGradingBlockReason()).toContain('先');
    expect(scanGradingBlockReason(3)).toContain('尚未加载');
    expect(scanGradingBlockReason(3, { id: 4, snapshotStatus: 'CAPTURED' })).toContain('已失效');
  });
  it('仅已核验且与草稿相同的试题可自动判卷', () => {
    expect(scanGradingBlockReason(3, { id: 3, snapshotStatus: 'CAPTURED' })).toBe('');
    expect(scanGradingBlockReason(3, { id: 3, snapshotStatus: 'LEGACY_UNVERIFIED' })).toContain('仍可核对原卷后人工录分');
    expect(scanGradingBlockReason(3, { id: 3, snapshotStatus: 'CORRUPT' })).toContain('快照异常');
    expect(scanGradingBlockReason(3, { id: 3 })).toContain('不能自动判卷');
  });
  it('切换试题或学生必须使原分析失效，单纯审核分数变化不影响试题来源', () => {
    const previous = { paperQuestionId: 3, studentId: 7, score: 4 };
    expect(scanGradingSelectionChanged(previous, { ...previous, paperQuestionId: 4 })).toBe(true);
    expect(scanGradingSelectionChanged(previous, { ...previous, studentId: 8 })).toBe(true);
    expect(scanGradingSelectionChanged(previous, { ...previous, score: 3 })).toBe(false);
    expect(scanGradingSelectionChanged(previous, {})).toBe(true);
  });
});
