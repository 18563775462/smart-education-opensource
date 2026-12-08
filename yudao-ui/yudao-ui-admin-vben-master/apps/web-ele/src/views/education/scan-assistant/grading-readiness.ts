import type { EducationApi } from '#/api/education';
import type { ScanDraft } from '#/api/education/scan-task';

export type ScanGradingSelection = Pick<EducationApi.ExamPaperQuestion, 'id' | 'snapshotStatus'>;

/** 自动判卷只能使用所选试题的有效快照，不影响历史试题人工录分。 */
export function scanGradingBlockReason(
  paperQuestionId?: number,
  verifiedSelection?: ScanGradingSelection,
) {
  if (!paperQuestionId)
    return '请先在下方“教师审核”选择考试试题，AI 将按该题的服务端快照判卷。';
  if (verifiedSelection?.id !== paperQuestionId)
    return '所选考试试题尚未加载或已失效，请等待加载完成或重新选择题目。';
  if (verifiedSelection.snapshotStatus === 'CORRUPT')
    return '所选试题快照异常，不能自动判卷；请核对原始试卷并处理快照问题。';
  if (verifiedSelection.snapshotStatus !== 'CAPTURED')
    return '所选试题缺少已核验历史快照，不能自动判卷；仍可核对原卷后人工录分。';
  return '';
}

export function scanGradingSelectionChanged(previous: ScanDraft, next: ScanDraft) {
  return previous.paperQuestionId !== next.paperQuestionId || previous.studentId !== next.studentId;
}
