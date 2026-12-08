import type { App } from 'vue';
import type { ApprovalContinuation, ApprovalRecoveryPage, EducationAgentApi } from '../api/ai/education-agent';
import type { AgentSessionApi } from './education-agent-session-service';

import { createApp, h, nextTick } from 'vue';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import {
  createEducationAgentSessionService,
  educationAgentOwnerScope,
  resetEducationAgentSessionOwners,
} from './education-agent-session-service';

type StreamOptions = Parameters<AgentSessionApi['stream']>[0];
type Service = ReturnType<typeof createEducationAgentSessionService>;

const owners: Service[] = [];
const apps: App[] = [];

function deferred<T>() {
  let resolve!: (value: T) => void;
  const promise = new Promise<T>((done) => { resolve = done; });
  return { promise, resolve };
}

function conversation(id: number): EducationAgentApi.Conversation {
  return {
    id, title: `合成会话${id}`, model: 'deepseek-chat', modelId: 3,
    createTime: '', updateTime: '',
  };
}

function history(id: number, answer: string): EducationAgentApi.Message[] {
  return [
    { id: id * 10, conversationId: id, type: 'user', content: '合成问题' },
    { id: id * 10 + 1, conversationId: id, type: 'assistant', content: answer },
  ];
}

function fixture() {
  const streams: StreamOptions[] = [];
  const api = {
    actions: vi.fn(async (_id: number): Promise<EducationAgentApi.Action[]> => []),
    capabilities: vi.fn(async () => ({ maxAttachmentCount: 5 }) as EducationAgentApi.Capability),
    conversations: vi.fn(async (): Promise<EducationAgentApi.Conversation[]> => []),
    identity: vi.fn(async () => ({ audience: 'STAFF' }) as EducationAgentApi.Identity),
    messages: vi.fn(async (_id: number): Promise<EducationAgentApi.Message[]> => []),
    recoverApprovals: vi.fn(async (_id: number, _after: number): Promise<ApprovalRecoveryPage> => ({
      continuations: [], nextAfterMessageId: null,
    })),
    stop: vi.fn(async (_requestId: string) => {}),
    stream: vi.fn((options: StreamOptions) => {
      streams.push(options);
      return new Promise<void>(() => {});
    }),
    upload: vi.fn(async (file: File) => ({
      id: 9, kind: 'DOCUMENT', mimeType: file.type, name: file.name,
      size: file.size, textExtracted: true, url: '/synthetic-attachment',
    }) as EducationAgentApi.Attachment),
    waitForApproval: vi.fn(async (_id: string): Promise<ApprovalContinuation | undefined> => undefined),
  } satisfies AgentSessionApi;
  const service = createEducationAgentSessionService(api);
  owners.push(service);
  service.setScope('["7",1,null]');
  return { api, service, streams };
}

function emit(stream: StreamOptions, event: string, data?: unknown, agent?: string) {
  stream.onMessage({ data: JSON.stringify({ event, data, agent }) });
}

function bind(stream: StreamOptions, id: number) {
  emit(stream, 'status', {
    conversationId: id, userMessageId: id * 10, assistantMessageId: id * 10 + 1,
  }, 'supervisor');
}

function send(service: Service, text = '合成问题') {
  service.input.value = text;
  service.selectedModelId.value = 3;
  service.sendMessage();
}

function subscribePage(service: Service) {
  const host = document.createElement('div');
  document.body.append(host);
  const app = createApp({
    render: () => h('output', service.messages.value.map((message) => message.content).join('|')),
  });
  app.mount(host);
  apps.push(app);
  return { app, host };
}

beforeEach(() => { vi.useFakeTimers(); });
afterEach(() => {
  apps.splice(0).forEach((app) => app.unmount());
  owners.splice(0).forEach((owner) => owner.dispose());
  document.body.innerHTML = '';
  vi.restoreAllMocks();
  vi.useRealTimers();
});

describe('Agent 应用级会话所有权', () => {
  it('页面真正卸载后原连接和打字机继续，重新挂载恢复同一会话与操作卡片', async () => {
    const { api, service, streams } = fixture();
    const page = subscribePage(service);
    send(service);
    const stream = streams[0]!;
    bind(stream, 101);
    const draft = { id: 71, conversationId: 101, messageId: 1011, actionStatus: 0 } as EducationAgentApi.Action;
    api.actions.mockResolvedValue([draft]);
    await service.reloadActions();
    page.app.unmount();
    apps.splice(apps.indexOf(page.app), 1);

    emit(stream, 'token', '后台继续🙂');
    await vi.advanceTimersByTimeAsync(60);
    expect(service.messages.value.at(-1)?.content).toBe('后台继');
    expect(stream.ctrl.signal.aborted).toBe(false);
    expect(service.activeConversationId.value).toBe(101);

    const replacement = subscribePage(service);
    await nextTick();
    expect(replacement.host.textContent).toContain('后台继');
    expect(service.actions.value).toEqual([draft]);
    expect(service.sending.value).toBe(true);
    expect(api.stream).toHaveBeenCalledTimes(1);

    api.messages.mockResolvedValue(history(101, '后台继续🙂完成'));
    emit(stream, 'result', '后台继续🙂完成');
    emit(stream, 'done');
    await vi.advanceTimersByTimeAsync(500);
    await nextTick();
    expect(replacement.host.textContent).toContain('后台继续🙂完成');
    expect(service.sending.value).toBe(false);
    expect(service.streamErrors.size).toBe(0);
  });

  it('两个未分配编号的会话也互相独立，晚到的编号不能强行切回旧会话', async () => {
    const { api, service, streams } = fixture();
    send(service, '第一问');
    service.createConversation();
    send(service, '第二问');
    bind(streams[0]!, 101);
    expect(service.activeConversationId.value).toBeUndefined();
    bind(streams[1]!, 202);
    expect(service.activeConversationId.value).toBe(202);
    emit(streams[0]!, 'token', '甲会话');
    emit(streams[1]!, 'token', '乙会话');
    await vi.advanceTimersByTimeAsync(100);
    expect(service.messages.value.at(-1)?.content).toBe('乙会话');
    expect(service.activeStreamCount.value).toBe(2);
    await service.selectConversation(conversation(101));
    expect(service.messages.value.at(-1)?.content).toBe('甲会话');
    expect(api.stream).toHaveBeenCalledTimes(2);
    expect(streams.every((stream) => !stream.ctrl.signal.aborted)).toBe(true);
  });

  it('只停止当前会话，已收到的缓冲继续显示，另一个后台连接仍运行', async () => {
    const { api, service, streams } = fixture();
    send(service, '第一问');
    bind(streams[0]!, 101);
    emit(streams[0]!, 'token', '甲会话🙂');
    service.createConversation();
    send(service, '第二问');
    bind(streams[1]!, 202);
    emit(streams[1]!, 'token', '乙会话');
    await service.selectConversation(conversation(101));
    api.messages.mockImplementation(async (id) => history(id, id === 101 ? '甲会话🙂' : '乙会话'));
    service.stopGenerate();
    await vi.advanceTimersByTimeAsync(300);
    expect(service.messages.value.at(-1)?.content).toBe('甲会话🙂');
    expect(streams[0]!.ctrl.signal.aborted).toBe(true);
    expect(api.stop).toHaveBeenCalledExactlyOnceWith(streams[0]!.requestId);
    expect(streams[1]!.ctrl.signal.aborted).toBe(false);
    expect(service.isConversationStreaming(202)).toBe(true);
    expect(service.activeStreamCount.value).toBe(1);
  });

  it('新设备打开会话时分页发现并续跑服务端待分析任务', async () => {
    const { api, service } = fixture();
    const original = history(101, '原草案');
    api.messages.mockResolvedValueOnce(original).mockResolvedValue([
      ...original,
      { id: 1012, replyId: 1011, conversationId: 101, type: 'assistant', content: '恢复分析' },
    ]);
    api.recoverApprovals.mockResolvedValueOnce({
      continuations: [{ approvalId: 'server-approval', sourceMessageId: 1011, status: 'RUNNING' }],
      nextAfterMessageId: 1011,
    });
    api.waitForApproval.mockResolvedValueOnce({ status: 'COMPLETED', messageId: 1012 });
    await service.selectConversation(conversation(101));
    await vi.advanceTimersByTimeAsync(0);
    expect(api.recoverApprovals.mock.calls).toEqual([[101, 0], [101, 1011]]);
    expect(api.waitForApproval).toHaveBeenCalledTimes(1);
    expect(api.waitForApproval.mock.calls[0]?.[0]).toBe('server-approval');
    expect(service.messages.value.map((item) => item.id)).toEqual([1010, 1011, 1012]);
  });

  it('原生分片后的最终后缀只追加一次，纠正结果原子替换旧队列', async () => {
    const { api, service, streams } = fixture();
    send(service);
    bind(streams[0]!, 101);
    emit(streams[0]!, 'token', '答案🙂');
    await vi.advanceTimersByTimeAsync(20);
    emit(streams[0]!, 'result', '答案🙂\n检索提示：召回可能不完整。');
    emit(streams[0]!, 'result', '答案🙂\n检索提示：召回可能不完整。');
    await vi.advanceTimersByTimeAsync(1000);
    expect(service.messages.value.at(-1)?.content).toBe('答案🙂\n检索提示：召回可能不完整。');
    emit(streams[0]!, 'result', '经校验的更正🙂');
    expect(service.messages.value.at(-1)?.content).toBe('经校验的更正🙂');
    api.messages.mockResolvedValue(history(101, '经校验的更正🙂'));
    emit(streams[0]!, 'done');
    await vi.advanceTimersByTimeAsync(100);
    expect(service.messages.value.at(-1)?.content).toBe('经校验的更正🙂');
    expect(service.activeStreamCount.value).toBe(0);
  });

  it('部分回答遇到错误或无终态 EOF 后保持中断状态，不自动重放请求', async () => {
    for (const transportError of [false, true]) {
      const { service, streams, api } = fixture();
      send(service);
      bind(streams[0]!, 101);
      emit(streams[0]!, 'token', '已收到🙂');
      if (transportError) expect(() => streams[0]!.onError(new Error('合成断线'))).toThrow('合成断线');
      else streams[0]!.onClose();
      await vi.advanceTimersByTimeAsync(500);
      expect(service.messages.value.at(-1)?.content).toBe('已收到🙂');
      expect(service.streamErrors.has(1011)).toBe(true);
      expect(service.sending.value).toBe(false);
      expect(api.stream).toHaveBeenCalledTimes(1);
    }
  });

  it('logout 入口同步中止所有连接并清空页面、缓存和排队数据', async () => {
    const { service, streams } = fixture();
    await service.initialize();
    send(service, '第一问');
    bind(streams[0]!, 101);
    emit(streams[0]!, 'token', '不能跨账号残留');
    service.createConversation();
    send(service, '第二问');
    bind(streams[1]!, 202);
    service.input.value = '未发送草稿';
    service.pendingAttachments.value = [{ id: 9, name: '合成附件' } as EducationAgentApi.Attachment];
    service.streamErrors.set(99, '合成错误');
    service.actions.value = [{ id: 71 } as EducationAgentApi.Action];
    expect(vi.getTimerCount()).toBe(2);

    resetEducationAgentSessionOwners();
    expect(streams.every((stream) => stream.ctrl.signal.aborted)).toBe(true);
    expect(vi.getTimerCount()).toBe(0);
    expect(service.ownerScope.value).toBeNull();
    expect(service.activeStreamCount.value).toBe(0);
    expect(service.activeConversationId.value).toBeUndefined();
    expect(service.selectedModelId.value).toBeUndefined();
    expect(service.messages.value).toEqual([]);
    expect(service.actions.value).toEqual([]);
    expect(service.conversations.value).toEqual([]);
    expect(service.pendingAttachments.value).toEqual([]);
    expect(service.collaborationSteps.value).toEqual([]);
    expect(service.streamErrors.size).toBe(0);
    expect(service.identity.value).toBeUndefined();
    expect(service.capabilities.value).toBeUndefined();
    expect(service.input.value).toBe('');
  });

  it('scope 清除后的旧 token/error/close 回调和延迟 REST 响应不能污染新账号', async () => {
    const { api, service, streams } = fixture();
    const caps = deferred<EducationAgentApi.Capability>();
    const who = deferred<EducationAgentApi.Identity>();
    const list = deferred<EducationAgentApi.Conversation[]>();
    const records = deferred<EducationAgentApi.Message[]>();
    const drafts = deferred<EducationAgentApi.Action[]>();
    api.capabilities.mockReturnValue(caps.promise);
    api.identity.mockReturnValue(who.promise);
    api.conversations.mockReturnValue(list.promise);
    api.messages.mockReturnValue(records.promise);
    api.actions.mockReturnValue(drafts.promise);
    const initialization = service.initialize();
    const selection = service.selectConversation(conversation(101));
    send(service);
    bind(streams[0]!, 101);
    emit(streams[0]!, 'token', '旧账号答案');
    emit(streams[0]!, 'result', '旧账号答案');
    emit(streams[0]!, 'done');
    await vi.advanceTimersByTimeAsync(300);
    service.setScope('["8",2,3]');
    emit(streams[0]!, 'token', '不能显示');
    expect(() => streams[0]!.onError(new Error('旧错误'))).not.toThrow();
    streams[0]!.onClose();

    caps.resolve({ maxAttachmentCount: 5 } as EducationAgentApi.Capability);
    who.resolve({ audience: 'STAFF' } as EducationAgentApi.Identity);
    list.resolve([conversation(101)]);
    records.resolve(history(101, '旧账号记录'));
    drafts.resolve([{ id: 71 } as EducationAgentApi.Action]);
    await Promise.all([initialization, selection]);
    await vi.advanceTimersByTimeAsync(100);
    expect(service.ownerScope.value).toBe('["8",2,3]');
    expect(service.messages.value).toEqual([]);
    expect(service.conversations.value).toEqual([]);
    expect(service.actions.value).toEqual([]);
    expect(service.identity.value).toBeUndefined();
    expect(service.capabilities.value).toBeUndefined();
    expect(service.streamErrors.size).toBe(0);
    expect(service.loading.value).toBe(false);
  });

  it('上一轮 finalize 的延迟元数据不能覆盖或删除同会话的新连接', async () => {
    const { api, service, streams } = fixture();
    const oldHistory = deferred<EducationAgentApi.Message[]>();
    api.messages.mockReturnValueOnce(oldHistory.promise);
    send(service, '第一问');
    bind(streams[0]!, 101);
    emit(streams[0]!, 'token', '第一轮');
    emit(streams[0]!, 'result', '第一轮');
    emit(streams[0]!, 'done');
    await vi.advanceTimersByTimeAsync(200);
    expect(service.sending.value).toBe(false);
    send(service, '第二问');
    emit(streams[1]!, 'token', '第二轮正在生成');
    oldHistory.resolve(history(101, '旧元数据'));
    await vi.advanceTimersByTimeAsync(200);
    expect(service.messages.value).toHaveLength(4);
    expect(service.messages.value.at(-1)?.content).toBe('第二轮正在生成');
    expect(service.isConversationStreaming(101)).toBe(true);
    expect(service.activeStreamCount.value).toBe(1);
    expect(streams[1]!.ctrl.signal.aborted).toBe(false);
  });

  it('同账号重叠历史和操作查询的旧响应不能覆盖更新的查询', async () => {
    const { api, service } = fixture();
    const oldHistory = deferred<EducationAgentApi.Message[]>();
    const oldActions = deferred<EducationAgentApi.Action[]>();
    api.messages.mockReturnValueOnce(oldHistory.promise).mockResolvedValueOnce(history(101, '新历史'));
    api.actions.mockReturnValueOnce(oldActions.promise).mockResolvedValueOnce([{ id: 2 } as EducationAgentApi.Action]);
    const first = service.selectConversation(conversation(101));
    await service.selectConversation(conversation(101));
    oldHistory.resolve(history(101, '旧历史'));
    oldActions.resolve([{ id: 1 } as EducationAgentApi.Action]);
    await first;
    expect(service.messages.value.at(-1)?.content).toBe('新历史');
    expect(service.actions.value.map((action) => action.id)).toEqual([2]);

    const staleActions = deferred<EducationAgentApi.Action[]>();
    api.actions.mockReturnValueOnce(staleActions.promise).mockResolvedValueOnce([{ id: 3 } as EducationAgentApi.Action]);
    const olderReload = service.reloadActions(101);
    await service.reloadActions(101);
    staleActions.resolve([{ id: 1 } as EducationAgentApi.Action]);
    await olderReload;
    expect(service.actions.value.map((action) => action.id)).toEqual([3]);
  });

  it('旧会话列表响应不能覆盖新列表，删除后不能由待处理响应复活', async () => {
    const { api, service } = fixture();
    const oldList = deferred<EducationAgentApi.Conversation[]>();
    api.conversations.mockReturnValueOnce(oldList.promise).mockResolvedValueOnce([conversation(202)]);
    const olderLoad = service.loadConversations();
    await service.loadConversations();
    oldList.resolve([conversation(101)]);
    await olderLoad;
    expect(service.conversations.value.map((item) => item.id)).toEqual([202]);

    const beforeDelete = deferred<EducationAgentApi.Conversation[]>();
    api.conversations.mockReturnValueOnce(beforeDelete.promise);
    const loading = service.loadConversations();
    service.forgetConversation(202);
    beforeDelete.resolve([conversation(202)]);
    await loading;
    expect(service.conversations.value).toEqual([]);
  });

  it('A 会话请求晚于 B 或新会话返回时不改变当前消息、操作或 loading', async () => {
    for (const openNew of [false, true]) {
      const { api, service } = fixture();
      const oldHistory = deferred<EducationAgentApi.Message[]>();
      const oldDrafts = deferred<EducationAgentApi.Action[]>();
      api.messages.mockReturnValueOnce(oldHistory.promise).mockResolvedValueOnce(history(202, 'B 会话答案'));
      api.actions.mockReturnValueOnce(oldDrafts.promise).mockResolvedValueOnce([{ id: 202 } as EducationAgentApi.Action]);
      const selectingA = service.selectConversation(conversation(101));
      if (openNew) service.createConversation();
      else await service.selectConversation(conversation(202));
      oldHistory.resolve(history(101, 'A 会话答案'));
      oldDrafts.resolve([{ id: 101 } as EducationAgentApi.Action]);
      await selectingA;
      expect(service.activeConversationId.value).toBe(openNew ? undefined : 202);
      expect(service.messages.value.at(-1)?.content).toBe(openNew ? undefined : 'B 会话答案');
      expect(service.actions.value.map((action) => action.id)).toEqual(openNew ? [] : [202]);
      expect(service.loading.value).toBe(false);
    }
  });

  it('页面卸载不终止同账号附件上传，重新进入可取回待发送附件', async () => {
    const { api, service } = fixture();
    const completion = deferred<EducationAgentApi.Attachment>();
    api.upload.mockReturnValueOnce(completion.promise);
    const page = subscribePage(service);
    const uploading = service.uploadAttachments([new File(['synthetic'], '合成.txt', { type: 'text/plain' })]);
    expect(service.attachmentUploading.value).toBe(true);
    page.app.unmount();
    apps.splice(apps.indexOf(page.app), 1);
    completion.resolve({ id: 9, name: '合成.txt' } as EducationAgentApi.Attachment);
    expect(await uploading).toEqual([]);
    subscribePage(service);
    expect(service.pendingAttachments.value.map((item) => item.id)).toEqual([9]);
    expect(service.attachmentUploading.value).toBe(false);
    expect(api.upload).toHaveBeenCalledTimes(1);
  });

  it('旧账号上传晚返回不会添加附件或清除新账号的上传状态', async () => {
    const { api, service } = fixture();
    const oldUpload = deferred<EducationAgentApi.Attachment>();
    const newUpload = deferred<EducationAgentApi.Attachment>();
    api.upload.mockReturnValueOnce(oldUpload.promise).mockReturnValueOnce(newUpload.promise);
    const first = service.uploadAttachments([new File(['old'], '旧合成.txt')]);
    service.setScope('["8",1,null]');
    const second = service.uploadAttachments([new File(['new'], '新合成.txt')]);
    oldUpload.resolve({ id: 9, name: '旧合成.txt' } as EducationAgentApi.Attachment);
    expect(await first).toEqual([]);
    expect(service.pendingAttachments.value).toEqual([]);
    expect(service.attachmentUploading.value).toBe(true);
    newUpload.resolve({ id: 10, name: '新合成.txt' } as EducationAgentApi.Attachment);
    expect(await second).toEqual([]);
    expect(service.pendingAttachments.value.map((item) => item.id)).toEqual([10]);
    expect(service.attachmentUploading.value).toBe(false);
  });

  it('同账号上传期间切换会话或新建草稿，旧附件不得进入新的会话草稿', async () => {
    for (const createNew of [false, true]) {
      const { api, service } = fixture();
      const oldUpload = deferred<EducationAgentApi.Attachment>();
      api.upload.mockReturnValueOnce(oldUpload.promise);
      const uploading = service.uploadAttachments([new File(['old'], 'A会话合成.txt')]);
      expect(service.attachmentUploading.value).toBe(true);
      if (createNew) service.createConversation();
      else await service.selectConversation(conversation(202));
      expect(service.attachmentUploading.value).toBe(false);
      oldUpload.resolve({ id: 9, name: 'A会话合成.txt' } as EducationAgentApi.Attachment);
      expect(await uploading).toEqual([]);
      expect(service.pendingAttachments.value).toEqual([]);
      expect(service.attachmentUploading.value).toBe(false);
      expect(service.activeConversationId.value).toBe(createNew ? undefined : 202);
    }
  });

  it('A 会话旧上传的 finally 不能复位 B 会话新上传的状态', async () => {
    const { api, service } = fixture();
    const oldUpload = deferred<EducationAgentApi.Attachment>();
    const newUpload = deferred<EducationAgentApi.Attachment>();
    api.upload.mockReturnValueOnce(oldUpload.promise).mockReturnValueOnce(newUpload.promise);
    const first = service.uploadAttachments([new File(['old'], 'A会话合成.txt')]);
    await service.selectConversation(conversation(202));
    const second = service.uploadAttachments([new File(['new'], 'B会话合成.txt')]);
    expect(service.attachmentUploading.value).toBe(true);
    oldUpload.resolve({ id: 9, name: 'A会话合成.txt' } as EducationAgentApi.Attachment);
    expect(await first).toEqual([]);
    expect(service.pendingAttachments.value).toEqual([]);
    expect(service.attachmentUploading.value).toBe(true);
    newUpload.resolve({ id: 10, name: 'B会话合成.txt' } as EducationAgentApi.Attachment);
    expect(await second).toEqual([]);
    expect(service.pendingAttachments.value.map((item) => item.id)).toEqual([10]);
    expect(service.attachmentUploading.value).toBe(false);
  });

  it('被选中不代表专项完成，只有 completed 状态才能清除 pending', () => {
    const { service, streams } = fixture();
    send(service);
    emit(streams[0]!, 'status', { selectedAgents: ['general', 'knowledge'] }, 'deterministic_supervisor');
    expect(service.collaborationSteps.value.every((step) => step.pending)).toBe(true);
    emit(streams[0]!, 'status', { completed: true }, 'identity_guard');
    expect(service.collaborationSteps.value.every((step) => step.pending)).toBe(true);
    emit(streams[0]!, 'status', { completed: true }, 'specialist_team');
    expect(service.collaborationSteps.value.every((step) => !step.pending)).toBe(true);
  });

  it('同一 principal 的命名空间不变时不取消，换用户或租户时立即取消', () => {
    const { service, streams } = fixture();
    const principal = { userId: 7, tenantId: 1, authenticated: true };
    service.setScope(educationAgentOwnerScope(principal));
    send(service);
    service.setScope(educationAgentOwnerScope({ ...principal }));
    expect(streams[0]!.ctrl.signal.aborted).toBe(false);
    service.setScope(educationAgentOwnerScope({ ...principal, visitTenantId: 2 }));
    expect(streams[0]!.ctrl.signal.aborted).toBe(true);
    expect(service.messages.value).toEqual([]);
    send(service);
    service.setScope(educationAgentOwnerScope({ ...principal, userId: 8 }));
    expect(streams[1]!.ctrl.signal.aborted).toBe(true);
    send(service);
    service.setScope(educationAgentOwnerScope({ ...principal, userId: 8, tenantId: 3 }));
    expect(streams[2]!.ctrl.signal.aborted).toBe(true);
  });

  it('应用 owner 不把会话、队列或错误写入 localStorage，dispose 注销 logout 回调', () => {
    const storageWrite = vi.spyOn(Storage.prototype, 'setItem');
    const { service, streams } = fixture();
    send(service);
    emit(streams[0]!, 'token', '仅内存中的合成回答');
    service.streamErrors.set(-2, '仅内存中的合成错误');
    expect(storageWrite).not.toHaveBeenCalled();
    service.dispose();
    const disposedVersion = service.scopeVersion.value;
    expect(streams[0]!.ctrl.signal.aborted).toBe(true);
    resetEducationAgentSessionOwners();
    expect(service.scopeVersion.value).toBe(disposedVersion);
    expect(vi.getTimerCount()).toBe(0);
  });
});

describe('Agent trusted owner namespace', () => {
  it('以服务端 userId、登录租户与访问租户命名空间，不接受缺失或无效 principal', () => {
    const principal = { authenticated: true, tenantId: 1, userId: 7 };
    expect(educationAgentOwnerScope(principal)).toBe('["7",1,null]');
    expect(educationAgentOwnerScope({ ...principal, userId: '7', visitTenantId: 2 })).toBe('["7",1,2]');
    expect(educationAgentOwnerScope({ ...principal, authenticated: false })).toBeNull();
    expect(educationAgentOwnerScope({ ...principal, expired: true })).toBeNull();
    expect(educationAgentOwnerScope({ ...principal, tenantId: null })).toBeNull();
    for (const userId of [undefined, null, '', 0, -1, 'username', '1/2', Number.NaN]) {
      expect(educationAgentOwnerScope({ ...principal, userId })).toBeNull();
    }
  });
});
