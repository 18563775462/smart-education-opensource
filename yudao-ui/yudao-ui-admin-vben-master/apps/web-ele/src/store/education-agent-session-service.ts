import type {
  ApprovalContinuation,
  ApprovalRecoveryPage,
  EducationAgentApi,
} from '../api/ai/education-agent';
import type { AgentCollaborationStep } from '../views/education/agent/stream-state';

import { computed, reactive, ref, shallowRef } from 'vue';

import { notifyAgentReplyFinished } from '../desktop';
import { stripAgentMarkers } from '../views/education/agent/agent-message';
import {
  newEducationAgentRequestId,
  reconcileStreamResult,
  selectedAgentStep,
  streamTerminalError,
} from '../views/education/agent/stream-state';

type StreamOptions = {
  attachmentIds?: number[];
  conversationId?: number;
  ctrl: AbortController;
  message: string;
  modelId?: number;
  onClose: () => void;
  onError: (error: unknown) => void;
  onMessage: (event: { data: string }) => void;
  requestId: string;
};

export interface AgentSessionApi {
  actions: (id: number) => Promise<EducationAgentApi.Action[]>;
  capabilities: () => Promise<EducationAgentApi.Capability>;
  conversations: () => Promise<EducationAgentApi.Conversation[]>;
  identity: () => Promise<EducationAgentApi.Identity>;
  messages: (id: number) => Promise<EducationAgentApi.Message[]>;
  recoverApprovals: (id: number, afterMessageId: number) => Promise<ApprovalRecoveryPage>;
  stop: (requestId: string) => Promise<void>;
  stream: (options: StreamOptions) => Promise<void>;
  upload: (file: File) => Promise<EducationAgentApi.Attachment>;
  waitForApproval: (
    approvalId: string, isCurrent: () => boolean,
  ) => Promise<ApprovalContinuation | undefined>;
}

type Session = {
  assistantMessage: EducationAgentApi.Message;
  collaborationSteps: AgentCollaborationStep[];
  controller: AbortController;
  conversationId?: number;
  displayQueue: string[];
  errorMessage?: string;
  finalized: boolean;
  manualStopped: boolean;
  messages: EducationAgentApi.Message[];
  networkDone: boolean;
  receivedDone: boolean;
  receivedResult: boolean;
  requestId: string;
  scope: number;
  timer?: ReturnType<typeof setInterval>;
  userMessage: EducationAgentApi.Message;
};

const ownerResets = new Set<() => void>();

/** Called at logout entry, before waiting for the logout HTTP request. */
export function resetEducationAgentSessionOwners() {
  ownerResets.forEach((reset) => reset());
}

/** Only trusted authentication state defines the namespace; never a bearer value. */
export function educationAgentOwnerScope(value: {
  authenticated: boolean;
  expired?: boolean;
  tenantId: null | number;
  userId: unknown;
  visitTenantId?: null | number;
}): null | string {
  if (!value.authenticated || value.expired || value.tenantId === null)
    return null;
  const userId = String(value.userId ?? '');
  if (!/^[1-9]\d*$/.test(userId)) return null;
  return JSON.stringify([userId, value.tenantId, value.visitTenantId ?? null]);
}

/** Application lifetime owner. No DOM, component callbacks, credentials or persistence. */
export function createEducationAgentSessionService(api: AgentSessionApi) {
  const ownerScope = ref<null | string>(null);
  const scopeVersion = ref(0);
  const conversations = ref<EducationAgentApi.Conversation[]>([]);
  const activeConversationId = ref<number>();
  const selectedModelId = ref<number>();
  const messages = ref<EducationAgentApi.Message[]>([]);
  const actions = ref<EducationAgentApi.Action[]>([]);
  const collaborationSteps = ref<AgentCollaborationStep[]>([]);
  const capabilities = ref<EducationAgentApi.Capability>();
  const identity = ref<EducationAgentApi.Identity>();
  const input = ref('');
  const pendingAttachments = ref<EducationAgentApi.Attachment[]>([]);
  const attachmentUploading = ref(false);
  const loading = ref(false);
  const streamErrors = reactive(new Map<number, string>());
  const streamSessions = new Map<number, Session>();
  const allSessions = new Set<Session>();
  const pendingSession = shallowRef<Session>();
  const messageCache = new Map<number, EducationAgentApi.Message[]>();
  const actionCache = new Map<number, EducationAgentApi.Action[]>();
  const revision = ref(0);
  let viewVersion = 0;
  let listVersion = 0;
  const actionVersions = new Map<number, number>();
  const historyVersions = new Map<number, number>();
  const recoveringApprovals = new Map<number, number>();
  const approvalPolls = new Map<string, Promise<ApprovalContinuation | undefined>>();
  let nextMessageId = -1;
  let attachmentViewVersion = 0;
  let uploadVersion = 0;

  function clearAttachmentDraft() {
    attachmentViewVersion++;
    uploadVersion++;
    pendingAttachments.value = [];
    attachmentUploading.value = false;
  }

  const isCurrentScope = (scope: number) =>
    ownerScope.value !== null && scope === scopeVersion.value;
  function activeSession() {
    revision.value;
    return activeConversationId.value === undefined
      ? pendingSession.value
      : streamSessions.get(activeConversationId.value);
  }
  const sending = computed(
    () => !!activeSession() && !activeSession()!.finalized,
  );
  const activeStreamCount = computed(() => {
    revision.value;
    return [...allSessions].filter((session) => !session.finalized).length;
  });
  function isConversationStreaming(id: number) {
    revision.value;
    return !!streamSessions.get(id) && !streamSessions.get(id)!.finalized;
  }
  function isMessageStreaming(message: EducationAgentApi.Message) {
    revision.value;
    return [...allSessions].some(
      (session) => session.assistantMessage === message && !session.finalized,
    );
  }

  function clear() {
    // Invalidate callbacks before abort(), which can synchronously invoke handlers.
    scopeVersion.value++;
    viewVersion++;
    listVersion++;
    ownerScope.value = null;
    for (const session of allSessions) {
      session.finalized = true;
      if (session.timer) clearInterval(session.timer);
      session.displayQueue.length = 0;
      session.controller.abort();
      // Release business data even if a transport cancellation takes time to settle.
      session.messages.length = 0;
      session.assistantMessage.content = '';
      session.userMessage.content = '';
    }
    allSessions.clear();
    streamSessions.clear();
    messageCache.clear();
    actionCache.clear();
    actionVersions.clear();
    historyVersions.clear();
    recoveringApprovals.clear();
    approvalPolls.clear();
    streamErrors.clear();
    pendingSession.value = undefined;
    activeConversationId.value = undefined;
    selectedModelId.value = undefined;
    conversations.value = [];
    messages.value = [];
    actions.value = [];
    collaborationSteps.value = [];
    capabilities.value = undefined;
    identity.value = undefined;
    input.value = '';
    clearAttachmentDraft();
    loading.value = false;
    revision.value++;
  }
  ownerResets.add(clear);
  function setScope(scope: null | string) {
    if (scope === ownerScope.value) return;
    clear();
    ownerScope.value = scope;
  }
  function dispose() {
    clear();
    ownerResets.delete(clear);
  }

  async function loadConversations() {
    const scope = scopeVersion.value;
    if (!isCurrentScope(scope)) return;
    const version = ++listVersion;
    const values = await api.conversations();
    if (isCurrentScope(scope) && version === listVersion)
      conversations.value = values;
  }
  async function initialize() {
    const scope = scopeVersion.value;
    if (!isCurrentScope(scope)) return;
    const [caps, who] = await Promise.all([
      api.capabilities(),
      api.identity(),
      loadConversations(),
    ]);
    if (isCurrentScope(scope)) {
      capabilities.value = caps;
      identity.value = who;
    }
  }
  async function reloadActions(id = activeConversationId.value) {
    const scope = scopeVersion.value;
    if (id === undefined || !isCurrentScope(scope)) return;
    const version = (actionVersions.get(id) ?? 0) + 1;
    actionVersions.set(id, version);
    const values = await api.actions(id);
    if (!isCurrentScope(scope) || actionVersions.get(id) !== version) return;
    actionCache.set(id, values);
    if (activeConversationId.value === id) actions.value = values;
  }

  async function mergeApprovalMessages(id: number, scope: number, resultId?: number) {
    if (!isCurrentScope(scope)) return;
    const history = await api.messages(id);
    if (!isCurrentScope(scope)) return;
    const session = streamSessions.get(id);
    const existing = session?.messages ?? messageCache.get(id);
    if (!existing) return;
    const knownIds = new Set(existing.map((message) => message.id));
    const assistants = new Set(history.filter((item) => item.type === 'assistant').map((item) => item.id));
    const added = history.filter((item) =>
      !knownIds.has(item.id) &&
      (resultId === undefined
        ? item.type === 'assistant' && item.replyId !== undefined && assistants.has(item.replyId)
        : item.id === resultId),
    );
    if (!added.length) return;
    if (session) {
      session.messages.push(...added);
    } else {
      const merged = [...existing, ...added].sort((a, b) => a.id - b.id);
      messageCache.set(id, merged);
      if (activeConversationId.value === id) messages.value = merged;
    }
  }

  function followApproval(
    approvalId: string, conversationId: number, initial?: ApprovalContinuation,
  ): Promise<ApprovalContinuation | undefined> {
    const scope = scopeVersion.value;
    if (!isCurrentScope(scope)) return Promise.resolve(undefined);
    const key = `${scope}:${approvalId}`;
    const pending = approvalPolls.get(key);
    if (pending) return pending;
    const task = (async () => {
      const result = initial?.status === 'COMPLETED' ? initial : await api.waitForApproval(
        approvalId, () => isCurrentScope(scope),
      );
      if (result?.status === 'COMPLETED' && result.messageId !== undefined) {
        await mergeApprovalMessages(conversationId, scope, result.messageId);
      }
      return isCurrentScope(scope) ? result : undefined;
    })().finally(() => approvalPolls.delete(key));
    approvalPolls.set(key, task);
    return task;
  }

  async function recoverApprovals(id: number, scope: number) {
    if (!isCurrentScope(scope) || recoveringApprovals.get(id) === scope) return;
    recoveringApprovals.set(id, scope);
    try {
      let after = 0;
      while (isCurrentScope(scope)) {
        const page = await api.recoverApprovals(id, after);
        if (!isCurrentScope(scope)) return;
        await Promise.allSettled(page.continuations.map((item) =>
          followApproval(item.approvalId, id, item),
        ));
        const next = page.nextAfterMessageId;
        if (next === null || next <= after) break;
        after = next;
      }
      await mergeApprovalMessages(id, scope);
    } catch {
      // Recovery is retried when the user opens the conversation again.
    } finally {
      if (recoveringApprovals.get(id) === scope) recoveringApprovals.delete(id);
    }
  }

  async function selectConversation(
    conversation: EducationAgentApi.Conversation,
  ) {
    const scope = scopeVersion.value;
    if (!isCurrentScope(scope)) return;
    if (activeConversationId.value !== conversation.id) clearAttachmentDraft();
    const view = ++viewVersion;
    activeConversationId.value = conversation.id;
    selectedModelId.value = conversation.modelId;
    const session = streamSessions.get(conversation.id);
    messages.value =
      session?.messages ?? messageCache.get(conversation.id) ?? [];
    collaborationSteps.value = session?.collaborationSteps ?? [];
    actions.value = actionCache.get(conversation.id) ?? [];
    loading.value = !session && messages.value.length === 0;
    try {
      if (session) {
        await reloadActions(conversation.id);
        return;
      }
      const historyVersion = (historyVersions.get(conversation.id) ?? 0) + 1;
      const actionVersion = (actionVersions.get(conversation.id) ?? 0) + 1;
      historyVersions.set(conversation.id, historyVersion);
      actionVersions.set(conversation.id, actionVersion);
      const [history, drafts] = await Promise.all([
        api.messages(conversation.id),
        api.actions(conversation.id),
      ]);
      if (!isCurrentScope(scope)) return;
      // A stream may have started while the history request was in flight.
      const historyCurrent =
        historyVersions.get(conversation.id) === historyVersion;
      const actionsCurrent =
        actionVersions.get(conversation.id) === actionVersion;
      if (historyCurrent && !streamSessions.has(conversation.id))
        messageCache.set(conversation.id, history);
      if (actionsCurrent) actionCache.set(conversation.id, drafts);
      if (
        view === viewVersion &&
        activeConversationId.value === conversation.id
      ) {
        if (historyCurrent)
          messages.value =
            streamSessions.get(conversation.id)?.messages ?? history;
        if (actionsCurrent) actions.value = drafts;
      }
    } finally {
      if (isCurrentScope(scope) && view === viewVersion) loading.value = false;
      if (isCurrentScope(scope)) void recoverApprovals(conversation.id, scope);
    }
  }
  /**
   * 用桌面端本地加密缓存快速恢复会话列表与上次打开的会话，
   * 随后 initialize() 仍以服务端数据为准进行刷新。
   */
  function hydrateLocalCache(payload: {
    conversations: EducationAgentApi.Conversation[];
    lastActiveConversationId?: number;
    messages: Record<string, EducationAgentApi.Message[]>;
  }) {
    if (ownerScope.value === null) return;
    if (payload.conversations.length) {
      conversations.value = payload.conversations;
    }
    for (const [key, values] of Object.entries(payload.messages)) {
      const id = Number(key);
      if (Number.isInteger(id) && id > 0 && Array.isArray(values) && !messageCache.has(id)) {
        messageCache.set(id, values);
      }
    }
    const lastId = payload.lastActiveConversationId;
    if (
      lastId !== undefined &&
      activeConversationId.value === undefined &&
      messages.value.length === 0 &&
      conversations.value.some((conversation) => conversation.id === lastId)
    ) {
      activeConversationId.value = lastId;
      selectedModelId.value = conversations.value.find(
        (conversation) => conversation.id === lastId,
      )?.modelId;
      messages.value = messageCache.get(lastId) ?? [];
      loading.value = false;
    }
  }

  function createConversation() {
    viewVersion++;
    activeConversationId.value = undefined;
    selectedModelId.value = undefined;
    pendingSession.value = undefined;
    messages.value = [];
    actions.value = [];
    input.value = '';
    collaborationSteps.value = [];
    clearAttachmentDraft();
    loading.value = false;
  }
  function forgetConversation(id: number) {
    listVersion++;
    historyVersions.set(id, (historyVersions.get(id) ?? 0) + 1);
    actionVersions.set(id, (actionVersions.get(id) ?? 0) + 1);
    messageCache.delete(id);
    actionCache.delete(id);
    conversations.value = conversations.value.filter(
      (conversation) => conversation.id !== id,
    );
    if (activeConversationId.value === id) createConversation();
  }

  async function uploadAttachments(files: File[]): Promise<string[]> {
    const scope = scopeVersion.value;
    if (!isCurrentScope(scope) || attachmentUploading.value) return [];
    const limit = capabilities.value?.maxAttachmentCount || 5;
    if (files.length + pendingAttachments.value.length > limit)
      return [`一次最多上传 ${limit} 个附件`];
    attachmentUploading.value = true;
    const attachmentView = attachmentViewVersion;
    const upload = ++uploadVersion;
    const currentUpload = () =>
      isCurrentScope(scope) &&
      attachmentView === attachmentViewVersion &&
      upload === uploadVersion;
    const errors: string[] = [];
    try {
      for (const file of files) {
        if (!currentUpload()) return [];
        const maxMb = capabilities.value?.maxAttachmentSizeMb || 10;
        if (file.size > maxMb * 1024 * 1024) {
          errors.push(`${file.name} 超过 ${maxMb} MB`);
          continue;
        }
        try {
          const attachment = await api.upload(file);
          if (!currentUpload()) return [];
          pendingAttachments.value.push(attachment);
        } catch {
          if (!currentUpload()) return [];
          errors.push(`${file.name} 上传或解析失败，请稍后重试。`);
        }
      }
    } finally {
      if (currentUpload()) attachmentUploading.value = false;
    }
    return errors;
  }

  async function finalize(session: Session) {
    if (session.finalized || !isCurrentScope(session.scope)) return;
    session.finalized = true;
    if (session.timer) clearInterval(session.timer);
    const error = streamTerminalError(session);
    if (error) streamErrors.set(session.assistantMessage.id, error);
    if (!session.assistantMessage.content) {
      session.assistantMessage.content = session.manualStopped
        ? '已停止生成。'
        : error || '模型未返回有效内容。';
    }
    if (!session.manualStopped && !error) {
      notifyAgentReplyFinished(stripAgentMarkers(session.assistantMessage.content));
    }
    revision.value++;
    const id = session.conversationId;
    try {
      if (id !== undefined) {
        const historyVersion = (historyVersions.get(id) ?? 0) + 1;
        const actionVersion = (actionVersions.get(id) ?? 0) + 1;
        historyVersions.set(id, historyVersion);
        actionVersions.set(id, actionVersion);
        const [history, drafts] = await Promise.all([
          api.messages(id),
          api.actions(id),
        ]);
        if (
          !isCurrentScope(session.scope) ||
          streamSessions.get(id) !== session
        )
          return;
        const assistant = history.find(
          (item) => item.id === session.assistantMessage.id,
        );
        if (error || session.manualStopped) {
          if (!assistant) history.push(session.assistantMessage);
          else if (
            session.assistantMessage.content.startsWith(assistant.content)
          )
            assistant.content = session.assistantMessage.content;
        }
        const historyCurrent = historyVersions.get(id) === historyVersion;
        const actionsCurrent = actionVersions.get(id) === actionVersion;
        if (historyCurrent) messageCache.set(id, history);
        if (actionsCurrent) actionCache.set(id, drafts);
        if (activeConversationId.value === id) {
          if (historyCurrent) messages.value = history;
          if (actionsCurrent) actions.value = drafts;
        }
      }
    } catch {
      if (
        id !== undefined &&
        isCurrentScope(session.scope) &&
        streamSessions.get(id) === session
      ) {
        messageCache.set(id, session.messages);
      }
    } finally {
      allSessions.delete(session);
      if (id !== undefined && streamSessions.get(id) === session)
        streamSessions.delete(id);
      if (pendingSession.value === session) pendingSession.value = undefined;
      revision.value++;
    }
    if (isCurrentScope(session.scope)) void loadConversations().catch(() => {});
  }

  function sendMessage() {
    const content = input.value.trim();
    const scope = scopeVersion.value;
    if (
      !isCurrentScope(scope) ||
      !content ||
      sending.value ||
      attachmentUploading.value
    )
      return;
    const attachments = [...pendingAttachments.value];
    input.value = '';
    pendingAttachments.value = [];
    const userMessage: EducationAgentApi.Message = {
      id: nextMessageId--,
      conversationId: activeConversationId.value ?? 0,
      type: 'user',
      content,
      attachments,
    };
    const assistantMessage = reactive<EducationAgentApi.Message>({
      id: nextMessageId--,
      conversationId: activeConversationId.value ?? 0,
      type: 'assistant',
      content: '',
    });
    messages.value.push(userMessage, assistantMessage);
    collaborationSteps.value = [];
    const session: Session = {
      assistantMessage,
      collaborationSteps: collaborationSteps.value,
      controller: new AbortController(),
      displayQueue: [],
      finalized: false,
      manualStopped: false,
      messages: messages.value,
      networkDone: false,
      receivedDone: false,
      receivedResult: false,
      requestId: newEducationAgentRequestId(),
      scope,
      userMessage,
    };
    allSessions.add(session);
    if (activeConversationId.value === undefined)
      pendingSession.value = session;
    else {
      session.conversationId = activeConversationId.value;
      streamSessions.set(activeConversationId.value, session);
      messageCache.set(activeConversationId.value, session.messages);
    }
    revision.value++;
    session.timer = setInterval(() => {
      if (!isCurrentScope(scope)) return;
      if (session.displayQueue.length)
        session.assistantMessage.content += session.displayQueue.shift() || '';
      if (session.networkDone && session.displayQueue.length === 0)
        void finalize(session);
    }, 20);
    const usable = () =>
      isCurrentScope(scope) && !session.finalized && !session.manualStopped;
    const networkDone = () => {
      if (isCurrentScope(scope)) session.networkDone = true;
    };
    void api
      .stream({
        conversationId: activeConversationId.value,
        ctrl: session.controller,
        message: content,
        modelId: selectedModelId.value,
        attachmentIds: attachments.map((item) => item.id),
        requestId: session.requestId,
        onMessage(event) {
          if (!usable() || !event.data) return;
          try {
            const frame = JSON.parse(event.data) as {
              agent?: string;
              data?: any;
              event: string;
            };
            const data = frame.data ?? {};
            if (frame.event === 'error') {
              session.errorMessage = data.message || 'Agent 回答失败';
              return;
            }
            if (data.conversationId && !session.conversationId) {
              const wasActive = activeSession() === session;
              session.conversationId = Number(data.conversationId);
              streamSessions.set(session.conversationId, session);
              messageCache.set(session.conversationId, session.messages);
              if (wasActive)
                activeConversationId.value = session.conversationId;
              if (pendingSession.value === session)
                pendingSession.value = undefined;
              revision.value++;
              void loadConversations().catch(() => {});
            }
            if (data.userMessageId) userMessage.id = data.userMessageId;
            if (data.assistantMessageId)
              assistantMessage.id = data.assistantMessageId;
            if (session.conversationId) {
              userMessage.conversationId = session.conversationId;
              assistantMessage.conversationId = session.conversationId;
            }
            if (frame.event === 'status') {
              if (data.type === 'execution_plan' && Array.isArray(data.steps)) {
                (data.steps as string[]).slice(0, 6).forEach((name, index) => {
                  const code = `plan-${index}`;
                  if (!session.collaborationSteps.some(step => step.code === code))
                    session.collaborationSteps.push({ code, name, pending: true, success: true });
                });
              }
              (data.selectedAgents as string[] | undefined)?.forEach((code) => {
                if (
                  !session.collaborationSteps.some((step) => step.code === code)
                )
                  session.collaborationSteps.push(selectedAgentStep(code));
              });
              (data.degradedAgents as string[] | undefined)?.forEach((code) => {
                const position = session.collaborationSteps.findIndex(
                  (step) => step.code === code,
                );
                const step = {
                  code,
                  name: selectedAgentStep(code).name,
                  pending: false,
                  success: false,
                };
                if (position < 0) session.collaborationSteps.push(step);
                else session.collaborationSteps[position] = step;
              });
              (data.ragExecution?.knowledge as string[] | undefined)?.forEach(
                (name, index) => {
                  const code = `rag-${index}`;
                  const position = session.collaborationSteps.findIndex(
                    (step) => step.code === code,
                  );
                  const step = { code, name, success: true };
                  if (position < 0) session.collaborationSteps.push(step);
                  else session.collaborationSteps[position] = step;
                },
              );
              if (frame.agent === 'specialist_team' && data.completed) {
                session.collaborationSteps.forEach((step) => {
                  step.pending = false;
                });
              }
            } else if (frame.event === 'token' && !session.receivedResult) {
              session.displayQueue.push(
                ...Array.from(String(frame.data ?? '')),
              );
            } else if (frame.event === 'result') {
              session.receivedResult = true;
              const result = reconcileStreamResult(
                assistantMessage.content,
                session.displayQueue,
                String(frame.data ?? ''),
              );
              assistantMessage.content = result.displayed;
              session.displayQueue = result.pending;
            } else if (frame.event === 'done') {
              session.receivedDone = true;
              session.networkDone = true;
            }
          } catch {
            session.errorMessage = 'Agent 流式响应格式无效，回答可能不完整。';
            session.networkDone = true;
            session.controller.abort();
          }
        },
        onError(error) {
          if (!isCurrentScope(scope)) return;
          session.errorMessage ||=
            error instanceof Error ? error.message : 'Agent 回答失败';
          session.networkDone = true;
          throw error; // Never automatically replay a turn or its tools.
        },
        onClose: networkDone,
      })
      .catch(networkDone);
  }
  function stopGenerate() {
    const session = activeSession();
    if (!session || session.finalized) return;
    session.manualStopped = true;
    if (!session.networkDone) {
      void api.stop(session.requestId).catch(() => {});
    }
    session.controller.abort();
    session.networkDone = true;
    if (session.displayQueue.length === 0) void finalize(session);
  }

  return {
    $reset: clear,
    actions,
    activeConversationId,
    activeStreamCount,
    attachmentUploading,
    capabilities,
    collaborationSteps,
    conversations,
    createConversation,
    dispose,
    followApproval,
    forgetConversation,
    hydrateLocalCache,
    identity,
    initialize,
    input,
    isConversationStreaming,
    isCurrentScope,
    isMessageStreaming,
    loadConversations,
    loading,
    messages,
    ownerScope,
    pendingAttachments,
    reloadActions,
    scopeVersion,
    selectConversation,
    selectedModelId,
    sendMessage,
    sending,
    setScope,
    stopGenerate,
    streamErrors,
    uploadAttachments,
  };
}
