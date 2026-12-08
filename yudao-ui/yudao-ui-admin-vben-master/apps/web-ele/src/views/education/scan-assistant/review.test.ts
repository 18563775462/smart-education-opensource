import { afterEach, describe, expect, it, vi } from 'vitest';

import {
  buildReviewedScore,
  createScanTypewriter,
  normalizeScanDraft,
  scanDraftChanged,
} from './review';

describe('扫描草稿状态', () => {
  it('空草稿与已初始化表单等价，不误报未保存', () => {
    expect(
      scanDraftChanged({ studentAnswer: '', remark: '', inputText: '' }, {}),
    ).toBe(false);
  });
  it('后端 null 与空字段等价，恢复零分不丢失', () => {
    const stored = JSON.parse(
      '{"studentId":null,"score":0,"remark":null,"inputText":null}',
    );
    expect(normalizeScanDraft(stored).score).toBe(0);
    expect(scanDraftChanged({ score: 0 }, stored)).toBe(false);
    expect(scanDraftChanged({}, stored)).toBe(true);
  });
  it('字段顺序不影响草稿比较', () => {
    expect(
      scanDraftChanged({ studentId: 1, score: 2 }, { score: 2, studentId: 1 }),
    ).toBe(false);
  });
  it.each([
    'inputText',
    'aiAnswer',
    'summary',
    'studentAnswer',
    'remark',
  ] as const)('识别 %s 的未保存修改', (field) => {
    expect(scanDraftChanged({ [field]: '新内容' }, {})).toBe(true);
  });
  it.each(['studentId', 'paperQuestionId', 'score'] as const)(
    '识别 %s 的未保存修改',
    (field) => {
      expect(scanDraftChanged({ [field]: 2 }, { [field]: 1 })).toBe(true);
    },
  );
});

function fixture(): Parameters<typeof buildReviewedScore>[0] {
  return {
    examId: 10,
    studentId: 20,
    paperQuestionId: 30,
    score: 0,
    students: [
      {
        id: 20,
        name: '测试学生',
        studentNo: 'T001',
        academicYearId: 1,
        campusId: 1,
        classId: 2,
        gradeId: 3,
        status: 0,
      },
    ],
    paper: {
      examId: 10,
      name: '测试试卷',
      status: 0,
      questions: [
        { id: 30, questionId: 40, questionNo: '1', score: 8, sort: 1 },
      ],
    },
    studentAnswer: '  原卷作答  ',
    remark: '  已核对  ',
  };
}

describe('扫描审核成绩', () => {
  it('允许零分，只发送选中的一名学生和一题，不发送客户端满分或参考答案', () => {
    expect(buildReviewedScore(fixture())).toEqual({
      examId: 10,
      students: [
        {
          studentId: 20,
          scores: [
            {
              paperQuestionId: 30,
              score: 0,
              studentAnswer: '原卷作答',
              remark: '已核对',
            },
          ],
        },
      ],
    });
  });
  it('拒绝旧考试的试卷', () => {
    expect(() => buildReviewedScore({ ...fixture(), examId: 99 })).toThrow(
      '考试已切换',
    );
  });
  it('拒绝不在授权候选范围中的学生', () => {
    expect(() => buildReviewedScore({ ...fixture(), studentId: 99 })).toThrow(
      '授权范围',
    );
  });
  it('拒绝其他试卷的题目', () => {
    expect(() =>
      buildReviewedScore({ ...fixture(), paperQuestionId: 99 }),
    ).toThrow('当前试卷');
  });
  it.each([undefined, NaN, Infinity, -1, 8.01])('拒绝无效得分 %s', (score) => {
    expect(() => buildReviewedScore({ ...fixture(), score })).toThrow(
      '得分必须',
    );
  });
  it('拒绝超过两位小数和超长评语', () => {
    expect(() => buildReviewedScore({ ...fixture(), score: 1.001 })).toThrow(
      '两位小数',
    );
    expect(() =>
      buildReviewedScore({ ...fixture(), remark: '评'.repeat(501) }),
    ).toThrow('500');
  });
});

describe('扫描 SSE 打字机', () => {
  afterEach(() => vi.useRealTimers());
  it('大块 token 不一次展示且保持 emoji 完整', async () => {
    vi.useFakeTimers();
    const update = vi.fn();
    const writer = createScanTypewriter(update);
    writer.append('数学😀函数答案解析');
    expect(update).not.toHaveBeenCalled();
    await vi.advanceTimersByTimeAsync(16);
    expect(update).toHaveBeenLastCalledWith('数学😀函');
    const done = writer.finish();
    await vi.runAllTimersAsync();
    await done;
    expect(update).toHaveBeenLastCalledWith('数学😀函数答案解析');
  });
  it('停止后不再继续绘制剩余内容', async () => {
    vi.useFakeTimers();
    const update = vi.fn();
    const writer = createScanTypewriter(update);
    writer.append('123456789');
    await vi.advanceTimersByTimeAsync(16);
    const done = writer.finish();
    writer.stop();
    await done;
    await vi.runAllTimersAsync();
    expect(update).toHaveBeenCalledTimes(1);
    expect(update).toHaveBeenLastCalledWith('1234');
  });
  it('按接收顺序展示多块文本', async () => {
    vi.useFakeTimers();
    const update = vi.fn();
    const writer = createScanTypewriter(update);
    writer.append('第一');
    writer.append('第二');
    writer.append('第三');
    await vi.runAllTimersAsync();
    await writer.finish();
    expect(update).toHaveBeenLastCalledWith('第一第二第三');
  });
});
