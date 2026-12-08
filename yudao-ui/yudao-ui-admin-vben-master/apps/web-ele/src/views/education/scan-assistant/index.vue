<script setup lang="ts">
import type { EducationAgentApi } from '#/api/ai/education-agent';
import type { EducationApi } from '#/api/education';
import type { ScanDraft, ScanFile, ScanTask } from '#/api/education/scan-task';
import type {
  DesktopScanFile,
  DesktopScannerDevice,
  DesktopScanSource,
  DesktopSerialPort,
} from '#/desktop';
import type { ScanGradingSelection } from './grading-readiness';

import {
  computed,
  nextTick,
  onBeforeUnmount,
  onMounted,
  reactive,
  ref,
  watch,
} from 'vue';
import { onBeforeRouteLeave, useRoute, useRouter } from 'vue-router';

import { Page } from '@vben/common-ui';
import { useAccess } from '@vben/access';
import { IconifyIcon } from '@vben/icons';
import { downloadFileFromBlobPart } from '@vben/utils';

import {
  ElAlert,
  ElButton,
  ElCard,
  ElDialog,
  ElForm,
  ElFormItem,
  ElInput,
  ElInputNumber,
  ElMessage,
  ElMessageBox,
  ElOption,
  ElSelect,
  ElTag,
} from 'element-plus';

import {
  getEducationAgentCapabilities,
  sendEducationAgentStream,
  stopEducationAgentStream,
  uploadEducationAgentAttachment,
} from '#/api/ai/education-agent';
import { newEducationAgentRequestId } from '../agent/stream-state';
import { createKnowledge as createKnowledgeDocument } from '#/api/ai/knowledge/document';
import { getSimpleKnowledgeList } from '#/api/ai/knowledge/knowledge';
import {
  getExamPage,
  getKnowledgePointList,
  getQuestionBankPage,
  saveQuestion,
} from '#/api/education';
import {
  createScanTask,
  downloadScanFile,
  getRecentScanTasks,
  getScanTask,
  saveScanDraft,
  uploadScanFile,
} from '#/api/education/scan-task';
import { getDesktopBridge, isDesktopClient } from '#/desktop';
import GradingReview from './grading-review.vue';
import { scanGradingBlockReason, scanGradingSelectionChanged } from './grading-readiness';
import { createScanTypewriter, scanDraftChanged } from './review';

defineOptions({ name: 'EducationScanAssistant' });

type SerialPortLike = {
  close(): Promise<void>;
  open(options: { baudRate: number }): Promise<void>;
  readable?: ReadableStream<Uint8Array>;
};

const route = useRoute();
const router = useRouter();
const { hasAccessByCodes } = useAccess();
const exams = ref<EducationApi.Exam[]>([]);
const banks = ref<EducationApi.QuestionBank[]>([]);
const knowledgeBases = ref<Array<{ id: number; name: string }>>([]);
const knowledgePoints = ref<EducationApi.KnowledgePoint[]>([]);
const selectedExamId = ref<number>();
const selectedBankId = ref<number>();
const selectedKnowledgeBaseId = ref<number>();
const selectedKnowledgePointId = ref<number>();
const scanText = ref('');
const scanHistory = ref<Array<{ content: string; time: string }>>([]);
const task = ref<ScanTask>();
const recentTasks = ref<ScanTask[]>([]);
const attachments = computed(() => task.value?.files ?? []);
const reviewDraft = ref<ScanDraft>({});
const gradingSelection = ref<ScanGradingSelection>();
const restoreVersion = ref(0);
const savingTask = ref(false);
const submitted = computed(() => task.value?.state === 'SUBMITTED');
let taskRequestKey = crypto.randomUUID();
let restoring = false;
const answer = ref('');
const summary = ref('');
const loading = ref(false);
const summaryLoading = ref(false);
const savingQuestion = ref(false);
const savingSummary = ref(false);
const loadingOptions = ref(true);
const scannerStatus = ref<'connected' | 'connecting' | 'idle'>('idle');
const scannerMessage = ref('未连接扫描仪');
const serialPort = ref<SerialPortLike>();
const serialReader = ref<ReadableStreamDefaultReader<Uint8Array>>();
const uploadInput = ref<HTMLInputElement>();
const scannerDialogVisible = ref(false);
const scannerDevices = ref<DesktopScannerDevice[]>([]);
const scannerDeviceId = ref<string>();
const scannerSource = ref<DesktopScanSource>('auto');
const scannerDpi = ref(300);
const scannerLoading = ref(false);
const desktopScanning = ref(false);
const serialDialogVisible = ref(false);
const serialDevices = ref<DesktopSerialPort[]>([]);
const serialDevicePath = ref<string>();
const serialDeviceLoading = ref(false);
const capabilities = ref<EducationAgentApi.Capability>();
const savingGrade = ref(false);
const uploading = ref(false);
const analysisComplete = ref(false);
const summaryComplete = ref(false);
const questionDialog = ref(false);
const questionReview = reactive({
  stem: '',
  answer: '',
  analysis: '',
  questionType: 7,
  defaultScore: 10,
});
const busy = computed(
  () =>
    uploading.value ||
    loading.value ||
    summaryLoading.value ||
    savingGrade.value ||
    savingQuestion.value ||
    savingSummary.value ||
    savingTask.value ||
    scannerLoading.value ||
    desktopScanning.value,
);
let stopActiveStream: (() => void) | undefined;
let knowledgeRequest = 0;

const serialAvailable = computed(
  () => typeof navigator !== 'undefined' && !!(navigator as any).serial,
);
const desktopScannerSupported = computed(
  () => isDesktopClient && Boolean(getDesktopBridge()?.listScannerDevices),
);
const gradingBlockReason = computed(() => scanGradingBlockReason(
  reviewDraft.value.paperQuestionId ?? undefined, gradingSelection.value,
));
const canAnalyze = computed(() => !gradingBlockReason.value && (
  scanText.value.trim().length > 0 || attachments.value.length > 0
));
const selectedExam = computed(() =>
  exams.value.find((item) => item.id === selectedExamId.value),
);
const selectedBank = computed(() =>
  banks.value.find((item) => item.id === selectedBankId.value),
);
const selectedKnowledgeBase = computed(() =>
  knowledgeBases.value.find(
    (item) => item.id === selectedKnowledgeBaseId.value,
  ),
);
const eligibleBanks = computed(() =>
  banks.value.filter(
    (bank) =>
      bank.editable &&
      (!selectedExam.value ||
        (bank.subjectId === selectedExam.value.subjectId &&
          bank.gradeId === selectedExam.value.gradeId)),
  ),
);

watch(selectedExamId, () => {
  if (restoring) {
    void loadKnowledgePoints();
    return;
  }
  analysisComplete.value = false;
  summaryComplete.value = false;
  answer.value = '';
  summary.value = '';
  selectedBankId.value = undefined;
  task.value = undefined;
  taskRequestKey = crypto.randomUUID();
  reviewDraft.value = {};
  void loadKnowledgePoints();
});
watch(
  [scanText, () => attachments.value.map((item) => item.id).join(',')],
  () => {
    analysisComplete.value = false;
    summaryComplete.value = false;
  },
);

function currentDraft(selection: ScanDraft = reviewDraft.value): ScanDraft {
  return {
    ...selection,
    inputText: scanText.value,
    aiAnswer: answer.value,
    summary: summary.value,
  };
}
function changeReviewDraft(next: ScanDraft) {
  if (scanGradingSelectionChanged(reviewDraft.value, next)) {
    analysisComplete.value = false;
    summaryComplete.value = false;
    answer.value = '';
    summary.value = '';
  }
  reviewDraft.value = next;
}
const dirty = computed(
  () => !submitted.value && scanDraftChanged(currentDraft(), task.value?.draft),
);

function rememberTask(value: ScanTask) {
  task.value = value;
  recentTasks.value = [
    value,
    ...recentTasks.value.filter((item) => item.id !== value.id),
  ].slice(0, 50);
}
async function ensureTask(): Promise<ScanTask> {
  if (!selectedExamId.value)
    throw new Error('请先选择关联考试，再保存任务或上传原卷');
  if (!task.value)
    rememberTask(await createScanTask(selectedExamId.value, taskRequestKey));
  if (task.value!.examId !== selectedExamId.value)
    throw new Error('任务与当前考试不一致，请重新加载');
  return task.value!;
}
async function persistDraft(
  selection: ScanDraft = reviewDraft.value,
): Promise<ScanTask> {
  savingTask.value = true;
  try {
    const value = await ensureTask();
    const saved = await saveScanDraft(value, currentDraft(selection));
    reviewDraft.value = { ...selection };
    rememberTask(saved);
    return saved;
  } finally {
    savingTask.value = false;
  }
}
async function saveDraftButton() {
  if (busy.value || submitted.value) return;
  try {
    await persistDraft();
    ElMessage.success('草稿已保存，可从历史任务继续');
  } catch (error) {
    ElMessage.error(
      error instanceof Error
        ? error.message
        : '草稿保存未确认，请保留内容并重新加载任务核对版本后再操作',
    );
  }
}
async function confirmDiscard() {
  if (!dirty.value) return true;
  try {
    await ElMessageBox.confirm(
      '当前有未保存内容，离开或切换任务将丢失这些修改。已上传原卷仍保留在任务中。',
      '确认离开',
      { type: 'warning' },
    );
    return true;
  } catch {
    return false;
  }
}
async function restoreTask(id: number) {
  if (busy.value || !(await confirmDiscard())) return;
  savingTask.value = true;
  try {
    const value = await getScanTask(id);
    restoring = true;
    selectedExamId.value = value.examId;
    await nextTick();
    rememberTask(value);
    scanText.value = value.draft.inputText || '';
    answer.value = value.draft.aiAnswer || '';
    summary.value = value.draft.summary || '';
    reviewDraft.value = value.draft;
    restoreVersion.value++;
    selectedBankId.value = undefined;
    await nextTick();
    // 草稿中的 AI 文本是待核对资料，不视为未经校验的正式答案。
    analysisComplete.value = false;
    summaryComplete.value = false;
    ElMessage.info('已恢复任务。历史 AI 文本仅作参考，写入成绩仍须人工确认。');
  } catch (error) {
    ElMessage.error(
      error instanceof Error ? error.message : '恢复失败，权限可能已变化',
    );
  } finally {
    restoring = false;
    savingTask.value = false;
  }
}
async function newTask() {
  if (busy.value || !(await confirmDiscard())) return;
  task.value = undefined;
  reviewDraft.value = {};
  taskRequestKey = crypto.randomUUID();
  restoreVersion.value++;
  scanText.value = '';
  answer.value = '';
  summary.value = '';
  analysisComplete.value = false;
  summaryComplete.value = false;
}
async function downloadOriginal(file: ScanFile) {
  if (!task.value) return;
  try {
    downloadFileFromBlobPart({
      fileName: file.name,
      source: await downloadScanFile(task.value.id, file.id),
    });
  } catch (error) {
    ElMessage.error(
      error instanceof Error ? error.message : '原卷读取失败或无权访问',
    );
  }
}
function beforeUnload(event: BeforeUnloadEvent) {
  if (dirty.value || busy.value) {
    event.preventDefault();
    event.returnValue = '';
  }
}
onBeforeRouteLeave(async () => !busy.value && (await confirmDiscard()));

function formatTime() {
  return new Date().toLocaleTimeString('zh-CN', { hour12: false });
}

async function loadOptions() {
  loadingOptions.value = true;
  try {
    const [examPage, bankPage, knowledge, agentCapabilities] =
      await Promise.all([
        // status is publication state, not enabled/disabled; published exams also need review.
        getExamPage({ pageNo: 1, pageSize: 100 }),
        hasAccessByCodes(['edu:analysis:question-bank:query'])
          ? getQuestionBankPage({ pageNo: 1, pageSize: 100, status: 0 })
          : Promise.resolve({ list: [] }),
        hasAccessByCodes(['ai:knowledge:query'])
          ? getSimpleKnowledgeList()
          : Promise.resolve([]),
        getEducationAgentCapabilities().catch(() => undefined),
      ]);
    exams.value = examPage.list || [];
    banks.value = bankPage.list || [];
    knowledgeBases.value = knowledge || [];
    capabilities.value = agentCapabilities;
    const examId = Number(route.query.examId);
    if (
      Number.isFinite(examId) &&
      examId > 0 &&
      exams.value.some((item) => item.id === examId)
    ) {
      selectedExamId.value = examId;
    }
  } catch (error) {
    ElMessage.error(
      error instanceof Error ? error.message : '考试、题库或知识库加载失败',
    );
  } finally {
    loadingOptions.value = false;
  }
}

async function loadKnowledgePoints() {
  const request = ++knowledgeRequest;
  const exam = selectedExam.value;
  knowledgePoints.value = [];
  selectedKnowledgePointId.value = undefined;
  if (!exam?.gradeId || !exam.subjectId) return;
  try {
    const points = await getKnowledgePointList({
      gradeId: exam.gradeId,
      subjectId: exam.subjectId,
      status: 0,
    });
    if (request === knowledgeRequest) knowledgePoints.value = points;
  } catch {
    ElMessage.warning('知识点加载失败，保存题目前请手动检查知识点配置');
  }
}

async function connectScanner(devicePath?: string) {
  if (!serialAvailable.value) {
    ElMessage.info(
      '当前浏览器不支持 Web Serial，请使用 Chrome/Edge，或上传扫描文件',
    );
    return;
  }
  scannerStatus.value = 'connecting';
  try {
    const port = await (navigator as any).serial.requestPort();
    await port.open({ baudRate: 9600 });
    serialPort.value = port;
    scannerStatus.value = 'connected';
    scannerMessage.value = devicePath
      ? `串口已连接：${devicePath}`
      : '扫描仪已连接，放入试题后等待内容进入输入框';
    void readScanner(port);
  } catch (error) {
    scannerStatus.value = 'idle';
    scannerMessage.value = '未连接扫描仪';
    if ((error as Error)?.name === 'NotFoundError') {
      scannerMessage.value = '未找到可用串口';
      ElMessage.warning('未找到可用串口，请检查设备连接和驱动');
    } else {
      ElMessage.error('扫描仪连接失败，请检查设备和串口权限');
    }
  }
}

async function readScanner(port: SerialPortLike) {
  if (!port.readable) return;
  const reader = port.readable.getReader();
  serialReader.value = reader;
  const decoder = new TextDecoder();
  let buffer = '';
  try {
    while (scannerStatus.value === 'connected') {
      const { value, done } = await reader.read();
      if (done) break;
      buffer += decoder.decode(value, { stream: true });
      const lines = buffer.split(/\r?\n/);
      buffer = lines.pop() || '';
      lines
        .map((line) => line.trim())
        .filter(Boolean)
        .forEach(acceptScan);
    }
  } catch {
    if (scannerStatus.value === 'connected')
      ElMessage.warning('扫描仪连接已断开');
  } finally {
    reader.releaseLock();
    serialReader.value = undefined;
    scannerStatus.value = 'idle';
    scannerMessage.value = '串口连接已结束';
    await port.close().catch(() => undefined);
    if (serialPort.value === port) serialPort.value = undefined;
  }
}

function acceptScan(value: string) {
  if (busy.value || submitted.value) return;
  const normalized = value.trim();
  if (!normalized) return;
  scanText.value = scanText.value
    ? `${scanText.value}\n${normalized}`
    : normalized;
  scanHistory.value.unshift({ content: normalized, time: formatTime() });
  scannerMessage.value = `已接收扫描内容（${normalized.length} 字）`;
}

async function disconnectScanner() {
  scannerStatus.value = 'idle';
  try {
    await serialReader.value?.cancel();
    await serialPort.value?.close();
  } catch {
    // 设备已断开时关闭可能会抛错，不影响页面状态。
  }
  serialReader.value = undefined;
  serialPort.value = undefined;
  scannerMessage.value = '未连接扫描仪';
}

async function loadSerialDevices(): Promise<boolean> {
  const bridge = getDesktopBridge();
  if (!bridge) return false;
  serialDeviceLoading.value = true;
  try {
    const status = await bridge.listSerialPorts();
    serialDevices.value = status.ports;
    if (!status.ports.length) {
      serialDevicePath.value = undefined;
      ElMessage.warning(
        status.error || status.hint || '未检测到可用串口设备',
      );
      return false;
    }
    if (
      serialDevicePath.value &&
      !status.ports.some((port) => port.path === serialDevicePath.value)
    ) {
      serialDevicePath.value = undefined;
    }
    return true;
  } catch (error) {
    ElMessage.error(
      error instanceof Error ? error.message : '串口设备检测失败',
    );
    return false;
  } finally {
    serialDeviceLoading.value = false;
  }
}

async function openSerialDevicePicker() {
  const bridge = getDesktopBridge();
  if (!bridge) {
    // 浏览器环境回退到 Web Serial 自带的设备选择器
    await connectScanner();
    return;
  }
  if (scannerStatus.value === 'connected') {
    await disconnectScanner();
    return;
  }
  if (await loadSerialDevices()) {
    serialDialogVisible.value = true;
  }
}

async function connectSelectedSerialDevice() {
  const bridge = getDesktopBridge();
  const path = serialDevicePath.value;
  if (!bridge || !path) {
    ElMessage.warning('请选择串口设备');
    return;
  }
  try {
    await bridge.selectSerialPort(path);
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '串口选择失败');
    return;
  }
  serialDialogVisible.value = false;
  await connectScanner(path);
}

async function openDesktopScanner() {
  const bridge = getDesktopBridge();
  if (!bridge || busy.value || submitted.value) return;
  scannerLoading.value = true;
  scannerMessage.value = '正在检测本地扫描仪…';
  try {
    const status = await bridge.listScannerDevices();
    scannerDevices.value = status.devices;
    if (!status.available) {
      scannerMessage.value = '未检测到本地扫描组件';
      ElMessage.warning(
        status.hint || status.error || '请安装本地扫描驱动后重试',
      );
      return;
    }
    if (!status.devices.length) {
      scannerMessage.value = '未找到可用扫描仪';
      ElMessage.warning(
        status.error || status.hint || '请检查扫描仪电源、连接和驱动',
      );
      return;
    }
    if (
      !scannerDeviceId.value ||
      !status.devices.some((item) => item.id === scannerDeviceId.value)
    ) {
      scannerDeviceId.value = status.devices[0]?.id;
    }
    scannerMessage.value = `已检测到 ${status.devices.length} 台扫描仪`;
    scannerDialogVisible.value = true;
  } catch (error) {
    scannerMessage.value = '本地扫描仪检测失败';
    ElMessage.error(
      error instanceof Error ? error.message : '本地扫描仪检测失败',
    );
  } finally {
    scannerLoading.value = false;
  }
}

function scanFileToUpload(file: DesktopScanFile): File {
  const binary = atob(file.dataBase64);
  const bytes = new Uint8Array(binary.length);
  for (let index = 0; index < binary.length; index += 1) {
    bytes[index] = binary.charCodeAt(index);
  }
  return new File([bytes], file.name, { type: file.mimeType });
}

async function runDesktopScan() {
  const bridge = getDesktopBridge();
  if (!bridge || !scannerDeviceId.value || desktopScanning.value) return;
  if (!selectedExamId.value) {
    ElMessage.warning('请先选择考试后再开始扫描上传');
    return;
  }
  const maxCount = 5;
  if (attachments.value.length >= maxCount) {
    ElMessage.warning(`当前任务原卷已达 ${maxCount} 份，请新建任务后再扫描`);
    return;
  }
  desktopScanning.value = true;
  try {
    await persistDraft();
    const result = await bridge.scanDocuments({
      deviceId: scannerDeviceId.value,
      dpi: scannerDpi.value,
      source: scannerSource.value,
    });
    const remaining = maxCount - attachments.value.length;
    const uploads = result.files.slice(0, remaining).map(scanFileToUpload);
    if (!uploads.length) {
      throw new Error('未扫描到页面，请检查原稿是否放好');
    }
    for (const file of uploads) {
      const maxSize = 10 * 1024 * 1024;
      if (file.size > maxSize) {
        throw new Error(
          `扫描页 ${file.name} 超过 ${maxSize / 1024 / 1024} MB，请降低分辨率后重试`,
        );
      }
      rememberTask(await uploadScanFile(task.value!, file));
    }
    scannerMessage.value = `已扫描并上传 ${uploads.length} 页`;
    if (result.files.length > uploads.length) {
      ElMessage.warning(
        `本次扫描共 ${result.files.length} 页，受每任务 ${maxCount} 份原卷限制，仅上传前 ${uploads.length} 页`,
      );
    }
    if (result.warnings.length) {
      ElMessage.warning(result.warnings[0]!);
    }
    scannerDialogVisible.value = false;
    ElMessage.success(`已上传 ${uploads.length} 页扫描原卷，等待 AI 识别`);
  } catch (error) {
    ElMessage.error(
      error instanceof Error ? error.message : '扫描失败，请检查设备连接',
    );
  } finally {
    desktopScanning.value = false;
  }
}

function chooseUpload() {
  uploadInput.value?.click();
}

async function handleUpload(event: Event) {
  const input = event.target as HTMLInputElement;
  const files = [...(input.files || [])];
  input.value = '';
  if (busy.value || submitted.value) return;
  const maxCount = 5;
  if (attachments.value.length + files.length > maxCount) {
    ElMessage.warning(`最多上传 ${maxCount} 个扫描文件`);
    return;
  }
  uploading.value = true;
  try {
    await persistDraft();
    for (const file of files) {
      try {
        const maxSize = 10 * 1024 * 1024;
        if (file.size > maxSize)
          throw new Error(`文件超过 ${maxSize / 1024 / 1024} MB`);
        rememberTask(await uploadScanFile(task.value!, file));
        scannerMessage.value = `已上传 ${file.name}，等待 AI 识别`;
      } catch (error) {
        ElMessage.error(
          error instanceof Error ? error.message : `${file.name} 上传失败`,
        );
      }
    }
  } catch (error) {
    ElMessage.error(
      error instanceof Error ? error.message : '任务保存失败，原卷未上传',
    );
  } finally {
    uploading.value = false;
  }
}

function buildPrompt(instruction: string) {
  const exam = selectedExam.value;
  return [
    '你是考试阅卷老师。请基于百度飞桨官方 OCR 识别结果和用户手工输入进行判卷。',
    exam ? `这道题来自考试“${exam.name}”，请结合考试上下文。` : '',
    '请严格输出：识别到的题目、学生答案、参考答案、得分/满分、判定、扣分原因、教师评语、易错点和知识点。OCR 不确定处必须标注“待人工确认”，不能臆测。',
    instruction,
    scanText.value.trim() ? `扫描文字：\n${scanText.value.trim()}` : '',
  ]
    .filter(Boolean)
    .join('\n\n');
}

function runAgent(
  message: string,
  update: (text: string) => void,
  includeAttachments = true,
): Promise<string> {
  return new Promise((resolve, reject) => {
    const chunks: string[] = [];
    const ctrl = new AbortController();
    const requestId = newEducationAgentRequestId();
    const writer = createScanTypewriter(update);
    let receivedToken = false;
    let settled = false;
    let completed = false;
    const finish = (error?: unknown) => {
      if (settled) return;
      settled = true;
      ctrl.abort();
      if (error) {
        writer.stop();
        stopActiveStream = undefined;
        reject(error);
      } else {
        void writer.finish().then(() => {
          stopActiveStream = undefined;
          resolve(chunks.join(''));
        });
      }
    };
    stopActiveStream = () => {
      if (!settled) void stopEducationAgentStream(requestId).catch(() => {});
      writer.stop();
      const error = new Error('已停止生成；未完成的结果不会写入业务记录');
      if (settled) reject(error);
      else finish(error);
    };
    sendEducationAgentStream({
      ctrl,
      requestId,
      // Agent V2 对单轮输入限制 4000 字，保留题目前部并为指令留出空间。
      message:
        message.length > 3900
          ? `${message.slice(0, 3850)}\n[题目内容已截断]`
          : message,
      attachmentIds: [],
      scanTaskId: includeAttachments ? task.value?.id : undefined,
      taskType: includeAttachments ? 'EXAM_GRADING' : 'CHAT',
      onMessage: (event) => {
        if (!event.data) return;
        try {
          const result = JSON.parse(event.data) as {
            data?: any;
            event?: string;
          };
          const data = result.data;
          if (result.event === 'error')
            return finish(new Error(data?.message || 'Agent 回答失败'));
          if (result.event === 'token') {
            receivedToken = true;
            chunks.push(String(data || ''));
            writer.append(String(data || ''));
          } else if (result.event === 'result' && !receivedToken) {
            chunks.push(String(data || ''));
            writer.append(String(data || ''));
          } else if (result.event === 'done') {
            completed = true;
            finish();
          }
        } catch (error) {
          finish(error);
        }
      },
      onError: (error) => {
        finish(error instanceof Error ? error : new Error('Agent 回答失败'));
        throw error;
      },
      onClose: () => {
        if (!completed)
          finish(
            new Error('生成连接提前中断，请重试；当前内容未标记为完整结果'),
          );
      },
    }).catch(finish);
  });
}

async function analyze() {
  if (busy.value || submitted.value) return;
  if (gradingBlockReason.value) return void ElMessage.warning(gradingBlockReason.value);
  if (!canAnalyze.value) return;
  loading.value = true;
  answer.value = '';
  summary.value = '';
  analysisComplete.value = false;
  summaryComplete.value = false;
  try {
    await persistDraft();
    await runAgent(
      buildPrompt('请完成本题判卷，并以结构化文本给出得分、判定和扣分依据。'),
      (text) => {
        answer.value = text;
      },
    );
    analysisComplete.value = !!answer.value.trim();
    await persistDraft();
    if (!answer.value.trim())
      ElMessage.warning('模型没有返回有效答案，请检查 Agent 服务状态');
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : 'AI 解答失败');
  } finally {
    loading.value = false;
  }
}

async function generateSummary() {
  if (!analysisComplete.value || busy.value || submitted.value) return;
  summaryLoading.value = true;
  summaryComplete.value = false;
  summary.value = '';
  try {
    // 同一附件在一次会话中只能绑定一次；总结直接基于已返回的判卷结果，
    // 避免第二次请求重复提交扫描文件并再次触发 OCR。
    await runAgent(
      `请根据下面的判卷结果，提炼适合放入学校知识库的知识点总结。输出标题、核心概念、解题步骤、易错提醒和一道迁移练习。不得包含学生姓名、学号、班级、联系方式、个人得分或学生原卷，不要复述无关内容。\n\n${answer.value}`,
      (text) => {
        summary.value = text;
      },
      false,
    );
    summaryComplete.value = !!summary.value.trim();
    await persistDraft();
  } catch (error) {
    ElMessage.error(
      error instanceof Error ? error.message : '知识点总结生成失败',
    );
  } finally {
    summaryLoading.value = false;
  }
}

function openQuestionReview() {
  if (!analysisComplete.value || busy.value) return;
  if (!selectedBankId.value)
    return void ElMessage.warning('请先选择可维护的题库');
  Object.assign(questionReview, {
    stem: scanText.value.trim(),
    answer: '',
    analysis: answer.value,
    questionType: 7,
    defaultScore: 10,
  });
  questionDialog.value = true;
}

async function saveToQuestionBank() {
  if (!analysisComplete.value || !selectedBankId.value || savingQuestion.value)
    return;
  if (!eligibleBanks.value.some((bank) => bank.id === selectedBankId.value))
    return void ElMessage.warning('题库与考试学科/年级不一致或无维护权限');
  if (!questionReview.stem.trim() || !questionReview.answer.trim())
    return void ElMessage.warning(
      '请填写核对后的题干和参考答案，不能直接将整段判卷结果当作答案',
    );
  if (
    !Number.isFinite(questionReview.defaultScore) ||
    questionReview.defaultScore <= 0
  )
    return void ElMessage.warning('默认分值必须大于 0');
  if (!selectedKnowledgePointId.value) {
    ElMessage.warning('请先选择知识点，再保存到题库');
    return;
  }
  savingQuestion.value = true;
  try {
    await saveQuestion({
      bankId: selectedBankId.value,
      questionType: questionReview.questionType,
      difficultyLevel: 2,
      auditStatus: 0,
      stem: questionReview.stem.trim(),
      answer: questionReview.answer.trim(),
      analysis: questionReview.analysis.trim(),
      defaultScore: questionReview.defaultScore,
      sourceType: 3,
      sourceName: selectedExam.value?.name || '扫描答疑工作台',
      status: 0,
      knowledgePointIds: [selectedKnowledgePointId.value],
      // 学生原卷属于私有资料，不能随公共题目扩散；只保存教师审核后的文本。
      attachments: [],
    });
    questionDialog.value = false;
    ElMessage.success(
      `已保存到题库“${selectedBank.value?.name || ''}”；加入考试须在试卷配置中选题，不会自动改动已有试卷`,
    );
  } catch (error) {
    ElMessage.error(
      error instanceof Error
        ? error.message
        : '保存题目失败，请检查题库权限和知识点配置',
    );
  } finally {
    savingQuestion.value = false;
  }
}

async function saveSummaryToKnowledgeBase() {
  if (
    !summaryComplete.value ||
    !summary.value.trim() ||
    !selectedKnowledgeBaseId.value ||
    busy.value
  )
    return;
  savingSummary.value = true;
  try {
    await ElMessageBox.confirm(
      '本次内容会作为学校范围知识资料入库。请确认已经删除学生身份、个人成绩及其他隐私，并校对 AI 结论。',
      '确认知识入库范围',
      { type: 'warning' },
    );
    const title = `${selectedExam.value?.name || '扫描试题'} · 知识点总结`;
    const file = new File([summary.value], `${title}.txt`, {
      type: 'text/plain;charset=utf-8',
    });
    const attachment = await uploadEducationAgentAttachment(file);
    await createKnowledgeDocument({
      knowledgeId: selectedKnowledgeBaseId.value,
      name: title,
      url: attachment.url,
      segmentMaxTokens: 500,
      scopeType: 1,
      materialType: 'EXERCISE',
      subjectIds: selectedExam.value?.subjectId
        ? [selectedExam.value.subjectId]
        : [],
      curriculumGradeIds: selectedExam.value?.gradeId
        ? [selectedExam.value.gradeId]
        : [],
    });
    ElMessage.success(
      `知识点总结已加入知识库“${selectedKnowledgeBase.value?.name || ''}”`,
    );
  } catch (error) {
    if (error !== 'cancel' && error !== 'close')
      ElMessage.error(
        error instanceof Error
          ? error.message
          : '写入知识库失败，请检查知识库配置',
      );
  } finally {
    savingSummary.value = false;
  }
}

function goToQuestionBank() {
  router.push('/edu/analysis/question-bank');
}

onMounted(() => {
  void loadOptions();
  void getRecentScanTasks()
    .then((values) => {
      recentTasks.value = values;
    })
    .catch(() => ElMessage.warning('扫描任务历史加载失败，请检查服务或权限'));
  window.addEventListener('beforeunload', beforeUnload);
});
onBeforeUnmount(() => {
  window.removeEventListener('beforeunload', beforeUnload);
  stopActiveStream?.();
  void disconnectScanner();
});
</script>

<template>
  <Page auto-content-height content-class="p-0">
    <div class="scan-workspace edu-desktop-safe">
      <header class="workspace-hero">
        <div class="hero-copy">
          <ElButton class="hero-back" @click="router.back()">
            <IconifyIcon icon="lucide:arrow-left" class="mr-1" />返回
          </ElButton>
          <div class="hero-badge">
            <IconifyIcon icon="lucide:scan-line" />
          </div>
          <div class="hero-text">
            <div class="eyebrow">AI PAPER GRADING</div>
            <h1>试卷批改工作台</h1>
            <p>
              扫描或上传原卷，AI 辅助识别与判卷；人工复核后写入考试成绩、学生错题或教学知识库。
            </p>
          </div>
        </div>
        <div class="hero-actions">
          <ElButton
            class="hero-button hero-button--solid"
            @click="goToQuestionBank"
          >
            <IconifyIcon icon="lucide:library" class="mr-1" />查看题库
          </ElButton>
        </div>
      </header>

      <section class="task-strip">
        <div class="task-strip-main">
          <span class="strip-label">
            <IconifyIcon icon="lucide:files" />
            扫描任务
          </span>
          <ElSelect
            class="task-select"
            :model-value="task?.id"
            :disabled="busy || questionDialog"
            filterable
            placeholder="恢复最近 50 个本人任务"
            @change="restoreTask"
          >
            <ElOption
              v-for="item in recentTasks"
              :key="item.id"
              :value="item.id"
              :label="`任务 #${item.id} · 考试 ${item.examId} · ${item.state === 'SUBMITTED' ? '已提交' : '草稿'}`"
            />
          </ElSelect>
          <ElButton :disabled="busy || questionDialog" @click="newTask"
            >新建任务</ElButton
          >
          <ElButton
            type="primary"
            :disabled="busy || submitted || !selectedExamId || questionDialog"
            @click="saveDraftButton"
            >保存草稿</ElButton
          >
          <ElButton
            v-if="task"
            :disabled="busy || questionDialog"
            @click="restoreTask(task.id)"
            >重新加载 / 核对回执</ElButton
          >
        </div>
        <div class="task-strip-meta">
          <ElTag v-if="task" effect="plain" round
            >#{{ task.id }} · 版本 {{ task.revision }}</ElTag
          >
          <ElTag
            v-if="task"
            :type="submitted ? 'success' : 'info'"
            effect="plain"
            round
            >{{ submitted ? '已提交（只读）' : '草稿' }}</ElTag
          >
          <ElTag v-if="dirty" type="warning" effect="plain" round
            >有未保存修改</ElTag
          >
        </div>
      </section>
      <p
        class="task-note"
        title="先选择考试，再保存或上传。原卷仅本人在授权范围内可下载，并保留用于核对；上传错卷请新建任务。遇到版本冲突或提交结果不明时，先重新加载核对，不要重复批改。"
      >
        <IconifyIcon icon="lucide:shield-check" />
        <span
          >先选择考试，再保存或上传。原卷仅本人在授权范围内可下载，并保留用于核对；上传错卷请新建任务。遇到版本冲突或提交结果不明时，先重新加载核对，不要重复批改。</span
        >
      </p>

      <div class="workspace-grid">
        <aside class="side-column">
          <ElCard shadow="never" class="panel scanner-panel">
            <template #header>
              <div class="panel-title">
                <span class="panel-icon"
                  ><IconifyIcon icon="lucide:scan-line"
                /></span>
                <span>扫描输入</span>
              </div>
            </template>
            <div class="scanner-status" :class="scannerStatus">
              <span class="status-dot"></span>
              <span>{{ scannerMessage }}</span>
              <ElTag v-if="desktopScannerSupported" size="small" effect="plain"
                >本地扫描桥</ElTag
              >
              <ElTag
                v-else-if="serialAvailable"
                size="small"
                effect="plain"
                >Web Serial 可用</ElTag
              >
              <ElTag v-else size="small" type="warning" effect="plain"
                >浏览器不支持串口</ElTag
              >
            </div>
            <div class="scanner-actions">
              <template v-if="desktopScannerSupported">
                <ElButton
                  type="primary"
                  :disabled="busy || submitted"
                  :loading="scannerLoading"
                  @click="openDesktopScanner"
                >
                  <IconifyIcon icon="lucide:scan-line" class="mr-1" />连接本地扫描仪
                </ElButton>
                <ElButton
                  v-if="serialAvailable || isDesktopClient"
                  plain
                  :disabled="busy || submitted"
                  @click="
                    scannerStatus === 'connected'
                      ? disconnectScanner()
                      : openSerialDevicePicker()
                  "
                >
                  <IconifyIcon icon="lucide:usb" class="mr-1" />{{
                    scannerStatus === 'connected' ? '断开串口' : '选择串口设备'
                  }}
                </ElButton>
              </template>
              <template v-else>
                <ElButton
                  v-if="scannerStatus !== 'connected'"
                  type="primary"
                  :disabled="busy || submitted"
                  @click="connectScanner()"
                >
                  <IconifyIcon icon="lucide:usb" class="mr-1" />连接串口设备
                </ElButton>
                <ElButton v-else type="danger" plain @click="disconnectScanner"
                  >断开扫描仪</ElButton
                >
              </template>
              <ElButton
                plain
                :disabled="busy || submitted || !selectedExamId"
                @click="chooseUpload"
                ><IconifyIcon
                  icon="lucide:upload"
                  class="mr-1"
                />上传扫描件</ElButton
              >
              <input
                ref="uploadInput"
                type="file"
                accept="image/png,image/jpeg,application/pdf"
                multiple
                hidden
                @change="handleUpload"
              />
            </div>
            <div class="serial-tip">
              <template v-if="desktopScannerSupported">
                桌面端通过本地扫描桥调用 NAPS2 / SANE 驱动，支持平板与进纸器多页扫描，扫描完成后自动上传到当前任务。也可直接上传扫描件。
              </template>
              <template v-else>
                串口入口仅适用于输出 UTF-8 文本的 9600
                波特率设备，不是通用纸质扫描仪驱动。纸质试卷请先扫描成 JPG、PNG 或
                PDF 后上传；处理期间暂停接收新文字。
              </template>
            </div>
            <ElInput
              v-model="scanText"
              class="scan-textarea"
              :disabled="busy || submitted"
              :maxlength="20000"
              type="textarea"
              :rows="7"
              resize="none"
              placeholder="扫描内容会自动进入这里，也可以手动粘贴题目……"
            />
            <div v-if="attachments.length" class="attachment-list">
              <div
                v-for="attachment in attachments"
                :key="attachment.id"
                class="attachment-item"
              >
                <IconifyIcon icon="lucide:file-text" />
                <span class="attachment-name">{{ attachment.name }}</span>
                <ElButton
                  link
                  type="primary"
                  :disabled="busy"
                  @click="downloadOriginal(attachment)"
                  >下载原卷</ElButton
                >
              </div>
            </div>
            <div v-if="scanHistory.length" class="scan-history">
              <div class="subtle-label">最近扫描</div>
              <div
                v-for="item in scanHistory.slice(0, 3)"
                :key="`${item.time}-${item.content}`"
                class="history-item"
              >
                <span
                  >{{ item.content.slice(0, 60)
                  }}{{ item.content.length > 60 ? '…' : '' }}</span
                ><time>{{ item.time }}</time>
              </div>
            </div>
          </ElCard>

          <ElCard shadow="never" class="panel context-panel">
            <template #header>
              <div class="panel-title">
                <span class="panel-icon"
                  ><IconifyIcon icon="lucide:link-2"
                /></span>
                <span>关联学习上下文</span>
              </div>
            </template>
            <div v-loading="loadingOptions" class="context-form">
              <label>关联考试 <span>必选；任务建立后不可更改</span></label>
              <ElSelect
                v-model="selectedExamId"
                :disabled="busy || questionDialog || !!task"
                clearable
                filterable
                placeholder="选择考试后，AI 会带上考试上下文"
              >
                <ElOption
                  v-for="exam in exams"
                  :key="exam.id"
                  :label="`${exam.name} · ${exam.subjectName || ''}`"
                  :value="exam.id!"
                />
              </ElSelect>
              <label>教学题库 <span>保存题目不等于写入学生错题本</span></label>
              <ElSelect
                v-model="selectedBankId"
                :disabled="busy || questionDialog"
                clearable
                filterable
                placeholder="选择有维护权限且学科/年级一致的题库"
              >
                <ElOption
                  v-for="bank in eligibleBanks"
                  :key="bank.id"
                  :label="`${bank.name} · ${bank.subjectName || ''}`"
                  :value="bank.id!"
                />
              </ElSelect>
              <label>知识点 <span>保存题目时必选</span></label>
              <ElSelect
                v-model="selectedKnowledgePointId"
                :disabled="busy || questionDialog"
                clearable
                filterable
                placeholder="先选择考试以加载知识点"
              >
                <ElOption
                  v-for="point in knowledgePoints"
                  :key="point.id"
                  :label="point.name"
                  :value="point.id!"
                />
              </ElSelect>
              <label>知识库 <span>用于存放总结</span></label>
              <ElSelect
                v-model="selectedKnowledgeBaseId"
                :disabled="busy"
                clearable
                filterable
                placeholder="选择知识库"
              >
                <ElOption
                  v-for="knowledge in knowledgeBases"
                  :key="knowledge.id"
                  :label="knowledge.name"
                  :value="knowledge.id"
                />
              </ElSelect>
            </div>
          </ElCard>
        </aside>

        <div class="main-area">
          <div class="grading-grid">
            <div class="insight-column">
              <ElCard shadow="never" class="panel answer-panel">
                <template #header>
                  <div class="answer-header">
                    <div class="panel-title">
                      <span class="panel-icon"
                        ><IconifyIcon icon="lucide:clipboard-check"
                      /></span>
                      <span>AI 判卷建议</span>
                    </div>
                    <ElTag
                      v-if="selectedExam"
                      type="info"
                      effect="plain"
                      round
                      >{{ selectedExam.name }}</ElTag
                    >
                  </div>
                </template>
                <div class="panel-scroll">
                  <ElAlert
                    v-if="
                      gradingBlockReason &&
                      (answer || loading || gradingSelection)
                    "
                    class="mb-3 review-alert"
                    :title="gradingBlockReason"
                    type="info"
                    :closable="false"
                    show-icon
                  />
                <div v-if="loading && !answer" class="loading-state">
                  <div class="loading-orbit">
                    <IconifyIcon icon="lucide:loader-circle" />
                  </div>
                  <strong>正在识别题目并生成解析</strong>
                  <span>Agent 会实时输出判卷建议，请稍候…</span>
                </div>
                <div v-if="!loading && !answer" class="empty-state">
                  <div class="empty-icon">
                    <IconifyIcon icon="lucide:sparkles" />
                  </div>
                  <strong>等待开始判卷</strong>
                  <span
                    >先在右侧“教师审核”中选择试题，再扫描或上传原卷，AI
                    将给出识别结果与判卷建议。</span
                  >
                </div>
                <div v-if="answer" class="answer-content" aria-live="polite">
                  <div v-if="loading" class="answer-streaming">
                    <i></i>正在生成，结果会实时更新
                  </div>
                  {{ answer }}
                </div>
                </div>
                <div class="answer-actions">
                  <ElButton
                    type="primary"
                    :loading="loading"
                    :disabled="
                      !canAnalyze ||
                      busy ||
                      questionDialog ||
                      submitted ||
                      !selectedExamId
                    "
                    @click="analyze"
                    ><IconifyIcon
                      icon="lucide:clipboard-check"
                      class="mr-1"
                    />开始 AI 判卷</ElButton
                  >
                  <ElButton
                    v-if="loading || summaryLoading"
                    type="danger"
                    plain
                    @click="stopActiveStream?.()"
                    >停止生成</ElButton
                  >
                  <ElButton
                    v-if="
                      hasAccessByCodes(['edu:analysis:question-bank:create'])
                    "
                    :disabled="!analysisComplete || busy"
                    @click="openQuestionReview"
                    >审核后保存教学题目</ElButton
                  >
                </div>
              </ElCard>

              <ElCard shadow="never" class="panel summary-panel">
                <template #header>
                  <div class="answer-header">
                    <div class="panel-title">
                      <span class="panel-icon"
                        ><IconifyIcon icon="lucide:book-open-check"
                      /></span>
                      <span>知识点沉淀</span>
                    </div>
                    <ElTag type="success" effect="plain" round
                      >可写入知识库</ElTag
                    >
                  </div>
                </template>
                <div class="panel-scroll">
                  <div
                    v-if="summaryLoading && !summary"
                    class="loading-state"
                  >
                    <div class="loading-orbit">
                      <IconifyIcon icon="lucide:loader-circle" />
                    </div>
                    <strong>正在提炼知识点</strong>
                    <span>整理易错提醒与可复用的教学要点…</span>
                  </div>
                  <div
                    v-if="!summaryLoading && !summary"
                    class="empty-state empty-state--compact"
                  >
                    <div class="empty-icon">
                      <IconifyIcon icon="lucide:book-open-check" />
                    </div>
                    <strong>还没有知识点总结</strong>
                    <span>先完成 AI 判卷，再生成可复用的知识点总结。</span>
                  </div>
                  <div v-if="summary" class="summary-editor">
                    <div v-if="summaryLoading" class="answer-streaming">
                      <i></i>正在生成总结…
                    </div>
                    <ElInput
                      v-model="summary"
                      class="summary-textarea"
                      :disabled="busy || submitted"
                      :maxlength="30000"
                      type="textarea"
                      :rows="8"
                      resize="none"
                    />
                  </div>
                  <div v-if="summary && !selectedKnowledgeBaseId" class="hint">
                    请选择左侧知识库后再写入。
                  </div>
                </div>
                <div class="answer-actions">
                  <ElButton
                    type="success"
                    plain
                    :disabled="!analysisComplete || busy"
                    :loading="summaryLoading"
                    @click="generateSummary"
                    ><IconifyIcon
                      icon="lucide:brain-circuit"
                      class="mr-1"
                    />生成知识点总结</ElButton
                  >
                  <ElButton
                    v-if="hasAccessByCodes(['ai:knowledge:create'])"
                    type="success"
                    :disabled="
                      !summaryComplete ||
                      !summary.trim() ||
                      !selectedKnowledgeBaseId ||
                      busy
                    "
                    :loading="savingSummary"
                    @click="saveSummaryToKnowledgeBase"
                    >审核并写入知识库</ElButton
                  >
                </div>
              </ElCard>
            </div>

            <div class="review-column">
              <GradingReview
                :exam-id="selectedExamId"
                :task="task"
                :draft="reviewDraft"
                :restore-version="restoreVersion"
                :persist-draft="persistDraft"
                :analyzing="
                  loading ||
                  summaryLoading ||
                  savingQuestion ||
                  savingSummary ||
                  uploading ||
                  savingTask ||
                  questionDialog
                "
                @busy="savingGrade = $event"
                @draft-change="changeReviewDraft"
                @grading-selection-change="gradingSelection = $event"
                @task-saved="rememberTask"
              />
            </div>
          </div>
        </div>
      </div>
    </div>
    <ElDialog
      v-model="questionDialog"
      title="审核教学题目（不会自动修改考试试卷）"
      width="720px"
      :close-on-click-modal="false"
      :close-on-press-escape="!savingQuestion"
      :show-close="!savingQuestion"
    >
      <p>
        请删除学生身份和个人作答，仅保存可复用教学内容。原卷附件不会复制到题库。选择题、判断题及填空题请在题库完整编辑器维护。
      </p>
      <ElForm label-width="100px" :disabled="savingQuestion">
        <ElFormItem label="题型"
          ><ElSelect v-model="questionReview.questionType"
            ><ElOption label="简答题" :value="5" /><ElOption
              label="计算题"
              :value="6" /><ElOption label="综合题" :value="7" /></ElSelect
        ></ElFormItem>
        <ElFormItem label="题干"
          ><ElInput
            v-model="questionReview.stem"
            type="textarea"
            :rows="4"
            :maxlength="20000"
        /></ElFormItem>
        <ElFormItem label="参考答案"
          ><ElInput
            v-model="questionReview.answer"
            type="textarea"
            :rows="3"
            :maxlength="10000"
            placeholder="填写标准答案，不要粘贴学生得分和整段判卷报告"
        /></ElFormItem>
        <ElFormItem label="答案解析"
          ><ElInput
            v-model="questionReview.analysis"
            type="textarea"
            :rows="5"
            :maxlength="20000"
        /></ElFormItem>
        <ElFormItem label="默认分值"
          ><ElInputNumber
            v-model="questionReview.defaultScore"
            :min="0.01"
            :precision="2"
        /></ElFormItem>
      </ElForm>
      <template #footer
        ><ElButton :disabled="savingQuestion" @click="questionDialog = false"
          >取消</ElButton
        ><ElButton
          type="primary"
          :loading="savingQuestion"
          @click="saveToQuestionBank"
          >确认保存题目</ElButton
        ></template
      >
    </ElDialog>
    <ElDialog
      v-model="scannerDialogVisible"
      :close-on-click-modal="!desktopScanning"
      :close-on-press-escape="!desktopScanning"
      :show-close="!desktopScanning"
      title="本地扫描仪"
      width="460px"
    >
      <ElForm label-width="88px" :disabled="desktopScanning">
        <ElFormItem label="扫描仪">
          <ElSelect
            v-model="scannerDeviceId"
            filterable
            placeholder="选择扫描仪"
            style="width: 100%"
          >
            <ElOption
              v-for="device in scannerDevices"
              :key="device.id"
              :label="device.name"
              :value="device.id"
            />
          </ElSelect>
        </ElFormItem>
        <ElFormItem label="进纸方式">
          <ElSelect v-model="scannerSource" style="width: 100%">
            <ElOption label="自动" value="auto" />
            <ElOption label="平板（单页）" value="flatbed" />
            <ElOption label="进纸器（多页）" value="adf" />
            <ElOption label="进纸器双面" value="duplex" />
          </ElSelect>
        </ElFormItem>
        <ElFormItem label="分辨率">
          <ElSelect v-model="scannerDpi" style="width: 100%">
            <ElOption label="200 DPI（较快）" :value="200" />
            <ElOption label="300 DPI（推荐）" :value="300" />
          </ElSelect>
        </ElFormItem>
      </ElForm>
      <div class="serial-tip">
        扫描完成后会自动保存草稿并上传原卷，每任务最多 5 份、单份不超过 10 MB。
        <template v-if="!selectedExamId">请先选择考试后再开始扫描上传。</template>
      </div>
      <template #footer>
        <ElButton
          :disabled="desktopScanning"
          @click="scannerDialogVisible = false"
          >取消</ElButton
        >
        <ElButton
          type="primary"
          :disabled="!selectedExamId"
          :loading="desktopScanning"
          @click="runDesktopScan"
          >开始扫描并上传</ElButton
        >
      </template>
    </ElDialog>
    <ElDialog
      v-model="serialDialogVisible"
      :close-on-click-modal="!serialDeviceLoading"
      title="选择串口设备"
      width="460px"
    >
      <div v-if="serialDeviceLoading" class="serial-device-empty">
        正在检测…
      </div>
      <div v-else-if="serialDevices.length" class="serial-device-list">
        <button
          v-for="port in serialDevices"
          :key="port.path"
          :class="[
            'serial-device-item',
            { active: serialDevicePath === port.path },
          ]"
          type="button"
          @click="serialDevicePath = port.path"
        >
          <span>
            <b>{{ port.path }}</b>
            <small>
              {{ port.manufacturer || '串口设备' }}
              <template v-if="port.serialNumber">
                · {{ port.serialNumber }}
              </template>
            </small>
          </span>
          <IconifyIcon
            v-if="serialDevicePath === port.path"
            icon="lucide:check-circle-2"
          />
        </button>
      </div>
      <div v-else class="serial-device-empty">未检测到可用串口设备</div>
      <div class="serial-tip">
        只会连接你选中的设备，不会再自动选择第一个串口。串口设备需输出 UTF-8
        文本，波特率 9600。
      </div>
      <template #footer>
        <ElButton :loading="serialDeviceLoading" @click="loadSerialDevices">
          重新检测
        </ElButton>
        <ElButton @click="serialDialogVisible = false">取消</ElButton>
        <ElButton
          type="primary"
          :disabled="!serialDevicePath || serialDeviceLoading"
          @click="connectSelectedSerialDevice"
        >
          连接所选设备
        </ElButton>
      </template>
    </ElDialog>
  </Page>
</template>

<style scoped>
.scan-workspace {
  --grade-brand: #4d6bfe;
  --grade-brand-deep: #3448d8;
  --grade-accent: #7a4dff;
  --grade-text: #0f172a;
  --grade-muted: #64748b;
  --grade-border: rgb(15 23 42 / 7%);
  display: flex;
  height: 100%;
  min-height: 0;
  flex-direction: column;
  overflow: hidden;
  padding: 12px 18px 14px;
  color: var(--grade-text);
  background:
    radial-gradient(
      1100px 520px at 104% -12%,
      rgb(122 77 255 / 9%),
      transparent 62%
    ),
    radial-gradient(
      900px 480px at -8% 4%,
      rgb(77 107 254 / 8%),
      transparent 58%
    ),
    #f4f6fb;
}
.workspace-hero,
.task-strip,
.task-note {
  flex: none;
}
.workspace-hero {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 18px;
  overflow: hidden;
  padding: 14px 20px;
  border-radius: 18px;
  color: #fff;
  background:
    radial-gradient(
      560px 240px at 92% -20%,
      rgb(255 255 255 / 38%),
      transparent 65%
    ),
    radial-gradient(
      520px 320px at 8% 120%,
      rgb(103 232 249 / 26%),
      transparent 60%
    ),
    linear-gradient(125deg, #3346c4 0%, #4d6bfe 46%, #7a4dff 100%);
  box-shadow: 0 26px 52px -34px rgb(51 70 196 / 65%);
}
.workspace-hero::after {
  position: absolute;
  background-image:
    linear-gradient(rgb(255 255 255 / 6%) 1px, transparent 1px),
    linear-gradient(90deg, rgb(255 255 255 / 6%) 1px, transparent 1px);
  background-size: 32px 32px;
  content: '';
  inset: 0;
  pointer-events: none;
  mask-image: radial-gradient(700px 300px at 82% 0%, #000, transparent 78%);
  -webkit-mask-image: radial-gradient(
    700px 300px at 82% 0%,
    #000,
    transparent 78%
  );
}
.hero-copy {
  position: relative;
  z-index: 1;
  display: flex;
  align-items: center;
  gap: 13px;
  min-width: 0;
}
.hero-back {
  height: 32px;
  flex: none;
  padding: 0 14px;
  border: 1px solid rgb(255 255 255 / 28%);
  border-radius: 10px;
  color: #fff;
  background: rgb(255 255 255 / 14%);
  backdrop-filter: blur(6px);
  font-weight: 600;
}
.hero-back:hover {
  border-color: rgb(255 255 255 / 55%);
  color: #fff;
  background: rgb(255 255 255 / 24%);
}
.hero-badge {
  display: grid;
  width: 42px;
  height: 42px;
  flex: none;
  place-items: center;
  border: 1px solid rgb(255 255 255 / 25%);
  border-radius: 13px;
  background: rgb(255 255 255 / 16%);
  backdrop-filter: blur(8px);
}
.hero-badge svg {
  width: 22px;
  height: 22px;
}
.hero-text {
  min-width: 0;
}
.eyebrow {
  color: rgb(255 255 255 / 68%);
  font-size: 10px;
  font-weight: 700;
  letter-spacing: 0.18em;
}
.hero-text h1 {
  margin: 2px 0 4px;
  color: #fff;
  font-size: 24px;
  line-height: 1.15;
  letter-spacing: -0.03em;
}
.hero-text p {
  max-width: 760px;
  margin: 0;
  color: rgb(255 255 255 / 78%);
  font-size: 12px;
  line-height: 1.55;
}
.hero-actions {
  position: relative;
  z-index: 1;
  display: flex;
  flex: none;
  align-items: center;
  gap: 8px;
}
.hero-actions :deep(.el-button) {
  height: 32px;
  margin-left: 0;
  padding: 0 14px;
  border: 1px solid rgb(255 255 255 / 28%);
  border-radius: 10px;
  color: #fff;
  background: rgb(255 255 255 / 14%);
  backdrop-filter: blur(6px);
  font-weight: 600;
}
.hero-actions :deep(.el-button:hover) {
  border-color: rgb(255 255 255 / 55%);
  color: #fff;
  background: rgb(255 255 255 / 24%);
}
.hero-actions :deep(.hero-button--solid) {
  border-color: #fff;
  color: var(--grade-brand-deep);
  background: #fff;
}
.hero-actions :deep(.hero-button--solid:hover) {
  color: #2436b8;
  background: #f4f6ff;
}
.task-strip {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  margin-top: 10px;
  padding: 8px 12px;
  border: 1px solid var(--grade-border);
  border-radius: 13px;
  background: #fff;
  box-shadow: 0 16px 36px -34px rgb(15 23 42 / 50%);
}
.task-strip-main {
  display: flex;
  flex: 1 1 640px;
  align-items: center;
  gap: 7px;
  flex-wrap: wrap;
  min-width: 0;
}
.strip-label {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: var(--grade-muted);
  font-size: 12px;
  font-weight: 600;
  white-space: nowrap;
}
.strip-label svg {
  width: 15px;
  height: 15px;
  color: var(--grade-brand);
}
.task-select {
  width: 300px;
}
.task-strip-main :deep(.el-button) {
  margin-left: 0;
  border-radius: 9px;
}
.task-strip-meta {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}
.task-note {
  display: flex;
  align-items: center;
  gap: 6px;
  margin: 6px 2px 0;
  color: var(--grade-muted);
  font-size: 11.5px;
  line-height: 1.4;
  white-space: nowrap;
}
.task-note span {
  overflow: hidden;
  text-overflow: ellipsis;
}
.task-note svg {
  width: 13px;
  height: 13px;
  flex: none;
  color: #10b981;
}
.workspace-grid {
  display: grid;
  flex: 1;
  grid-template-columns: 340px minmax(0, 1fr);
  gap: 14px;
  align-items: stretch;
  min-height: 0;
  margin-top: 10px;
}
.main-area {
  height: 100%;
  min-width: 0;
  min-height: 0;
}
.grading-grid {
  display: grid;
  height: 100%;
  grid-template-columns: minmax(0, 1.04fr) minmax(380px, 0.96fr);
  gap: 14px;
  align-items: stretch;
  min-height: 0;
}
.side-column,
.insight-column,
.review-column {
  display: flex;
  height: 100%;
  min-width: 0;
  min-height: 0;
  flex-direction: column;
  gap: 14px;
  overflow: hidden;
}
.side-column > .panel,
.insight-column > .panel,
.review-column > .panel {
  display: flex;
  flex: 1 1 0;
  min-height: 0;
  flex-direction: column;
}
.side-column > .scanner-panel {
  flex: 1.45 1 0;
}
.side-column > .context-panel {
  flex: 0.95 1 0;
}
.insight-column > .answer-panel {
  flex: 1.2 1 0;
}
.insight-column > .summary-panel {
  flex: 1 1 0;
}
.review-column > .panel {
  flex: 1 1 100%;
}
.panel {
  overflow: hidden;
  border: 1px solid var(--grade-border);
  border-radius: 18px;
  background: #fff;
  box-shadow: 0 20px 44px -36px rgb(15 23 42 / 55%);
}
.panel :deep(.el-card__header) {
  flex: none;
  padding: 14px 18px;
  border-bottom: 1px solid #eef1f7;
  background: linear-gradient(180deg, #fbfcff, #fff);
}
.panel :deep(.el-card__body) {
  flex: 1;
  min-height: 0;
  overflow-x: hidden;
  overflow-y: auto;
  padding: 18px;
}
.panel :deep(.el-card__body)::-webkit-scrollbar {
  width: 8px;
}
.panel :deep(.el-card__body)::-webkit-scrollbar-thumb {
  border: 2px solid transparent;
  border-radius: 999px;
  background: rgb(15 23 42 / 16%);
  background-clip: content-box;
}
.panel :deep(.el-card__body)::-webkit-scrollbar-track {
  background: transparent;
}
.answer-panel :deep(.el-card__body),
.summary-panel :deep(.el-card__body) {
  display: flex;
  flex-direction: column;
  overflow: hidden;
  padding: 0;
}
.panel-scroll {
  flex: 1;
  min-height: 0;
  overflow-x: hidden;
  overflow-y: auto;
  padding: 18px;
}
.panel-scroll::-webkit-scrollbar {
  width: 6px;
}
.panel-scroll::-webkit-scrollbar-thumb {
  border-radius: 999px;
  background: rgb(15 23 42 / 10%);
}
.panel-scroll:hover::-webkit-scrollbar-thumb {
  background: rgb(15 23 42 / 22%);
}
.panel-scroll::-webkit-scrollbar-track {
  background: transparent;
}
.answer-panel .answer-actions,
.summary-panel .answer-actions {
  flex: none;
  margin: 0;
  padding: 12px 18px;
  border-top: 1px solid #eef1f7;
  background: #fff;
}
.panel-title {
  display: flex;
  flex: 0 0 auto;
  align-items: center;
  gap: 9px;
  color: var(--grade-text);
  font-size: 13.5px;
  font-weight: 650;
  letter-spacing: 0.01em;
  white-space: nowrap;
}
.panel-icon {
  display: grid;
  width: 28px;
  height: 28px;
  flex: none;
  place-items: center;
  border-radius: 9px;
  color: var(--grade-brand-deep);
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
.answer-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}
.answer-header :deep(.el-tag) {
  max-width: 52%;
  overflow: hidden;
}
.answer-header :deep(.el-tag__content) {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.scanner-status {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 12px;
  padding: 10px 12px;
  border: 1px solid #eef1f7;
  border-radius: 12px;
  color: var(--grade-muted);
  background: #f8fafc;
  font-size: 12px;
}
.scanner-status.connected {
  border-color: #bbf7d0;
  color: #047857;
  background: #f0fdf4;
}
.scanner-status.connecting {
  border-color: #bfdbfe;
  color: #2563eb;
  background: #eff6ff;
}
.status-dot {
  width: 8px;
  height: 8px;
  flex: none;
  border-radius: 50%;
  background: #94a3b8;
}
.connected .status-dot {
  background: #10b981;
  box-shadow: 0 0 0 4px #d1fae5;
}
.scanner-status .el-tag {
  margin-left: auto;
}
.scanner-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 10px;
}
.scanner-actions :deep(.el-button) {
  margin-left: 0;
  border-radius: 9px;
}
.scanner-actions :deep(.el-button:first-child) {
  height: 38px;
  flex: 1 1 100%;
}
.scanner-actions :deep(.el-button:not(:first-child)) {
  flex: 1 1 120px;
}
.serial-tip {
  margin: 0 0 14px;
  color: var(--grade-muted);
  font-size: 12px;
  line-height: 1.6;
}
.serial-device-list {
  display: flex;
  max-height: 320px;
  flex-direction: column;
  gap: 8px;
  overflow-y: auto;
}
.serial-device-item {
  display: flex;
  width: 100%;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 10px 12px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 10px;
  background: var(--el-bg-color);
  color: var(--el-text-color-primary);
  cursor: pointer;
  text-align: left;
  transition:
    border-color 0.15s ease,
    background 0.15s ease;
}
.serial-device-item:hover {
  border-color: var(--el-color-primary-light-5);
}
.serial-device-item.active {
  border-color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
}
.serial-device-item > span {
  display: flex;
  min-width: 0;
  flex-direction: column;
  gap: 3px;
}
.serial-device-item b {
  overflow-wrap: anywhere;
  font-size: 12px;
  font-weight: 600;
}
.serial-device-item small {
  color: var(--el-text-color-secondary);
  font-size: 11px;
}
.serial-device-item svg {
  flex: none;
  color: var(--el-color-primary);
}
.serial-device-empty {
  padding: 22px 0;
  color: var(--el-text-color-secondary);
  font-size: 12px;
  text-align: center;
}
.scan-textarea :deep(.el-textarea__inner) {
  min-height: 168px !important;
  border: 1px solid #e8edf5;
  border-radius: 12px;
  background: #f8fafc;
  box-shadow: none;
  font-size: 13px;
  line-height: 1.7;
}
.scan-textarea :deep(.el-textarea__inner:focus) {
  border-color: var(--grade-brand);
  background: #fff;
  box-shadow: 0 0 0 3px rgb(77 107 254 / 12%);
}
.attachment-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-top: 12px;
}
.attachment-item {
  display: flex;
  align-items: center;
  gap: 9px;
  padding: 9px 11px;
  border: 1px solid #eef1f7;
  border-radius: 11px;
  color: var(--el-text-color-regular);
  background: #fbfcff;
  font-size: 12px;
}
.attachment-item > svg {
  width: 16px;
  height: 16px;
  flex: none;
  color: var(--grade-brand);
}
.attachment-name {
  flex: 1;
  overflow: hidden;
  font-weight: 500;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.scan-history {
  margin-top: 14px;
  padding-top: 12px;
  border-top: 1px dashed #e8edf5;
}
.subtle-label {
  margin-bottom: 8px;
  color: #94a3b8;
  font-size: 11px;
  font-weight: 600;
  letter-spacing: 0.06em;
}
.history-item {
  display: flex;
  justify-content: space-between;
  gap: 8px;
  padding: 7px 0;
  color: var(--grade-muted);
  font-size: 12px;
}
.history-item span {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.history-item time {
  flex: 0 0 auto;
  color: #a1aebe;
}
.context-form {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.context-form label {
  display: flex;
  align-items: baseline;
  gap: 6px;
  margin-top: 6px;
  color: #334155;
  font-size: 12px;
  font-weight: 600;
}
.context-form label span {
  margin-left: 0;
  color: #94a3b8;
  font-size: 11px;
  font-weight: 400;
}
.context-form :deep(.el-select) {
  width: 100%;
}
.context-form :deep(.el-select__wrapper),
.context-form :deep(.el-input__wrapper) {
  border-radius: 10px;
}
.review-alert {
  margin-bottom: 12px;
  border-radius: 12px;
}
.loading-state {
  display: flex;
  min-height: 160px;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 24px;
  text-align: center;
  color: var(--grade-muted);
}
.loading-orbit {
  display: grid;
  width: 46px;
  height: 46px;
  margin-bottom: 4px;
  place-items: center;
  border-radius: 50%;
  color: var(--grade-brand);
  background: rgb(77 107 254 / 10%);
}
.loading-orbit svg {
  width: 22px;
  height: 22px;
  animation: grade-spin 1s linear infinite;
}
@keyframes grade-spin {
  to {
    transform: rotate(360deg);
  }
}
.loading-state strong {
  color: #334155;
  font-size: 13px;
}
.loading-state span {
  font-size: 12px;
  line-height: 1.6;
}
.empty-state {
  display: flex;
  min-height: 130px;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 7px;
  padding: 12px;
  text-align: center;
  color: var(--grade-muted);
}
.empty-state--compact {
  min-height: 120px;
  padding: 12px;
}
.empty-icon {
  display: grid;
  width: 56px;
  height: 56px;
  margin-bottom: 4px;
  place-items: center;
  border-radius: 18px;
  color: var(--grade-brand);
  background: linear-gradient(
    135deg,
    rgb(77 107 254 / 13%),
    rgb(122 77 255 / 10%)
  );
}
.empty-icon svg {
  width: 26px;
  height: 26px;
}
.empty-state strong {
  color: #334155;
  font-size: 14px;
}
.empty-state span {
  max-width: 320px;
  font-size: 12px;
  line-height: 1.65;
}
.answer-content {
  min-height: 260px;
  padding: 16px 18px;
  border: 1px solid #eef1f7;
  border-radius: 14px;
  color: #1e293b;
  background: linear-gradient(180deg, #fbfcff, #fff);
  font-size: 13.5px;
  line-height: 1.8;
  white-space: pre-wrap;
}
.answer-streaming {
  display: flex;
  align-items: center;
  gap: 7px;
  margin-bottom: 10px;
  color: var(--grade-brand);
  font-size: 11.5px;
  font-weight: 600;
}
.answer-streaming i {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--grade-brand);
  animation: grade-pulse 1.4s infinite;
}
@keyframes grade-pulse {
  0% {
    box-shadow: 0 0 0 0 rgb(77 107 254 / 45%);
  }
  70% {
    box-shadow: 0 0 0 8px rgb(77 107 254 / 0%);
  }
  100% {
    box-shadow: 0 0 0 0 rgb(77 107 254 / 0%);
  }
}
.summary-editor {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.summary-textarea :deep(.el-textarea__inner) {
  min-height: 200px !important;
  border: 1px solid #e8edf5;
  border-radius: 12px;
  background: #f8fafc;
  box-shadow: none;
  font-size: 13px;
  line-height: 1.75;
}
.summary-textarea :deep(.el-textarea__inner:focus) {
  border-color: var(--grade-brand);
  background: #fff;
  box-shadow: 0 0 0 3px rgb(77 107 254 / 12%);
}
.answer-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  margin-top: 16px;
  padding-top: 14px;
  border-top: 1px dashed #e8edf5;
}
.answer-actions :deep(.el-button) {
  margin-left: 0;
  border-radius: 10px;
}
.answer-actions :deep(.el-button--primary) {
  border: 0;
  background: linear-gradient(135deg, var(--grade-brand), var(--grade-accent));
  box-shadow: 0 10px 22px -16px rgb(77 107 254 / 75%);
}
.hint {
  margin-top: 10px;
  padding: 8px 10px;
  border-radius: 9px;
  color: #b45309;
  background: #fffbeb;
  font-size: 12px;
}
@media (max-width: 1180px) {
  .grading-grid {
    grid-template-columns: 1fr;
    overflow-y: auto;
  }
  .insight-column,
  .review-column {
    height: auto;
    overflow: visible;
    padding-right: 0;
  }
}
@media (max-width: 1020px) {
  .workspace-grid {
    grid-template-columns: 1fr;
    overflow-y: auto;
  }
  .side-column {
    display: grid;
    height: auto;
    grid-template-columns: 1fr 1fr;
    align-items: start;
    overflow: visible;
    padding-right: 0;
  }
  .main-area {
    height: auto;
  }
  .grading-grid {
    height: auto;
    overflow: visible;
  }
}
@media (max-width: 760px) {
  .scan-workspace {
    padding: 14px 14px 28px;
  }
  .workspace-hero {
    flex-direction: column;
    padding: 22px;
  }
  .hero-actions {
    width: 100%;
  }
  .hero-actions :deep(.el-button) {
    flex: 1;
  }
  .side-column {
    display: flex;
  }
  .task-strip-main {
    flex-basis: 100%;
  }
  .task-select,
  .task-strip-main :deep(.el-select) {
    width: 100%;
  }
}
</style>
