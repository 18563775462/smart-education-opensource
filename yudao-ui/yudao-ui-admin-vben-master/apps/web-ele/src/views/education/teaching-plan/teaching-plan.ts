import type { EducationApi } from '#/api/education';

export interface TeachingPlanOutlineItem {
  line: number;
  title: string;
}

export interface TeachingPlanParseResult {
  matchedPoints: EducationApi.KnowledgePoint[];
  outline: TeachingPlanOutlineItem[];
}

export const QUESTION_TYPE_OPTIONS = [
  { label: '单选', value: 1 },
  { label: '多选', value: 2 },
  { label: '判断', value: 3 },
  { label: '填空', value: 4 },
  { label: '简答', value: 5 },
  { label: '计算', value: 6 },
  { label: '综合', value: 7 },
];

const HEADING_PATTERN = /^\s*(?:第\s*[一二三四五六七八九十百\d]+\s*[章节单元讲课]|第?\s*[一二三四五六七八九十\d]+\s*[、.]|Week\s*\d+|第\s*\d+\s*周)/i;

function round2(value: number) {
  return Math.round((value + Number.EPSILON) * 100) / 100;
}

/** 从粘贴或导入的教学计划文本中提取章节标题，并匹配当前学科年级的真实知识点。 */
export function parseTeachingPlan(
  text: string,
  points: EducationApi.KnowledgePoint[],
): TeachingPlanParseResult {
  const normalized = text.replaceAll('\r\n', '\n').trim();
  if (!normalized) return { matchedPoints: [], outline: [] };

  const outline: TeachingPlanOutlineItem[] = [];
  const seenTitles = new Set<string>();
  normalized.split('\n').forEach((line, index) => {
    const title = line.trim().replace(/^[-*•]\s*/, '');
    if (!title || !HEADING_PATTERN.test(title)) return;
    if (seenTitles.has(title)) return;
    seenTitles.add(title);
    outline.push({ line: index + 1, title: title.slice(0, 100) });
  });

  const lowerText = normalized.toLowerCase();
  const matchedPoints = points.filter((point) => {
    const name = point.name?.trim();
    return Boolean(name && name.length >= 2 && lowerText.includes(name.toLowerCase()));
  });

  return { matchedPoints, outline: outline.slice(0, 50) };
}

/** 按满分生成一份可编辑的默认蓝图，教师可在页面上继续调整。 */
export function suggestBlueprint(
  fullScore: number,
  knowledgePointIds: number[] = [],
): EducationApi.ExamPaperBlueprintSection[] {
  const target = Number.isFinite(fullScore) && fullScore > 0 ? round2(fullScore) : 100;
  const templates = [
    { count: 10, questionType: 1, ratio: 0.3, sectionName: '一、单项选择题' },
    { count: 5, questionType: 2, ratio: 0.2, sectionName: '二、多项选择题' },
    { count: 5, questionType: 3, ratio: 0.1, sectionName: '三、判断题' },
    { count: 5, questionType: 4, ratio: 0.1, sectionName: '四、填空题' },
    { count: 3, questionType: 5, ratio: 0.3, sectionName: '五、简答题' },
  ];
  const sections = templates.map((item) => ({
    ...difficultyCounts(item.count),
    count: item.count,
    knowledgePointIds: knowledgePointIds.length ? [...knowledgePointIds] : [],
    questionType: item.questionType,
    score: round2((target * item.ratio) / item.count),
    sectionName: item.sectionName,
  }));
  const total = blueprintTotalScore(sections);
  const last = sections.at(-1);
  if (last) {
    last.score = round2(last.score + (target - total) / last.count);
  }
  return sections;
}

function difficultyCounts(count: number) {
  const easyCount = Math.round(count * 0.6);
  const hardCount = Math.round(count * 0.1);
  return {
    easyCount,
    hardCount,
    mediumCount: Math.max(0, count - easyCount - hardCount),
  };
}

export function blueprintTotalScore(sections: EducationApi.ExamPaperBlueprintSection[]) {
  return round2(sections.reduce((sum, section) => sum + Number(section.score || 0) * Number(section.count || 0), 0));
}

export function questionTypeLabel(type?: number) {
  return QUESTION_TYPE_OPTIONS.find((item) => item.value === type)?.label ?? '其他';
}

export interface CanvasQuestion extends EducationApi.ExamPaperQuestion {
  origin: 'bank' | 'generated';
  uid: string;
}

export interface CanvasSection {
  key: string;
  knowledgePointIds: number[];
  plannedCount: number;
  questions: CanvasQuestion[];
  score: number;
  sectionName: string;
  questionType: number;
}

export function createCanvasSections(
  blueprint: EducationApi.ExamPaperBlueprintSection[],
): CanvasSection[] {
  return blueprint.map((section, index) => ({
    key: `section-${index}`,
    knowledgePointIds: [...(section.knowledgePointIds ?? [])],
    plannedCount: Number(section.count || 0),
    questions: [],
    score: Number(section.score || 0),
    sectionName: section.sectionName,
    questionType: Number(section.questionType),
  }));
}

export function canvasQuestionsFromPreview(
  sections: CanvasSection[],
  questions: EducationApi.ExamPaperQuestion[],
): void {
  const byName = new Map(sections.map((section) => [section.sectionName.trim(), section]));
  sections.forEach((section) => {
    section.questions = [];
  });
  questions.forEach((question, index) => {
    const section = byName.get((question.sectionName ?? '').trim());
    if (!section) return;
    section.questions.push({
      ...question,
      origin: 'generated',
      score: section.score,
      sectionName: section.sectionName,
      uid: `generated-${question.questionId}-${index}`,
    });
  });
}

export function flattenCanvasQuestions(sections: CanvasSection[]) {
  let questionNo = 0;
  return sections.flatMap((section) =>
    section.questions.map((question) => {
      questionNo += 1;
      return {
        ...question,
        questionNo: String(questionNo),
        score: section.score,
        sectionName: section.sectionName,
        sort: questionNo,
      };
    }),
  );
}

export function syncSectionQuestions(section: CanvasSection) {
  section.questions.forEach((question) => {
    question.sectionName = section.sectionName;
    question.score = section.score;
  });
}

export function canvasTotalScore(sections: CanvasSection[]) {
  return round2(sections.reduce((sum, section) => sum + section.questions.length * Number(section.score || 0), 0));
}

export function blueprintFromCanvas(sections: CanvasSection[]): EducationApi.ExamPaperBlueprintSection[] {
  return sections.map((section) => ({
    count: Math.max(1, section.questions.length),
    knowledgePointIds: section.knowledgePointIds.length ? [...section.knowledgePointIds] : undefined,
    questionType: section.questionType,
    score: section.score,
    sectionName: section.sectionName.trim(),
  }));
}

export function hasManualQuestions(sections: CanvasSection[]) {
  return sections.some((section) => section.questions.some((question) => question.origin === 'bank'));
}

export function questionBelongsToSection(
  question: Pick<CanvasQuestion, 'knowledgePointIds' | 'questionType'>,
  section: Pick<CanvasSection, 'knowledgePointIds' | 'questionType'>,
) {
  if (question.questionType !== section.questionType) return false;
  if (!section.knowledgePointIds.length) return true;
  return (question.knowledgePointIds ?? []).some((id) => section.knowledgePointIds.includes(id));
}
