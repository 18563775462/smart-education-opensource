import type { EducationApi } from '#/api/education';
import type { ScanDraft } from '#/api/education/scan-task';

/** Java serializes empty fields as null; compare values, not JSON field order. */
export function normalizeScanDraft(draft: ScanDraft = {}): ScanDraft {
  return {
    inputText: draft.inputText ?? '',
    aiAnswer: draft.aiAnswer ?? '',
    summary: draft.summary ?? '',
    studentId: draft.studentId ?? undefined,
    paperQuestionId: draft.paperQuestionId ?? undefined,
    score: draft.score ?? undefined,
    studentAnswer: draft.studentAnswer ?? '',
    remark: draft.remark ?? '',
  };
}

export function scanDraftChanged(current: ScanDraft, saved?: ScanDraft) {
  return (
    JSON.stringify(normalizeScanDraft(current)) !==
    JSON.stringify(normalizeScanDraft(saved))
  );
}

/** UI validation is advisory; the assessment service repeats ownership and score checks. */
export function buildReviewedScore(input: {
  examId: number;
  studentId?: number;
  students: EducationApi.Student[];
  paper: EducationApi.ExamPaper;
  paperQuestionId?: number;
  score?: number;
  studentAnswer: string;
  remark: string;
}): EducationApi.ExamQuestionRecordBatchSave {
  if (input.paper.examId !== input.examId)
    throw new Error('考试已切换，请重新加载试卷');
  if (
    !input.studentId ||
    !input.students.some((student) => student.id === input.studentId)
  ) {
    throw new Error('请选择当前考试授权范围内的学生');
  }
  const question = input.paper.questions.find(
    (item) => item.id === input.paperQuestionId,
  );
  if (!question?.id) throw new Error('请选择当前试卷中的题目');
  if (
    input.score === undefined ||
    !Number.isFinite(input.score) ||
    input.score < 0 ||
    input.score > Number(question.score)
  )
    throw new Error('得分必须在 0 与该题满分之间');
  if (Math.abs(input.score * 100 - Math.round(input.score * 100)) > 0.000001) {
    throw new Error('得分最多保留两位小数');
  }
  if (input.remark.length > 500) throw new Error('教师评语不能超过 500 字');
  return {
    examId: input.examId,
    students: [
      {
        studentId: input.studentId,
        scores: [
          {
            paperQuestionId: question.id,
            score: input.score,
            studentAnswer: input.studentAnswer.trim(),
            remark: input.remark.trim(),
          },
        ],
      },
    ],
  };
}

/** Keep Unicode code points intact, even when the provider sends one large token. */
export function createScanTypewriter(update: (text: string) => void) {
  let text = '';
  let pending: string[] = [];
  let timer: ReturnType<typeof setTimeout> | undefined;
  let completion: (() => void) | undefined;
  function tick() {
    timer = undefined;
    text += pending.splice(0, 4).join('');
    update(text);
    if (pending.length) timer = setTimeout(tick, 16);
    else {
      completion?.();
      completion = undefined;
    }
  }
  return {
    append(chunk: string) {
      pending.push(...Array.from(chunk));
      if (pending.length && timer === undefined) timer = setTimeout(tick, 16);
    },
    finish(): Promise<void> {
      if (!pending.length) return Promise.resolve();
      return new Promise((resolve) => {
        completion = resolve;
      });
    },
    stop() {
      if (timer !== undefined) clearTimeout(timer);
      timer = undefined;
      pending = [];
      completion?.();
      completion = undefined;
    },
  };
}
