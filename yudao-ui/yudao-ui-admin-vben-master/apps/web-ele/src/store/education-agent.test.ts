import type { App } from 'vue';
import type { AgentSessionApi } from './education-agent-session-service';

import { createApp, h, nextTick } from 'vue';
import { createPinia, disposePinia, setActivePinia } from 'pinia';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { useAccessStore } from '../../../../packages/stores/src/modules/access';
import { useUserStore } from '../../../../packages/stores/src/modules/user';

import { useEducationAgentStore } from './education-agent';

type StreamOptions = Parameters<AgentSessionApi['stream']>[0];
type AgentStore = ReturnType<typeof useEducationAgentStore>;

const backend = vi.hoisted(() => ({
  getEducationAgentActions: vi.fn(async () => []),
  getEducationAgentCapabilities: vi.fn(async () => ({})),
  getEducationAgentConversations: vi.fn(async () => []),
  getEducationAgentIdentity: vi.fn(async () => ({ audience: 'STAFF' })),
  getEducationAgentMessages: vi.fn(async () => []),
  recoverEducationApprovalContinuations: vi.fn(async () => ({
    continuations: [], nextAfterMessageId: null,
  })),
  sendEducationAgentStream: vi.fn((_options: StreamOptions) => new Promise<void>(() => {})),
  stopEducationAgentStream: vi.fn(async () => {}),
  uploadEducationAgentAttachment: vi.fn(async () => ({})),
  waitForEducationApprovalContinuation: vi.fn(async () => undefined),
}));

// Mock only the backend adapter. The wrapper, Pinia, Vue and both core auth
// stores remain real, including the wrapper's synchronous principal watcher.
vi.mock('../api/ai/education-agent', () => backend);
vi.mock('@vben/stores', async () => ({
  ...await import('../../../../packages/stores/src/modules/access'),
  ...await import('../../../../packages/stores/src/modules/user'),
}));

const apps: App[] = [];
const piniaOwners: ReturnType<typeof createPinia>[] = [];

function fixture() {
  const pinia = createPinia();
  piniaOwners.push(pinia);
  setActivePinia(pinia);
  // Inspect actual defineStore options through a real Pinia plugin, without
  // importing the persistence runtime owned by another workspace package.
  let agentPersist: unknown = 'not-created';
  pinia.use(({ options, store }) => {
    if (store.$id === 'education-agent-sessions') agentPersist = options.persist;
  });
  const access = useAccessStore(pinia);
  const user = useUserStore(pinia);
  access.setTenantId(1);
  access.setAccessToken('synthetic-access-a');
  access.setRefreshToken('synthetic-refresh-a');
  user.setUserInfo({ id: 7, userId: '7', nickname: '合成用户', username: 'synthetic', avatar: '' });
  let store!: AgentStore;
  function mount() {
    const host = document.createElement('div');
    document.body.append(host);
    const app = createApp({
      setup() {
        // First creation deliberately happens inside a component, not a detached fixture.
        store = useEducationAgentStore();
        return () => h('output', store.messages.map((message) => message.content).join('|'));
      },
    });
    app.use(pinia);
    app.mount(host);
    apps.push(app);
    return { app, host, store };
  }
  return { access, getAgentPersist: () => agentPersist, mount, pinia, user };
}

function unmount(app: App) {
  app.unmount();
  apps.splice(apps.indexOf(app), 1);
}

function start(store: AgentStore) {
  store.input = '仅用于测试的合成问题';
  store.selectedModelId = 3;
  store.sendMessage();
  return backend.sendEducationAgentStream.mock.calls.at(-1)![0];
}

function emit(stream: StreamOptions, event: string, data: unknown) {
  stream.onMessage({ data: JSON.stringify({ event, data }) });
}

beforeEach(() => {
  vi.useFakeTimers();
  vi.clearAllMocks();
  localStorage.clear();
});
afterEach(() => {
  apps.splice(0).forEach((app) => app.unmount());
  piniaOwners.splice(0).forEach((pinia) => disposePinia(pinia));
  document.body.innerHTML = '';
  localStorage.clear();
  vi.restoreAllMocks();
  vi.useRealTimers();
});

describe('Agent 真实 Pinia wrapper 与认证生命周期', () => {
  it('组件内创建的 store 在卸载后保留连接和认证观察者，原 Pinia 重新挂载恢复原会话', async () => {
    const owner = fixture();
    const first = owner.mount();
    const stream = start(first.store);
    emit(stream, 'status', { conversationId: 101, userMessageId: 1010, assistantMessageId: 1011 });
    unmount(first.app);
    owner.access.setAccessToken('synthetic-access-b');
    owner.access.setRefreshToken('synthetic-refresh-b');
    expect(stream.ctrl.signal.aborted).toBe(false);
    emit(stream, 'token', '后台继续🙂');
    await vi.advanceTimersByTimeAsync(60);

    const second = owner.mount();
    await nextTick();
    expect(second.store).toBe(first.store);
    expect(second.store.activeConversationId).toBe(101);
    expect(second.host.textContent).toContain('后台继');
    expect(second.store.sending).toBe(true);
    expect(backend.sendEducationAgentStream).toHaveBeenCalledTimes(1);
    expect(stream.ctrl.signal.aborted).toBe(false);
    expect(stream.modelId).toBe(3);

    // This runs after the first component has gone: the auth watcher must still be alive.
    unmount(second.app);
    const timersBeforeScopeChange = vi.getTimerCount();
    owner.access.setVisitTenantId(2);
    expect(stream.ctrl.signal.aborted).toBe(true);
    expect(first.store.messages).toEqual([]);
    // Vue's first development app may install its own delayed devtools timer.
    expect(vi.getTimerCount()).toBe(timersBeforeScopeChange - 1);
  });

  it.each(['visit-tenant', 'login-tenant', 'user-id', 'token-null', 'login-expired'] as const)(
    '%s 变化同步取消并清空，页面卸载不会使认证 watcher 失效', (change) => {
      const owner = fixture();
      const page = owner.mount();
      const stream = start(page.store);
      emit(stream, 'status', { conversationId: 101, userMessageId: 1010, assistantMessageId: 1011 });
      emit(stream, 'token', '不能跨账号保留');
      page.store.pendingAttachments = [{ id: 9, name: '合成附件' }] as AgentStore['pendingAttachments'];
      unmount(page.app);

      if (change === 'visit-tenant') owner.access.setVisitTenantId(2);
      else if (change === 'login-tenant') owner.access.setTenantId(2);
      else if (change === 'user-id') owner.user.setUserInfo({
        id: 8, userId: '8', nickname: '另一个合成用户', username: 'synthetic-other', avatar: '',
      });
      else if (change === 'token-null') owner.access.setAccessToken(null);
      else owner.access.setLoginExpired(true);

      // No nextTick: scope teardown is deliberately synchronous.
      expect(stream.ctrl.signal.aborted).toBe(true);
      expect(page.store.messages).toEqual([]);
      expect(page.store.pendingAttachments).toEqual([]);
      expect(page.store.actions).toEqual([]);
      expect(page.store.streamErrors.size).toBe(0);
      expect(page.store.activeConversationId).toBeUndefined();
      expect(page.store.activeStreamCount).toBe(0);
      expect(vi.getTimerCount()).toBe(0);
      emit(stream, 'token', '旧连接晚到内容');
      expect(page.store.messages).toEqual([]);
    },
  );

  it('$reset 可直接用于 resetAllStores，取消所有 timer 且不因旧回调恢复数据', () => {
    const owner = fixture();
    const page = owner.mount();
    const stream = start(page.store);
    emit(stream, 'status', { conversationId: 101, userMessageId: 1010, assistantMessageId: 1011 });
    emit(stream, 'token', '合成内容');
    expect(vi.getTimerCount()).toBe(1);
    page.store.$reset();
    expect(stream.ctrl.signal.aborted).toBe(true);
    expect(page.store.ownerScope).toBeNull();
    expect(page.store.messages).toEqual([]);
    expect(vi.getTimerCount()).toBe(0);
    emit(stream, 'result', '旧结果');
    stream.onClose();
    expect(page.store.messages).toEqual([]);
  });

  it('缺少后端 Java UserVO.id 时不把显示字段 userId 当成可信 principal', () => {
    const owner = fixture();
    owner.user.setUserInfo({ userId: '7', nickname: '合成用户', username: 'synthetic', avatar: '' });
    const page = owner.mount();
    expect(page.store.ownerScope).toBeNull();
    page.store.input = '不应发出的合成问题';
    page.store.sendMessage();
    expect(backend.sendEducationAgentStream).not.toHaveBeenCalled();
    owner.user.setUserInfo({ id: 7, userId: '7', nickname: '合成用户', username: 'synthetic', avatar: '' });
    expect(page.store.ownerScope).not.toBeNull();
    start(page.store);
    expect(backend.sendEducationAgentStream).toHaveBeenCalledTimes(1);
  });

  it('真实 store 配置显式 persist:false，Agent 状态不写入 localStorage', async () => {
    const storageWrite = vi.spyOn(Storage.prototype, 'setItem');
    const owner = fixture();
    const page = owner.mount();
    const stream = start(page.store);
    emit(stream, 'token', '只能保留于内存');
    await vi.advanceTimersByTimeAsync(100);
    await nextTick();
    expect(owner.getAgentPersist()).toBe(false);
    expect(localStorage.getItem('agent-integration:education-agent-sessions')).toBeNull();
    expect(storageWrite.mock.calls.some(([key]) => key.includes('education-agent-sessions'))).toBe(false);
  });
});
