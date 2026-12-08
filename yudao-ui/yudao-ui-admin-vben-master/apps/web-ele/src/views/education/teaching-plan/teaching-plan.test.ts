import type { EducationApi } from '#/api/education';

import { describe, expect, it } from 'vitest';

import {
  blueprintFromCanvas, blueprintTotalScore, canvasQuestionsFromPreview, canvasTotalScore,
  createCanvasSections, flattenCanvasQuestions, hasManualQuestions, parseTeachingPlan,
  questionBelongsToSection, suggestBlueprint, syncSectionQuestions,
} from './teaching-plan';

const points: EducationApi.KnowledgePoint[] = [
  { code: '1.1', gradeId: 1, id: 11, name: '有理数', parentId: 0, semester: 1, status: 0, subjectId: 1 },
  { code: '1.2', gradeId: 1, id: 12, name: '一元一次方程', parentId: 0, semester: 1, status: 0, subjectId: 1 },
  { code: '1.3', gradeId: 1, id: 13, name: '几何图形', parentId: 0, semester: 1, status: 0, subjectId: 1 },
];

describe('教学计划转出卷蓝图', () => {
  it('提取章节标题并去重', () => {
    const result = parseTeachingPlan('第一章 有理数\n1. 正数和负数\n第一章 有理数\n第二章 整式', points);
    expect(result.outline.map((item) => item.title)).toEqual(['第一章 有理数', '1. 正数和负数', '第二章 整式']);
  });

  it('只匹配文本中真实出现且长度足够的学科知识点', () => {
    const result = parseTeachingPlan('本周复习有理数和一元一次方程，下周进入几何。', points);
    expect(result.matchedPoints.map((item) => item.id)).toEqual([11, 12]);
  });

  it('按满分生成总分一致的默认蓝图', () => {
    const sections = suggestBlueprint(100, [11]);
    expect(sections).toHaveLength(5);
    expect(blueprintTotalScore(sections)).toBe(100);
    expect(sections.every((section) => section.knowledgePointIds?.includes(11))).toBe(true);
    expect(sections.every((section) => (section.easyCount ?? 0) + (section.mediumCount ?? 0) + (section.hardCount ?? 0) === section.count)).toBe(true);
  });

  it('非默认满分也会尽量贴合总分', () => {
    const sections = suggestBlueprint(120, []);
    expect(blueprintTotalScore(sections)).toBe(120);
  });

  it('生成的预览题目按大题名称回填到画布，并重新连续编号', () => {
    const sections = createCanvasSections(suggestBlueprint(100, [11]));
    canvasQuestionsFromPreview(sections, [
      { questionId: 1, questionNo: '1', questionType: 1, score: 3, sectionName: '一、单项选择题', sort: 1 },
      { questionId: 2, questionNo: '2', questionType: 1, score: 3, sectionName: '一、单项选择题', sort: 2 },
      { questionId: 3, questionNo: '3', questionType: 2, score: 4, sectionName: '二、多项选择题', sort: 3 },
    ]);
    const flat = flattenCanvasQuestions(sections);
    expect(flat.map((item) => item.questionNo)).toEqual(['1', '2', '3']);
    expect(flat.map((item) => item.sectionName)).toEqual([
      '一、单项选择题', '一、单项选择题', '二、多项选择题',
    ]);
    expect(canvasTotalScore(sections)).toBe(10);
  });

  it('手工拖入的题库题会标记为手工来源，保存时不再声明严格蓝图', () => {
    const sections = createCanvasSections(suggestBlueprint(100, []));
    sections[0]!.questions.push({
      origin: 'bank', questionId: 9, questionNo: '', questionType: 1, score: 3, sort: 0, uid: 'bank-9',
    });
    expect(hasManualQuestions(sections)).toBe(true);
    expect(blueprintFromCanvas(sections)[0]?.count).toBe(1);
  });

  it('拖动到其他大题后同步大题名称和分值', () => {
    const sections = createCanvasSections(suggestBlueprint(100, []));
    const question = {
      origin: 'generated' as const, questionId: 8, questionNo: '1', questionType: 1,
      score: 3, sectionName: '一、单项选择题', sort: 1, uid: 'generated-8-0',
    };
    sections[1]!.questions.push(question);
    syncSectionQuestions(sections[1]!);
    expect(question.sectionName).toBe('二、多项选择题');
    expect(question.score).toBe(4);
  });

  it('题型或知识点范围不匹配的题目不能放入该大题', () => {
    const section = { knowledgePointIds: [11], questionType: 1 };
    expect(questionBelongsToSection({ knowledgePointIds: [11], questionType: 1 }, section)).toBe(true);
    expect(questionBelongsToSection({ knowledgePointIds: [12], questionType: 1 }, section)).toBe(false);
    expect(questionBelongsToSection({ knowledgePointIds: [11], questionType: 2 }, section)).toBe(false);
  });
});
