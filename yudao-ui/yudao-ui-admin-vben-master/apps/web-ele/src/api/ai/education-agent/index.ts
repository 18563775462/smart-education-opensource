import { fetchEventSource } from '@vben/request';
import { useAccessStore } from '@vben/stores';

import { requestClient } from '#/api/request';

const agentV2ApiURL =
  (typeof window === 'undefined'
    ? undefined
    : window.__EDU_DESKTOP_RUNTIME__?.agentV2ApiURL) ||
  import.meta.env.VITE_AGENT_V2_API_URL ||
  '/agent-v2-api';

export namespace EducationAgentApi {
  export interface Attachment {
    id: number;
    kind: 'DOCUMENT' | 'IMAGE';
    mimeType: string;
    name: string;
    size: number;
    textExtracted: boolean;
    url: string;
  }

  export interface Action {
    actionStatus: number;
    actionType: string;
    assignmentId?: number;
    campusId?: number;
    classId?: number;
    classroom?: string;
    confirmTime?: number | string;
    conversationId: number;
    endTime?: string;
    endWeek?: number;
    expiresAt: number | string;
    gradeId?: number;
    id: number;
    lessonNo?: number;
    messageId: number;
    payload?: string;
    preview?: string;
    remark?: string;
    resultId?: number;
    startTime?: string;
    startWeek?: number;
    subjectId?: number;
    teacherId?: number;
    weekDay?: number;
    weekType?: number;
  }

  export interface Audit {
    createTime: string;
    durationMs: number;
    errorMessage?: string;
    errorType?: string;
    id: number;
    messageId?: number;
    model: string;
    resultCount: number;
    scopeSnapshot: string;
    segmentIds?: number[];
    success: boolean;
    toolName: string;
  }

  export interface AuditStats {
    averageDurationMs: number;
    beginTime: string;
    daily: Array<{
      averageDurationMs: number;
      callCount: number;
      date: string;
      failureCount: number;
      slowCount: number;
    }>;
    days: number;
    failureCalls: number;
    p95DurationMs: number;
    sampleTruncated: boolean;
    slowCalls: number;
    slowestCalls: Array<{
      conversationId?: number;
      createTime: string;
      durationMs: number;
      errorMessage?: string;
      id: number;
      success: boolean;
      toolName: string;
    }>;
    successCalls: number;
    successRate: number;
    tools: Array<{
      averageDurationMs: number;
      callCount: number;
      failureCount: number;
      maxDurationMs: number;
      slowCount: number;
      successCount: number;
      toolName: string;
    }>;
    totalCalls: number;
  }

  export interface Citation {
    documentId: number;
    documentName: string;
    excerpt: string;
    knowledgeId: number;
    knowledgeName: string;
    segmentId: number;
  }

  export interface Conversation {
    createTime: string;
    id: number;
    model: string;
    modelId: number;
    title: string;
    updateTime: string;
  }

  export interface Message {
    attachments?: Attachment[];
    citations?: Citation[];
    content: string;
    conversationId: number;
    createTime?: string;
    feedbackRating?: number;
    feedbackReason?: string;
    id: number;
    replyId?: number;
    type: 'assistant' | 'user';
  }

  export interface StreamData {
    assistantMessageId: number;
    content: string;
    conversationId: number;
    userMessageId: number;
    segmentIds?: number[];
    phase?: 'agent' | 'answer';
    agentCode?: string;
    agentName?: string;
    agentSuccess?: boolean;
  }

  export interface Capability {
    multiAgentEnabled: boolean;
    vectorStore: string;
    vectorReady: boolean;
    knowledgeBaseCount: number;
    documentCount: number;
    segmentCount: number;
    vectorizedSegmentCount: number;
    agents: Array<{ code: string; description: string; name: string; }>;
    multimodalEnabled: boolean;
    maxAttachmentCount: number;
    maxAttachmentSizeMb: number;
    tools: Array<{
      code: string;
      description: string;
      formats: string[];
      name: string;
    }>; 
  }

  export interface Identity {
    audience: 'PARENT' | 'STAFF' | 'STUDENT';
    agentCode: 'coordinator' | 'parent' | 'student';
    studentId?: number;
    guardianId?: number;
    childStudentIds: number[];
    allowedTools: string[];
    multimodalEnabled: boolean;
    displayName?: string;
    roleCodes?: string[];
    roleNames?: string[];
    admin?: boolean;
    teacher?: boolean;
    teacherNo?: string;
    professionalTitle?: string;
    subjectNames?: string[];
    classNames?: string[];
  }

  export interface KnowledgeBaseOption {
    description?: string;
    id: number;
    name: string;
  }

  export interface TeachingMaterial {
    content: string;
    curriculumGradeIds?: number[];
    id: number;
    lessonName?: string;
    materialType?: string;
    name: string;
    semester?: number;
    subjectIds?: number[];
    textbookVersion?: string;
    unitName?: string;
    volume?: string;
  }

  export interface WhiteboardClassroomSummary {
    citations: Array<{
      documentId?: number;
      documentName?: string;
      score?: number;
      segmentId: number;
    }>;
    generatedTime?: string;
    risks: string[];
    reviewId?: number;
    runtimeVersion: 'agent-v2';
    sessionId: number;
    statistics: import('#/api/education').EducationApi.WhiteboardInteractionStats;
    strengths: string[];
    suggestions: string[];
    summary: string;
  }
}

export function uploadEducationAgentAttachment(file: File) {
  const data = new FormData();
  data.append('file', file);
  return requestClient.post<EducationAgentApi.Attachment>(
    '/ai/education-agent-v2/attachment/upload',
    data,
    { headers: { 'Content-Type': 'multipart/form-data' } },
  );
}

export function getEducationAgentCapabilities() {
  return requestClient.get<EducationAgentApi.Capability>('/ai/education-agent-v2/capabilities');
}

export function getEducationAgentIdentity() {
  return requestClient.get<EducationAgentApi.Identity>('/ai/education-agent-v2/identity');
}

/** 白板教材选择器：Java V2 适配层会再次执行数据权限与教材语义过滤。 */
export function getTeachingMaterialsV2(params: {
  curriculumGradeId?: number;
  keyword?: string;
  limit?: number;
  materialType?: string;
  semester?: number;
  subjectId?: number;
}) {
  return requestClient.get<EducationAgentApi.TeachingMaterial[]>(
    '/ai/education-agent-v2/read-tool/teaching-materials',
    { params },
  );
}

export interface SchoolKnowledgeHit {
  bm25Score?: number;
  content: string;
  denseScore?: number;
  documentId?: number;
  documentName?: string;
  fusionScore?: number;
  knowledgeId?: number;
  knowledgeName?: string;
  reranked?: boolean;
  retrievalMode?: string;
  score?: number;
  segmentId: number;
}

export interface SchoolKnowledgeDiagnostics {
  degraded: boolean;
  lexicalStatus: string;
  rerankStatus: string;
  vectorStatus: string;
  warnings?: string[];
}

/** 管理后台召回测试：使用与对话一致的混合检索（Dense + BM25 + RRF + Rerank）。 */
export function searchSchoolKnowledgeReport(params: {
  curriculumGradeId?: number;
  materialType?: string;
  query: string;
  semester?: number;
  strictSemantic?: boolean;
  subjectId?: number;
  topK?: number;
  topN?: number;
}) {
  return requestClient.get<{
    diagnostics: SchoolKnowledgeDiagnostics;
    hits: SchoolKnowledgeHit[];
  }>('/ai/education-agent-v2/read-tool/school-knowledge-report', { params });
}

export function getEducationAgentKnowledgeBases() {
  return requestClient.get<EducationAgentApi.KnowledgeBaseOption[]>(
    '/ai/education-agent-v2/knowledge/simple-list',
  );
}

export function ingestEducationAgentAttachment(data: {
  attachmentId: number;
  knowledgeId: number;
  title?: string;
}) {
  return requestClient.post<number>(
    '/ai/education-agent-v2/knowledge/ingest-attachment',
    data,
  );
}

export function saveEducationAgentFeedback(data: {
  messageId: number;
  rating: -1 | 1;
  reason?: string;
}) {
  return requestClient.post<number>('/ai/education-agent-v2/feedback/save', data);
}

export function getEducationAgentConversations() {
  return requestClient.get<EducationAgentApi.Conversation[]>(
    '/ai/education-agent-v2/conversation/list',
  );
}

export function getEducationAgentMessages(conversationId: number) {
  return requestClient.get<EducationAgentApi.Message[]>(
    '/ai/education-agent-v2/message/list',
    { params: { conversationId } },
  );
}

export function getEducationAgentAudits(conversationId: number) {
  return requestClient.get<EducationAgentApi.Audit[]>(
    '/ai/education-agent-v2/audit/list',
    { params: { conversationId } },
  );
}

export function getEducationAgentAuditStats(days = 7) {
  return requestClient.get<EducationAgentApi.AuditStats>(
    '/ai/education-agent-v2/audit/stats',
    { params: { days } },
  );
}

export function getEducationAgentActions(conversationId: number) {
  return requestClient.get<EducationAgentApi.Action[]>(
    '/ai/education-agent-v2/action/list',
    { params: { conversationId } },
  );
}

export async function decideEducationAgentAction(
  action: Pick<EducationAgentApi.Action, 'conversationId' | 'id'>,
  approved: boolean,
) {
  type Receipt = {
    approvalId: string;
    resultId?: number;
    status: 'CANCELLED' | 'CONFIRMED' | 'WAITING_APPROVAL';
  };
  const base = '/ai/education-agent-v2/action/approval';
  const approval = await requestClient.post<Receipt>(`${base}/start`, {
    actionId: action.id,
    conversationId: action.conversationId,
  });
  const receipt = approval.status === 'WAITING_APPROVAL'
    ? await requestClient.post<Receipt>(
        `${base}/${encodeURIComponent(approval.approvalId)}/resume`, { approved },
      )
    : approval;
  if (receipt.status !== (approved ? 'CONFIRMED' : 'CANCELLED')) {
    throw new Error('草案已由另一个操作处理，请刷新后查看结果。');
  }
  return receipt;
}

export type ApprovalContinuation = {
  message?: string;
  messageId?: number;
  status: 'COMPLETED' | 'RETRYABLE' | 'RUNNING' | 'SKIPPED' | 'WAITING_APPROVAL' | 'WAITING_SOURCE';
};

export type ApprovalRecoveryPage = {
  continuations: (ApprovalContinuation & { approvalId: string; sourceMessageId: number })[];
  nextAfterMessageId: null | number;
};

export async function recoverEducationApprovalContinuations(
  conversationId: number,
  afterMessageId: number,
): Promise<ApprovalRecoveryPage> {
  const path = `conversations/${conversationId}/approval-continuations`;
  const response = await fetch(
    `${agentV2ApiURL}/api/v2/education-agent/${path}?afterMessageId=${afterMessageId}`,
    {
      headers: educationAgentHeaders(), method: 'POST', signal: AbortSignal.timeout(10_000),
    },
  );
  if (!response.ok) throw new Error('暂时无法恢复审批后的分析。');
  return response.json();
}

export async function waitForEducationApprovalContinuation(
  approvalId: string,
  isCurrent: () => boolean,
): Promise<ApprovalContinuation | undefined> {
  const url = `${agentV2ApiURL}/api/v2/education-agent/approvals/${encodeURIComponent(approvalId)}/continuation`;
  const deadline = Date.now() + 180_000;
  while (isCurrent() && Date.now() < deadline) {
    try {
      const response = await fetch(url, {
        headers: educationAgentHeaders(),
        method: 'POST',
        signal: AbortSignal.timeout(10_000),
      });
      if ([401, 403, 404].includes(response.status)) return;
      if (response.ok) {
        const { continuation } = await response.json() as { continuation?: ApprovalContinuation };
        if (
          !continuation ||
          !['RETRYABLE', 'RUNNING', 'WAITING_SOURCE'].includes(continuation.status)
        ) return continuation;
      }
    } catch {
      // Retry the status request within the same approval and view.
    }
    await new Promise<void>((resolve) => setTimeout(resolve, 2_000));
  }
  return isCurrent()
    ? { message: '操作已确认，后续分析暂未更新，请稍后查看会话。', status: 'RETRYABLE' }
    : undefined;
}

export function deleteEducationAgentConversation(id: number) {
  return requestClient.delete('/ai/education-agent-v2/conversation/delete', {
    params: { id },
  });
}

function educationAgentHeaders(): Record<string, string> {
  const accessStore = useAccessStore();
  // Agent 一轮可能包含多次模型/工具调用，期间 access token 可能被页面自动刷新并立即撤销。
  // 后端 OAuth2TokenService 已支持将 refresh token 用作 WebSocket/长连接鉴权令牌，
  // 因此 SSE 使用稳定的 refresh token；普通 REST 请求仍由 requestClient 使用 access token。
  const streamToken = accessStore.refreshToken || accessStore.accessToken;
  const headers: Record<string, string> = {
    Authorization: `Bearer ${streamToken}`,
    'Content-Type': 'application/json',
  };
  if (accessStore.tenantId) {
    headers['tenant-id'] = String(accessStore.tenantId);
  }
  if (accessStore.visitTenantId) {
    headers['visit-tenant-id'] = String(accessStore.visitTenantId);
  }
  return headers;
}

export async function stopEducationAgentStream(requestId: string): Promise<void> {
  const url = `${agentV2ApiURL}/api/v2/education-agent/chat-stream/stop`;
  for (let attempt = 0; attempt < 2; attempt++) {
    let response: Response;
    try {
      response = await fetch(url, {
        body: JSON.stringify({ requestId }),
        headers: educationAgentHeaders(),
        method: 'POST',
        signal: AbortSignal.timeout(3_000),
      });
    } catch (error) {
      if (attempt > 0) throw error;
      continue;
    }
    if (response.status === 202) return;
    if (response.status < 500 || attempt > 0) break;
  }
  throw new Error('服务端停止状态暂未确认。');
}

export async function sendEducationAgentStream(options: {
  attachmentIds?: number[];
  conversationId?: number;
  ctrl: AbortController;
  message: string;
  modelId?: number;
  onClose: () => void;
  onError: (error: unknown) => void;
  onMessage: (event: any) => void;
  requestId: string;
  taskType?: 'CHAT' | 'EXAM_GRADING';
  scanTaskId?: number;
}) {
  const headers = educationAgentHeaders();
  const url = `${agentV2ApiURL}/api/v2/education-agent/chat-stream`;
  const body = JSON.stringify({
    conversationId: options.conversationId,
    message: options.message,
    modelId: options.modelId,
    attachmentIds: options.attachmentIds,
    requestId: options.requestId,
    resumeOnDisconnect: true,
    taskType: options.taskType,
    scanTaskId: options.scanTaskId,
  });
  let conversationId: number | undefined;
  let assistantMessageId: number | undefined;
  let cursor = 0;
  let terminal = false;
  for (let attempt = 0; attempt <= 2 && !options.ctrl.signal.aborted; attempt++) {
    const replay = attempt > 0;
    const query = new URLSearchParams({
      after: String(cursor),
      assistantMessageId: String(assistantMessageId),
      conversationId: String(conversationId),
    });
    let retryable = true;
    let failure: unknown;
    try {
      await fetchEventSource(replay ? `${url}/replay?${query}` : url, {
        body: replay ? undefined : body,
        headers,
        method: replay ? 'get' : 'post',
        openWhenHidden: true,
        async onopen(response) {
          const contentType = response.headers.get('content-type') || '';
          if (response.ok && contentType.toLowerCase().includes('text/event-stream')) {
            return;
          }
          retryable = response.status >= 500;
          if (replay && [404, 409].includes(response.status)) {
            throw new Error('回答暂时无法续传，请查看会话历史。');
          }
          if ([502, 503, 504].includes(response.status)) {
            throw new Error('Agent V2 服务暂时不可用，请检查 48090 服务及代理连接后重试。');
          }
          if ([401, 403].includes(response.status)) {
            throw new Error('Agent 登录状态已失效或没有访问权限，请重新登录后重试。');
          }
          if (response.status === 429) {
            throw new Error('Agent 请求过于频繁或并发已满，请稍后重试。');
          }
          throw new Error(`Agent 流式连接失败（HTTP ${response.status}），请联系管理员检查服务日志。`);
        },
        onerror(error) {
          // Stop fetchEventSource from repeating the initial POST or retrying forever.
          throw error;
        },
        onmessage(event) {
          if (!event.data) return;
          if (event.id) {
            const id = Number(event.id);
            if (!Number.isSafeInteger(id) || id > cursor + 1) {
              throw new Error('回答事件缺失，请查看会话历史。');
            }
            if (id <= cursor) return;
            cursor = id;
          }
          try {
            const frame = JSON.parse(event.data);
            if (frame.event === 'status' && frame.data?.assistantMessageId) {
              conversationId = Number(frame.data.conversationId);
              assistantMessageId = Number(frame.data.assistantMessageId);
            }
            terminal ||= frame.event === 'done' || frame.event === 'error';
          } catch {
            // The caller owns display of malformed frames.
          }
          options.onMessage(event);
        },
        signal: options.ctrl.signal,
      });
    } catch (error) {
      failure = error;
    }
    if (options.ctrl.signal.aborted) return;
    if (!terminal && retryable && attempt < 2 && cursor && conversationId && assistantMessageId) {
      continue;
    }
    if (failure && !terminal) options.onError(failure);
    else options.onClose();
    return;
  }
}

export async function executeWhiteboardIntelligenceV2(data: {
  action: 'BIOLOGY_PROCESS_EXPLAIN' | 'CHEMISTRY_EQUATION_ANALYZE' | 'CHINESE_CLASSICAL_TRANSLATE' | 'CHINESE_TEXT_EXPLAIN' | 'CIVICS_CASE_ANALYZE' | 'ENGLISH_GRAMMAR_ANALYZE' | 'ENGLISH_TRANSLATE' | 'GEOGRAPHY_CONCEPT_EXPLAIN' | 'HISTORY_TIMELINE' | 'INFORMATION_TECH_CODE_EXPLAIN' | 'KNOWLEDGE_EXPLAIN' | 'PHYSICS_FORMULA_ANALYZE';
  confirmedText?: string;
  formulaText?: string;
  elementIds: string[];
  pageNo: number;
  whiteboardId: number;
}) {
  const accessStore = useAccessStore();
  const token = accessStore.accessToken || accessStore.refreshToken;
  const headers: Record<string, string> = {
    Authorization: `Bearer ${token}`,
    'Content-Type': 'application/json',
  };
  if (accessStore.tenantId) headers['tenant-id'] = String(accessStore.tenantId);
  if (accessStore.visitTenantId) headers['visit-tenant-id'] = String(accessStore.visitTenantId);
  const response = await fetch(`${agentV2ApiURL}/api/v2/education-agent/whiteboard/intelligence`, {
    body: JSON.stringify(data), headers, method: 'POST',
  });
  const result = await response.json().catch(() => ({}));
  if (!response.ok) {
    const detail = result?.detail;
    throw new Error(typeof detail === 'string' ? detail : detail?.message || '白板 Agent V2 处理失败');
  }
  return result as import('#/api/education').EducationApi.WhiteboardIntelligenceResult;
}

/** 白板手写选区 OCR：只调用 Agent V2，不回退到第一版 Agent。 */
export async function recognizeWhiteboardSelectionV2(data: {
  elementIds: string[];
  imageAttachmentId: number;
  includeFormulas?: boolean;
  pageNo: number;
  targetAction: 'BIOLOGY_PROCESS_EXPLAIN' | 'CHEMISTRY_EQUATION_ANALYZE' | 'CHINESE_CLASSICAL_TRANSLATE' | 'CHINESE_TEXT_EXPLAIN' | 'CIVICS_CASE_ANALYZE' | 'ENGLISH_GRAMMAR_ANALYZE' | 'ENGLISH_TRANSLATE' | 'GEOGRAPHY_CONCEPT_EXPLAIN' | 'HISTORY_TIMELINE' | 'INFORMATION_TECH_CODE_EXPLAIN' | 'KNOWLEDGE_EXPLAIN' | 'MATH_FUNCTION_GRAPH' | 'PHYSICS_FORMULA_ANALYZE';
  whiteboardId: number;
}) {
  const accessStore = useAccessStore();
  const token = accessStore.accessToken || accessStore.refreshToken;
  const headers: Record<string, string> = {
    Authorization: `Bearer ${token}`,
    'Content-Type': 'application/json',
  };
  if (accessStore.tenantId) headers['tenant-id'] = String(accessStore.tenantId);
  if (accessStore.visitTenantId) headers['visit-tenant-id'] = String(accessStore.visitTenantId);
  const response = await fetch(`${agentV2ApiURL}/api/v2/education-agent/whiteboard/recognize-selection`, {
    body: JSON.stringify(data), headers, method: 'POST',
  });
  const result = await response.json().catch(() => ({}));
  if (!response.ok) {
    const detail = result?.detail;
    throw new Error(typeof detail === 'string' ? detail : detail?.message || 'Agent V2 手写识别失败');
  }
  return result as import('#/api/education').EducationApi.WhiteboardIntelligenceResult;
}

export interface WhiteboardPracticeQuestion {
  analysis?: string;
  answer: string;
  defaultScore?: number;
  difficultyLevel: number;
  generated?: boolean;
  id?: number;
  knowledgePointNames?: string[];
  options?: Array<{ content: string; key: string }>;
  questionType: number;
  stem: string;
}

export interface WhiteboardPracticeResult {
  capability: string;
  generatedCount: number;
  gradeName: string;
  knowledgePoints: Array<{ id: number; name: string }>;
  questions: WhiteboardPracticeQuestion[];
  subjectName: string;
}

/** 白板出题：按当前知识点从题库抽 5 题，不足时由 Agent 围绕同一知识点生成并自动入库。 */
export async function generateWhiteboardQuestionsV2(data: {
  elementIds: string[];
  pageNo: number;
  whiteboardId: number;
}) {
  const accessStore = useAccessStore();
  const token = accessStore.accessToken || accessStore.refreshToken;
  const headers: Record<string, string> = {
    Authorization: `Bearer ${token}`,
    'Content-Type': 'application/json',
  };
  if (accessStore.tenantId) headers['tenant-id'] = String(accessStore.tenantId);
  if (accessStore.visitTenantId) headers['visit-tenant-id'] = String(accessStore.visitTenantId);
  const response = await fetch(`${agentV2ApiURL}/api/v2/education-agent/whiteboard/questions`, {
    body: JSON.stringify(data), headers, method: 'POST',
  });
  const result = await response.json().catch(() => ({}));
  if (!response.ok) {
    const detail = result?.detail;
    throw new Error(typeof detail === 'string' ? detail : detail?.message || '白板出题失败');
  }
  return result as WhiteboardPracticeResult;
}

/** 图像型学科工具：选区图像直接进入 Agent V2 视觉理解和 RAG 校准。 */
export async function analyzeWhiteboardVisualV2(data: {
  action: 'ARTWORK_ANALYZE' | 'BIOLOGY_DIAGRAM_ANALYZE' | 'CHEMISTRY_APPARATUS_ANALYZE' | 'GEOGRAPHY_MAP_ANALYZE' | 'MUSIC_SCORE_ANALYZE' | 'PE_MOVEMENT_ANALYZE' | 'PHYSICS_CIRCUIT_ANALYZE';
  elementIds: string[];
  imageAttachmentId: number;
  pageNo: number;
  whiteboardId: number;
}) {
  const accessStore = useAccessStore();
  const token = accessStore.accessToken || accessStore.refreshToken;
  const headers: Record<string, string> = {
    Authorization: `Bearer ${token}`,
    'Content-Type': 'application/json',
  };
  if (accessStore.tenantId) headers['tenant-id'] = String(accessStore.tenantId);
  if (accessStore.visitTenantId) headers['visit-tenant-id'] = String(accessStore.visitTenantId);
  const response = await fetch(`${agentV2ApiURL}/api/v2/education-agent/whiteboard/visual-intelligence`, {
    body: JSON.stringify(data), headers, method: 'POST',
  });
  const result = await response.json().catch(() => ({}));
  if (!response.ok) {
    const detail = result?.detail;
    throw new Error(typeof detail === 'string' ? detail : detail?.message || 'Agent V2 图示分析失败');
  }
  return result as import('#/api/education').EducationApi.WhiteboardIntelligenceResult;
}

/** 根据服务端授权后的课堂统计生成总结；固定走 Agent V2，不提供 V1 回退。 */
export async function generateWhiteboardClassroomSummaryV2(sessionId: number) {
  const accessStore = useAccessStore();
  const token = accessStore.accessToken || accessStore.refreshToken;
  const headers: Record<string, string> = {
    Authorization: `Bearer ${token}`,
    'Content-Type': 'application/json',
  };
  if (accessStore.tenantId) headers['tenant-id'] = String(accessStore.tenantId);
  if (accessStore.visitTenantId) headers['visit-tenant-id'] = String(accessStore.visitTenantId);
  const response = await fetch(`${agentV2ApiURL}/api/v2/education-agent/whiteboard/classroom-summary`, {
    body: JSON.stringify({ sessionId }), headers, method: 'POST',
  });
  const result = await response.json().catch(() => ({}));
  if (!response.ok) {
    const detail = result?.detail;
    throw new Error(typeof detail === 'string' ? detail : detail?.message || 'Agent V2 课堂总结生成失败');
  }
  return result as EducationAgentApi.WhiteboardClassroomSummary;
}
