<script setup lang="ts">
import type { EducationApi } from '#/api/education';
import type { ScanDraft, ScanTask } from '#/api/education/scan-task';
import type { ScanGradingSelection } from './grading-readiness';

import { computed, ref, watch } from 'vue';
import { useAccess } from '@vben/access';
import { IconifyIcon } from '@vben/icons';
import {
  ElAlert,
  ElButton,
  ElCard,
  ElCheckbox,
  ElInput,
  ElInputNumber,
  ElMessage,
  ElMessageBox,
  ElOption,
  ElSelect,
  ElTag,
} from 'element-plus';
import {
  getExamPaper,
  getExamQuestionRecords,
  getExamScoreStudents,
} from '#/api/education';
import { getScanTask, submitScanTask } from '#/api/education/scan-task';
import { buildReviewedScore } from './review';
import QuestionSnapshotDetail from '../exam/modules/question-snapshot-detail.vue';
import { questionSnapshotMeta } from '../exam/question-snapshot';

const props = defineProps<{
  examId?: number;
  analyzing: boolean;
  task?: ScanTask;
  draft: ScanDraft;
  restoreVersion: number;
  persistDraft: (draft: ScanDraft) => Promise<ScanTask>;
}>();
const emit = defineEmits<{
  busy: [value: boolean];
  'draft-change': [value: ScanDraft];
  'grading-selection-change': [value: ScanGradingSelection | undefined];
  'task-saved': [value: ScanTask];
}>();
const { hasAccessByCodes } = useAccess();
const allowed = computed(() => hasAccessByCodes(['edu:exam:score:query']));
const writable = computed(() =>
  hasAccessByCodes(['edu:exam:score:create', 'edu:exam:score:update']),
);
const students = ref<EducationApi.Student[]>([]);
const paper = ref<EducationApi.ExamPaper | null>(null);
const studentId = ref<number>();
const questionId = ref<number>();
const score = ref<number>();
const studentAnswer = ref('');
const remark = ref('');
const confirmed = ref(false);
const loading = ref(false);
const saving = ref(false);
const error = ref('');
const receipt = ref('');
let generation = 0;
let hydrating = false;
const submitted = computed(() => props.task?.state === 'SUBMITTED');
const question = computed(() =>
  paper.value?.questions.find((item) => item.id === questionId.value),
);
const questionCorrupt = computed(() => question.value?.snapshotStatus === 'CORRUPT');
watch([question, loading, error], ([selected, pending, loadError]) => {
  emit('grading-selection-change', selected && !pending && !loadError
    ? { id: selected.id, snapshotStatus: selected.snapshotStatus }
    : undefined);
}, { immediate: true });
const locked = computed(
  () => saving.value || props.analyzing || loading.value || submitted.value,
);

function selection(): ScanDraft {
  return {
    studentId: studentId.value,
    paperQuestionId: questionId.value,
    score: score.value ?? undefined,
    studentAnswer: studentAnswer.value,
    remark: remark.value,
  };
}

function hydrate(draft: ScanDraft) {
  hydrating = true;
  studentId.value = draft.studentId ?? undefined;
  questionId.value = draft.paperQuestionId ?? undefined;
  score.value = draft.score ?? undefined;
  studentAnswer.value = draft.studentAnswer ?? '';
  remark.value = draft.remark ?? '';
  confirmed.value = false;
  hydrating = false;
}

watch(
  [studentId, questionId],
  () => {
    if (hydrating) return;
    score.value = undefined;
    studentAnswer.value = '';
    remark.value = '';
    receipt.value = '';
  },
  { flush: 'sync' },
);
watch(
  [studentId, questionId, score, studentAnswer, remark],
  () => {
    if (!hydrating) emit('draft-change', selection());
  },
  { flush: 'sync' },
);
watch(
  [studentId, questionId, score, studentAnswer, remark, () => props.analyzing],
  () => {
    confirmed.value = false;
  },
);

async function load() {
  const current = ++generation;
  const examId = props.examId;
  students.value = [];
  paper.value = null;
  hydrate(props.draft);
  error.value = '';
  receipt.value = '';
  loading.value = false;
  if (!examId || !allowed.value) return;
  loading.value = true;
  try {
    const [examPaper, examStudents] = await Promise.all([
      getExamPaper(examId),
      getExamScoreStudents(examId),
    ]);
    if (current !== generation) return;
    paper.value = examPaper;
    students.value = examStudents;
  } catch (cause) {
    if (current === generation)
      error.value =
        cause instanceof Error ? cause.message : '试卷或学生加载失败';
  } finally {
    if (current === generation) loading.value = false;
  }
}
watch([() => props.examId, () => props.restoreVersion, allowed], load, {
  immediate: true,
});

async function save() {
  if (
    locked.value ||
    questionCorrupt.value ||
    !confirmed.value ||
    !writable.value ||
    !props.examId ||
    !paper.value
  )
    return;
  saving.value = true;
  emit('busy', true);
  try {
    const payload = buildReviewedScore({
      examId: props.examId,
      studentId: studentId.value,
      students: students.value,
      paper: paper.value,
      paperQuestionId: questionId.value,
      score: score.value,
      studentAnswer: studentAnswer.value,
      remark: remark.value,
    });
    const previous = (
      await getExamQuestionRecords(
        payload.examId,
        payload.students[0]!.studentId,
      )
    ).find((item) => item.paperQuestionId === questionId.value);
    const student = students.value.find((item) => item.id === studentId.value)!;
    await ElMessageBox.confirm(
      `学生：${student.name}（${student.studentNo}），题号：${question.value!.questionNo}，审核得分：${score.value}/${question.value!.score}。` +
        (previous ? `该题已有 ${previous.score} 分，本次会覆盖原记录。` : '') +
        (questionSnapshotMeta(question.value!).status !== 'CAPTURED' ? '本题未保留可验证的历史快照，请确保依据原卷人工核对，不能把当前题库内容视为考试原始版本。' : '') +
        '提交后会重新汇总已录入题目的成绩和排名，并同步学生错题；未录入题目不会被删除。',
      '确认写入正式考试记录',
      {
        type: 'warning',
        confirmButtonText: '确认提交',
        cancelButtonText: '继续审核',
      },
    );
    const saved = await props.persistDraft(selection());
    let committed: ScanTask;
    try {
      committed = await submitScanTask(
        saved,
        previous?.id ?? 0,
        previous?.recordRevision ?? 0,
      );
    } catch (cause) {
      // 网络响应可能丢失。只查询回执，不自动重发写请求。
      const latest = await getScanTask(saved.id).catch(() => undefined);
      if (latest?.state !== 'SUBMITTED') throw cause;
      committed = latest;
    }
    emit('task-saved', committed);
    receipt.value = `已保存 ${student.name} 第 ${question.value!.questionNo} 题；成绩和错题已同步。`;
    confirmed.value = false;
    ElMessage.success('审核成绩已保存');
  } catch (cause) {
    if (cause !== 'cancel' && cause !== 'close')
      ElMessage.error(
        cause instanceof Error ? cause.message : '保存失败，请核对权限后重试',
      );
  } finally {
    saving.value = false;
    emit('busy', false);
  }
}
</script>

<template>
  <ElCard shadow="never" class="panel review-panel">
    <template #header>
      <div class="review-header">
        <div class="panel-title">
          <span class="panel-icon">
            <IconifyIcon icon="lucide:user-check" />
          </span>
          <span>教师审核 · 写入考试与学生错题</span>
        </div>
        <ElTag
          :type="submitted ? 'success' : 'warning'"
          effect="plain"
          round
          >{{ submitted ? '已提交' : '待人工确认' }}</ElTag
        >
      </div>
    </template>
    <ElAlert
      class="review-alert"
      title="AI 建议不会自动成为正式成绩。请核对原卷、学生、题号和得分；只有经校验的试卷快照可作为已固定的历史依据，未留存时需人工核对原卷。"
      type="warning"
      :closable="false"
    />
    <ElAlert
      v-if="submitted"
      class="review-alert"
      title="该扫描任务已提交，以下为只读审核回执。需要重新批改时，请新建任务并再次确认。"
      type="success"
      :closable="false"
    />
    <div v-if="!examId" class="review-empty">
      <IconifyIcon icon="lucide:mouse-pointer-click" />
      <strong>请先选择考试</strong>
      <span>选择考试后会自动加载授权学生与正式试卷题目。</span>
    </div>
    <div v-else-if="!allowed" class="review-empty">
      <IconifyIcon icon="lucide:shield-off" />
      <strong>没有成绩查询权限</strong>
      <span>请联系管理员开通成绩查询权限后再进行审核。</span>
    </div>
    <div v-else v-loading="loading" class="review-form">
      <div v-if="error" class="review-error">
        <ElAlert :title="error" type="error" :closable="false" />
        <ElButton @click="load">重新加载</ElButton>
      </div>
      <div v-else-if="!loading && !paper" class="review-empty">
        <IconifyIcon icon="lucide:file-warning" />
        <strong>该考试尚未配置试卷</strong>
        <span>请先在考试管理配置审核通过的题目和分值，再录入扫描成绩。</span>
      </div>
      <template v-else-if="paper">
        <div class="review-grid">
          <div class="review-field">
            <label>学生 <span>仅显示本考试授权范围</span></label>
            <ElSelect
              v-model="studentId"
              filterable
              clearable
              :disabled="locked"
              placeholder="选择学生"
            >
              <ElOption
                v-for="student in students"
                :key="student.id"
                :value="student.id!"
                :label="`${student.name} · ${student.studentNo}`"
              />
            </ElSelect>
          </div>
          <div class="review-field">
            <label>正式试卷题目</label>
            <ElSelect
              v-model="questionId"
              filterable
              clearable
              :disabled="locked"
              placeholder="选择本次识别对应的题号"
            >
              <ElOption
                v-for="item in paper.questions"
                :key="item.id"
                :value="item.id!"
                :label="`第 ${item.questionNo} 题 · ${item.score} 分`"
              />
            </ElSelect>
          </div>
        </div>
        <div v-if="question" class="question-preview">
          <QuestionSnapshotDetail :question="question" />
        </div>
        <div class="review-field">
          <label>核对后的学生作答</label>
          <ElInput
            v-model="studentAnswer"
            type="textarea"
            :rows="4"
            :disabled="locked"
            placeholder="根据原卷填写；空白作答请保留为空"
          />
        </div>
        <div class="review-grid">
          <div class="review-field">
            <label
              >审核得分
              <span>该题满分 {{ question?.score ?? '—' }}</span></label
            >
            <ElInputNumber
              v-model="score"
              :min="0"
              :max="Number(question?.score || 0)"
              :precision="2"
              :disabled="locked || !question || questionCorrupt"
              style="width: 100%"
            />
          </div>
          <div class="review-field">
            <label>教师评语</label>
            <ElInput
              v-model="remark"
              type="textarea"
              :rows="3"
              :maxlength="500"
              show-word-limit
              :disabled="locked"
            />
          </div>
        </div>
        <div class="confirm-row">
          <ElCheckbox v-model="confirmed" :disabled="locked || questionCorrupt"
            >已人工核对学生、原卷、题号和得分</ElCheckbox
          >
        </div>
        <ElButton
          v-if="writable"
          class="submit-button"
          type="primary"
          :loading="saving"
          :disabled="
            locked ||
            questionCorrupt ||
            !confirmed ||
            !studentId ||
            !questionId ||
            score === undefined
          "
          @click="save"
          ><IconifyIcon icon="lucide:badge-check" class="mr-1" />确认成绩并同步错题</ElButton
        >
        <ElAlert
          v-if="receipt"
          :title="receipt"
          type="success"
          :closable="false"
        />
      </template>
    </div>
  </ElCard>
</template>

<style scoped>
.panel {
  overflow: hidden;
  border: 1px solid rgb(15 23 42 / 7%);
  border-radius: 18px;
  background: #fff;
  box-shadow: 0 20px 44px -36px rgb(15 23 42 / 55%);
}
.panel :deep(.el-card__header) {
  padding: 14px 18px;
  border-bottom: 1px solid #eef1f7;
  background: linear-gradient(180deg, #fbfcff, #fff);
}
.panel :deep(.el-card__body) {
  padding: 18px;
}
.review-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}
.review-header .panel-title {
  flex: 0 0 auto;
  white-space: nowrap;
}
.review-header :deep(.el-tag) {
  flex: 0 0 auto;
}
.panel-title {
  display: flex;
  align-items: center;
  gap: 9px;
  color: #0f172a;
  font-size: 13.5px;
  font-weight: 650;
  letter-spacing: 0.01em;
}
.panel-icon {
  display: grid;
  width: 28px;
  height: 28px;
  flex: none;
  place-items: center;
  border-radius: 9px;
  color: #3448d8;
  background: linear-gradient(
    135deg,
    rgb(77 107 254 / 14%),
    rgb(122 77 255 / 12%)
  );
}
.panel-icon svg {
  width: 15px;
  height: 15px;
}
.review-alert {
  margin-bottom: 12px;
  border-radius: 12px;
}
.review-form {
  display: flex;
  flex-direction: column;
  gap: 14px;
  margin-top: 4px;
}
.review-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}
.review-field {
  display: flex;
  min-width: 0;
  flex-direction: column;
  gap: 6px;
}
.review-field label {
  display: flex;
  align-items: baseline;
  gap: 6px;
  color: #334155;
  font-size: 12px;
  font-weight: 600;
}
.review-field label span {
  color: #94a3b8;
  font-size: 11px;
  font-weight: 400;
}
.review-field :deep(.el-select) {
  width: 100%;
}
.review-field :deep(.el-select__wrapper),
.review-field :deep(.el-input__wrapper),
.review-field :deep(.el-textarea__inner) {
  border-radius: 10px;
}
.question-preview {
  overflow: auto;
  max-height: 260px;
  padding: 13px 15px;
  border: 1px solid #eef1f7;
  border-radius: 12px;
  background: #f8fafc;
  font-size: 13px;
  line-height: 1.7;
  overflow-wrap: anywhere;
  white-space: pre-wrap;
}
.confirm-row {
  padding: 10px 12px;
  border: 1px dashed #e2e8f0;
  border-radius: 10px;
  background: #fbfcff;
}
.confirm-row :deep(.el-checkbox__label) {
  color: #475569;
  font-size: 12px;
}
.submit-button {
  height: 40px;
  border: 0;
  border-radius: 11px;
  background: linear-gradient(135deg, #4d6bfe, #7a4dff);
  box-shadow: 0 12px 24px -16px rgb(77 107 254 / 70%);
}
.review-empty {
  display: flex;
  min-height: 220px;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 7px;
  padding: 28px;
  text-align: center;
  color: #64748b;
}
.review-empty svg {
  width: 30px;
  height: 30px;
  margin-bottom: 3px;
  color: #94a3b8;
}
.review-empty strong {
  color: #334155;
  font-size: 14px;
}
.review-empty span {
  max-width: 320px;
  font-size: 12px;
  line-height: 1.65;
}
.review-error {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 10px;
}
@media (max-width: 900px) {
  .review-grid {
    grid-template-columns: 1fr;
  }
}
</style>
