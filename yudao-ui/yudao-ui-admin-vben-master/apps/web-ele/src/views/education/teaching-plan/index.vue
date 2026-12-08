<script lang="ts" setup>
import type { EducationApi } from '#/api/education';

import { computed, onMounted, ref } from 'vue';
import { useRoute, useRouter } from 'vue-router';

import { IconifyIcon } from '@vben/icons';

import {
  ElAlert, ElButton, ElDialog, ElEmpty, ElInput, ElInputNumber, ElMessage, ElMessageBox,
  ElOption, ElSelect, ElTabPane, ElTabs, ElTag,
} from 'element-plus';
import draggable from 'vuedraggable';

import {
  getExam, getExamPage, getExamWorkspace, getKnowledgePointList, getQuestionBankPage,
  getQuestionPage, previewExamPaperBlueprint, saveExamPaper,
} from '#/api/education';

import { buildPaperWordHtml, wordFileName } from '../exam/paper-export';
import {
  blueprintFromCanvas, type CanvasQuestion, canvasQuestionsFromPreview, type CanvasSection,
  canvasTotalScore, createCanvasSections, flattenCanvasQuestions, hasManualQuestions,
  parseTeachingPlan, QUESTION_TYPE_OPTIONS, questionBelongsToSection, questionTypeLabel,
  suggestBlueprint, syncSectionQuestions,
} from './teaching-plan';

defineOptions({ name: 'EducationTeachingPlanBlueprint' });

const route = useRoute();
const router = useRouter();
const fileInput = ref<HTMLInputElement>();

const examId = ref<number>();
const exam = ref<EducationApi.Exam>();
const exams = ref<EducationApi.Exam[]>([]);
const fullScore = ref(100);
const knowledgePoints = ref<EducationApi.KnowledgePoint[]>([]);
const loading = ref(false);
const parsing = ref(false);
const generating = ref(false);
const saving = ref(false);

const planText = ref('');
const planFileName = ref('');
const outline = ref<Array<{ line: number; title: string }>>([]);
const matchedPoints = ref<EducationApi.KnowledgePoint[]>([]);
const canvasSections = ref<CanvasSection[]>([]);
const paperName = ref('');
const structureDirty = ref(false);
const previewWarnings = ref<string[]>([]);

const banks = ref<EducationApi.QuestionBank[]>([]);
const selectedBankId = ref<number>();
const bankQuestions = ref<EducationApi.Question[]>([]);
const bankKeyword = ref('');
const bankLoading = ref(false);
const bankTypeFilter = ref<number>();
const bankDifficultyFilter = ref<number>();
const activeRightTab = ref('plan');
const previewVisible = ref(false);
const previewIncludeAnswer = ref(false);
const bankCollapsed = ref(false);
const sideCollapsed = ref(false);
let uidSeed = 0;

const matchedPointIds = computed(() => matchedPoints.value.map((point) => point.id!).filter(Boolean));
const flatQuestions = computed(() => flattenCanvasQuestions(canvasSections.value));
const totalScore = computed(() => canvasTotalScore(canvasSections.value));
const scoreMatched = computed(() => Math.abs(totalScore.value - Number(fullScore.value)) < 0.01);
const manualMode = computed(() => structureDirty.value || hasManualQuestions(canvasSections.value));
const usedQuestionIds = computed(() => new Set(flatQuestions.value.map((question) => question.questionId)));
const filteredBankQuestions = computed(() => {
  const keyword = bankKeyword.value.trim().toLowerCase();
  if (!keyword) return bankQuestions.value;
  return bankQuestions.value.filter((question) =>
    `${question.stem ?? ''} ${question.bankName ?? ''}`.toLowerCase().includes(keyword));
});
const displayBankQuestions = computed(() => filteredBankQuestions.value.filter((question) => {
  const typeMatched = !bankTypeFilter.value || question.questionType === bankTypeFilter.value;
  const difficultyMatched = !bankDifficultyFilter.value || question.difficultyLevel === bankDifficultyFilter.value;
  return typeMatched && difficultyMatched;
}));
const plannedTotal = computed(() =>
  canvasSections.value.reduce((sum, section) => sum + Number(section.plannedCount || 0), 0));
const scorePercent = computed(() => {
  const target = Number(fullScore.value) || 0;
  if (target <= 0) return 0;
  return Math.min(100, Math.round((Number(totalScore.value) / target) * 100));
});
const previewSections = computed(() => {
  let questionNo = 0;
  return canvasSections.value
    .filter((section) => section.questions.length > 0)
    .map((section) => ({
      ...section,
      questions: section.questions.map((question) => ({
        ...question,
        no: (questionNo += 1),
      })),
    }));
});
const difficultyCounts = computed(() => {
  const counts = { easy: 0, hard: 0, medium: 0 };
  flatQuestions.value.forEach((question) => {
    if (question.difficultyLevel === 1) counts.easy += 1;
    else if (question.difficultyLevel === 3) counts.hard += 1;
    else counts.medium += 1;
  });
  return counts;
});

function difficultyLabel(level?: number) {
  return ({ 1: '易', 2: '中', 3: '难' } as Record<number, string>)[level ?? 0] ?? '-';
}

function difficultyTone(level?: number) {
  if (level === 1) return 'is-easy';
  if (level === 3) return 'is-hard';
  return 'is-medium';
}

function typeTone(type?: number) {
  return `type-${type ?? 0}`;
}

function difficultyPercent(count: number) {
  const total = flatQuestions.value.length;
  return total ? Math.round((count / total) * 100) : 0;
}

function sectionTotalScore(section: CanvasSection) {
  return Math.round(section.questions.length * Number(section.score) * 100) / 100;
}

function optionsOf(question: Pick<EducationApi.ExamPaperQuestion, 'optionsJson'>) {
  if (!question.optionsJson) return [];
  try {
    const parsed: unknown = JSON.parse(question.optionsJson);
    return Array.isArray(parsed) ? parsed as Array<{ content: string; key: string }> : [];
  } catch {
    return [];
  }
}

async function loadExam(id: number) {
  loading.value = true;
  try {
    const detail = await getExam(id);
    const [workspace, points, bankPage] = await Promise.all([
      getExamWorkspace(id).catch(() => undefined),
      getKnowledgePointList({
        gradeId: detail.gradeId, semester: detail.semester, status: 0, subjectId: detail.subjectId,
      }).catch(() => [] as EducationApi.KnowledgePoint[]),
      getQuestionBankPage({
        gradeId: detail.gradeId, pageNo: 1, pageSize: 100, status: 0, subjectId: detail.subjectId,
      }).catch(() => ({ list: [] as EducationApi.QuestionBank[] })),
    ]);
    exam.value = detail;
    examId.value = id;
    fullScore.value = Number(workspace?.fullScore || 100);
    knowledgePoints.value = points ?? [];
    canvasSections.value = createCanvasSections(suggestBlueprint(fullScore.value));
    paperName.value = `${detail.name}-教学计划组卷`;
    previewWarnings.value = [];
    structureDirty.value = false;
    outline.value = [];
    matchedPoints.value = [];
    planText.value = '';
    planFileName.value = '';
    banks.value = bankPage.list ?? [];
    selectedBankId.value = banks.value[0]?.id;
    await loadBankQuestions();
  } catch {
    ElMessage.error('考试信息加载失败，请返回考试列表重试');
  } finally {
    loading.value = false;
  }
}

async function loadExamOptions() {
  try {
    const page = await getExamPage({ pageNo: 1, pageSize: 50 });
    exams.value = page.list;
  } catch {
    ElMessage.error('考试列表加载失败');
  }
}

async function loadBankQuestions() {
  if (!selectedBankId.value) {
    bankQuestions.value = [];
    return;
  }
  bankLoading.value = true;
  try {
    const page = await getQuestionPage({
      auditStatus: 2, bankId: selectedBankId.value, pageNo: 1, pageSize: 200, status: 0,
    });
    bankQuestions.value = page.list;
  } catch {
    bankQuestions.value = [];
    ElMessage.error('题库题目加载失败');
  } finally {
    bankLoading.value = false;
  }
}

function switchExam(id?: number) {
  if (!id || id === examId.value) return;
  void loadExam(id);
}

function handleFile(event: Event) {
  const file = (event.target as HTMLInputElement).files?.[0];
  if (!file) return;
  if (!/\.(csv|md|txt)$/i.test(file.name)) {
    ElMessage.warning('目前支持 txt、md、csv 文本；PDF/Word 请复制正文粘贴');
    return;
  }
  const reader = new FileReader();
  reader.addEventListener('load', () => {
    planText.value = String(reader.result ?? '');
    planFileName.value = file.name;
    ElMessage.success('教学计划已导入，请点击“解析教学范围”');
  });
  reader.addEventListener('error', () => ElMessage.error('文件读取失败，请改用粘贴'));
  reader.readAsText(file);
  (event.target as HTMLInputElement).value = '';
}

function parsePlan() {
  if (!planText.value.trim()) {
    ElMessage.warning('请先粘贴或导入教学计划');
    return;
  }
  parsing.value = true;
  try {
    const result = parseTeachingPlan(planText.value, knowledgePoints.value);
    outline.value = result.outline;
    matchedPoints.value = result.matchedPoints;
    if (result.matchedPoints.length) {
      ElMessage.success(`已识别 ${result.outline.length} 个章节，匹配 ${result.matchedPoints.length} 个知识点`);
    } else {
      ElMessage.warning('未匹配到知识点，可先使用默认蓝图，再手工调整知识点范围');
    }
  } finally {
    parsing.value = false;
  }
}

async function applySuggestion() {
  if (flatQuestions.value.length) {
    try {
      await ElMessageBox.confirm('应用建议蓝图会清空当前画布题目，是否继续？', '重新生成蓝图', {
        cancelButtonText: '取消', confirmButtonText: '清空并应用', type: 'warning',
      });
    } catch {
      return;
    }
  }
  canvasSections.value = createCanvasSections(suggestBlueprint(fullScore.value, matchedPointIds.value));
  structureDirty.value = false;
  previewWarnings.value = [];
  ElMessage.success('已按教学范围和考试满分生成建议蓝图');
}

function cloneBankQuestion(question: EducationApi.Question): CanvasQuestion {
  uidSeed += 1;
  return {
    answer: question.answer,
    analysis: question.analysis,
    bankName: question.bankName,
    contentFingerprint: undefined,
    difficultyLevel: question.difficultyLevel,
    knowledgePointIds: question.knowledgePointIds,
    knowledgePointNames: question.knowledgePointNames,
    optionsJson: question.optionsJson,
    origin: 'bank',
    questionId: question.id!,
    questionNo: '',
    questionType: question.questionType,
    score: Number(question.defaultScore || 1),
    sectionName: '',
    sort: 0,
    stem: question.stem,
    uid: `bank-${question.id}-${uidSeed}`,
  };
}

function globalQuestionNo(sectionIndex: number, questionIndex: number) {
  const previous = canvasSections.value
    .slice(0, sectionIndex)
    .reduce((sum, section) => sum + section.questions.length, 0);
  return previous + questionIndex + 1;
}

function onQuestionAdded(section: CanvasSection, event: { newIndex?: number }) {
  const index = event.newIndex ?? section.questions.length - 1;
  const question = section.questions[index];
  if (!question) return;
  if (!questionBelongsToSection(question, section)) {
    ElMessage.warning('该题题型或知识点不在本大题范围内，保存时将按手工试卷处理');
  }
  syncSectionQuestions(section);
  structureDirty.value = true;
  previewWarnings.value = [];
}

function onQuestionDragEnd() {
  canvasSections.value.forEach(syncSectionQuestions);
}

function onSectionChanged(section: CanvasSection) {
  syncSectionQuestions(section);
  previewWarnings.value = [];
}

function onSectionTypeChanged(section: CanvasSection) {
  if (section.questions.length) {
    const originalType = section.questions[0]?.questionType;
    if (originalType != null) section.questionType = originalType;
    ElMessage.warning('请先清空该大题题目，再修改题型');
  }
}

function onSectionScopeChanged(section: CanvasSection) {
  structureDirty.value = true;
  previewWarnings.value = [];
  if (section.questions.some((question) => !questionBelongsToSection(question, section))) {
    ElMessage.warning('当前大题内有题目不在新的知识点范围内，保存时将按手工试卷处理');
  }
}

function removeQuestion(section: CanvasSection, index: number) {
  section.questions.splice(index, 1);
  structureDirty.value = true;
  previewWarnings.value = [];
}
async function removeSection(index: number) {
  try {
    await ElMessageBox.confirm('删除该大题及其题目？', '删除大题', {
      cancelButtonText: '取消', confirmButtonText: '删除', type: 'warning',
    });
  } catch {
    return;
  }
  canvasSections.value.splice(index, 1);
  structureDirty.value = true;
  previewWarnings.value = [];
}

function addSection() {
  uidSeed += 1;
  canvasSections.value.push({
    key: `section-new-${uidSeed}`,
    knowledgePointIds: [...matchedPointIds.value],
    plannedCount: 5,
    questions: [],
    score: 2,
    sectionName: `第${canvasSections.value.length + 1}大题`,
    questionType: 1,
  });
  structureDirty.value = true;
}

async function clearCanvas() {
  try {
    await ElMessageBox.confirm('清空画布上的所有题目？蓝图配置会保留。', '清空画布', {
      cancelButtonText: '取消', confirmButtonText: '清空', type: 'warning',
    });
  } catch {
    return;
  }
  canvasSections.value.forEach((section) => {
    section.questions = [];
  });
  structureDirty.value = true;
  previewWarnings.value = [];
}

async function generateByBlueprint() {
  if (!examId.value) return;
  if (flatQuestions.value.length) {
    try {
      await ElMessageBox.confirm('按蓝图生成会替换画布上的当前题目，是否继续？', '自动组卷', {
        cancelButtonText: '取消', confirmButtonText: '替换', type: 'warning',
      });
    } catch {
      return;
    }
  }
  if (!canvasSections.value.length) {
    ElMessage.warning('请至少配置一个大题');
    return;
  }
  if (canvasSections.value.some((section) => !section.sectionName.trim())) {
    ElMessage.warning('请填写所有大题名称');
    return;
  }
  if (new Set(canvasSections.value.map((section) => section.sectionName.trim())).size !== canvasSections.value.length) {
    ElMessage.warning('大题名称不能重复');
    return;
  }
  if (canvasSections.value.some((section) => !section.score || section.score <= 0 || section.plannedCount < 1)) {
    ElMessage.warning('每题分值和目标题数必须大于 0');
    return;
  }
  generating.value = true;
  previewWarnings.value = [];
  try {
    const blueprint = canvasSections.value.map((section) => ({
      count: Math.max(1, Number(section.plannedCount || section.questions.length || 1)),
      knowledgePointIds: section.knowledgePointIds.length ? section.knowledgePointIds : undefined,
      questionType: section.questionType,
      score: Number(section.score),
      sectionName: section.sectionName.trim(),
    }));
    const result = await previewExamPaperBlueprint({
      examId: examId.value,
      randomSeed: Math.floor(Math.random() * 2_000_000_000),
      sections: blueprint,
    });
    canvasQuestionsFromPreview(canvasSections.value, result.questions);
    previewWarnings.value = result.warnings ?? [];
    structureDirty.value = false;
    if (result.countMatched === false || !result.scoreMatched) {
      ElMessage.warning('题目数量或总分未完全匹配蓝图，请查看提示后调整');
    } else {
      ElMessage.success(`已生成 ${result.questions.length} 题，可继续拖拽调整`);
    }
  } catch {
    ElMessage.error('生成失败，请确认题库中有该学科年级已启用且审核通过的题目');
  } finally {
    generating.value = false;
  }
}

function exportPaper(includeAnswer: boolean) {
  const questions = flatQuestions.value;
  if (!questions.length) {
    ElMessage.warning('画布上还没有题目');
    return;
  }
  const paper: EducationApi.ExamPaper = {
    examId: examId.value!,
    name: paperName.value.trim() || `${exam.value?.name ?? '考试'}-教学计划组卷`,
    questions: questions.map((question) => ({
      answer: question.answer,
      analysis: question.analysis,
      optionsJson: question.optionsJson,
      questionId: question.questionId,
      questionNo: question.questionNo,
      score: question.score,
      sectionName: question.sectionName,
      sort: question.sort,
      stem: question.stem,
    })),
    status: 0,
    totalScore: totalScore.value,
  };
  const html = buildPaperWordHtml(paper, exam.value, {
    bindingLine: false,
    pageBreakBeforeQuestionIds: [],
    scoreBox: false,
  }, includeAnswer);
  const blob = new Blob(['\ufeff', html], { type: 'application/msword;charset=utf-8' });
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = wordFileName(paper.name, includeAnswer);
  link.click();
  URL.revokeObjectURL(url);
  ElMessage.success(includeAnswer ? '答案卷已导出，请用 Word/WPS 打开' : '试卷已导出，请用 Word/WPS 打开');
}

function printPaper() {
  if (!flatQuestions.value.length) {
    ElMessage.warning('画布上还没有题目');
    return;
  }
  window.print();
}

async function savePaper() {  if (!examId.value) return;
  const questions = flatQuestions.value;
  if (!questions.length) {
    ElMessage.warning('画布上还没有题目');
    return;
  }
  if (new Set(questions.map((question) => question.questionId)).size !== questions.length) {
    ElMessage.warning('试卷中存在重复题目，请移除后再保存');
    return;
  }
  if (!scoreMatched.value) {
    ElMessage.warning(`当前试卷总分 ${totalScore.value} 必须等于考试满分 ${fullScore.value}`);
    return;
  }
  try {
    await ElMessageBox.confirm('将用当前画布内容覆盖该考试已配置的试卷，是否继续？', '保存试卷', {
      cancelButtonText: '取消', confirmButtonText: '保存', type: 'warning',
    });
  } catch {
    return;
  }
  saving.value = true;
  try {
    const strictBlueprint = !manualMode.value
      && canvasSections.value.every((section) => section.questions.length > 0)
      && questions.every((question) => Boolean(question.contentFingerprint));
    const blueprintJson = strictBlueprint
      ? JSON.stringify({
        bankIds: [],
        generatedAt: new Date().toISOString(),
        sections: blueprintFromCanvas(canvasSections.value),
        version: 1,
      })
      : undefined;
    await saveExamPaper({
      blueprintJson,
      examId: examId.value,
      name: paperName.value.trim() || `${exam.value?.name ?? '考试'}-教学计划组卷`,
      questions: questions.map((question) => ({
        contentFingerprint: strictBlueprint ? question.contentFingerprint : undefined,
        questionId: question.questionId,
        questionNo: question.questionNo,
        score: question.score,
        sectionName: question.sectionName,
        sort: question.sort,
      })),
      remark: strictBlueprint ? '由教学计划组卷生成' : '由教学计划组卷生成（教师手工调整）',
      status: 0,
    });
    ElMessage.success('试卷已保存');
    await router.push(`/education/exam-workspace/${examId.value}`);
  } catch {
    ElMessage.error('保存失败，请查看服务端提示；已录入成绩的试卷不允许重新组卷');
  } finally {
    saving.value = false;
  }
}

onMounted(async () => {
  const requested = Number(route.query.examId);
  if (Number.isFinite(requested) && requested > 0) {
    await loadExam(requested);
  } else {
    await loadExamOptions();
  }
});
</script>

<template>
  <div class="teaching-plan-page edu-desktop-safe" v-loading="loading">
    <header class="page-header">
      <div class="header-main">
        <ElButton class="back-btn" circle @click="router.back()">
          <IconifyIcon icon="lucide:arrow-left" />
        </ElButton>
        <div class="header-copy">
          <div class="title-line">
            <h1>教学计划组卷</h1>
            <span class="mode-pill" :class="manualMode ? 'is-manual' : 'is-strict'">
              <i></i>{{ manualMode ? '手工调整' : '严格蓝图' }}
            </span>
          </div>
          <p>解析教学范围生成蓝图，从题库拖拽题目到试卷，实时校验分值与难度。</p>
        </div>
      </div>
      <div class="header-actions">
        <ElSelect
          v-if="!examId" :model-value="examId" filterable placeholder="选择考试"
          class="exam-select" @change="switchExam"
        >
          <ElOption
            v-for="item in exams" :key="item.id"
            :label="`${item.name}（${item.subjectName ?? ''} ${item.gradeName ?? ''}）`" :value="item.id!"
          />
        </ElSelect>
        <ElButton type="primary" plain :disabled="!flatQuestions.length" @click="previewVisible = true">
          <IconifyIcon icon="lucide:eye" class="btn-icon" />整卷预览
        </ElButton>
        <ElButton :disabled="!flatQuestions.length" @click="printPaper">
          <IconifyIcon icon="lucide:printer" class="btn-icon" />打印 / PDF
        </ElButton>
        <ElButton :disabled="!flatQuestions.length" @click="exportPaper(false)">
          <IconifyIcon icon="lucide:file-down" class="btn-icon" />导出 Word
        </ElButton>
        <ElButton type="primary" :loading="saving" @click="savePaper">
          <IconifyIcon icon="lucide:save" class="btn-icon" />保存试卷
        </ElButton>
      </div>
    </header>

    <section v-if="exam" class="exam-banner">
      <div class="exam-identity">
        <div class="exam-icon"><IconifyIcon icon="lucide:clipboard-list" /></div>
        <div class="exam-copy">
          <div class="exam-name">{{ exam.name }}</div>
          <div class="exam-meta">
            <span>{{ exam.subjectName }}</span><em>·</em>
            <span>{{ exam.gradeName }}</span><em>·</em>
            <span>{{ exam.className }}</span>
          </div>
        </div>
      </div>
      <div class="exam-metrics">
        <div class="metric">
          <span>满分</span>
          <b>{{ fullScore }}</b>
        </div>
        <div class="metric">
          <span>已选题</span>
          <b>{{ flatQuestions.length }}<small>题</small></b>
        </div>
        <div class="metric" :class="{ 'is-danger': !scoreMatched }">
          <span>当前总分</span>
          <b>{{ totalScore }}<small>/ {{ fullScore }}</small></b>
        </div>
        <div class="metric metric-difficulty">
          <span>难度分布</span>
          <div class="difficulty-inline">
            <span><i class="dot is-easy"></i>易 {{ difficultyCounts.easy }}</span>
            <span><i class="dot is-medium"></i>中 {{ difficultyCounts.medium }}</span>
            <span><i class="dot is-hard"></i>难 {{ difficultyCounts.hard }}</span>
          </div>
        </div>
      </div>
    </section>

    <div v-if="!examId" class="empty-wrap">
      <ElEmpty description="请选择考试后开始组卷" />
    </div>

    <div
      v-if="examId" class="builder"
      :class="{ 'is-bank-collapsed': bankCollapsed, 'is-side-collapsed': sideCollapsed }"
    >
      <aside class="panel bank-panel" :class="{ 'is-collapsed': bankCollapsed }">
        <div v-if="bankCollapsed" class="panel-rail" title="展开题库" @click="bankCollapsed = false">
          <IconifyIcon icon="lucide:chevrons-right" />
          <IconifyIcon icon="lucide:library-big" />
          <span>题库</span>
        </div>
        <template v-else>
          <div class="panel-head">
            <div class="panel-title">
              <IconifyIcon icon="lucide:library-big" />
              <span>题库</span>
              <em>{{ displayBankQuestions.length }}</em>
            </div>
            <div class="panel-head-actions">
              <ElButton link type="primary" :loading="bankLoading" @click="loadBankQuestions">
                <IconifyIcon icon="lucide:refresh-cw" class="btn-icon" />刷新
              </ElButton>
              <ElButton link class="collapse-btn" title="收起题库" @click="bankCollapsed = true">
                <IconifyIcon icon="lucide:chevrons-left" />
              </ElButton>
            </div>
          </div>
          <div class="panel-body">
          <ElSelect v-model="selectedBankId" filterable placeholder="选择题库" class="full" @change="loadBankQuestions">
            <ElOption v-for="bank in banks" :key="bank.id" :label="bank.name" :value="bank.id!" />
          </ElSelect>
          <ElInput v-model="bankKeyword" clearable placeholder="搜索题干或题库" class="full">
            <template #prefix><IconifyIcon icon="lucide:search" /></template>
          </ElInput>
          <div class="filter-row">
            <ElSelect v-model="bankTypeFilter" clearable placeholder="全部题型" size="small">
              <ElOption
                v-for="item in QUESTION_TYPE_OPTIONS" :key="item.value" :label="item.label" :value="item.value"
              />
            </ElSelect>
            <ElSelect v-model="bankDifficultyFilter" clearable placeholder="全部难度" size="small">
              <ElOption label="易" :value="1" />
              <ElOption label="中" :value="2" />
              <ElOption label="难" :value="3" />
            </ElSelect>
          </div>
          <div class="drag-tip">
            <IconifyIcon icon="lucide:move" />
            <span>拖动题目卡片到试卷画布，已使用的题目不可重复添加</span>
          </div>
          <draggable
            :list="displayBankQuestions" :sort="false" item-key="id" class="bank-list"
            :group="{ name: 'paper-questions', pull: 'clone', put: false }"
            :clone="cloneBankQuestion" filter=".used" :animation="150"
          >
            <template #item="{ element }">
              <article class="bank-card" :class="{ used: usedQuestionIds.has(element.id!) }">
                <div class="bank-card-top">
                  <span class="type-pill" :class="typeTone(element.questionType)">{{ questionTypeLabel(element.questionType) }}</span>
                  <span class="difficulty-pill" :class="difficultyTone(element.difficultyLevel)">
                    {{ difficultyLabel(element.difficultyLevel) }}
                  </span>
                  <span class="bank-score">{{ element.defaultScore }} 分</span>
                  <span v-if="usedQuestionIds.has(element.id!)" class="used-flag">已使用</span>
                </div>
                <div class="bank-stem" v-dompurify-html="element.stem || '题干未记录'"></div>
                <div class="bank-foot">
                  <span class="bank-source"><IconifyIcon icon="lucide:folder" />{{ element.bankName }}</span>
                  <IconifyIcon class="bank-grip" icon="lucide:grip-vertical" />
                </div>
              </article>
            </template>
          </draggable>
          <ElEmpty
            v-if="!bankLoading && !displayBankQuestions.length"
            description="暂无匹配题目" :image-size="56"
          />
          </div>
        </template>
      </aside>

      <main class="panel canvas-panel">
        <div class="canvas-toolbar">
          <div class="paper-name-field">
            <label>试卷名称</label>
            <ElInput v-model="paperName" maxlength="255" placeholder="请输入试卷名称" />
          </div>
          <div class="canvas-metrics">
            <div class="score-progress">
              <div class="score-progress-head">
                <span>分值进度</span>
                <b :class="{ 'is-danger': !scoreMatched }">{{ totalScore }} / {{ fullScore }}</b>
              </div>
              <div class="progress-track">
                <i :class="{ 'is-danger': !scoreMatched }" :style="{ width: `${scorePercent}%` }"></i>
              </div>
            </div>
            <span class="count-pill">{{ flatQuestions.length }} 题</span>
          </div>
        </div>

        <div class="canvas-stage">
          <div class="paper-sheet">
            <header class="paper-header">
              <h2>{{ paperName || '未命名试卷' }}</h2>
              <div class="paper-meta">
                <span>{{ exam?.name }}</span>
                <span>{{ exam?.subjectName }} {{ exam?.gradeName }}</span>
                <span>满分 {{ fullScore }} 分</span>
              </div>
              <div class="student-line">姓名________ 班级________ 学号________ 得分________</div>
            </header>

            <draggable
              v-model="canvasSections" item-key="key" handle=".section-drag-handle"
              :animation="180" ghost-class="drag-ghost"
            >
              <template #item="{ element: section, index: sectionIndex }">
                <section class="canvas-section">
                  <div class="section-head">
                    <span class="section-drag-handle" title="拖动调整大题顺序">
                      <IconifyIcon icon="lucide:grip-vertical" />
                    </span>
                    <span class="section-index">{{ sectionIndex + 1 }}</span>
                    <ElInput
                      v-model="section.sectionName" class="section-name-input" maxlength="100"
                      @change="onSectionChanged(section)"
                    />
                    <div class="section-controls">
                      <ElSelect
                        v-model="section.questionType" size="small" class="section-type-select"
                        @change="onSectionTypeChanged(section)"
                      >
                        <ElOption
                          v-for="item in QUESTION_TYPE_OPTIONS" :key="item.value" :label="item.label" :value="item.value"
                        />
                      </ElSelect>
                      <div class="control-field">
                        <ElInputNumber
                          v-model="section.score" :min="0.01" :precision="2" :step="1" :controls="false"
                          size="small" @change="onSectionChanged(section)"
                        />
                        <span>分/题</span>
                      </div>
                      <div class="control-field">
                        <ElInputNumber
                          v-model="section.plannedCount" :min="1" :max="200" :controls="false" size="small"
                        />
                        <span>题</span>
                      </div>
                      <span class="section-count">已选 {{ section.questions.length }} / {{ section.plannedCount }}</span>
                      <ElButton
                        link type="danger" size="small" class="section-delete" title="删除大题"
                        @click="removeSection(sectionIndex)"
                      >
                        <IconifyIcon icon="lucide:trash-2" />
                      </ElButton>
                    </div>
                  </div>
                  <div class="section-scope">
                    <IconifyIcon icon="lucide:target" />
                    <span class="scope-label">知识点范围</span>
                    <ElSelect
                      v-model="section.knowledgePointIds" multiple collapse-tags filterable size="small"
                      placeholder="不限知识点" class="scope-select" @change="onSectionScopeChanged(section)"
                    >
                      <ElOption v-for="point in knowledgePoints" :key="point.id" :label="point.name" :value="point.id!" />
                    </ElSelect>
                  </div>

                  <draggable
                    v-model="section.questions" item-key="uid" handle=".question-drag-handle"
                    :group="{ name: 'paper-questions' }" :animation="160" ghost-class="drag-ghost"
                    class="section-questions" @add="onQuestionAdded(section, $event)" @end="onQuestionDragEnd"
                  >
                    <template #item="{ element: question, index: questionIndex }">
                      <article class="canvas-question">
                        <div class="question-no">{{ globalQuestionNo(sectionIndex, questionIndex) }}</div>
                        <div class="question-body">
                          <div class="question-top">
                            <span class="type-pill" :class="typeTone(question.questionType)">
                              {{ questionTypeLabel(question.questionType) }}
                            </span>
                            <span class="difficulty-pill" :class="difficultyTone(question.difficultyLevel)">
                              {{ difficultyLabel(question.difficultyLevel) }}
                            </span>
                            <span class="question-score">{{ section.score }} 分</span>
                            <span v-if="question.origin === 'bank'" class="origin-tag">手工添加</span>
                            <span class="question-actions">
                              <span class="question-drag-handle" title="拖动排序或移动到其他大题">
                                <IconifyIcon icon="lucide:grip-vertical" />
                              </span>
                              <ElButton link type="danger" size="small" @click="removeQuestion(section, questionIndex)">
                                <IconifyIcon icon="lucide:x" />
                              </ElButton>
                            </span>
                          </div>
                          <div class="question-stem" v-dompurify-html="question.stem || '题干未记录'"></div>
                          <div v-if="optionsOf(question).length" class="question-options">
                            <div v-for="option in optionsOf(question)" :key="option.key" class="option-line">
                              <b>{{ option.key }}</b>
                              <span v-dompurify-html="option.content"></span>
                            </div>
                          </div>
                          <div v-if="question.knowledgePointNames?.length" class="question-points">
                            <IconifyIcon icon="lucide:tag" />
                            {{ question.knowledgePointNames.join('、') }}
                          </div>
                        </div>
                      </article>
                    </template>
                  </draggable>
                  <div v-if="!section.questions.length" class="drop-hint">
                    <IconifyIcon icon="lucide:plus" />
                    <span>拖拽{{ questionTypeLabel(section.questionType) }}题到这里，或在右侧按蓝图生成</span>
                  </div>
                </section>
              </template>
            </draggable>

            <button v-if="canvasSections.length" type="button" class="add-section-btn" @click="addSection">
              <IconifyIcon icon="lucide:plus" />
              <span>添加大题</span>
            </button>

            <div v-if="!canvasSections.length" class="drop-hint empty-paper">
              <IconifyIcon icon="lucide:layout-template" />
              <span>还没有大题，先添加一个大题开始组卷</span>
              <ElButton type="primary" plain size="small" @click="addSection">
                <IconifyIcon icon="lucide:plus" class="btn-icon" />添加大题
              </ElButton>
            </div>
          </div>
        </div>
      </main>

      <aside class="panel side-panel" :class="{ 'is-collapsed': sideCollapsed }">
        <div v-if="sideCollapsed" class="panel-rail" title="展开配置" @click="sideCollapsed = false">
          <IconifyIcon icon="lucide:chevrons-left" />
          <IconifyIcon icon="lucide:layers" />
          <span>配置</span>
        </div>
        <template v-else>
          <div class="side-panel-head">
            <ElButton link class="collapse-btn" title="收起配置面板" @click="sideCollapsed = true">
              <IconifyIcon icon="lucide:chevrons-right" />
            </ElButton>
            <span>组卷配置</span>
          </div>
          <ElTabs v-model="activeRightTab" class="side-tabs">
          <ElTabPane name="plan">
            <template #label>
              <span class="tab-label"><IconifyIcon icon="lucide:book-open" />教学范围</span>
            </template>
            <div class="tab-body">
              <div class="field-head">
                <span>教学计划 / 教材目录</span>
                <ElButton link type="primary" size="small" @click="fileInput?.click()">
                  <IconifyIcon icon="lucide:upload" class="btn-icon" />导入文件
                </ElButton>
              </div>
              <input ref="fileInput" type="file" accept=".txt,.md,.csv" hidden @change="handleFile" />
              <ElInput
                v-model="planText" type="textarea" :rows="9" resize="none"
                placeholder="粘贴教学计划、教材目录或周次安排，再点击解析。"
              />
              <div class="plan-actions">
                <ElButton type="primary" :loading="parsing" @click="parsePlan">
                  <IconifyIcon icon="lucide:wand-sparkles" class="btn-icon" />解析教学范围
                </ElButton>
                <ElButton @click="applySuggestion">应用建议蓝图</ElButton>
              </div>
              <p v-if="planFileName" class="file-hint">
                <IconifyIcon icon="lucide:file-text" />{{ planFileName }}
              </p>
              <div v-if="outline.length" class="result-block">
                <div class="result-title">识别章节<em>{{ outline.length }}</em></div>
                <div class="tag-list">
                  <ElTag v-for="item in outline" :key="`${item.line}-${item.title}`" type="info" effect="light">
                    {{ item.title }}
                  </ElTag>
                </div>
              </div>
              <div class="result-block">
                <div class="result-title">
                  匹配知识点<em>{{ matchedPoints.length }} / {{ knowledgePoints.length }}</em>
                </div>
                <div v-if="matchedPoints.length" class="tag-list">
                  <ElTag v-for="point in matchedPoints" :key="point.id" type="success" effect="light">
                    {{ point.name }}
                  </ElTag>
                </div>
                <p v-else class="empty-tip">解析后显示匹配到的知识点，也可以在大题上手动选择。</p>
              </div>
            </div>
          </ElTabPane>

          <ElTabPane name="blueprint">
            <template #label>
              <span class="tab-label"><IconifyIcon icon="lucide:layers" />蓝图配置</span>
            </template>
            <div class="tab-body">
              <div class="summary-grid">
                <div class="summary-item"><span>大题</span><b>{{ canvasSections.length }}</b></div>
                <div class="summary-item"><span>目标题数</span><b>{{ plannedTotal }}</b></div>
                <div class="summary-item"><span>已选题目</span><b>{{ flatQuestions.length }}</b></div>
              </div>
              <div class="score-block">
                <div class="score-block-head">
                  <span>总分匹配</span>
                  <b :class="{ 'is-danger': !scoreMatched }">{{ totalScore }} / {{ fullScore }}</b>
                </div>
                <div class="progress-track large">
                  <i :class="{ 'is-danger': !scoreMatched }" :style="{ width: `${scorePercent}%` }"></i>
                </div>
              </div>
              <div class="difficulty-block">
                <div class="difficulty-row">
                  <span class="difficulty-name"><i class="dot is-easy"></i>易</span>
                  <div class="progress-track">
                    <i class="is-easy" :style="{ width: `${difficultyPercent(difficultyCounts.easy)}%` }"></i>
                  </div>
                  <b>{{ difficultyCounts.easy }}</b>
                </div>
                <div class="difficulty-row">
                  <span class="difficulty-name"><i class="dot is-medium"></i>中</span>
                  <div class="progress-track">
                    <i class="is-medium" :style="{ width: `${difficultyPercent(difficultyCounts.medium)}%` }"></i>
                  </div>
                  <b>{{ difficultyCounts.medium }}</b>
                </div>
                <div class="difficulty-row">
                  <span class="difficulty-name"><i class="dot is-hard"></i>难</span>
                  <div class="progress-track">
                    <i class="is-hard" :style="{ width: `${difficultyPercent(difficultyCounts.hard)}%` }"></i>
                  </div>
                  <b>{{ difficultyCounts.hard }}</b>
                </div>
              </div>
              <div class="blueprint-actions">
                <ElButton type="primary" plain @click="addSection">
                  <IconifyIcon icon="lucide:plus" class="btn-icon" />添加大题
                </ElButton>
                <ElButton plain type="danger" @click="clearCanvas">
                  <IconifyIcon icon="lucide:eraser" class="btn-icon" />清空题目
                </ElButton>
              </div>
              <ElAlert
                v-if="!scoreMatched" class="mt-2" type="warning" :closable="false" show-icon
                :title="`当前总分 ${totalScore} 与满分 ${fullScore} 不一致`"
              />
              <ElAlert v-if="previewWarnings.length" class="mt-2" type="warning" :closable="false" show-icon>
                <template #title>
                  <div v-for="warning in previewWarnings" :key="warning">{{ warning }}</div>
                </template>
              </ElAlert>
              <div class="side-footer">
                <ElButton type="primary" size="large" class="full" :loading="generating" @click="generateByBlueprint">
                  <IconifyIcon icon="lucide:sparkles" class="btn-icon" />按蓝图生成到画布
                </ElButton>
                <p class="hint">生成后可拖拽微调；手工调整后保存为普通试卷。</p>
              </div>
            </div>
          </ElTabPane>
        </ElTabs>
        </template>
      </aside>
    </div>

    <ElDialog
      v-model="previewVisible" width="min(900px, 94vw)" top="4vh"
      class="preview-dialog" destroy-on-close
    >
      <template #header>
        <div class="preview-dialog-title">
          <IconifyIcon icon="lucide:eye" />
          <span>试卷预览</span>
          <span class="hint">{{ flatQuestions.length }} 题 · 总分 {{ totalScore }} / {{ fullScore }}</span>
        </div>
      </template>
      <div class="preview-body">
        <div class="preview-sheet">
          <header class="preview-head">
            <h1>{{ paperName || '未命名试卷' }}</h1>
            <div class="preview-meta">
              <span>{{ exam?.name }}</span>
              <span>{{ exam?.subjectName }} · {{ exam?.gradeName }} · {{ exam?.className }}</span>
              <span>满分 {{ fullScore }} 分</span>
            </div>
            <div class="preview-student">姓名__________ 班级__________ 学号__________ 得分__________</div>
          </header>
          <section v-for="section in previewSections" :key="section.key" class="preview-section">
            <h2 class="preview-section-title">
              {{ section.sectionName }}
              <em>（共 {{ section.questions.length }} 题，每题 {{ section.score }} 分，共
                {{ sectionTotalScore(section) }} 分）</em>
            </h2>
            <article v-for="question in section.questions" :key="question.uid" class="preview-question">
              <div class="preview-stem">
                <b>{{ question.no }}.</b>
                <span v-dompurify-html="question.stem || '题干未记录'"></span>
                <em class="preview-score">（{{ section.score }} 分）</em>
              </div>
              <div v-if="optionsOf(question).length" class="preview-options">
                <div v-for="option in optionsOf(question)" :key="option.key">
                  <b>{{ option.key }}.</b>
                  <span v-dompurify-html="option.content"></span>
                </div>
              </div>
              <div v-if="previewIncludeAnswer && (question.answer || question.analysis)" class="preview-answer">
                <div v-if="question.answer"><b>答案：</b><span v-dompurify-html="question.answer"></span></div>
                <div v-if="question.analysis"><b>解析：</b><span v-dompurify-html="question.analysis"></span></div>
              </div>
            </article>
          </section>
          <div v-if="!previewSections.length" class="drop-hint">暂无题目可预览</div>
        </div>
      </div>
      <template #footer>
        <div class="preview-footer">
          <ElButton @click="previewIncludeAnswer = !previewIncludeAnswer">
            <IconifyIcon icon="lucide:check-square" class="btn-icon" />
            {{ previewIncludeAnswer ? '隐藏答案解析' : '显示答案解析' }}
          </ElButton>
          <div class="preview-footer-right">
            <ElButton @click="previewVisible = false">关闭</ElButton>
            <ElButton type="primary" @click="exportPaper(false)">
              <IconifyIcon icon="lucide:file-down" class="btn-icon" />导出 Word
            </ElButton>
          </div>
        </div>
      </template>
    </ElDialog>
  </div>
</template>

<style scoped>
.teaching-plan-page {
  --tp-bg: #f3f6fc;
  --tp-surface: #fff;
  --tp-border: #e5eaf3;
  --tp-text: #0f172a;
  --tp-muted: #64748b;
  --tp-subtle: #94a3b8;
  --tp-radius: 16px;
  --tp-shadow: 0 1px 2px rgb(15 23 42 / 4%), 0 12px 32px -20px rgb(15 23 42 / 18%);
  min-height: calc(100vh - 110px);
  padding: 18px 20px 24px;
  color: var(--tp-text);
  background: var(--tp-bg);
}
.page-header { display: flex; align-items: center; justify-content: space-between; gap: 20px; margin-bottom: 14px; }
.header-main { display: flex; align-items: center; gap: 14px; min-width: 0; }
.back-btn { flex: none; width: 38px; height: 38px; border-color: var(--tp-border); background: #fff; box-shadow: var(--tp-shadow); }
.header-copy { min-width: 0; }
.title-line { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; }
.title-line h1 { margin: 0; font-size: 22px; font-weight: 700; letter-spacing: 0.2px; }
.header-copy p { margin: 4px 0 0; color: var(--tp-muted); font-size: 13px; }
.mode-pill { display: inline-flex; align-items: center; gap: 6px; height: 22px; padding: 0 10px; border-radius: 999px; font-size: 12px; font-weight: 500; }
.mode-pill i { width: 6px; height: 6px; border-radius: 50%; }
.mode-pill.is-strict { color: #047857; background: #ecfdf5; }
.mode-pill.is-strict i { background: #10b981; }
.mode-pill.is-manual { color: #b45309; background: #fffbeb; }
.mode-pill.is-manual i { background: #f59e0b; }
.header-actions { display: flex; flex: none; align-items: center; gap: 8px; }
.header-actions .el-button { border-radius: 10px; }
.exam-select { width: 280px; }
.btn-icon { margin-right: 4px; vertical-align: -2px; }
.exam-banner { display: flex; align-items: center; justify-content: space-between; gap: 20px; padding: 14px 18px; margin-bottom: 16px; border: 1px solid var(--tp-border); border-radius: var(--tp-radius); background: var(--tp-surface); box-shadow: var(--tp-shadow); }
.exam-identity { display: flex; align-items: center; gap: 12px; min-width: 0; }
.exam-icon { display: grid; flex: none; place-items: center; width: 42px; height: 42px; border-radius: 12px; color: var(--el-color-primary); background: var(--el-color-primary-light-9); font-size: 20px; }
.exam-copy { min-width: 0; }
.exam-name { overflow: hidden; font-size: 15px; font-weight: 650; text-overflow: ellipsis; white-space: nowrap; }
.exam-meta { display: flex; align-items: center; gap: 6px; margin-top: 4px; color: var(--tp-muted); font-size: 12px; }
.exam-meta em { color: #cbd5e1; font-style: normal; }
.exam-metrics { display: flex; flex: none; align-items: stretch; gap: 8px; }
.metric { min-width: 96px; padding: 6px 14px; border-radius: 12px; background: #f8fafc; text-align: right; }
.metric > span { display: block; color: var(--tp-subtle); font-size: 11px; }
.metric > b { display: block; margin-top: 2px; color: #0f172a; font-size: 20px; font-weight: 700; font-variant-numeric: tabular-nums; line-height: 1.15; }
.metric small { margin-left: 2px; color: var(--tp-subtle); font-size: 11px; font-weight: 400; }
.metric.is-danger b { color: #dc2626; }
.metric-difficulty { min-width: 190px; text-align: left; }
.difficulty-inline { display: flex; align-items: center; gap: 12px; margin-top: 6px; color: #475569; font-size: 12px; }
.dot { display: inline-block; width: 7px; height: 7px; margin-right: 4px; border-radius: 50%; vertical-align: 1px; }
.dot.is-easy, .progress-track i.is-easy { background: #10b981; }
.dot.is-medium, .progress-track i.is-medium { background: #f59e0b; }
.dot.is-hard, .progress-track i.is-hard { background: #ef4444; }
.empty-wrap { padding: 60px 0; border: 1px solid var(--tp-border); border-radius: var(--tp-radius); background: var(--tp-surface); box-shadow: var(--tp-shadow); }
.builder { --bank-w: 320px; --side-w: 360px; display: grid; grid-template-columns: var(--bank-w) minmax(0, 1fr) var(--side-w); gap: 16px; align-items: start; }
.builder.is-bank-collapsed { --bank-w: 48px; }
.builder.is-side-collapsed { --side-w: 48px; }
.panel { border: 1px solid var(--tp-border); border-radius: var(--tp-radius); background: var(--tp-surface); box-shadow: var(--tp-shadow); }
.bank-panel { position: sticky; top: 12px; display: flex; flex-direction: column; max-height: calc(100vh - 150px); overflow: hidden; }
.panel-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; padding: 14px 16px; border-bottom: 1px solid #eef2f7; }
.panel-head-actions { display: flex; align-items: center; gap: 2px; }
.collapse-btn { padding: 4px; color: var(--tp-subtle); }
.collapse-btn:hover { color: var(--el-color-primary); }
.side-panel-head { display: flex; align-items: center; justify-content: flex-start; gap: 4px; height: 46px; padding: 0 12px 0 8px; border-bottom: 1px solid #eef2f7; color: #0f172a; font-size: 13px; font-weight: 650; }
.side-panel-head .collapse-btn { color: var(--tp-subtle); }
.panel-rail { display: flex; flex-direction: column; align-items: center; justify-content: flex-start; gap: 14px; width: 100%; min-height: 220px; padding: 18px 0; color: var(--tp-muted); cursor: pointer; transition: background 0.18s, color 0.18s; }
.panel-rail:hover { background: var(--el-color-primary-light-9); color: var(--el-color-primary); }
.panel-rail span { font-size: 12px; letter-spacing: 3px; writing-mode: vertical-rl; }
.bank-panel.is-collapsed, .side-panel.is-collapsed { max-height: none; }
.panel-title { display: flex; align-items: center; gap: 8px; font-size: 14px; font-weight: 650; }
.panel-title > svg { color: var(--el-color-primary); }
.panel-title em { padding: 1px 8px; border-radius: 999px; background: #f1f5f9; color: var(--tp-muted); font-size: 11px; font-style: normal; font-weight: 500; }
.panel-body { display: flex; flex-direction: column; gap: 10px; padding: 14px 16px 16px; overflow-y: auto; }
.full { width: 100%; }
.filter-row { display: grid; grid-template-columns: 1fr 1fr; gap: 8px; }
.filter-row .el-select { width: 100%; }
.drag-tip { display: flex; align-items: flex-start; gap: 6px; padding: 8px 10px; border-radius: 8px; background: #f8fafc; color: var(--tp-subtle); font-size: 11px; line-height: 1.5; }
.drag-tip svg { flex: none; margin-top: 1px; }
.bank-list { display: flex; flex-direction: column; gap: 8px; min-height: 40px; }
.bank-card { padding: 10px 12px; border: 1px solid #e8edf5; border-radius: 12px; background: #fff; cursor: grab; transition: border-color 0.18s, box-shadow 0.18s, transform 0.18s; }
.bank-card:hover { border-color: var(--el-color-primary-light-5); box-shadow: 0 6px 16px -8px rgb(64 158 255 / 35%); transform: translateY(-1px); }
.bank-card.used { opacity: 0.45; cursor: not-allowed; transform: none; box-shadow: none; }
.bank-card-top { display: flex; align-items: center; gap: 6px; margin-bottom: 6px; }
.type-pill { display: inline-flex; align-items: center; height: 20px; padding: 0 7px; border-radius: 6px; font-size: 11px; font-weight: 600; line-height: 1; white-space: nowrap; }
.type-1 { color: #1d4ed8; background: #eff6ff; }
.type-2 { color: #6d28d9; background: #f5f3ff; }
.type-3 { color: #0f766e; background: #f0fdfa; }
.type-4 { color: #b45309; background: #fffbeb; }
.type-5 { color: #be185d; background: #fdf2f8; }
.type-6 { color: #4338ca; background: #eef2ff; }
.type-7 { color: #475569; background: #f1f5f9; }
.difficulty-pill { display: inline-flex; align-items: center; height: 20px; padding: 0 7px; border-radius: 6px; font-size: 11px; font-weight: 500; white-space: nowrap; }
.difficulty-pill.is-easy { color: #047857; background: #ecfdf5; }
.difficulty-pill.is-medium { color: #b45309; background: #fffbeb; }
.difficulty-pill.is-hard { color: #b91c1c; background: #fef2f2; }
.bank-score { margin-left: auto; color: var(--tp-subtle); font-size: 11px; white-space: nowrap; }
.used-flag { color: #f59e0b; font-size: 11px; white-space: nowrap; }
.bank-stem { display: -webkit-box; overflow: hidden; color: #334155; font-size: 12px; line-height: 1.55; -webkit-box-orient: vertical; -webkit-line-clamp: 3; }
.bank-foot { display: flex; align-items: center; justify-content: space-between; gap: 8px; margin-top: 8px; color: #94a3b8; font-size: 11px; }
.bank-source { display: flex; align-items: center; gap: 4px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.bank-grip { flex: none; color: #cbd5e1; }
.canvas-panel { display: flex; flex-direction: column; gap: 10px; min-width: 0; border: none; background: transparent; box-shadow: none; }
.canvas-toolbar { display: flex; align-items: center; justify-content: space-between; gap: 16px; padding: 12px 16px; border: 1px solid var(--tp-border); border-radius: 14px; background: #fff; box-shadow: var(--tp-shadow); }
.paper-name-field { display: flex; flex: 1; align-items: center; gap: 10px; min-width: 0; }
.paper-name-field label { flex: none; color: var(--tp-muted); font-size: 12px; }
.paper-name-field .el-input { max-width: 420px; }
.paper-name-field :deep(.el-input__wrapper) { border-radius: 8px; background: #f8fafc; box-shadow: none; }
.canvas-metrics { display: flex; flex: none; align-items: center; gap: 12px; }
.score-progress { width: 170px; }
.score-progress-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; color: var(--tp-subtle); font-size: 11px; }
.score-progress-head b { color: #0f172a; font-size: 12px; font-variant-numeric: tabular-nums; }
.score-progress .progress-track { margin-top: 4px; }
.progress-track { overflow: hidden; height: 6px; border-radius: 999px; background: #eef2f7; }
.progress-track.large { height: 8px; margin-top: 6px; }
.progress-track i { display: block; height: 100%; border-radius: inherit; background: var(--el-color-primary); transition: width 0.25s ease; }
.progress-track i.is-danger { background: #ef4444; }
.is-danger { color: #dc2626 !important; }
.count-pill { padding: 4px 10px; border-radius: 999px; background: var(--el-color-primary-light-9); color: var(--el-color-primary); font-size: 12px; font-weight: 600; white-space: nowrap; }
.canvas-stage { min-height: 420px; max-height: calc(100vh - 300px); padding: 28px 24px 40px; overflow: auto; border: 1px solid #e3e9f2; border-radius: 16px; background: #eef2f8; }
.paper-sheet { width: 820px; min-height: 900px; padding: 46px 54px 60px; margin: 0 auto; border-radius: 4px; background: #fff; box-shadow: 0 2px 4px rgb(15 23 42 / 4%), 0 24px 60px -30px rgb(15 23 42 / 25%); }
.paper-header { padding-bottom: 16px; margin-bottom: 20px; border-bottom: 2px solid #0f172a; text-align: center; }
.paper-header h2 { margin: 0 0 8px; font-size: 22px; font-weight: 700; }
.paper-meta { display: flex; justify-content: center; gap: 16px; color: #475569; font-size: 12px; }
.student-line { margin-top: 14px; color: #334155; font-size: 13px; letter-spacing: 0.5px; }
.canvas-section { padding: 14px 16px; margin-bottom: 18px; border: 1px solid #e8edf5; border-radius: 12px; background: #fbfcfe; }
.section-head { display: flex; align-items: center; gap: 8px; padding-bottom: 8px; border-bottom: 1px dashed #dbe3ef; }
.section-drag-handle { display: inline-flex; color: #94a3b8; cursor: grab; }
.section-index { display: grid; flex: none; place-items: center; width: 22px; height: 22px; border-radius: 6px; background: var(--el-color-primary-light-9); color: var(--el-color-primary); font-size: 12px; font-weight: 600; }
.section-name-input { flex: 1; min-width: 140px; }
.section-name-input :deep(.el-input__wrapper) { padding: 0; background: transparent; box-shadow: none; }
.section-name-input :deep(.el-input__inner) { color: #0f172a; font-size: 15px; font-weight: 650; }
.section-controls { display: flex; flex: none; align-items: center; gap: 8px; }
.section-type-select { width: 82px; }
.control-field { display: flex; align-items: center; gap: 4px; height: 24px; padding: 0 8px; border: 1px solid #e2e8f0; border-radius: 6px; background: #fff; color: #94a3b8; font-size: 11px; }
.control-field .el-input-number { width: 44px; }
.control-field :deep(.el-input__wrapper) { padding: 0; background: transparent; box-shadow: none; }
.control-field :deep(.el-input__inner) { height: 22px; color: #334155; font-size: 12px; text-align: right; }
.section-count { color: var(--tp-subtle); font-size: 11px; white-space: nowrap; }
.section-delete { color: #f87171; }
.section-scope { display: flex; align-items: center; gap: 6px; margin: 8px 0 4px; color: #94a3b8; font-size: 11px; }
.section-scope > svg { flex: none; }
.scope-label { flex: none; }
.scope-select { width: 300px; }
.section-questions { min-height: 16px; padding-top: 2px; }
.canvas-question { display: flex; gap: 10px; padding: 10px 12px; margin-top: 8px; border: 1px solid #e8edf5; border-radius: 10px; background: #fff; transition: border-color 0.18s, box-shadow 0.18s; }
.canvas-question:hover { border-color: var(--el-color-primary-light-5); box-shadow: 0 4px 14px -8px rgb(64 158 255 / 35%); }
.question-no { display: grid; flex: none; place-items: center; width: 24px; height: 24px; border-radius: 50%; background: #f1f5f9; color: #475569; font-size: 12px; font-weight: 600; }
.question-body { flex: 1; min-width: 0; }
.question-top { display: flex; align-items: center; gap: 6px; margin-bottom: 4px; }
.question-score { color: #64748b; font-size: 11px; }
.origin-tag { color: #f59e0b; font-size: 11px; }
.question-actions { display: flex; align-items: center; gap: 2px; margin-left: auto; opacity: 0; transition: opacity 0.15s; }
.canvas-question:hover .question-actions { opacity: 1; }
.question-drag-handle { display: inline-flex; color: #94a3b8; cursor: grab; }
.question-stem { color: #1e293b; font-size: 13px; line-height: 1.7; }
.question-options { display: grid; grid-template-columns: 1fr 1fr; gap: 2px 16px; margin-top: 4px; color: #334155; font-size: 12px; line-height: 1.7; }
.option-line { display: flex; gap: 6px; }
.option-line b { color: #64748b; font-weight: 600; }
.question-points { display: flex; align-items: center; gap: 4px; margin-top: 6px; color: #94a3b8; font-size: 11px; }
.drop-hint { display: flex; align-items: center; justify-content: center; gap: 6px; min-height: 66px; margin-top: 8px; border: 1px dashed #cbd5e1; border-radius: 10px; background: #fff; color: #94a3b8; font-size: 12px; }
.empty-paper { flex-direction: column; gap: 10px; min-height: 240px; }
.add-section-btn { display: flex; align-items: center; justify-content: center; gap: 6px; width: 100%; padding: 12px; margin-top: 4px; border: 1px dashed #cbd5e1; border-radius: 10px; background: #fff; color: var(--tp-muted); font-size: 13px; cursor: pointer; transition: border-color 0.18s, color 0.18s, background 0.18s; }
.add-section-btn:hover { border-color: var(--el-color-primary); background: var(--el-color-primary-light-9); color: var(--el-color-primary); }
.drag-ghost { border: 1px dashed var(--el-color-primary); background: var(--el-color-primary-light-9); opacity: 0.7; }
.side-panel { position: sticky; top: 12px; display: flex; flex-direction: column; max-height: calc(100vh - 150px); overflow: hidden; }
.side-tabs { display: flex; flex: 1; flex-direction: column; min-height: 0; }
.side-tabs :deep(.el-tabs__header) { padding: 0 14px; margin: 0; border-bottom: 1px solid #eef2f7; }
.side-tabs :deep(.el-tabs__nav-wrap::after) { display: none; }
.side-tabs :deep(.el-tabs__item) { height: 46px; padding: 0 10px; font-size: 13px; }
.side-tabs :deep(.el-tabs__content) { flex: 1; min-height: 0; overflow: hidden; }
.side-tabs :deep(.el-tab-pane) { height: 100%; overflow-y: auto; }
.tab-label { display: inline-flex; align-items: center; gap: 6px; }
.tab-body { display: flex; flex-direction: column; gap: 12px; padding: 14px 16px 18px; }
.field-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; color: #475569; font-size: 12px; font-weight: 500; }
.plan-actions { display: flex; flex-wrap: wrap; gap: 8px; }
.plan-actions .el-button { flex: 1; margin-left: 0; }
.file-hint { display: flex; align-items: center; gap: 6px; margin: 0; color: #94a3b8; font-size: 11px; }
.result-block { padding-top: 12px; border-top: 1px solid #eef2f7; }
.result-title { display: flex; align-items: center; justify-content: space-between; gap: 8px; margin-bottom: 8px; color: #475569; font-size: 12px; font-weight: 600; }
.result-title em { color: #94a3b8; font-style: normal; font-weight: 400; }
.tag-list { display: flex; flex-wrap: wrap; gap: 6px; }
.empty-tip { margin: 0; color: #94a3b8; font-size: 11px; line-height: 1.6; }
.summary-grid { display: grid; grid-template-columns: repeat(3, 1fr); gap: 8px; }
.summary-item { padding: 10px 12px; border-radius: 10px; background: #f8fafc; }
.summary-item span { display: block; color: #94a3b8; font-size: 11px; }
.summary-item b { display: block; margin-top: 2px; font-size: 18px; font-variant-numeric: tabular-nums; }
.score-block { padding: 12px; border: 1px solid #eef2f7; border-radius: 10px; }
.score-block-head { display: flex; align-items: center; justify-content: space-between; color: #475569; font-size: 12px; }
.score-block-head b { font-variant-numeric: tabular-nums; }
.difficulty-block { display: flex; flex-direction: column; gap: 8px; }
.difficulty-row { display: grid; grid-template-columns: 40px 1fr 24px; align-items: center; gap: 8px; color: #64748b; font-size: 11px; }
.difficulty-row b { text-align: right; font-variant-numeric: tabular-nums; }
.difficulty-name { display: flex; align-items: center; white-space: nowrap; }
.blueprint-actions { display: flex; gap: 8px; }
.blueprint-actions .el-button { flex: 1; margin-left: 0; }
.side-footer { padding-top: 12px; margin-top: auto; border-top: 1px solid #eef2f7; }
.side-footer .el-button { width: 100%; }
.hint { margin: 8px 0 0; color: #94a3b8; font-size: 11px; line-height: 1.5; text-align: center; }
.mt-2 { margin-top: 8px; }
.preview-dialog-title { display: flex; align-items: center; gap: 8px; color: #0f172a; font-size: 16px; font-weight: 650; }
.preview-dialog-title > svg { color: var(--el-color-primary); }
.preview-dialog-title .hint { margin: 0; font-size: 12px; font-weight: 400; }
.preview-body { max-height: 74vh; padding: 20px 24px; overflow: auto; border-radius: 12px; background: #eef2f8; }
.preview-sheet { max-width: 760px; padding: 48px 56px 60px; margin: 0 auto; border-radius: 4px; background: #fff; box-shadow: 0 2px 4px rgb(15 23 42 / 4%), 0 20px 50px -30px rgb(15 23 42 / 25%); color: #0f172a; }
.preview-head { padding-bottom: 16px; margin-bottom: 20px; border-bottom: 2px solid #0f172a; text-align: center; }
.preview-head h1 { margin: 0 0 8px; font-size: 24px; font-weight: 700; }
.preview-meta { display: flex; flex-wrap: wrap; justify-content: center; gap: 6px 18px; color: #475569; font-size: 12px; }
.preview-student { margin-top: 14px; color: #334155; font-size: 13px; letter-spacing: 0.5px; }
.preview-section { margin-bottom: 22px; }
.preview-section-title { margin: 0 0 10px; font-size: 15px; font-weight: 700; }
.preview-section-title em { color: #64748b; font-size: 12px; font-style: normal; font-weight: 400; }
.preview-question { margin-bottom: 16px; break-inside: avoid; }
.preview-stem { color: #1e293b; font-size: 13px; line-height: 1.8; }
.preview-stem b { margin-right: 4px; }
.preview-score { color: #64748b; font-style: normal; }
.preview-options { display: grid; grid-template-columns: 1fr 1fr; gap: 0 20px; margin: 4px 0 0 18px; color: #334155; font-size: 12.5px; line-height: 1.8; }
.preview-answer { padding: 8px 10px; margin: 8px 0 0 18px; border-radius: 8px; background: #f0fdf4; color: #166534; font-size: 12px; line-height: 1.7; }
.preview-footer { display: flex; align-items: center; justify-content: space-between; gap: 12px; }
.preview-footer-right { display: flex; gap: 8px; }
@media (max-width: 1440px) {
  .builder { --bank-w: 290px; --side-w: 330px; }
  .paper-sheet { width: 760px; padding: 36px 42px 50px; }
  .section-controls { gap: 6px; }
  .section-count { display: none; }
}
@media (max-width: 1200px) {
  .builder { --bank-w: 260px; grid-template-columns: var(--bank-w) minmax(0, 1fr); }
  .side-panel { position: static; grid-column: 1 / -1; max-height: none; }
  .side-tabs :deep(.el-tab-pane) { max-height: 560px; }
  .paper-sheet { width: 100%; }
  .metric-difficulty { display: none; }
  .side-panel.is-collapsed .panel-rail { flex-direction: row; justify-content: center; gap: 8px; min-height: 48px; padding: 10px 0; }
  .side-panel.is-collapsed .panel-rail span { letter-spacing: 1px; writing-mode: horizontal-tb; }
}
@media (max-width: 860px) {
  .builder { grid-template-columns: 1fr; }
  .bank-panel { position: static; max-height: 420px; }
  .panel-rail { flex-direction: row; justify-content: center; gap: 8px; min-height: 48px; padding: 10px 0; }
  .panel-rail span { letter-spacing: 1px; writing-mode: horizontal-tb; }
  .canvas-stage { max-height: none; }
  .page-header { flex-direction: column; align-items: flex-start; }
  .header-actions { width: 100%; flex-wrap: wrap; }
  .exam-banner { flex-direction: column; align-items: flex-start; }
  .paper-sheet { padding: 24px 20px; }
  .section-head { flex-wrap: wrap; }
  .section-controls { flex-wrap: wrap; width: 100%; }
  .question-options { grid-template-columns: 1fr; }
  .preview-body { padding: 12px; }
  .preview-sheet { padding: 28px 22px 36px; }
  .preview-options { grid-template-columns: 1fr; }
  .preview-footer { flex-wrap: wrap; }
}
@media print {
  :global(body) { background: #fff; }
  .teaching-plan-page { padding: 0; background: #fff; }
  .page-header, .exam-banner, .bank-panel, .side-panel, .canvas-toolbar, .drop-hint, .section-scope,
  .section-drag-handle, .question-drag-handle, .section-index, .section-delete, .question-actions,
  .type-pill, .difficulty-pill, .origin-tag, .preview-dialog, .add-section-btn { display: none !important; }
  .builder { display: block; }
  .canvas-stage { max-height: none; padding: 0; overflow: visible; border: none; background: #fff; }
  .paper-sheet { width: auto; min-height: 0; padding: 0; box-shadow: none; }
  .canvas-section { padding: 0; margin-bottom: 16px; border: none; background: #fff; }
  .canvas-question { padding: 6px 0; border: none; break-inside: avoid; page-break-inside: avoid; }
  .section-head { break-after: avoid; page-break-after: avoid; }
  .paper-sheet :deep(.el-button), .paper-sheet :deep(.el-select), .paper-sheet :deep(.el-input-number) { display: none !important; }
  .paper-sheet :deep(.el-input__wrapper) { padding: 0 !important; background: transparent !important; box-shadow: none !important; }
  .paper-sheet :deep(.el-input__inner) { color: #000 !important; }
}
</style>
