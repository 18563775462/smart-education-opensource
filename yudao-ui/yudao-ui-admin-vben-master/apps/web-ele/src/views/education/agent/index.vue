<script lang="ts" setup>
import type { EchartsUIType } from '@vben/plugins/echarts';

import type { EducationAgentApi } from '#/api/ai/education-agent';
import type { AiModelModelApi } from '#/api/ai/model/model';
import type { AgentChartSpec } from './agent-message';

import { computed, nextTick, onMounted, onUnmounted, reactive, ref, watch } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { storeToRefs } from 'pinia';

import { Page } from '@vben/common-ui';
import { AiModelTypeEnum } from '@vben/constants';
import { IconifyIcon } from '@vben/icons';
import { EchartsUI, useEcharts } from '@vben/plugins/echarts';
import { MarkdownIt } from '@vben/plugins/markmap';
import { useUserStore } from '@vben/stores';

import katex from 'katex';

import 'katex/dist/katex.min.css';

import {
  ElButton,
  ElCard,
  ElDialog,
  ElDrawer,
  ElDropdown,
  ElDropdownItem,
  ElDropdownMenu,
  ElEmpty,
  ElInput,
  ElMessage,
  ElMessageBox,
  ElOption,
  ElPopover,
  ElScrollbar,
  ElSelect,
  ElSkeleton,
  ElTable,
  ElTableColumn,
  ElTag,
  type InputInstance,
} from 'element-plus';

import {
  decideEducationAgentAction,
  deleteEducationAgentConversation,
  getEducationAgentAudits,
  getEducationAgentAuditStats,
  getEducationAgentKnowledgeBases,
  ingestEducationAgentAttachment,
  saveEducationAgentFeedback,
} from '#/api/ai/education-agent';
import { getModelSimpleList } from '#/api/ai/model/model';

import type { AgentLinkStatus, DesktopUpdateCheckResult } from '#/desktop';

import {
  consumeDesktopQuickPrompt,
  getDesktopBridge,
  getDesktopToolsBridge,
  isDesktopClient,
  onDesktopQuickPrompt,
} from '#/desktop';
import {
  clearLocalConversationCache,
  deleteLocalAttachment,
  loadStorageInfo,
  openStorageDirectory,
  readLocalConversationCache,
  readLocalFileForUpload,
  revealLocalAttachment,
  saveLocalAttachment,
  writeLocalConversationCache,
} from '#/desktop/local-data';
import { useAuthStore } from '#/store';
import { useEducationAgentStore } from '#/store/education-agent';

import AgentChart from './components/AgentChart.vue';
import ToolPermissionCards from './components/ToolPermissionCards.vue';
import { isDeveloperRecord, splitAgentMessage } from './agent-message';

defineOptions({ name: 'EducationAgent' });

const agentSessions = useEducationAgentStore();
const authStore = useAuthStore();
const userStore = useUserStore();
const route = useRoute();
const router = useRouter();
const composerInputRef = ref<InputInstance>();
let unsubscribeQuickPrompt: (() => void) | undefined;
let copiedTimer: ReturnType<typeof setTimeout> | undefined;
const appVersion = ref('');
const updateChecking = ref(false);
const updateInfo = ref<DesktopUpdateCheckResult>();
const agentLinkStatus = ref<AgentLinkStatus>();
let unsubscribeAgentLinkStatus: (() => void) | undefined;
const agentLinkBadgeLabel = computed(() => {
  switch (agentLinkStatus.value?.state) {
    case 'online': {
      return '云端已连接';
    }
    case 'connecting': {
      return '云端连接中';
    }
    case 'error': {
      return '云端连接异常';
    }
    default: {
      return '云端未连接';
    }
  }
});
const agentLinkBadgeTitle = computed(() => {
  const status = agentLinkStatus.value;
  if (!status) return '';
  const detail = status.detail ? `（${status.detail}）` : '';
  return `云端编排链路：${agentLinkBadgeLabel.value}${detail}`;
});
const copiedMessageId = ref<number>();
const knowledgeDialogVisible = ref(false);
const knowledgeBases = ref<EducationAgentApi.KnowledgeBaseOption[]>([]);
const knowledgeBaseLoading = ref(false);
const knowledgeIngestFile = ref<EducationAgentApi.Attachment>();
const knowledgeIngestTitle = ref('');
const knowledgeSelectedId = ref<number>();
const knowledgeIngesting = ref(false);

async function loadAppVersion() {
  if (!isDesktopClient) return;
  try {
    const info = await getDesktopBridge()?.getAppInfo();
    appVersion.value = info?.version || '';
  } catch {
    appVersion.value = '';
  }
}

async function checkUpdate() {
  const bridge = getDesktopBridge();
  if (!bridge || updateChecking.value) return;
  updateChecking.value = true;
  updateInfo.value = undefined;
  try {
    const result = await bridge.checkUpdate();
    updateInfo.value = result;
    if (!result.error && !result.hasUpdate) ElMessage.success('当前已是最新版本');
  } catch {
    updateInfo.value = {
      checkedAt: Date.now(),
      currentVersion: appVersion.value || '未知',
      error: '检查更新失败，请稍后重试',
      hasUpdate: false,
    };
  } finally {
    updateChecking.value = false;
  }
}

function downloadUpdate() {
  const url = updateInfo.value?.downloadUrl;
  if (!url) {
    ElMessage.warning('更新包地址暂不可用，请前往官网下载');
    return;
  }
  void getDesktopBridge()?.openExternal(url);
}

const parsedMessageCache = new Map<string, ReturnType<typeof splitAgentMessage>>();

function messageParts(message: EducationAgentApi.Message) {
  const content = message.content || '';
  const cached = parsedMessageCache.get(content);
  if (cached) return cached;
  const parsed = splitAgentMessage(content);
  if (parsedMessageCache.size > 120) parsedMessageCache.clear();
  parsedMessageCache.set(content, parsed);
  return parsed;
}

function displayContent(message: EducationAgentApi.Message) {
  return messageParts(message).text;
}

// 只有助手明确进入“需要确认”流程时，才展示输入框或选项。
const CLARIFICATION_PROMPT = '为了给你准确结果，我还需要确认一下';
// 要求用户提供具体内容（姓名、学号、日期等）时展示输入框。
const INPUT_REQUEST_PATTERN =
  /(请提供|请发送|请上传|请输入|请填写|请补充|请告知|请给出|请回复|需要你提供|需要你输入|需要你发送|告诉我.{0,12}(姓名|学号|名字|名称|分数|成绩|日期|时间|班级|年级|学科|内容|信息|数量|金额))/;

interface AgentMessageInteraction {
  options: string[];
  showInput: boolean;
  showOptions: boolean;
}

/** 按回答内容决定展示选项、输入框、两者或都不展示。 */
function messageInteraction(
  message: EducationAgentApi.Message,
): AgentMessageInteraction {
  const { options, text } = messageParts(message);
  const isClarification = text.includes(CLARIFICATION_PROMPT);
  const asksInput = isClarification && INPUT_REQUEST_PATTERN.test(text);
  return {
    options,
    showInput: asksInput,
    showOptions: options.length >= 2,
  };
}

function messageCharts(message: EducationAgentApi.Message): AgentChartSpec[] {
  return messageParts(message).charts;
}

function visibleCitations(message: EducationAgentApi.Message) {
  return (message.citations || []).filter(
    (citation) =>
      !isDeveloperRecord(citation.documentName || '') &&
      !isDeveloperRecord(citation.knowledgeName || ''),
  );
}

const markdown = new MarkdownIt({
  breaks: true,
  html: false,
  linkify: true,
});
markdown.renderer.rules.table_open = () => '<div class="md-table-wrap"><table>';
markdown.renderer.rules.table_close = () => '</table></div>';
const markdownCache = new Map<string, string>();
const MATH_PATTERN =
  /(\$\$[\s\S]+?\$\$|\\\[[\s\S]+?\\\]|\\\([\s\S]+?\\\)|\$(?!\$)[^$\n]+?\$)/g;

function escapeHtml(value: string) {
  return value
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;');
}

function renderMathHtml(tex: string, displayMode: boolean) {
  try {
    return katex.renderToString(tex, {
      displayMode,
      strict: 'ignore',
      throwOnError: false,
      trust: false,
    });
  } catch {
    return `<code class="math-fallback">${escapeHtml(tex)}</code>`;
  }
}

/** 在 Markdown 渲染前保护数学公式，避免反斜杠被当作转义字符吞掉。 */
function renderMarkdownWithMath(text: string) {
  const formulas: string[] = [];
  const segments = text.split(/(```[\s\S]*?```|`[^`\n]*`)/);
  const protectedText = segments
    .map((segment, index) => {
      if (index % 2 === 1) return segment;
      return segment.replace(MATH_PATTERN, (match) => {
        let body = match;
        let displayMode = false;
        if (match.startsWith('$$')) {
          body = match.slice(2, -2);
          displayMode = true;
        } else if (match.startsWith('\\[')) {
          body = match.slice(2, -2);
          displayMode = true;
        } else if (match.startsWith('\\(')) {
          body = match.slice(2, -2);
        } else {
          body = match.slice(1, -1);
        }
        const token = `@@EDUMATH${formulas.length}@@`;
        formulas.push(renderMathHtml(body.trim(), displayMode));
        return token;
      });
    })
    .join('');

  let html = markdown.render(protectedText);
  html = html.replace(
    /<p>\s*@@EDUMATH(\d+)@@\s*<\/p>/g,
    (_match, index: string) => `<div class="math-display">${formulas[Number(index)] ?? ''}</div>`,
  );
  html = html.replace(
    /@@EDUMATH(\d+)@@/g,
    (_match, index: string) => formulas[Number(index)] ?? '',
  );
  return html;
}

function messageHasTable(message: EducationAgentApi.Message) {
  return /^\s*\|.*\|/m.test(displayContent(message));
}

function renderAssistantMarkdown(message: EducationAgentApi.Message) {
  const text = displayContent(message);
  const cached = markdownCache.get(text);
  if (cached !== undefined) return cached;
  const html = renderMarkdownWithMath(text);
  if (markdownCache.size > 120) markdownCache.clear();
  markdownCache.set(text, html);
  return html;
}

function handleMarkdownClick(event: MouseEvent) {
  const anchor = (event.target as HTMLElement)?.closest?.('a');
  if (!anchor) return;
  const href = anchor.getAttribute('href');
  if (!href || !/^https?:\/\//i.test(href)) return;
  event.preventDefault();
  const bridge = getDesktopBridge();
  if (bridge) {
    void bridge.openExternal(href);
    return;
  }
  window.open(href, '_blank', 'noopener');
}

function selectClarificationOption(option: string) {
  if (sending.value || !option.trim()) return;
  input.value = option;
  void nextTick(() => {
    composerInputRef.value?.focus();
    sendMessage();
  });
}

async function copyMessage(message: EducationAgentApi.Message) {
  const content = displayContent(message).trim();
  if (!content) return;
  try {
    await navigator.clipboard.writeText(content);
    copiedMessageId.value = message.id;
    if (copiedTimer) clearTimeout(copiedTimer);
    copiedTimer = setTimeout(() => {
      copiedMessageId.value = undefined;
    }, 1600);
  } catch {
    ElMessage.error('复制失败，请手动选择文本复制');
  }
}

async function handleLogout() {
  try {
    await ElMessageBox.confirm(
      '退出后需要重新登录，确定退出当前账号？',
      '退出登录',
      {
        cancelButtonText: '取消',
        confirmButtonText: '退出登录',
        type: 'warning',
      },
    );
  } catch {
    return;
  }
  await authStore.logout();
}
const {
  actions, activeConversationId, attachmentUploading, capabilities,
  conversations, identity, input, loading, messages, ownerScope, pendingAttachments,
  scopeVersion, selectedModelId, sending, streamErrors,
} = storeToRefs(agentSessions);

/** 最后一条助手消息要求澄清时，在输入框上方展示选项或补充提示。 */
const pendingClarification = computed(() => {
  if (sending.value) return undefined;
  const last = messages.value.at(-1);
  if (!last || last.type !== 'assistant') return undefined;
  const interaction = messageInteraction(last);
  if (!interaction.showOptions && !interaction.showInput) return undefined;
  return interaction;
});

const { isConversationStreaming, isMessageStreaming, loadConversations, reloadActions, stopGenerate } = agentSessions;
let pageActive = true;
const agentDialogs = new Set<symbol>();
async function withAgentDialog<T>(open: () => Promise<T>) {
  const dialog = Symbol('agent-dialog');
  agentDialogs.add(dialog);
  try { return await open(); } finally { agentDialogs.delete(dialog); }
}
function closeAgentDialogs() {
  if (agentDialogs.size) ElMessageBox.close();
  agentDialogs.clear();
}
onUnmounted(() => {
  pageActive = false;
  unsubscribeQuickPrompt?.();
  unsubscribeQuickPrompt = undefined;
  unsubscribeAgentLinkStatus?.();
  unsubscribeAgentLinkStatus = undefined;
  if (cacheTimer) clearTimeout(cacheTimer);
  if (copiedTimer) clearTimeout(copiedTimer);
  closeAgentDialogs();
});
const isCurrentScope = (scope: number) => pageActive && agentSessions.isCurrentScope(scope);
const isCurrentView = (scope: number, id?: number) => isCurrentScope(scope) && activeConversationId.value === id;
const models = ref<AiModelModelApi.Model[]>([]);
const selectedModelLabel = computed(() => {
  if (!selectedModelId.value) return '默认模型';
  return (
    models.value.find((item) => item.id === selectedModelId.value)?.name ||
    '已选模型'
  );
});
function selectModel(command: unknown) {
  const id = Number(command);
  selectedModelId.value = Number.isFinite(id) && id > 0 ? id : undefined;
}
const actionOperatingId = ref<number>();
const dropActive = ref(false);
let dragDepth = 0;
const auditVisible = ref(false);
const auditLoading = ref(false);
const audits = ref<EducationAgentApi.Audit[]>([]);
const qualityVisible = ref(false);
const qualityLoading = ref(false);
const qualityDays = ref(7);
const qualityStats = ref<EducationAgentApi.AuditStats>();
const qualityChartRef = ref<EchartsUIType>();
const { renderEcharts: renderQualityChart, getChartInstance } = useEcharts(qualityChartRef);
const attachmentInputRef = ref<HTMLInputElement>();
const scrollRef = ref<InstanceType<typeof ElScrollbar>>();
const sidebarCollapsed = ref(false);
const localFilePaths = reactive(new Map<number, string>());
const previewVisible = ref(false);
const previewFile = ref<EducationAgentApi.Attachment>();
const storageState = ref<null | {
  bytes: number;
  encrypted: boolean;
  encryption: string;
  path: string;
}>();
const cacheMessages = new Map<number, EducationAgentApi.Message[]>();
let cacheTimer: ReturnType<typeof setTimeout> | undefined;

const isAdminAccount = computed(() => {
  if (identity.value?.admin !== undefined) return identity.value.admin;
  // 后端尚未返回角色字段时，用登录态角色兜底，避免把超级管理员显示成普通教职工。
  return Array.isArray(userStore.userRoles) && userStore.userRoles.includes('super_admin');
});
const isTeacherAccount = computed(() => identity.value?.teacher === true);

const suggestions = computed(() => {
  if (identity.value?.audience === 'STUDENT') {
    return ['分析我本学期各科成绩变化', '查看我还没有掌握的错题', '查看我的学习计划和完成进度', '把我的学习任务完成数量更新为 1'];
  }
  if (identity.value?.audience === 'PARENT') {
    return ['查看我绑定的孩子', '分析孩子本学期各科成绩变化', '查看孩子的错题和学习计划', '查询孩子下一场考试的考场座位'];
  }
  if (isAdminAccount.value) {
    return ['查询全校教师和学生概况', '查看本学期考试与考场安排', '分析某个班级的成绩情况', '查询本校学生花名册'];
  }
  if (isTeacherAccount.value) {
    return ['查询我本学期的任课班级和学科', '查询最近一次考试的班级排名', '查看我班级学生的薄弱知识点', '帮我录入最近一次数学考试的成绩'];
  }
  return ['查询我负责的班级和学生', '查看本学期的教务安排', '根据本校规定，临时调课要走什么流程', '查看最近一次考试安排'];
});

const agentIdentityLabel = computed(() => {
  if (identity.value?.audience === 'STUDENT') return '学生学业助手';
  if (identity.value?.audience === 'PARENT') return '家长服务助手';
  if (isAdminAccount.value) return isTeacherAccount.value ? '管理员 · 教师' : '系统管理员';
  if (isTeacherAccount.value) return '任课教师';
  return '教务协调助手';
});

const userName = computed(() => userStore.userInfo?.nickname || userStore.userInfo?.username || '当前账号');
const userInitial = computed(() => userName.value.trim().slice(0, 1).toUpperCase());

const suggestionIcons = computed(() => {
  if (identity.value?.audience === 'STUDENT') {
    return ['lucide:trending-up', 'lucide:notebook-pen', 'lucide:list-checks', 'lucide:circle-check-big'];
  }
  if (identity.value?.audience === 'PARENT') {
    return ['lucide:users', 'lucide:chart-line', 'lucide:notebook-text', 'lucide:map-pin'];
  }
  if (isAdminAccount.value) {
    return ['lucide:users-round', 'lucide:calendar-days', 'lucide:chart-line', 'lucide:activity'];
  }
  if (isTeacherAccount.value) {
    return ['lucide:book-open-check', 'lucide:trophy', 'lucide:target', 'lucide:file-spreadsheet'];
  }
  return ['lucide:school', 'lucide:calendar-clock', 'lucide:book-open-check', 'lucide:clipboard-list'];
});

const activeConversationTitle = computed(() => {
  if (!activeConversationId.value) return '新对话';
  return conversations.value.find((item) => item.id === activeConversationId.value)?.title || '智慧教育助理';
});

async function loadQualityStats() {
  const scope = scopeVersion.value;
  if (!isCurrentScope(scope)) return;
  qualityLoading.value = true;
  try {
    const stats = await getEducationAgentAuditStats(qualityDays.value);
    if (!isCurrentScope(scope)) return;
    qualityStats.value = stats;
    await nextTick();
    if (!isCurrentScope(scope)) return;
    const daily = stats.daily;
    renderQualityChart({
      tooltip: { trigger: 'axis' },
      legend: { top: 0 },
      grid: { bottom: 30, left: 45, right: 20, top: 42 },
      xAxis: { type: 'category', data: daily.map((item) => item.date.slice(5)) },
      yAxis: [
        { type: 'value', minInterval: 1, name: '调用数' },
        { type: 'value', name: '耗时(ms)' },
      ],
      series: [
        { name: '调用数', type: 'bar', barMaxWidth: 34, data: daily.map((item) => item.callCount), itemStyle: { color: '#409eff', borderRadius: [4, 4, 0, 0] } },
        { name: '失败数', type: 'bar', barMaxWidth: 34, data: daily.map((item) => item.failureCount), itemStyle: { color: '#f56c6c', borderRadius: [4, 4, 0, 0] } },
        { name: '平均耗时', type: 'line', smooth: true, yAxisIndex: 1, data: daily.map((item) => item.averageDurationMs), itemStyle: { color: '#e6a23c' } },
      ],
    });
  } catch {
    if (isCurrentScope(scope)) ElMessage.error('统计信息暂时无法加载。');
  } finally {
    if (isCurrentScope(scope)) qualityLoading.value = false;
  }
}

async function openQualityStats() {
  qualityVisible.value = true;
  await loadQualityStats();
}

async function selectConversation(conversation: EducationAgentApi.Conversation) {
  const scope = scopeVersion.value;
  try {
    await agentSessions.selectConversation(conversation);
    if (isCurrentView(scope, conversation.id)) await scrollToBottom();
  } catch {
    if (isCurrentView(scope, conversation.id)) ElMessage.error('会话历史暂时无法加载。');
  }
}

function createConversation() { agentSessions.createConversation(); }

function handleNewChatQuery() {
  if (route.query.new !== '1') return;
  agentSessions.createConversation();
  void router.replace({ path: route.path, query: {} });
}

function formatFileSize(size: number) {
  if (size < 1024) return `${size} B`;
  if (size < 1024 * 1024) return `${(size / 1024).toFixed(1)} KB`;
  return `${(size / 1024 / 1024).toFixed(1)} MB`;
}

const UPLOAD_FILTERS = [
  {
    extensions: ['jpg', 'jpeg', 'png', 'gif', 'webp', 'pdf', 'doc', 'docx', 'xls', 'xlsx', 'ppt', 'pptx', 'txt', 'md', 'csv'],
    name: '文档与图片',
  },
];
const MAX_LOCAL_FILE_BYTES = 20 * 1024 * 1024;

function toBase64(buffer: ArrayBuffer) {
  const bytes = new Uint8Array(buffer);
  let binary = '';
  const chunkSize = 0x80_00;
  for (let index = 0; index < bytes.length; index += chunkSize) {
    binary += String.fromCharCode(...bytes.subarray(index, index + chunkSize));
  }
  return btoa(binary);
}

function fromBase64(value: string) {
  const binary = atob(value);
  const bytes = new Uint8Array(binary.length);
  for (let index = 0; index < binary.length; index += 1) {
    bytes[index] = binary.codePointAt(index) ?? 0;
  }
  return bytes;
}

function formatBytes(size: number) {
  if (size <= 0) return '0 B';
  if (size < 1024) return `${size} B`;
  if (size < 1024 * 1024) return `${(size / 1024).toFixed(1)} KB`;
  return `${(size / 1024 / 1024).toFixed(1)} MB`;
}

const storageSizeLabel = computed(() => formatBytes(storageState.value?.bytes ?? 0));
const storageEncryptionLabel = computed(() => storageState.value?.encryption || '未检测');

async function refreshStorageState() {
  if (!isDesktopClient) return;
  try {
    storageState.value = await loadStorageInfo();
  } catch {
    // 存储信息仅用于展示，不影响对话
  }
}

async function triggerAttachmentSelect() {
  const bridge = getDesktopBridge();
  if (!bridge) {
    attachmentInputRef.value?.click();
    return;
  }
  try {
    const result = await bridge.selectFile({ filters: UPLOAD_FILTERS, multi: true });
    if (result.canceled || !result.filePaths.length) return;
    const files: File[] = [];
    for (const filePath of result.filePaths) {
      try {
        const data = await readLocalFileForUpload(filePath);
        if (data) {
          files.push(new File([fromBase64(data.dataBase64)], data.name, { type: data.type }));
        }
      } catch (error) {
        ElMessage.error(error instanceof Error ? error.message : '读取文件失败');
      }
    }
    await uploadFiles(files);
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '选择文件失败');
  }
}

async function handleAttachmentSelect(event: Event) {
  const element = event.target as HTMLInputElement;
  const files = [...(element.files || [])];
  element.value = '';
  await uploadFiles(files);
}

async function saveLocalCopy(file: File, attachment: EducationAgentApi.Attachment) {
  if (!isDesktopClient || file.size > MAX_LOCAL_FILE_BYTES) return;
  try {
    const saved = await saveLocalAttachment({
      attachmentId: attachment.id,
      dataBase64: toBase64(await file.arrayBuffer()),
      name: file.name,
    });
    if (saved) {
      localFilePaths.set(attachment.id, saved.path);
      void refreshStorageState();
    }
  } catch {
    // 本地副本失败不影响云端上传与发送
  }
}

async function removePendingAttachment(id: number) {
  const filePath = localFilePaths.get(id);
  localFilePaths.delete(id);
  pendingAttachments.value = pendingAttachments.value.filter((item) => item.id !== id);
  if (filePath) {
    void deleteLocalAttachment(filePath).catch(() => undefined);
  }
}

async function openKnowledgeIngest(file: EducationAgentApi.Attachment) {
  if (file.kind === 'IMAGE' || !file.textExtracted) {
    ElMessage.warning('该附件没有可入库的文字内容，请上传 PDF、Word 或文本类文档');
    return;
  }
  knowledgeIngestFile.value = file;
  knowledgeIngestTitle.value = file.name.replace(/\.[^.]+$/, '');
  knowledgeSelectedId.value = undefined;
  knowledgeDialogVisible.value = true;
  if (knowledgeBases.value.length) return;
  knowledgeBaseLoading.value = true;
  try {
    knowledgeBases.value = await getEducationAgentKnowledgeBases();
  } catch {
    ElMessage.error('知识库列表加载失败，请稍后重试');
  } finally {
    knowledgeBaseLoading.value = false;
  }
}

async function submitKnowledgeIngest() {
  const file = knowledgeIngestFile.value;
  if (!file || knowledgeIngesting.value) return;
  if (!knowledgeSelectedId.value) {
    ElMessage.warning('请选择要写入的知识库');
    return;
  }
  knowledgeIngesting.value = true;
  try {
    await ingestEducationAgentAttachment({
      attachmentId: file.id,
      knowledgeId: knowledgeSelectedId.value,
      title: knowledgeIngestTitle.value.trim() || undefined,
    });
    ElMessage.success('附件已写入知识库');
    knowledgeDialogVisible.value = false;
  } catch {
    ElMessage.error('附件入库失败，请确认知识库可用后重试');
  } finally {
    knowledgeIngesting.value = false;
  }
}

function openAttachmentPreview(file: EducationAgentApi.Attachment) {
  previewFile.value = file;
  previewVisible.value = true;
}

async function revealAttachment(file: EducationAgentApi.Attachment) {
  const filePath = localFilePaths.get(file.id);
  if (!filePath) return;
  try {
    await revealLocalAttachment(filePath);
  } catch {
    ElMessage.error('无法定位本地文件');
  }
}

async function openStorageDir() {
  try {
    await openStorageDirectory();
  } catch {
    ElMessage.error('无法打开存储目录');
  }
}

async function openDesktopSettings() {
  const bridge = getDesktopBridge();
  if (!bridge) return;
  try {
    await bridge.openSettings();
  } catch {
    ElMessage.error('无法打开客户端设置');
  }
}

async function clearStorageCache() {
  try {
    await ElMessageBox.confirm(
      '将删除本机加密缓存的聊天记录，云端记录与已下载的附件不受影响。',
      '清空本地聊天缓存',
      {
        cancelButtonText: '取消',
        confirmButtonText: '清空',
        type: 'warning',
      },
    );
  } catch {
    return;
  }
  try {
    const result = await clearLocalConversationCache();
    cacheMessages.clear();
    await refreshStorageState();
    ElMessage.success(result.removed ? `已清理 ${result.removed} 个缓存文件` : '本地暂无聊天缓存');
  } catch {
    ElMessage.error('本地缓存清理失败');
  }
}

function hasDraggedFiles(event: DragEvent) {
  return Array.from(event.dataTransfer?.types ?? []).includes('Files');
}

function handleDragEnter(event: DragEvent) {
  if (!hasDraggedFiles(event)) return;
  dragDepth += 1;
  dropActive.value = true;
}

function handleDragOver(event: DragEvent) {
  if (hasDraggedFiles(event)) {
    event.preventDefault();
  }
}

function handleDragLeave(event: DragEvent) {
  if (!hasDraggedFiles(event)) return;
  dragDepth = Math.max(0, dragDepth - 1);
  if (dragDepth === 0) {
    dropActive.value = false;
  }
}

async function uploadFiles(files: File[]) {
  const scope = scopeVersion.value;
  if (!isCurrentScope(scope) || !files.length) return;
  const beforeIds = new Set(pendingAttachments.value.map((item) => item.id));
  const errors = await agentSessions.uploadAttachments(files);
  if (isCurrentScope(scope)) errors.forEach((error) => ElMessage.error(error));
  if (!isCurrentScope(scope)) return;
  // 服务端解析成功后，为每个文件保留一份本地副本，支持离线预览与在Finder中定位
  const added = pendingAttachments.value.filter((item) => !beforeIds.has(item.id));
  const used = new Set<number>();
  for (const file of files) {
    const target = added.find(
      (item) =>
        !used.has(item.id) && item.name === file.name && item.size === file.size,
    );
    if (!target) continue;
    used.add(target.id);
    await saveLocalCopy(file, target);
  }
}

async function handleDrop(event: DragEvent) {
  if (!event.dataTransfer?.files.length) return;
  event.preventDefault();
  dragDepth = 0;
  dropActive.value = false;
  await uploadFiles([...event.dataTransfer.files]);
}

async function handlePaste(event: ClipboardEvent) {
  const files = Array.from(event.clipboardData?.items ?? [])
    .filter((item) => item.kind === 'file')
    .map((item) => item.getAsFile())
    .filter((file): file is File => Boolean(file));
  if (!files.length) return;
  event.preventDefault();
  await uploadFiles(files);
}

function getMessageActions(messageId: number) {
  return actions.value.filter((item) => item.messageId === messageId);
}

function getActionStatus(action: EducationAgentApi.Action) {
  if (action.actionStatus === 1) return { label: '执行中', type: 'warning' as const };
  if (action.actionStatus === 2) return { label: '已执行', type: 'success' as const };
  if (action.actionStatus === 3) return { label: '已取消', type: 'info' as const };
  if (new Date(action.expiresAt).getTime() <= Date.now()) {
    return { label: '已过期', type: 'info' as const };
  }
  return { label: '待确认', type: 'warning' as const };
}

function parseActionPreview(action: EducationAgentApi.Action) {
  try {
    return JSON.parse(action.preview || '{}') as Record<string, any>;
  } catch {
    return {} as Record<string, any>;
  }
}

function paperCoverageText(points: { knowledgePointName: string; matchedCount: number }[]) {
  return points.map((point) => `${point.knowledgePointName} ${point.matchedCount} 题`).join('、');
}

const PREVIEW_LABELS: Record<string, string> = {
  bankName: '题库',
  className: '班级',
  count: '数量',
  endDate: '结束日期',
  examName: '考试',
  name: '名称',
  planTitle: '计划',
  startDate: '开始日期',
  studentName: '学生',
  subjectName: '学科',
  teacherName: '教师',
  title: '名称',
};

function visiblePreviewEntries(action: EducationAgentApi.Action) {
  return Object.entries(parseActionPreview(action)).filter(
    ([key, value]) =>
      Boolean(PREVIEW_LABELS[key]) &&
      value !== null &&
      value !== undefined &&
      value !== '' &&
      typeof value !== 'object',
  );
}

function previewLabel(key: string) {
  return PREVIEW_LABELS[key] || '详情';
}

function getActionMeta(action: EducationAgentApi.Action) {
  const metas: Record<string, { button: string; icon: string; title: string }> = {
    CREATE_LEARNING_PLAN: { icon: 'lucide:list-checks', title: '创建学习计划草案', button: '确认保存学习计划' },
    CREATE_STUDENT: { icon: 'lucide:graduation-cap', title: '创建学生档案草案', button: '确认创建学生' },
    CREATE_EXAM: { icon: 'lucide:file-check-2', title: '创建考试草案', button: '确认创建考试' },
    CREATE_QUESTION_BANK: { icon: 'lucide:library-big', title: '创建题库草案', button: '确认创建题库' },
    CREATE_EXAM_ROOM: { icon: 'lucide:door-open', title: '创建考场草案', button: '确认创建考场' },
    SAVE_STUDENT: { icon: 'lucide:graduation-cap', title: '保存学生档案草案', button: '确认保存学生' },
    SAVE_EXAM: { icon: 'lucide:file-check-2', title: '保存考试草案', button: '确认保存考试' },
    SAVE_QUESTION_BANK: { icon: 'lucide:library-big', title: '保存题库草案', button: '确认保存题库' },
    SAVE_QUESTION: { icon: 'lucide:list-checks', title: '保存题目草案', button: '确认保存题目' },
    BATCH_SAVE_QUESTION: { icon: 'lucide:list-plus', title: '批量录入题目草案', button: '确认写入题库' },
    SAVE_EXAM_PAPER: { icon: 'lucide:files', title: '考试组卷草案', button: '确认保存试卷' },
    START_GRADING_JOB: { icon: 'lucide:scan-line', title: '启动自动批改草案', button: '确认启动批改' },
    SAVE_HOMEWORK_GRADE: { icon: 'lucide:check-check', title: '作业评分草案', button: '确认写入评分' },
    SAVE_EXAM_ROOM: { icon: 'lucide:door-open', title: '保存考场草案', button: '确认保存考场' },
    GENERATE_EXAM_SEATS: { icon: 'lucide:layout-grid', title: '生成考场座位草案', button: '确认生成座位' },
    UPDATE_SELF_CONTACT: { icon: 'lucide:user-round-cog', title: '修改本人联系方式草案', button: '确认修改本人手机号' },
    UPDATE_MY_LEARNING_PROGRESS: { icon: 'lucide:list-checks', title: '更新学习任务进度草案', button: '确认更新学习进度' },
    DELETE_RESOURCE: { icon: 'lucide:trash-2', title: '删除数据草案', button: '确认删除' },
  };
  const configured = metas[action.actionType];
  if (configured) return configured;
  if (action.actionType === 'CREATE_TEACHER') {
    return { icon: 'lucide:user-round-plus', title: '创建教师档案草案', button: '确认创建教师档案' };
  }
  if (action.actionType === 'BATCH_SAVE_SCORE') {
    return { icon: 'lucide:sheet', title: '批量录入成绩草案', button: '确认录入成绩' };
  }
  return { icon: 'lucide:calendar-plus', title: '排课执行草案', button: '确认写入课表' };
}

function getActionSuccessMessage(action: EducationAgentApi.Action, resultId?: number) {
  if (resultId == null) return '操作已执行';
  if (action.actionType === 'CREATE_LEARNING_PLAN') return `学习计划已保存，记录 #${resultId}`;
  const labels: Record<string, string> = { CREATE_STUDENT: '学生档案', CREATE_EXAM: '考试', CREATE_QUESTION_BANK: '题库', CREATE_EXAM_ROOM: '考场', SAVE_STUDENT: '学生档案', SAVE_EXAM: '考试', SAVE_QUESTION_BANK: '题库', SAVE_QUESTION: '题目', SAVE_EXAM_PAPER: '试卷', SAVE_EXAM_ROOM: '考场' };
  const label = labels[action.actionType];
  if (label) return `${label}已保存，记录 #${resultId}`;
  if (action.actionType === 'GENERATE_EXAM_SEATS') return `考场座位已生成，共安排 ${resultId} 名学生`;
  if (action.actionType === 'CREATE_TEACHER') return `教师档案已创建，记录 #${resultId}`;
  if (action.actionType === 'BATCH_SAVE_QUESTION') return `已写入题库，共 ${resultId} 道题`;
  if (action.actionType === 'START_GRADING_JOB') return `批改任务已入队，任务 #${resultId}`;
  if (action.actionType === 'SAVE_HOMEWORK_GRADE') return '作业评分已保存';
  if (action.actionType === 'BATCH_SAVE_SCORE') return `成绩已录入，共 ${resultId} 条，排名已重新计算`;
  if (action.actionType === 'UPDATE_SELF_CONTACT') return '本人联系方式已更新';
  if (action.actionType === 'UPDATE_MY_LEARNING_PROGRESS') return `学习任务 #${resultId} 的进度已更新`;
  if (action.actionType === 'DELETE_RESOURCE') {
    const preview = parseActionPreview(action);
    return `已删除 ${resultId} 项${preview.resourceLabel || '数据'}`;
  }
  return `排课已写入，课表记录 #${resultId}`;
}

function formatWeekType(value?: number) {
  return value === 1 ? '单周' : value === 2 ? '双周' : '每周';
}

function formatDateTime(value?: number | string) {
  if (!value) return '-';
  if (typeof value === 'number') return new Date(value).toLocaleString('zh-CN', { hour12: false });
  return value.replace('T', ' ').slice(0, 16);
}

function questionTypeText(type?: number) {
  return ({ 1: '单选', 2: '多选', 3: '判断', 4: '填空', 5: '简答', 6: '计算', 7: '综合' } as Record<number, string>)[type ?? 0] ?? '其他';
}

function difficultyText(value?: number) {
  return ({ 1: '易', 2: '中', 3: '难' } as Record<number, string>)[value ?? 0] ?? '-';
}

async function confirmAction(action: EducationAgentApi.Action) {
  const scope = scopeVersion.value;
  const conversationId = activeConversationId.value;
  if (!isCurrentView(scope, action.conversationId)) return;
  const deleting = action.actionType === 'DELETE_RESOURCE';
  try { await withAgentDialog(() => ElMessageBox.confirm(
    deleting
      ? '确认删除清单中的数据吗？删除后不可恢复，系统会使用当前账号重新鉴权并校验数据范围。'
      : '确认执行该操作草案吗？系统会使用当前账号重新鉴权并校验业务数据。',
    getActionMeta(action).title,
    { confirmButtonText: deleting ? '确认删除' : '确认写入', cancelButtonText: '返回检查', type: 'warning' },
  )); } catch { return; }
  if (!isCurrentView(scope, conversationId)) return;
  actionOperatingId.value = action.id;
  try {
    const receipt = await decideEducationAgentAction(action, true);
    void refreshApprovalContinuation(receipt.approvalId, action.conversationId, scope);
    if (!isCurrentView(scope, conversationId)) return;
    ElMessage.success(getActionSuccessMessage(action, receipt.resultId));
    await reloadActions(conversationId);
  } catch (error) {
    // 接口层已显示服务端的失败原因（如题目已变化、需重新生成），避免用通用提示盖住。
    if (isCurrentView(scope, conversationId) && error instanceof Error && !('response' in error)) {
      ElMessage.error(error.message || '操作未能完成，请检查草案状态后重试。');
    }
  } finally {
    if (isCurrentScope(scope) && actionOperatingId.value === action.id) actionOperatingId.value = undefined;
  }
}

async function refreshApprovalContinuation(approvalId: string, conversationId: number, scope: number) {
  try {
    const current = () => isCurrentView(scope, conversationId);
    if (!agentSessions.isCurrentScope(scope)) return;
    const result = await agentSessions.followApproval(approvalId, conversationId);
    if (!current() || !result) return;
    if (result.message) ElMessage.warning(result.message);
    if (result.status === 'COMPLETED') await scrollToBottom();
  } catch {
    if (isCurrentView(scope, conversationId)) ElMessage.warning('后续分析结果暂未刷新。');
  }
}

async function cancelAction(action: EducationAgentApi.Action) {
  const scope = scopeVersion.value;
  const conversationId = activeConversationId.value;
  if (!isCurrentView(scope, action.conversationId)) return;
  try { await withAgentDialog(() => ElMessageBox.confirm('确认取消该操作草案吗？取消后不能再执行。', '取消草案', {
    confirmButtonText: '确认取消',
    cancelButtonText: '返回',
    type: 'warning',
  })); } catch { return; }
  if (!isCurrentView(scope, conversationId)) return;
  actionOperatingId.value = action.id;
  try {
    await decideEducationAgentAction(action, false);
    if (!isCurrentView(scope, conversationId)) return;
    ElMessage.success('操作草案已取消');
    await reloadActions(conversationId);
  } catch {
    if (isCurrentView(scope, conversationId)) ElMessage.error('取消操作未能完成，请检查草案状态后重试。');
  } finally {
    if (isCurrentScope(scope) && actionOperatingId.value === action.id) actionOperatingId.value = undefined;
  }
}

async function openAudit() {
  const scope = scopeVersion.value;
  const conversationId = activeConversationId.value;
  if (!conversationId || !isCurrentScope(scope)) return;
  auditVisible.value = true;
  auditLoading.value = true;
  try {
    const values = await getEducationAgentAudits(conversationId);
    if (isCurrentView(scope, conversationId)) audits.value = values;
  } catch {
    if (isCurrentView(scope, conversationId)) ElMessage.error('审计信息暂时无法加载。');
  } finally {
    if (isCurrentView(scope, conversationId)) auditLoading.value = false;
  }
}

async function submitFeedback(message: EducationAgentApi.Message, rating: -1 | 1) {
  const scope = scopeVersion.value;
  const conversationId = activeConversationId.value;
  if (!isCurrentView(scope, message.conversationId)) return;
  if (message.id <= 0) return;
  let reason: string | undefined;
  if (rating === -1) {
    try {
      const result = await withAgentDialog(() => ElMessageBox.prompt(
        '请简要说明哪里需要改进，这会用于后续模型评测（选填）。',
        '评价 Agent 回答',
        {
          confirmButtonText: '提交评价',
          cancelButtonText: '取消',
          inputPlaceholder: '例如：数据不准确、没有引用、答非所问',
          inputValidator: (value) => !value || value.length <= 500 || '最多输入 500 个字符',
        },
      ));
      reason = result.value?.trim() || undefined;
    } catch {
      return;
    }
  }
  if (!isCurrentView(scope, conversationId)) return;
  try { await saveEducationAgentFeedback({ messageId: message.id, rating, reason }); }
  catch {
    if (isCurrentView(scope, conversationId)) ElMessage.error('评价暂时无法提交，请稍后重试。');
    return;
  }
  if (!isCurrentView(scope, conversationId)) return;
  message.feedbackRating = rating;
  message.feedbackReason = reason;
  ElMessage.success('感谢反馈，我们会持续改进');
}

function formatScope(value: string) {
  try {
    const scope = JSON.parse(value || '{}');
    if (scope.allSchool) return '全校';
    const parts = [
      scope.campusIds?.length ? `校区 ${scope.campusIds.join(',')}` : '',
      scope.gradeIds?.length ? `年级 ${scope.gradeIds.join(',')}` : '',
      scope.classIds?.length ? `班级 ${scope.classIds.join(',')}` : '',
    ].filter(Boolean);
    return parts.join('；') || '仅本人关联数据';
  } catch {
    return value || '-';
  }
}

async function removeConversation(conversation: EducationAgentApi.Conversation) {
  const scope = scopeVersion.value;
  if (!isCurrentScope(scope)) return;
  if (isConversationStreaming(conversation.id)) {
    ElMessage.warning('该会话仍在生成，请先进入会话并手动停止');
    return;
  }
  try { await withAgentDialog(() => ElMessageBox.confirm(`确认删除会话“${conversation.title}”吗？`, '删除会话', {
    type: 'warning',
  })); } catch { return; }
  if (!isCurrentScope(scope) || isConversationStreaming(conversation.id)) return;
  try {
    await deleteEducationAgentConversation(conversation.id);
    if (!isCurrentScope(scope)) return;
    agentSessions.forgetConversation(conversation.id);
    await loadConversations();
  } catch {
    if (isCurrentScope(scope)) ElMessage.error('会话删除失败，请稍后重试。');
  }
}

function applyQuickPrompt(text: string) {
  const value = text.trim();
  if (!value) {
    return;
  }
  input.value = value;
  void nextTick(() => composerInputRef.value?.focus());
  void consumeDesktopQuickPrompt();
}

function openGradingWorkspace() {
  void router.push({ name: 'EducationScanAssistant' });
}

function openWhiteboardWorkspace() {
  // 直接进入 PC 端教学白板列表（EduWhiteboard），复用列表页的筛选、卡片与返回按钮。
  // 菜单未授权时该路由不会被注册，退回到轻量工作台，避免点按钮无反应。
  if (router.resolve({ name: 'EduWhiteboard' }).matched.length > 0) {
    void router.push({ name: 'EduWhiteboard' });
    return;
  }
  void router.push({ name: 'EduWhiteboardWorkspace' });
}

function sendMessage() {
  agentSessions.sendMessage();
  void scrollToBottom();
}

function handleKeydown(event: Event | KeyboardEvent) {
  if (!(event instanceof KeyboardEvent)) return;
  if (event.key === 'Enter' && !event.shiftKey) {
    event.preventDefault();
    sendMessage();
  }
}

async function scrollToBottom() {
  await nextTick();
  scrollRef.value?.setScrollTop(999999);
}

async function hydrateFromLocalCache() {
  const scopeKey = ownerScope.value;
  if (!isDesktopClient || !scopeKey) return;
  try {
    const result = await readLocalConversationCache(scopeKey);
    if (!result?.cache) return;
    const conversations = Array.isArray(result.cache.conversations)
      ? (result.cache.conversations as EducationAgentApi.Conversation[])
      : [];
    const messagesByConversation: Record<string, EducationAgentApi.Message[]> = {};
    for (const [key, values] of Object.entries(result.cache.messages ?? {})) {
      if (Array.isArray(values)) {
        messagesByConversation[key] = values as EducationAgentApi.Message[];
      }
    }
    agentSessions.hydrateLocalCache({
      conversations,
      lastActiveConversationId: result.cache.lastActiveConversationId,
      messages: messagesByConversation,
    });
  } catch {
    // 本地缓存损坏时静默回退到服务端数据
  }
}

function scheduleLocalCacheSave() {
  if (!isDesktopClient || !ownerScope.value) return;
  if (cacheTimer) clearTimeout(cacheTimer);
  cacheTimer = setTimeout(() => {
    void flushLocalCache();
  }, 1200);
}

async function flushLocalCache() {
  const scopeKey = ownerScope.value;
  if (!isDesktopClient || !scopeKey) return;
  // 生成过程中频繁写入会拖慢界面，等待本轮回答结束再落盘
  if (sending.value) {
    scheduleLocalCacheSave();
    return;
  }
  if (activeConversationId.value !== undefined) {
    cacheMessages.set(activeConversationId.value, messages.value);
  }
  const cachedConversations = conversations.value.slice(0, 30);
  const allowed = new Set(cachedConversations.map((conversation) => conversation.id));
  const messagesByConversation: Record<string, EducationAgentApi.Message[]> = {};
  let budget = 400;
  for (const [id, values] of cacheMessages) {
    if (!allowed.has(id) || budget <= 0) continue;
    const slice = values.slice(-Math.min(200, budget));
    messagesByConversation[String(id)] = slice;
    budget -= slice.length;
  }
  try {
    await writeLocalConversationCache(scopeKey, {
      conversations: cachedConversations,
      lastActiveConversationId: activeConversationId.value,
      messages: messagesByConversation,
      updatedAt: Date.now(),
    });
    void refreshStorageState();
  } catch (error) {
    console.warn('[cache] write failed', error);
  }
}

async function initializePage() {
  const scope = scopeVersion.value;
  if (!isCurrentScope(scope)) return;
  await hydrateFromLocalCache();
  if (!isCurrentScope(scope)) return;
  try {
    const [availableModels] = await Promise.all([
      getModelSimpleList(AiModelTypeEnum.CHAT), agentSessions.initialize(),
    ]);
    if (isCurrentScope(scope)) models.value = availableModels;
  } catch {
    if (isCurrentScope(scope)) ElMessage.error('Agent 会话信息暂时无法加载，请稍后重试。');
  }
}

// Rendering observers belong to the page; transport/timers belong only to Pinia.
watch(() => [messages.value, messages.value.at(-1)?.content], () => { void scrollToBottom(); }, { flush: 'post' });
watch([conversations, messages, activeConversationId], scheduleLocalCacheSave, { deep: true });
watch(scopeVersion, () => {
  closeAgentDialogs();
  getChartInstance()?.clear();
  models.value = [];
  audits.value = [];
  qualityStats.value = undefined;
  auditVisible.value = false;
  qualityVisible.value = false;
  auditLoading.value = false;
  qualityLoading.value = false;
  actionOperatingId.value = undefined;
  cacheMessages.clear();
  localFilePaths.clear();
  previewVisible.value = false;
}, { flush: 'sync' });
watch(ownerScope, (scope) => { if (scope) void initializePage(); });
watch(() => route.query.new, handleNewChatQuery);
onMounted(() => {
  void initializePage();
  handleNewChatQuery();
  void refreshStorageState();
  void loadAppVersion();
  unsubscribeQuickPrompt = onDesktopQuickPrompt(applyQuickPrompt);
  void consumeDesktopQuickPrompt().then((text) => {
    if (text) {
      applyQuickPrompt(text);
    }
  });
  if (isDesktopClient) {
    const toolsBridge = getDesktopToolsBridge();
    if (toolsBridge) {
      unsubscribeAgentLinkStatus = toolsBridge.onAgentLinkStatus((status) => {
        agentLinkStatus.value = status;
      });
      void toolsBridge
        .getAgentLinkStatus()
        .then((status) => {
          agentLinkStatus.value = status;
        })
        .catch(() => undefined);
    }
  }
});
</script>

<template>
  <Page auto-content-height content-class="p-0">
    <div
      class="agent-shell"
      @dragenter="handleDragEnter"
      @dragleave="handleDragLeave"
      @dragover="handleDragOver"
      @drop="handleDrop"
      @paste="handlePaste"
    >
      <div v-if="dropActive" class="drop-overlay">
        <div class="drop-card">
          <IconifyIcon icon="lucide:upload-cloud" />
          <strong>松开以上传文件</strong>
          <small>支持图片、PDF、Word、Excel、PPT、文本等格式</small>
        </div>
      </div>
      <ToolPermissionCards />
      <aside class="conversation-panel" :class="{ collapsed: sidebarCollapsed }">
        <div class="panel-title">
          <div class="brand">
            <img alt="" class="brand-mark" src="/desktop-logo.svg" />
            <div class="brand-text">
              <strong>智慧教育</strong>
              <small>Agent</small>
            </div>
          </div>
          <button class="new-chat-button" type="button" @click="createConversation">
            <IconifyIcon icon="lucide:square-pen" />
            <span>新对话</span>
          </button>
        </div>
        <div class="history-label">历史对话</div>
        <ElScrollbar class="conversation-scroll">
          <button
            v-for="item in conversations"
            :key="item.id"
            class="conversation-item"
            :class="{ active: item.id === activeConversationId }"
            @click="selectConversation(item)"
          >
            <IconifyIcon
              v-if="isConversationStreaming(item.id)"
              class="streaming-icon"
              icon="lucide:loader-circle"
            />
            <span>{{ item.title }}</span>
            <IconifyIcon
              class="delete-icon"
              icon="lucide:trash-2"
              @click.stop="removeConversation(item)"
            />
          </button>
          <div v-if="!conversations.length" class="history-empty">
            <IconifyIcon icon="lucide:message-square-dashed" />
            <span>还没有历史会话</span>
          </div>
        </ElScrollbar>
        <div class="sidebar-footer">
          <ElPopover
            :width="248"
            placement="top-start"
            trigger="click"
            popper-class="agent-user-popover"
          >
            <template #reference>
              <button class="user-chip" :title="userName" type="button">
                <span class="user-initial">{{ userInitial }}</span>
                <span class="user-meta">
                  <strong>{{ userName }}</strong>
                  <small>{{ agentIdentityLabel }}</small>
                </span>
                <IconifyIcon class="chip-chevron" icon="lucide:chevrons-up-down" />
              </button>
            </template>
            <div class="user-panel">
              <div class="user-panel-head">
                <span class="user-initial">{{ userInitial }}</span>
                <div class="user-panel-name">
                  <strong>{{ userName }}</strong>
                  <small>{{ userStore.userInfo?.username || '当前账号' }}</small>
                </div>
                <ElTag effect="plain" size="small">{{ agentIdentityLabel }}</ElTag>
              </div>
              <div class="user-panel-list">
                <div class="user-panel-row">
                  <span><IconifyIcon icon="lucide:shield-check" /> 数据权限</span>
                  <b>按当前账号授权</b>
                </div>
                <div class="user-panel-row">
                  <span><IconifyIcon icon="lucide:history" /> 历史会话</span>
                  <b>{{ conversations.length }} 个</b>
                </div>
                <div class="user-panel-row">
                  <span><IconifyIcon icon="lucide:scan-eye" /> 图片与文件</span>
                  <b>{{ identity?.multimodalEnabled ? '已启用' : '仅文本' }}</b>
                </div>
              </div>
              <button class="user-panel-logout" type="button" @click="handleLogout">
                <IconifyIcon icon="lucide:log-out" />
                <span>退出登录</span>
              </button>
            </div>
          </ElPopover>
        </div>
      </aside>

      <main class="chat-panel">
        <header class="chat-header">
          <div class="chat-title">
            <button
              class="agent-icon-button"
              title="收起/展开历史会话"
              type="button"
              @click="sidebarCollapsed = !sidebarCollapsed"
            >
              <IconifyIcon :icon="sidebarCollapsed ? 'lucide:panel-left-open' : 'lucide:panel-left-close'" />
            </button>
            <strong>{{ activeConversationTitle }}</strong>
            <span v-if="capabilities?.vectorReady" class="ready-state">
              <i></i>学校知识库
            </span>
          </div>
          <div class="header-actions">
            <button
              v-if="isDesktopClient"
              class="grading-shortcut"
              title="打开试卷批改工作台"
              type="button"
              @click="openGradingWorkspace"
            >
              <IconifyIcon icon="lucide:file-check-2" />
              <span>试卷批改</span>
            </button>
            <button
              v-if="isDesktopClient"
              class="grading-shortcut"
              title="打开教学白板工作台"
              type="button"
              @click="openWhiteboardWorkspace"
            >
              <IconifyIcon icon="lucide:presentation" />
              <span>教学白板</span>
            </button>
            <span
              v-if="isDesktopClient && agentLinkStatus"
              class="link-badge"
              :class="`is-${agentLinkStatus.state}`"
              :title="agentLinkBadgeTitle"
            >
              <i></i>{{ agentLinkBadgeLabel }}
            </span>
            <span class="identity-pill">{{ agentIdentityLabel }}</span>
            <ElPopover placement="bottom-end" :width="320" trigger="click">
              <template #reference>
                <button class="agent-icon-button" title="更多设置" type="button">
                  <IconifyIcon icon="lucide:settings-2" />
                </button>
              </template>
              <div class="settings-panel">
                <strong>对话设置</strong>
                <div class="setting-note"><IconifyIcon icon="lucide:sparkles" /> 模型可在输入框右下角切换</div>
                <div class="setting-row">
                  <span><b>智能检索与协作</b><small>自动检索学校资料并核对回答依据</small></span>
                  <ElTag effect="plain" type="success">已启用</ElTag>
                </div>
                <div class="setting-note"><IconifyIcon icon="lucide:shield-check" /> 数据写入前需要人工确认</div>
                <div class="setting-row">
                  <span><b>本地加密存储</b><small>{{ storageEncryptionLabel }} · {{ storageSizeLabel }}</small></span>
                  <ElTag :type="storageState?.encrypted ? 'success' : 'warning'" effect="plain">
                    {{ storageState?.encrypted ? '已加密' : '未加密' }}
                  </ElTag>
                </div>
                <div v-if="isDesktopClient" class="setting-row">
                  <span>
                    <b>客户端设置</b>
                    <small>设备与打印机、服务器、启动选项</small>
                  </span>
                  <ElButton size="small" @click="openDesktopSettings">
                    <IconifyIcon icon="lucide:settings-2" /> 打开
                  </ElButton>
                </div>
                <div v-if="appVersion" class="setting-row">
                  <span><b>软件更新</b><small>当前版本 v{{ appVersion }}</small></span>
                  <ElButton :loading="updateChecking" size="small" @click="checkUpdate">检查更新</ElButton>
                </div>
                <div v-if="updateInfo" class="setting-update">
                  <div v-if="updateInfo.error" class="setting-note warn">
                    <IconifyIcon icon="lucide:cloud-off" /> {{ updateInfo.error }}
                  </div>
                  <template v-else-if="updateInfo.hasUpdate">
                    <span>发现新版本 v{{ updateInfo.latestVersion }}</span>
                    <ElButton size="small" type="primary" @click="downloadUpdate">
                      <IconifyIcon icon="lucide:download" /> 立即更新
                    </ElButton>
                  </template>
                  <div v-else class="setting-note">
                    <IconifyIcon icon="lucide:check-circle-2" /> 已是最新版本
                  </div>
                </div>
                <div class="setting-buttons">
                  <ElButton @click="openStorageDir">
                    <IconifyIcon icon="lucide:folder-open" /> 存储目录
                  </ElButton>
                  <ElButton @click="clearStorageCache">
                    <IconifyIcon icon="lucide:eraser" /> 清空缓存
                  </ElButton>
                </div>
                <div v-if="isAdminAccount" class="setting-buttons">
                  <ElButton :disabled="!activeConversationId" @click="openAudit">
                    <IconifyIcon icon="lucide:scan-search" /> 调用审计
                  </ElButton>
                  <ElButton @click="openQualityStats">
                    <IconifyIcon icon="lucide:chart-no-axes-combined" /> 运行质量
                  </ElButton>
                </div>
              </div>
            </ElPopover>
          </div>
        </header>

        <ElScrollbar ref="scrollRef" class="message-scroll">
          <ElSkeleton v-if="loading" :rows="6" animated />
          <div v-else-if="!messages.length" class="welcome">
            <div class="welcome-mark">
              <img alt="" src="/desktop-logo.svg" />
            </div>
            <h2>你好，我是智慧教育 Agent</h2>
            <p>查询校务与学情、阅读文件和图片，也可以帮你完成需要确认的数据录入。</p>
            <div class="suggestions">
              <button
                v-for="(item, index) in suggestions"
                :key="item"
                :style="{ '--enter-delay': `${index * 60}ms` }"
                type="button"
                @click="input = item"
              >
                <span class="suggestion-icon">
                  <IconifyIcon :icon="suggestionIcons[index] || 'lucide:sparkles'" />
                </span>
                <span class="suggestion-text">{{ item }}</span>
                <IconifyIcon class="suggestion-arrow" icon="lucide:arrow-up-right" />
              </button>
            </div>
            <div class="welcome-foot">
              <IconifyIcon icon="lucide:shield-check" />
              回答遵循当前账号的数据权限，写入操作需要你确认
            </div>
          </div>
          <div v-else class="message-list">
            <div v-for="message in messages" :key="message.id" class="message-row" :class="message.type">
              <div v-if="message.type === 'assistant'" class="avatar assistant-avatar">
                <img alt="" src="/desktop-logo.svg" />
              </div>
              <div
                class="message-bubble"
                :class="{
                  'has-chart': message.type === 'assistant' && messageCharts(message).length > 0,
                  'has-table': message.type === 'assistant' && messageHasTable(message),
                }"
              >
                <div v-if="message.attachments?.length" class="message-attachments">
                  <a v-for="file in message.attachments" :key="file.id" :href="file.url" target="_blank">
                    <img v-if="file.kind === 'IMAGE'" :alt="file.name" :src="file.url" />
                    <IconifyIcon v-else icon="lucide:file-text" />
                    <span>{{ file.name }}</span>
                  </a>
                </div>
                <span v-if="message.type === 'assistant' && !message.content" class="typing">正在分析教育数据…</span>
                <template v-else-if="message.type === 'assistant'">
                  <div
                    class="message-markdown"
                    v-html="renderAssistantMarkdown(message)"
                    @click="handleMarkdownClick"
                  ></div>
                  <AgentChart
                    v-for="(chart, index) in messageCharts(message)"
                    :key="`${message.id}-chart-${index}`"
                    :spec="chart"
                  />
                  <i v-if="isMessageStreaming(message)" class="typing-cursor"></i>
                </template>
                <span v-else>{{ message.content }}</span>
                <div v-if="streamErrors.has(message.id)" class="stream-error" role="status">
                  {{ streamErrors.get(message.id) }}
                </div>
                <div v-if="visibleCitations(message).length" class="citations">
                  <div class="citation-title">
                    <IconifyIcon icon="lucide:book-open-check" />
                    本校知识引用（{{ visibleCitations(message).length }}）
                  </div>
                  <details v-for="(citation, index) in visibleCitations(message)" :key="citation.segmentId">
                    <summary>[{{ index + 1 }}] {{ citation.documentName }}</summary>
                    <p>{{ citation.excerpt }}</p>
                    <small>{{ citation.knowledgeName }}</small>
                  </details>
                </div>
                <div v-if="message.type === 'assistant' && message.content && message.id > 0" class="feedback-bar">
                  <span>{{ message.feedbackRating ? '已评价' : '这个回答有帮助吗？' }}</span>
                  <ElButton
                    :class="{ selected: message.feedbackRating === 1 }"
                    circle
                    size="small"
                    text
                    title="有帮助"
                    @click="submitFeedback(message, 1)"
                  >
<IconifyIcon icon="lucide:thumbs-up" />
</ElButton>
                  <ElButton
                    :class="{ selected: message.feedbackRating === -1 }"
                    circle
                    size="small"
                    text
                    title="需要改进"
                    @click="submitFeedback(message, -1)"
                  >
<IconifyIcon icon="lucide:thumbs-down" />
</ElButton>
                  <ElButton
                    circle
                    size="small"
                    text
                    :title="copiedMessageId === message.id ? '已复制' : '复制回答'"
                    @click="copyMessage(message)"
                  >
                    <IconifyIcon :icon="copiedMessageId === message.id ? 'lucide:check' : 'lucide:copy'" />
                  </ElButton>
                  <small v-if="message.feedbackReason">{{ message.feedbackReason }}</small>
                </div>
                <div
                  v-for="action in getMessageActions(message.id)"
                  :key="action.id"
                  class="action-card"
                >
                  <div class="action-title">
                    <span>
                      <IconifyIcon :icon="getActionMeta(action).icon" />
                      {{ getActionMeta(action).title }}
                    </span>
                    <ElTag :type="getActionStatus(action).type" effect="plain" size="small">
                      {{ getActionStatus(action).label }}
                    </ElTag>
                  </div>
                  <div v-if="action.actionType === 'CREATE_SCHEDULE'" class="action-grid">
                    <span v-if="parseActionPreview(action).teacherName">教师：{{ parseActionPreview(action).teacherName }}</span>
                    <span v-if="parseActionPreview(action).className">班级：{{ parseActionPreview(action).className }}</span>
                    <span v-if="parseActionPreview(action).subjectName">学科：{{ parseActionPreview(action).subjectName }}</span>
                    <span>周{{ action.weekDay }} · 第 {{ action.lessonNo }} 节</span>
                    <span>{{ action.startTime }}–{{ action.endTime }}</span>
                    <span>第 {{ action.startWeek }}–{{ action.endWeek }} 周</span>
                    <span>{{ formatWeekType(action.weekType) }}</span>
                    <span v-if="action.classroom">教室：{{ action.classroom }}</span>
                  </div>
                  <div v-else-if="action.actionType === 'CREATE_TEACHER'" class="action-grid">
                    <span>员工：{{ parseActionPreview(action).teacherName || '-' }}</span>
                    <span>教师编号：{{ parseActionPreview(action).teacherNo || '-' }}</span>
                    <span>职称：{{ parseActionPreview(action).professionalTitle || '-' }}</span>
                    <span>专业特长：{{ parseActionPreview(action).specialty || '-' }}</span>
                    <span>状态：{{ parseActionPreview(action).status === 0 ? '启用' : '停用' }}</span>
                  </div>
                  <div v-else-if="action.actionType === 'CREATE_LEARNING_PLAN'" class="score-preview">
                    <div class="action-grid">
                      <span>学生：{{ parseActionPreview(action).studentName }}</span>
                      <span>学科：{{ parseActionPreview(action).subjectName }}</span>
                      <span>计划：{{ parseActionPreview(action).planTitle }}</span>
                      <span>{{ parseActionPreview(action).startDate }} 至 {{ parseActionPreview(action).endDate }}</span>
                    </div>
                    <p class="whitespace-pre-wrap">{{ parseActionPreview(action).planContent }}</p>
                    <ElTable :data="parseActionPreview(action).items || []" border max-height="260" size="small">
                      <ElTableColumn label="学习任务" prop="itemTitle" min-width="240" />
                      <ElTableColumn label="目标次数" prop="expectedCount" width="100" />
                    </ElTable>
                    <small>新计划进度为 0；这里是建议草案，确认后才会写入正式学习计划。</small>
                  </div>
                  <div v-else-if="action.actionType === 'BATCH_SAVE_QUESTION'" class="score-preview">
                    <div class="score-summary">
                      {{ parseActionPreview(action).createBank ? '新建题库' : '题库' }}：{{
                        parseActionPreview(action).bankName || '当前题库'
                      }}，共 {{ parseActionPreview(action).count || 0 }} 道题
                    </div>
                    <ElTable
                      :data="parseActionPreview(action).questions || []"
                      border
                      max-height="260"
                      size="small"
                    >
                      <ElTableColumn label="题型" width="76">
                        <template #default="{ row }">{{ questionTypeText(row.questionType) }}</template>
                      </ElTableColumn>
                      <ElTableColumn label="难度" width="76">
                        <template #default="{ row }">{{ difficultyText(row.difficultyLevel) }}</template>
                      </ElTableColumn>
                      <ElTableColumn label="默认分值" prop="defaultScore" width="90" />
                      <ElTableColumn label="题干" min-width="260" prop="stem" show-overflow-tooltip />
                      <ElTableColumn
                        v-if="parseActionPreview(action).sourceMessageId"
                        label="答案"
                        min-width="140"
                        prop="answer"
                        show-overflow-tooltip
                      />
                    </ElTable>
                    <small>确认后将写入题库。可在题库页面核对每道题的完整内容。</small>
                  </div>
                  <div v-else-if="action.actionType === 'SAVE_EXAM_PAPER' && parseActionPreview(action).questions" class="score-preview">
                    <div class="score-summary">
                      {{ parseActionPreview(action).name || '智能组卷' }} ·
                      共 {{ parseActionPreview(action).questionCount || 0 }} 题 ·
                      总分 {{ parseActionPreview(action).totalScore }} /
                      满分 {{ parseActionPreview(action).examFullScore }}
                    </div>
                    <div v-if="parseActionPreview(action).sections?.length" class="score-summary">
                      <span
                        v-for="section in parseActionPreview(action).sections"
                        :key="section.sectionName"
                        class="mr-3"
                      >
                        {{ section.sectionName }}：{{ section.selectedCount }}/{{ section.requestedCount }} 题，
                        易/中/难 {{ section.selectedEasyCount }}/{{ section.selectedMediumCount }}/{{ section.selectedHardCount }}
                        <template v-if="section.knowledgeCoverage?.length">
                          （{{ paperCoverageText(section.knowledgeCoverage) }}）
                        </template>
                      </span>
                    </div>
                    <div v-if="parseActionPreview(action).knowledgeCoverage?.length" class="score-summary">
                      知识点覆盖：
                      <span
                        v-for="point in parseActionPreview(action).knowledgeCoverage"
                        :key="point.knowledgePointId"
                        class="mr-3"
                      >
                        {{ point.knowledgePointName }} {{ point.matchedCount }} 题
                      </span>
                    </div>
                    <ElAlert
                      v-if="(parseActionPreview(action).warnings || []).length"
                      :closable="false"
                      show-icon
                      type="warning"
                    >
                      <div
                        v-for="warning in parseActionPreview(action).warnings"
                        :key="warning"
                      >
                        {{ warning }}
                      </div>
                    </ElAlert>
                    <ElTable
                      :data="parseActionPreview(action).questions || []"
                      border
                      max-height="280"
                      size="small"
                    >
                      <ElTableColumn label="题号" prop="questionNo" width="70" />
                      <ElTableColumn label="大题" min-width="110" prop="sectionName" show-overflow-tooltip />
                      <ElTableColumn label="题型" width="76">
                        <template #default="{ row }">{{ questionTypeText(row.questionType) }}</template>
                      </ElTableColumn>
                      <ElTableColumn label="难度" width="76">
                        <template #default="{ row }">{{ difficultyText(row.difficultyLevel) }}</template>
                      </ElTableColumn>
                      <ElTableColumn label="分值" prop="score" width="70" />
                      <ElTableColumn label="题干" min-width="240" prop="stem" show-overflow-tooltip />
                      <ElTableColumn label="知识点" min-width="130" show-overflow-tooltip>
                        <template #default="{ row }">{{ row.knowledgePointNames?.join('、') || '—' }}</template>
                      </ElTableColumn>
                      <ElTableColumn label="来源题库" min-width="130" prop="bankName" show-overflow-tooltip />
                    </ElTable>
                    <small>确认后写入正式试卷并冻结题目。若题目在预览后有更新，请重新生成草案并确认。</small>
                  </div>
                  <div v-else-if="action.actionType === 'BATCH_SAVE_SCORE'" class="score-preview">
                    <div class="score-summary">
                      {{ parseActionPreview(action).examName || '当前考试' }}，共
                      {{ parseActionPreview(action).count || 0 }} 条成绩
                    </div>
                    <ElTable
                      :data="parseActionPreview(action).scores || []"
                      border
                      max-height="260"
                      size="small"
                    >
                      <ElTableColumn label="学生" min-width="150">
                        <template #default="{ row }">{{ row.studentName || '-' }}</template>
                      </ElTableColumn>
                      <ElTableColumn label="成绩" prop="score" width="86" />
                      <ElTableColumn label="满分" prop="fullScore" width="76" />
                      <ElTableColumn label="状态" prop="scoreStatus" width="76" />
                      <ElTableColumn label="备注" min-width="110" prop="remark" show-overflow-tooltip />
                    </ElTable>
                  </div>
                  <div v-else-if="action.actionType === 'DELETE_RESOURCE'" class="score-preview">
                    <div class="score-summary">
                      共 {{ parseActionPreview(action).count || 0 }} 项{{ parseActionPreview(action).resourceLabel || '数据' }}
                    </div>
                    <ElTable
                      :data="parseActionPreview(action).items || []"
                      border
                      max-height="260"
                      size="small"
                    >
                      <ElTableColumn label="名称" prop="title" min-width="220" show-overflow-tooltip />
                      <ElTableColumn
                        v-if="parseActionPreview(action).resource === 'whiteboard'"
                        label="类型 / 归属"
                        min-width="150"
                      >
                        <template #default="{ row }">
                          {{ row.whiteboardType === 1 ? '公共模板' : '个人白板' }} ·
                          {{ row.status === 1 ? '已发布' : row.status === 2 ? '已归档' : '草稿' }}
                        </template>
                      </ElTableColumn>
                    </ElTable>
                    <small>确认后删除不可恢复；系统会再次校验数据范围、个人白板归属和公共模板维护权限。</small>
                  </div>
                  <div v-else class="action-grid">
                    <span v-for="[key, value] in visiblePreviewEntries(action)" :key="key">
                      {{ previewLabel(key) }}：{{ value }}
                    </span>
                  </div>
                  <div v-if="action.remark" class="action-remark">备注：{{ action.remark }}</div>
                  <div class="action-footer">
                    <small v-if="action.actionStatus === 0">
                      有效期至 {{ formatDateTime(action.expiresAt) }}；确认时会重新鉴权和检查冲突
                    </small>
                    <small v-else-if="action.actionStatus === 2">已执行完成</small>
                    <span v-if="action.actionStatus === 0 && new Date(action.expiresAt).getTime() > Date.now()">
                      <ElButton
                        :loading="actionOperatingId === action.id"
                        size="small"
                        @click="cancelAction(action)"
                      >取消</ElButton>
                      <ElButton
                        :loading="actionOperatingId === action.id"
                        size="small"
                        type="primary"
                        @click="confirmAction(action)"
                      >{{ getActionMeta(action).button }}</ElButton>
                    </span>
                  </div>
                </div>
              </div>
              <div v-if="message.type === 'user'" class="avatar user-avatar">
                <IconifyIcon icon="lucide:user" />
              </div>
            </div>
          </div>
        </ElScrollbar>

        <footer class="composer">
          <div class="composer-inner">
            <input
              ref="attachmentInputRef"
              accept=".jpg,.jpeg,.png,.gif,.webp,.pdf,.doc,.docx,.xls,.xlsx,.ppt,.pptx,.txt,.md,.csv"
              hidden
              multiple
              type="file"
              @change="handleAttachmentSelect"
            />
                <div v-if="pendingAttachments.length || attachmentUploading" class="pending-attachments">
                  <div v-for="file in pendingAttachments" :key="file.id" class="pending-file">
                    <button class="pending-file-main" title="查看文件详情" type="button" @click="openAttachmentPreview(file)">
                      <IconifyIcon :icon="file.kind === 'IMAGE' ? 'lucide:image' : 'lucide:file-text'" />
                      <span><strong>{{ file.name }}</strong><small>{{ formatFileSize(file.size) }} · {{ file.kind === 'IMAGE' ? '视觉识别' : '文字已解析' }}</small></span>
                    </button>
                    <ElButton
                      v-if="file.kind !== 'IMAGE' && file.textExtracted"
                      circle
                      size="small"
                      text
                      title="存入知识库"
                      @click="openKnowledgeIngest(file)"
                    >
                      <IconifyIcon icon="lucide:book-plus" />
                    </ElButton>
                    <ElButton
                      v-if="localFilePaths.has(file.id)"
                      circle
                      size="small"
                      text
                      title="在文件管理器中显示"
                      @click="revealAttachment(file)"
                    >
                      <IconifyIcon icon="lucide:folder-open" />
                    </ElButton>
                    <ElButton circle size="small" text title="移除" @click="removePendingAttachment(file.id)">
                      <IconifyIcon icon="lucide:x" />
                    </ElButton>
                  </div>
                  <div v-if="attachmentUploading" class="pending-file uploading-file">
                    <IconifyIcon icon="lucide:loader-circle" /> 正在解析附件…
                  </div>
                </div>
            <div v-if="pendingClarification" class="clarify-tray">
              <div class="clarify-head">
                <IconifyIcon icon="lucide:message-circle-question" />
                <span>{{ pendingClarification.showOptions ? '请选择一项，或直接在输入框回答' : '请在输入框补充你的回答' }}</span>
              </div>
              <div v-if="pendingClarification.showOptions" class="clarify-options">
                <button
                  v-for="option in pendingClarification.options"
                  :key="option"
                  type="button"
                  @click="selectClarificationOption(option)"
                >
                  {{ option }}
                </button>
              </div>
            </div>
            <div class="input-shell" :class="{ focused: sending }">
              <ElInput
                ref="composerInputRef"
                v-model="input"
                :disabled="sending"
                :maxlength="4000"
                :rows="2"
                placeholder="发消息给智慧教育助理"
                resize="none"
                type="textarea"
                @keydown="handleKeydown"
              />
              <div class="composer-actions">
                <button
                  class="composer-tool attach-button"
                  :disabled="sending || attachmentUploading"
                  title="上传文件或图片"
                  type="button"
                  @click="triggerAttachmentSelect"
                >
                  <IconifyIcon icon="lucide:plus" />
                </button>
                <span class="composer-mode"><IconifyIcon icon="lucide:shield-check" /> 写入需确认</span>
                <span class="send-action">
                  <ElDropdown
                    :disabled="!!activeConversationId || sending"
                    placement="top-end"
                    trigger="click"
                    @command="selectModel"
                  >
                    <button
                      class="model-selector"
                      :disabled="!!activeConversationId || sending"
                      :title="
                        activeConversationId
                          ? '当前会话已锁定模型，新建对话后可切换'
                          : '选择本次对话使用的模型'
                      "
                      type="button"
                    >
                      <span>{{ selectedModelLabel }}</span>
                      <IconifyIcon class="chevron" icon="lucide:chevron-down" />
                    </button>
                    <template #dropdown>
                      <ElDropdownMenu>
                        <ElDropdownItem :command="0">系统默认模型</ElDropdownItem>
                        <ElDropdownItem
                          v-for="model in models"
                          :key="model.id"
                          :command="model.id"
                        >
                          {{ model.name }} · {{ model.platform }}
                        </ElDropdownItem>
                      </ElDropdownMenu>
                    </template>
                  </ElDropdown>
                  <button
                    v-if="sending"
                    class="send-button stop"
                    title="停止生成"
                    type="button"
                    @click="stopGenerate"
                  >
                    <IconifyIcon icon="lucide:square" />
                  </button>
                  <button
                    v-else
                    class="send-button"
                    :disabled="!input.trim() || attachmentUploading"
                    title="发送"
                    type="button"
                    @click="sendMessage"
                  >
                    <IconifyIcon icon="lucide:arrow-up" />
                  </button>
                </span>
              </div>
            </div>
            <div class="composer-hint">内容由 AI 生成，请核对重要信息</div>
          </div>
        </footer>
      </main>
    </div>

    <ElDrawer v-model="auditVisible" size="720px" title="Agent 调用审计">
      <ElTable v-loading="auditLoading" :data="audits" empty-text="当前会话暂无工具调用记录">
        <ElTableColumn label="工具" min-width="210" prop="toolName" show-overflow-tooltip />
        <ElTableColumn label="状态" width="80">
          <template #default="{ row }">
            <ElTag :type="row.success ? 'success' : 'danger'" size="small">
              {{ row.success ? '成功' : '失败' }}
            </ElTag>
          </template>
        </ElTableColumn>
        <ElTableColumn label="耗时" width="90">
          <template #default="{ row }">{{ row.durationMs }} ms</template>
        </ElTableColumn>
        <ElTableColumn label="结果数" prop="resultCount" width="80" />
        <ElTableColumn label="权限范围" min-width="180">
          <template #default="{ row }">{{ formatScope(row.scopeSnapshot) }}</template>
        </ElTableColumn>
        <ElTableColumn label="错误" min-width="160" show-overflow-tooltip>
          <template #default="{ row }">{{ row.errorMessage || '-' }}</template>
        </ElTableColumn>
      </ElTable>
    </ElDrawer>

    <ElDrawer v-model="qualityVisible" size="820px" title="Agent 运行质量">
      <div class="quality-toolbar">
        <span>统计范围仅包含当前账号在当前学校的调用</span>
        <ElSelect v-model="qualityDays" style="width: 120px" @change="loadQualityStats">
          <ElOption label="最近 1 天" :value="1" />
          <ElOption label="最近 7 天" :value="7" />
          <ElOption label="最近 14 天" :value="14" />
          <ElOption label="最近 30 天" :value="30" />
        </ElSelect>
      </div>
      <div v-loading="qualityLoading">
        <template v-if="qualityStats">
          <div class="quality-cards">
            <ElCard shadow="never"><strong>{{ qualityStats.totalCalls }}</strong><span>工具与专项 Agent 调用</span></ElCard>
            <ElCard shadow="never"><strong class="success">{{ qualityStats.successRate }}%</strong><span>调用成功率</span></ElCard>
            <ElCard shadow="never"><strong>{{ qualityStats.averageDurationMs }} ms</strong><span>平均耗时</span></ElCard>
            <ElCard shadow="never"><strong class="warning">{{ qualityStats.p95DurationMs }} ms</strong><span>P95 耗时</span></ElCard>
          </div>
          <ElTag v-if="qualityStats.sampleTruncated" class="quality-warning" type="warning">
            当前统计量超过 10000 条，面板展示最近 10000 条样本
          </ElTag>
          <EchartsUI v-if="qualityStats.daily.length" ref="qualityChartRef" class="quality-chart" />
          <ElEmpty v-else description="统计周期内暂无 Agent 调用" />
          <h4>工具质量明细</h4>
          <ElTable :data="qualityStats.tools" empty-text="暂无工具调用">
            <ElTableColumn label="工具 / 专项 Agent" min-width="220" prop="toolName" show-overflow-tooltip />
            <ElTableColumn label="调用" width="70" prop="callCount" />
            <ElTableColumn label="失败" width="70" prop="failureCount" />
            <ElTableColumn label="慢调用" width="80" prop="slowCount" />
            <ElTableColumn label="平均耗时" width="110"><template #default="{ row }">{{ row.averageDurationMs }} ms</template></ElTableColumn>
            <ElTableColumn label="最大耗时" width="110"><template #default="{ row }">{{ row.maxDurationMs }} ms</template></ElTableColumn>
          </ElTable>
          <h4>慢调用与失败记录</h4>
          <ElTable :data="qualityStats.slowestCalls" empty-text="暂无慢调用或失败记录">
            <ElTableColumn label="工具" min-width="200" prop="toolName" show-overflow-tooltip />
            <ElTableColumn label="状态" width="80"><template #default="{ row }"><ElTag :type="row.success ? 'warning' : 'danger'" size="small">{{ row.success ? '慢调用' : '失败' }}</ElTag></template></ElTableColumn>
            <ElTableColumn label="耗时" width="100"><template #default="{ row }">{{ row.durationMs }} ms</template></ElTableColumn>
            <ElTableColumn label="时间" min-width="160"><template #default="{ row }">{{ row.createTime?.replace('T', ' ') }}</template></ElTableColumn>
            <ElTableColumn label="错误" min-width="170" prop="errorMessage" show-overflow-tooltip />
          </ElTable>
        </template>
      </div>
    </ElDrawer>

    <ElDialog
      v-model="knowledgeDialogVisible"
      title="将附件内容存入知识库"
      width="520px"
    >
      <div class="knowledge-ingest-form">
        <p class="knowledge-ingest-file">
          附件：{{ knowledgeIngestFile?.name }}
        </p>
        <div class="knowledge-ingest-field">
          <label>目标知识库</label>
          <ElSelect
            v-model="knowledgeSelectedId"
            :loading="knowledgeBaseLoading"
            filterable
            placeholder="请选择知识库"
            style="width: 100%"
          >
            <ElOption
              v-for="item in knowledgeBases"
              :key="item.id"
              :label="item.name"
              :value="item.id"
            />
          </ElSelect>
        </div>
        <div class="knowledge-ingest-field">
          <label>文档名称</label>
          <ElInput
            v-model="knowledgeIngestTitle"
            maxlength="200"
            placeholder="默认使用附件名称"
            show-word-limit
          />
        </div>
        <p class="knowledge-ingest-hint">
          入库后会按知识库配置生成切片与向量，供智能检索使用；确认前不会写入任何正式资料。
        </p>
      </div>
      <template #footer>
        <ElButton @click="knowledgeDialogVisible = false">取消</ElButton>
        <ElButton
          :loading="knowledgeIngesting"
          :disabled="!knowledgeSelectedId || knowledgeBaseLoading"
          type="primary"
          @click="submitKnowledgeIngest"
        >
          确认入库
        </ElButton>
      </template>
    </ElDialog>

    <ElDialog v-model="previewVisible" :title="previewFile?.name || '文件详情'" width="520px">
      <div v-if="previewFile" class="attachment-detail">
        <img
          v-if="previewFile.kind === 'IMAGE'"
          :alt="previewFile.name"
          class="attachment-image"
          :src="previewFile.url"
        />
        <div class="attachment-meta">
          <div><span>类型</span><b>{{ previewFile.mimeType || previewFile.kind }}</b></div>
          <div><span>大小</span><b>{{ formatFileSize(previewFile.size) }}</b></div>
          <div>
            <span>解析方式</span>
            <b>{{ previewFile.kind === 'IMAGE' ? '视觉识别' : previewFile.textExtracted ? '文字已解析' : '未提取到文字' }}</b>
          </div>
          <div><span>本地副本</span><b>{{ localFilePaths.get(previewFile.id) || '仅保存在云端' }}</b></div>
        </div>
        <div class="attachment-actions">
          <ElButton v-if="localFilePaths.has(previewFile.id)" @click="revealAttachment(previewFile)">
            <IconifyIcon icon="lucide:folder-open" /> 在文件管理器中显示
          </ElButton>
          <ElButton type="primary" plain @click="previewVisible = false">关闭</ElButton>
        </div>
      </div>
    </ElDialog>
  </Page>
</template>

<style scoped>
.agent-shell {
  --agent-brand: #4d6bfe;
  --agent-brand-deep: #3d5bf0;
  --agent-sidebar: color-mix(in srgb, var(--el-color-primary) 3%, var(--el-bg-color));
  --agent-border: var(--el-border-color-extra-light);
  position: relative;
  display: flex;
  height: 100%;
  min-height: 0;
  overflow: hidden;
  background: var(--el-bg-color);
}
.drop-overlay { position: absolute; z-index: 20; display: flex; align-items: center; justify-content: center; border: 2px dashed var(--agent-brand); border-radius: 20px; background: color-mix(in srgb, var(--el-bg-color) 86%, transparent); backdrop-filter: blur(4px); inset: 12px; pointer-events: none; }
.drop-card { display: flex; flex-direction: column; align-items: center; gap: 6px; color: var(--agent-brand); }
.drop-card svg { width: 36px; height: 36px; }
.drop-card strong { font-size: 15px; }
.drop-card small { color: var(--el-text-color-secondary); font-size: 12px; }
.conversation-panel { display: flex; width: 268px; flex: none; flex-direction: column; overflow: hidden; border-right: 1px solid var(--agent-border); background: var(--agent-sidebar); transition: width .22s cubic-bezier(.4, 0, .2, 1), border-color .22s ease; }
.conversation-panel.collapsed { width: 0; border-color: transparent; }
.panel-title { display: flex; min-width: 268px; flex-direction: column; gap: 16px; padding: 16px 14px 12px; }
.brand { display: flex; align-items: center; gap: 10px; padding: 2px 4px; white-space: nowrap; }
.brand-mark { width: 34px; height: 34px; flex: none; border-radius: 8px; box-shadow: 0 6px 16px -6px rgb(77 107 254 / 55%); }
.brand-text { display: flex; min-width: 0; flex: 1; flex-direction: column; line-height: 1.2; }
.brand-text strong { font-size: 15px; font-weight: 650; letter-spacing: .01em; }
.brand-text small { color: var(--el-text-color-placeholder); font-size: 10px; font-weight: 600; letter-spacing: .18em; text-transform: uppercase; }
.new-chat-button { display: flex; width: 100%; height: 40px; align-items: center; justify-content: center; gap: 8px; border: 1px solid var(--el-border-color-lighter); border-radius: 12px; color: var(--el-text-color-primary); background: var(--el-bg-color); box-shadow: 0 1px 2px rgb(15 23 42 / 4%); cursor: pointer; font-size: 13px; font-weight: 600; transition: border-color .16s ease, color .16s ease, box-shadow .16s ease, transform .16s ease; }
.new-chat-button:hover { border-color: color-mix(in srgb, var(--agent-brand) 45%, var(--el-border-color-lighter)); color: var(--agent-brand-deep); box-shadow: 0 6px 16px -10px rgb(77 107 254 / 50%); transform: translateY(-1px); }
.new-chat-button svg { width: 16px; height: 16px; }
.history-label { padding: 6px 18px 8px; color: var(--el-text-color-placeholder); font-size: 11px; font-weight: 600; letter-spacing: .06em; white-space: nowrap; }
.conversation-scroll { flex: 1; min-width: 268px; padding: 0 10px 8px; }
.conversation-item { display: flex; width: 100%; align-items: center; gap: 9px; margin-bottom: 3px; padding: 9px 10px; border: 0; border-radius: 10px; color: var(--el-text-color-regular); background: transparent; cursor: pointer; font-size: 13px; text-align: left; transition: background .15s ease, color .15s ease, box-shadow .15s ease; }
.conversation-item:hover { color: var(--el-text-color-primary); background: color-mix(in srgb, var(--el-color-primary) 7%, transparent); }
.conversation-item.active { color: var(--el-text-color-primary); background: var(--el-bg-color); box-shadow: 0 1px 2px rgb(15 23 42 / 5%), 0 0 0 1px var(--el-border-color-extra-light); font-weight: 600; }
.conversation-item > svg { width: 15px; height: 15px; flex: none; opacity: .75; }
.conversation-item span { flex: 1; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.streaming-icon { color: var(--agent-brand); animation: stream-spin 1s linear infinite; opacity: 1 !important; }
@keyframes stream-spin { to { transform: rotate(360deg); } }
.delete-icon { visibility: hidden; color: var(--el-text-color-secondary); }
.conversation-item:hover .delete-icon { visibility: visible; }
.history-empty { display: flex; flex-direction: column; align-items: center; gap: 8px; padding: 34px 0; color: var(--el-text-color-placeholder); font-size: 12px; }
.history-empty svg { width: 22px; height: 22px; }
.sidebar-footer { display: flex; min-width: 268px; align-items: center; padding: 10px 12px 12px; border-top: 1px solid var(--agent-border); }
.user-chip { display: flex; width: 100%; min-width: 0; align-items: center; gap: 9px; padding: 5px 8px; border: 0; border-radius: 10px; color: inherit; background: transparent; cursor: pointer; text-align: left; transition: background .15s ease; }
.user-chip:hover { background: color-mix(in srgb, var(--el-color-primary) 7%, transparent); }
.chip-chevron { width: 13px; height: 13px; flex: none; color: var(--el-text-color-placeholder); }
.user-panel { display: flex; flex-direction: column; gap: 12px; }
.user-panel-head { display: flex; align-items: center; gap: 10px; }
.user-panel-head .user-initial { width: 34px; height: 34px; border-radius: 10px; font-size: 14px; }
.user-panel-name { display: flex; min-width: 0; flex: 1; flex-direction: column; line-height: 1.3; }
.user-panel-name strong { overflow: hidden; font-size: 13.5px; font-weight: 600; text-overflow: ellipsis; white-space: nowrap; }
.user-panel-name small { overflow: hidden; color: var(--el-text-color-placeholder); font-size: 11.5px; text-overflow: ellipsis; white-space: nowrap; }
.user-panel-list { display: flex; flex-direction: column; gap: 9px; padding: 11px 0; border-top: 1px solid var(--el-border-color-extra-light); border-bottom: 1px solid var(--el-border-color-extra-light); }
.user-panel-row { display: flex; align-items: center; justify-content: space-between; gap: 12px; color: var(--el-text-color-secondary); font-size: 12px; }
.user-panel-row > span { display: inline-flex; align-items: center; gap: 6px; }
.user-panel-row svg { width: 13px; height: 13px; color: var(--el-text-color-placeholder); }
.user-panel-row b { color: var(--el-text-color-regular); font-weight: 500; }
.user-panel-logout { display: flex; height: 34px; align-items: center; justify-content: center; gap: 7px; border: 1px solid var(--el-border-color-lighter); border-radius: 10px; color: var(--el-text-color-regular); background: var(--el-bg-color); cursor: pointer; font-size: 12.5px; transition: color .15s ease, border-color .15s ease, background .15s ease; }
.user-panel-logout:hover { border-color: color-mix(in srgb, var(--el-color-danger) 35%, var(--el-border-color-lighter)); color: var(--el-color-danger); background: color-mix(in srgb, var(--el-color-danger) 5%, transparent); }
.user-panel-logout svg { width: 15px; height: 15px; }
.user-initial { display: grid; width: 30px; height: 30px; flex: none; place-items: center; border-radius: 9px; color: #fff; background: linear-gradient(135deg, #6f8cff, #7a4dff); font-size: 13px; font-weight: 600; }
.user-meta { display: flex; min-width: 0; flex-direction: column; line-height: 1.25; }
.user-meta strong { overflow: hidden; font-size: 12.5px; font-weight: 600; text-overflow: ellipsis; white-space: nowrap; }
.user-meta small { color: var(--el-text-color-placeholder); font-size: 10.5px; }
.agent-icon-button { display: inline-flex; width: 32px; height: 32px; flex: none; align-items: center; justify-content: center; padding: 0; border: 0; border-radius: 9px; color: var(--el-text-color-secondary); background: transparent; cursor: pointer; transition: color .15s ease, background .15s ease; }
.agent-icon-button:hover { color: var(--el-text-color-primary); background: color-mix(in srgb, var(--el-color-primary) 8%, transparent); }
.agent-icon-button svg { width: 17px; height: 17px; }
.chat-panel { display: flex; min-width: 0; flex: 1; flex-direction: column; background: var(--el-bg-color); }
.chat-header { display: flex; min-height: 54px; align-items: center; justify-content: space-between; padding: 8px 16px 8px 8px; border-bottom: 1px solid var(--agent-border); }
.chat-title { display: flex; min-width: 0; align-items: center; gap: 6px; }
.chat-title strong { max-width: 42vw; overflow: hidden; font-size: 13.5px; font-weight: 600; text-overflow: ellipsis; white-space: nowrap; }
.header-actions { display: flex; align-items: center; gap: 8px; }
.grading-shortcut { display: inline-flex; height: 30px; align-items: center; gap: 6px; padding: 0 10px; border: 1px solid color-mix(in srgb, var(--agent-brand) 28%, var(--el-border-color-lighter)); border-radius: 9px; color: var(--agent-brand-deep); background: color-mix(in srgb, var(--agent-brand) 7%, var(--el-bg-color)); cursor: pointer; font-size: 12px; font-weight: 600; white-space: nowrap; transition: border-color .16s ease, box-shadow .16s ease, transform .16s ease; }
.grading-shortcut:hover { border-color: color-mix(in srgb, var(--agent-brand) 55%, var(--el-border-color-lighter)); box-shadow: 0 6px 16px -10px rgb(77 107 254 / 55%); transform: translateY(-1px); }
.grading-shortcut svg { width: 15px; height: 15px; }
.ready-state { display: flex; align-items: center; gap: 6px; margin-left: 4px; color: var(--el-text-color-placeholder); font-size: 11px; white-space: nowrap; }
.ready-state i { width: 6px; height: 6px; border-radius: 50%; background: var(--el-color-success); box-shadow: 0 0 0 3px color-mix(in srgb, var(--el-color-success) 18%, transparent); }
.identity-pill { padding: 4px 10px; border-radius: 999px; color: var(--agent-brand-deep); background: color-mix(in srgb, var(--agent-brand) 9%, transparent); font-size: 11px; font-weight: 600; white-space: nowrap; }
.link-badge { display: inline-flex; align-items: center; gap: 5px; padding: 4px 10px; border-radius: 999px; color: var(--el-text-color-secondary); background: var(--el-fill-color); font-size: 11px; font-weight: 600; white-space: nowrap; }
.link-badge i { width: 6px; height: 6px; border-radius: 50%; background: var(--el-color-info); box-shadow: 0 0 0 3px color-mix(in srgb, var(--el-color-info) 18%, transparent); }
.link-badge.is-online { color: var(--el-color-success); background: color-mix(in srgb, var(--el-color-success) 9%, transparent); }
.link-badge.is-online i { background: var(--el-color-success); box-shadow: 0 0 0 3px color-mix(in srgb, var(--el-color-success) 18%, transparent); }
.link-badge.is-connecting { color: var(--el-color-primary); background: color-mix(in srgb, var(--el-color-primary) 9%, transparent); }
.link-badge.is-connecting i { background: var(--el-color-primary); box-shadow: 0 0 0 3px color-mix(in srgb, var(--el-color-primary) 18%, transparent); animation: link-pulse 1.2s ease-in-out infinite; }
.link-badge.is-error { color: var(--el-color-danger); background: color-mix(in srgb, var(--el-color-danger) 9%, transparent); }
.link-badge.is-error i { background: var(--el-color-danger); box-shadow: 0 0 0 3px color-mix(in srgb, var(--el-color-danger) 18%, transparent); }
@keyframes link-pulse { 50% { opacity: .35; } }
.settings-panel { display: flex; flex-direction: column; gap: 11px; padding: 3px; }
.settings-panel > strong { margin-bottom: 2px; font-size: 15px; }
.settings-panel > label { color: var(--el-text-color-secondary); font-size: 12px; }
.setting-row { display: flex; align-items: center; justify-content: space-between; padding: 10px 0; border-top: 1px solid var(--el-border-color-extra-light); border-bottom: 1px solid var(--el-border-color-extra-light); }
.setting-row > span { display: flex; flex-direction: column; }
.setting-row b { font-size: 13px; font-weight: 500; }
.setting-row small { margin-top: 3px; color: var(--el-text-color-secondary); font-size: 11px; }
.setting-note { display: flex; align-items: center; gap: 6px; color: var(--el-text-color-secondary); font-size: 12px; }
.setting-note svg { color: var(--el-color-success); }
.setting-buttons { display: grid; grid-template-columns: 1fr 1fr; gap: 8px; }
.setting-buttons .el-button { margin: 0; }
.setting-row .el-button { flex: none; margin: 0; }
.setting-update { display: flex; align-items: center; justify-content: space-between; gap: 10px; margin-top: -4px; color: var(--el-text-color-secondary); font-size: 12px; }
.setting-update .el-button { margin: 0; }
.setting-note.warn, .setting-note.warn svg { color: var(--el-color-warning); }
.quality-toolbar { display: flex; align-items: center; justify-content: space-between; margin-bottom: 16px; color: var(--el-text-color-secondary); font-size: 13px; }
.quality-cards { display: grid; grid-template-columns: repeat(4, 1fr); gap: 10px; margin-bottom: 16px; }
.quality-cards :deep(.el-card__body) { display: flex; flex-direction: column; gap: 5px; padding: 14px; }
.quality-cards strong { color: var(--el-color-primary); font-size: 20px; }
.quality-cards strong.success { color: var(--el-color-success); }
.quality-cards strong.warning { color: var(--el-color-warning); }
.quality-cards span { color: var(--el-text-color-secondary); font-size: 11px; }
.quality-chart { height: 280px; margin: 8px 0 18px; }
.quality-warning { margin-bottom: 10px; }
.message-scroll { flex: 1; min-height: 0; }
.message-scroll :deep(.el-scrollbar__view) { padding: 28px 30px 8px; }
.welcome { max-width: 760px; margin: min(10vh, 96px) auto 0; padding: 0 4px; text-align: center; animation: rise-in .5s cubic-bezier(.2, .8, .2, 1) both; }
.welcome-mark { position: relative; display: flex; width: 68px; height: 68px; align-items: center; justify-content: center; margin: 0 auto 22px; }
.welcome-mark::before { position: absolute; border-radius: 24px; background: linear-gradient(135deg, #6f8cff, #7a4dff); content: ''; filter: blur(18px); inset: 6px; opacity: .28; }
.welcome-mark img { position: relative; width: 68px; height: 68px; border-radius: 16px; box-shadow: 0 16px 40px -16px rgb(77 107 254 / 60%); }
.welcome h2 { margin: 0 0 10px; font-size: 26px; font-weight: 650; letter-spacing: -.01em; }
.welcome p { max-width: 560px; margin: 0 auto; color: var(--el-text-color-secondary); font-size: 13.5px; line-height: 1.7; }
.suggestions { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px; margin-top: 32px; text-align: left; }
.suggestions button { display: flex; min-height: 62px; align-items: center; gap: 12px; padding: 14px 16px; border: 1px solid var(--el-border-color-lighter); border-radius: 16px; color: var(--el-text-color-regular); background: var(--el-bg-color); box-shadow: 0 1px 2px rgb(15 23 42 / 3%); cursor: pointer; font-size: 13px; text-align: left; transition: border-color .18s ease, box-shadow .18s ease, transform .18s ease; animation: rise-in .5s cubic-bezier(.2, .8, .2, 1) both; animation-delay: var(--enter-delay, 0ms); }
.suggestions button:hover { border-color: color-mix(in srgb, var(--agent-brand) 35%, var(--el-border-color-lighter)); box-shadow: 0 14px 30px -22px rgb(30 41 89 / 45%); transform: translateY(-2px); }
.suggestion-icon { display: inline-flex; width: 36px; height: 36px; flex: none; align-items: center; justify-content: center; border-radius: 11px; color: var(--agent-brand-deep); background: color-mix(in srgb, var(--agent-brand) 9%, transparent); }
.suggestion-icon svg { width: 17px; height: 17px; }
.suggestion-text { flex: 1; line-height: 1.5; }
.suggestion-arrow { width: 15px; height: 15px; flex: none; color: var(--el-text-color-placeholder); opacity: 0; transition: opacity .18s ease, transform .18s ease; }
.suggestions button:hover .suggestion-arrow { opacity: 1; transform: translate(1px, -1px); }
.welcome-foot { display: inline-flex; align-items: center; gap: 6px; margin-top: 30px; padding: 6px 12px; border-radius: 999px; color: var(--el-text-color-placeholder); background: var(--el-fill-color-lighter); font-size: 11px; }
.welcome-foot svg { width: 13px; height: 13px; color: var(--el-color-success); }
@keyframes rise-in { from { opacity: 0; transform: translateY(10px); } to { opacity: 1; transform: translateY(0); } }
.message-list { max-width: 820px; margin: 0 auto; }
.message-row { display: flex; align-items: flex-start; gap: 14px; margin-bottom: 30px; }
.message-row.user { justify-content: flex-end; }
.avatar { display: grid; width: 30px; height: 30px; flex: none; place-items: center; border-radius: 7px; overflow: hidden; }
.assistant-avatar { background: transparent; box-shadow: 0 4px 12px -6px rgb(77 107 254 / 55%); }
.assistant-avatar img { width: 100%; height: 100%; }
.user-avatar { display: none; }
.message-bubble { max-width: min(78%, 720px); padding: 3px 0; font-size: 14.5px; line-height: 1.88; white-space: pre-wrap; word-break: break-word; }
.user .message-bubble { padding: 10px 16px; border-radius: 18px 18px 6px; color: var(--el-text-color-primary); background: color-mix(in srgb, var(--agent-brand) 8%, var(--el-bg-color)); }
.message-markdown { white-space: normal; letter-spacing: .01em; }
.message-markdown :deep(:first-child) { margin-top: 0; }
.message-markdown :deep(:last-child) { margin-bottom: 0; }
.message-markdown :deep(p) { margin: 0 0 12px; }
.message-markdown :deep(h1) { margin: 20px 0 10px; font-size: 18px; font-weight: 680; line-height: 1.5; }
.message-markdown :deep(h2) { margin: 18px 0 9px; padding-bottom: 5px; border-bottom: 1px solid var(--el-border-color-extra-light); font-size: 16.5px; font-weight: 670; line-height: 1.5; }
.message-markdown :deep(h3) { margin: 16px 0 8px; font-size: 15.5px; font-weight: 650; line-height: 1.5; }
.message-markdown :deep(h4) { margin: 14px 0 7px; font-size: 14.5px; font-weight: 650; line-height: 1.5; }
.message-markdown :deep(ul), .message-markdown :deep(ol) { margin: 6px 0 12px; padding-left: 24px; }
.message-markdown :deep(li) { margin: 4px 0; padding-left: 2px; }
.message-markdown :deep(li::marker) { color: var(--agent-brand); }
.message-markdown :deep(strong) { color: var(--el-text-color-primary); font-weight: 660; }
.message-markdown :deep(hr) { margin: 18px 0; border: 0; border-top: 1px solid var(--el-border-color-extra-light); }
.message-markdown :deep(blockquote) { margin: 10px 0; padding: 8px 14px; border-left: 3px solid var(--agent-brand); border-radius: 0 10px 10px 0; color: var(--el-text-color-regular); background: color-mix(in srgb, var(--agent-brand) 5%, transparent); }
.message-markdown :deep(blockquote p:last-child) { margin-bottom: 0; }
.message-markdown :deep(code) { padding: 2px 6px; border-radius: 5px; background: var(--el-fill-color-light); font-family: 'SFMono-Regular', Menlo, Consolas, monospace; font-size: 12.5px; }
.message-markdown :deep(pre) { overflow-x: auto; margin: 12px 0; padding: 12px 14px; border: 1px solid var(--el-border-color-extra-light); border-radius: 12px; background: var(--el-fill-color-lighter); line-height: 1.65; }
.message-markdown :deep(pre code) { padding: 0; background: transparent; }
.message-markdown :deep(a) { color: var(--agent-brand-deep); text-decoration: none; }
.message-markdown :deep(a:hover) { text-decoration: underline; }
.message-markdown :deep(.math-display) { max-width: 100%; overflow-x: auto; overflow-y: hidden; margin: 14px 0; padding: 6px 2px; text-align: center; }
.message-markdown :deep(.katex) { font-size: 1.03em; }
.message-markdown :deep(.katex-display) { margin: 0; }
.message-markdown :deep(.math-fallback) { color: var(--el-color-danger); }
.message-bubble.has-chart { max-width: min(96%, 960px); }
.message-bubble.has-table { max-width: min(96%, 1040px); }
.message-markdown :deep(.md-table-wrap) { display: block; width: max-content; max-width: 100%; overflow-x: auto; margin: 12px 0; border: 1px solid var(--el-border-color-lighter); border-radius: 12px; }
.message-markdown :deep(table) { width: auto; border-collapse: collapse; font-size: 13px; line-height: 1.6; }
.message-markdown :deep(th), .message-markdown :deep(td) { padding: 9px 13px; border-bottom: 1px solid var(--el-border-color-lighter); text-align: left; vertical-align: middle; }
.message-markdown :deep(th) { color: var(--el-text-color-regular); background: var(--el-fill-color-lighter); font-weight: 600; white-space: nowrap; }
.message-markdown :deep(td) { white-space: nowrap; }
.message-markdown :deep(td:first-child) { min-width: 160px; max-width: 340px; white-space: normal; word-break: break-word; }
.message-markdown :deep(tr:last-child td) { border-bottom: 0; }
.message-attachments { display: flex; flex-wrap: wrap; gap: 7px; margin-bottom: 9px; }
.message-attachments a { display: flex; max-width: 240px; align-items: center; gap: 6px; padding: 6px 8px; border-radius: 8px; color: inherit; background: rgb(255 255 255 / 16%); text-decoration: none; }
.assistant .message-attachments a { background: var(--el-fill-color-light); }
.message-attachments img { width: 42px; height: 42px; border-radius: 6px; object-fit: cover; }
.message-attachments span { overflow: hidden; font-size: 12px; text-overflow: ellipsis; white-space: nowrap; }
.typing { color: var(--el-text-color-secondary); }
.typing-cursor { display: inline-block; width: 2px; height: 1.1em; margin-left: 2px; background: var(--agent-brand); vertical-align: -2px; animation: cursor-blink .8s steps(1) infinite; }
@keyframes cursor-blink { 50% { opacity: 0; } }
.citations { margin-top: 12px; padding-top: 10px; border-top: 1px solid var(--el-border-color-lighter); }
.citation-title { display: flex; align-items: center; gap: 6px; margin-bottom: 6px; color: var(--el-text-color-secondary); font-size: 12px; }
.citations details { margin-top: 5px; padding: 6px 8px; border-radius: 8px; background: var(--el-fill-color-light); font-size: 12px; }
.citations summary { color: var(--agent-brand-deep); cursor: pointer; font-weight: 500; }
.citations p { margin: 7px 0; color: var(--el-text-color-regular); line-height: 1.6; }
.citations small { color: var(--el-text-color-secondary); }
.feedback-bar { display: flex; align-items: center; gap: 3px; margin-top: 9px; color: var(--el-text-color-secondary); font-size: 12px; white-space: normal; }
.feedback-bar .el-button { margin-left: 0; }
.clarify-tray { margin-bottom: 9px; padding: 10px 12px; border: 1px solid var(--el-border-color-lighter); border-radius: 16px; background: var(--el-fill-color-lighter); box-shadow: 0 8px 24px -22px rgb(30 41 89 / 30%); }
.clarify-head { display: flex; align-items: center; gap: 6px; color: var(--el-text-color-secondary); font-size: 11.5px; }
.clarify-head svg { flex: none; width: 13px; height: 13px; color: var(--agent-brand); }
.clarify-options { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 8px; }
.clarify-options button { padding: 7px 12px; border: 1px solid var(--el-border-color); border-radius: 10px; color: var(--el-text-color-regular); background: var(--el-bg-color); cursor: pointer; font-size: 12.5px; line-height: 1.4; text-align: left; transition: border-color .15s ease, color .15s ease, background .15s ease; }
.clarify-options button:hover { border-color: color-mix(in srgb, var(--agent-brand) 45%, var(--el-border-color)); color: var(--agent-brand-deep); background: color-mix(in srgb, var(--agent-brand) 6%, var(--el-bg-color)); }
.stream-error { margin-top: 8px; color: var(--el-color-danger); font-size: 12px; white-space: normal; }
.feedback-bar .selected { color: var(--agent-brand); background: color-mix(in srgb, var(--agent-brand) 9%, transparent); }
.feedback-bar small { max-width: 280px; margin-left: 4px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.action-card { margin-top: 12px; padding: 13px; border: 1px solid color-mix(in srgb, var(--el-color-warning) 26%, transparent); border-radius: 12px; background: color-mix(in srgb, var(--el-color-warning) 6%, var(--el-bg-color)); white-space: normal; }
.action-title, .action-title > span, .action-footer { display: flex; align-items: center; }
.action-title { justify-content: space-between; font-weight: 600; }
.action-title > span { gap: 6px; }
.action-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 5px 16px; margin-top: 10px; color: var(--el-text-color-regular); font-size: 12px; }
.action-remark { margin-top: 7px; color: var(--el-text-color-secondary); font-size: 12px; }
.score-preview { margin-top: 10px; }
.score-summary { margin-bottom: 8px; color: var(--el-text-color-regular); font-size: 12px; }
.action-footer { justify-content: space-between; gap: 12px; margin-top: 11px; padding-top: 9px; border-top: 1px solid color-mix(in srgb, var(--el-color-warning) 18%, transparent); }
.action-footer small { color: var(--el-text-color-secondary); }
.action-footer > span { display: flex; flex: none; }
.composer { position: relative; padding: 6px 28px 16px; background: var(--el-bg-color); }
.composer::before { position: absolute; right: 0; bottom: 100%; left: 0; height: 32px; background: linear-gradient(to top, var(--el-bg-color), transparent); content: ''; pointer-events: none; }
.composer-inner { max-width: 820px; margin: 0 auto; }
.pending-attachments { display: flex; flex-wrap: wrap; gap: 8px; margin-bottom: 9px; }
.knowledge-ingest-form { display: flex; flex-direction: column; gap: 14px; }
.knowledge-ingest-file { margin: 0; padding: 8px 10px; border-radius: 8px; background: var(--el-fill-color-light); color: var(--el-text-color-regular); font-size: 13px; word-break: break-all; }
.knowledge-ingest-field { display: flex; flex-direction: column; gap: 6px; }
.knowledge-ingest-field label { color: var(--el-text-color-primary); font-size: 13px; font-weight: 600; }
.knowledge-ingest-hint { margin: 0; color: var(--el-text-color-secondary); font-size: 12px; line-height: 1.6; }
.pending-file { display: flex; max-width: 300px; align-items: center; gap: 2px; padding: 5px 6px 5px 9px; border: 1px solid var(--el-border-color-lighter); border-radius: 10px; background: var(--el-fill-color-lighter); }
.pending-file-main { display: flex; min-width: 0; flex: 1; align-items: center; gap: 7px; padding: 2px 0; border: 0; color: inherit; background: transparent; cursor: pointer; text-align: left; }
.pending-file-main > svg { flex: none; width: 16px; height: 16px; color: var(--el-text-color-secondary); }
.pending-file-main span { display: flex; min-width: 0; flex: 1; flex-direction: column; }
.pending-file strong { overflow: hidden; font-size: 12px; text-overflow: ellipsis; white-space: nowrap; }
.pending-file small { color: var(--el-text-color-secondary); font-size: 10px; }
.pending-file .el-button { margin: 0; flex: none; }
.uploading-file { gap: 7px; }
.uploading-file svg { animation: attachment-spin 1s linear infinite; }
.attachment-detail { display: flex; flex-direction: column; gap: 14px; }
.attachment-image { width: 100%; max-height: 280px; border-radius: 12px; background: var(--el-fill-color-lighter); object-fit: contain; }
.attachment-meta { display: flex; flex-direction: column; gap: 8px; }
.attachment-meta > div { display: flex; align-items: flex-start; justify-content: space-between; gap: 18px; font-size: 12.5px; }
.attachment-meta span { flex: none; color: var(--el-text-color-secondary); }
.attachment-meta b { overflow-wrap: anywhere; font-weight: 500; text-align: right; }
.attachment-actions { display: flex; justify-content: flex-end; gap: 8px; }
.attachment-actions .el-button { margin: 0; }
@keyframes attachment-spin { to { transform: rotate(360deg); } }
.input-shell { padding: 7px 9px 8px; border: 1px solid var(--el-border-color); border-radius: 24px; background: var(--el-bg-color); box-shadow: 0 12px 34px -22px rgb(30 41 89 / 35%), 0 1px 2px rgb(15 23 42 / 4%); transition: border-color .16s ease, box-shadow .16s ease; }
.input-shell:focus-within { border-color: color-mix(in srgb, var(--agent-brand) 55%, var(--el-border-color)); box-shadow: 0 0 0 4px color-mix(in srgb, var(--agent-brand) 10%, transparent), 0 16px 40px -24px rgb(30 41 89 / 45%); }
.input-shell :deep(.el-textarea__inner) { min-height: 56px !important; padding: 10px 10px 4px; border: 0; background: transparent; box-shadow: none; font-size: 14px; line-height: 1.6; }
.input-shell :deep(.el-textarea__inner::placeholder) { color: var(--el-text-color-placeholder); }
.composer-actions { display: flex; align-items: center; gap: 6px; padding: 2px 2px 0; }
.composer-tool { display: inline-flex; width: 32px; height: 32px; align-items: center; justify-content: center; padding: 0; border: 0; border-radius: 9px; color: var(--el-text-color-secondary); background: transparent; cursor: pointer; transition: color .15s ease, background .15s ease, border-color .15s ease; }
.composer-tool:hover:not(:disabled) { color: var(--el-text-color-primary); background: var(--el-fill-color); }
.composer-tool:disabled { cursor: not-allowed; opacity: .45; }
.attach-button { border: 1px solid var(--el-border-color-lighter); border-radius: 50%; }
.attach-button:hover:not(:disabled) { border-color: color-mix(in srgb, var(--agent-brand) 38%, var(--el-border-color-lighter)); color: var(--agent-brand-deep); background: color-mix(in srgb, var(--agent-brand) 6%, transparent); }
.composer-mode { display: flex; align-items: center; gap: 4px; color: var(--el-text-color-placeholder); font-size: 11px; }
.composer-mode svg { width: 13px; height: 13px; color: var(--el-color-success); }
.send-action { display: flex; align-items: center; gap: 8px; margin-left: auto; }
.model-selector { display: inline-flex; max-width: 190px; height: 28px; align-items: center; gap: 4px; padding: 0 7px; border: 0; border-radius: 8px; color: var(--el-text-color-secondary); background: transparent; cursor: pointer; font-size: 12px; transition: color .15s ease, background .15s ease; }
.model-selector:hover:not(:disabled) { color: var(--el-text-color-primary); background: var(--el-fill-color); }
.model-selector:disabled { cursor: not-allowed; opacity: .5; }
.model-selector span { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.model-selector .chevron { flex: none; width: 12px; height: 12px; color: var(--el-text-color-placeholder); }
.send-button { display: inline-flex; width: 34px; height: 34px; align-items: center; justify-content: center; padding: 0; border: 0; border-radius: 50%; color: #fff; background: linear-gradient(135deg, #6f8cff, var(--agent-brand)); box-shadow: 0 8px 18px -10px rgb(77 107 254 / 80%); cursor: pointer; transition: filter .15s ease, transform .15s ease, opacity .15s ease; }
.send-button:hover:not(:disabled) { filter: brightness(1.06); transform: translateY(-1px); }
.send-button:disabled { cursor: not-allowed; opacity: .35; box-shadow: none; }
.send-button.stop { background: linear-gradient(135deg, #8b95a5, #6b7280); }
.send-button svg { width: 17px; height: 17px; }
.composer-hint { margin-top: 8px; color: var(--el-text-color-placeholder); font-size: 10.5px; text-align: center; }
@media (max-width: 900px) {
  .conversation-panel { width: 240px; }
  .conversation-panel.collapsed { width: 0; }
  .conversation-scroll, .panel-title, .sidebar-footer { min-width: 240px; }
  .suggestions { grid-template-columns: 1fr; }
  .ready-state { display: none; }
  .link-badge { display: none; }
  .message-scroll :deep(.el-scrollbar__view) { padding: 20px 16px 8px; }
  .composer { padding: 6px 14px 12px; }
}
</style>
