import { beforeEach, expect, it, vi } from 'vitest';

import {
  decideEducationAgentAction,
  sendEducationAgentStream,
  waitForEducationApprovalContinuation,
} from './index';

const { fetchEventSource, post } = vi.hoisted(() => ({
  fetchEventSource: vi.fn(),
  post: vi.fn(),
}));
vi.mock('#/api/request', () => ({ requestClient: { post } }));
vi.mock('@vben/request', () => ({ fetchEventSource }));
vi.mock('@vben/stores', () => ({
  useAccessStore: () => ({ accessToken: 'fixture', tenantId: 1 }),
}));

const action = { id: 90, conversationId: 12 };
const approvalId = '236f3cdf-44de-4797-a092-cf4ff73a224a';
const base = '/ai/education-agent-v2/action/approval';

beforeEach(() => {
  fetchEventSource.mockReset();
  post.mockReset();
});

it('submits the decision against the server-issued approval ID', async () => {
  post
    .mockResolvedValueOnce({ approvalId, status: 'WAITING_APPROVAL' })
    .mockResolvedValueOnce({ approvalId, status: 'CONFIRMED', resultId: 44 });
  await expect(decideEducationAgentAction(action, true)).resolves.toMatchObject({ approvalId, resultId: 44 });
  expect(post.mock.calls).toEqual([
    [`${base}/start`, { actionId: 90, conversationId: 12 }],
    [`${base}/${approvalId}/resume`, { approved: true }],
  ]);
});

it('uses a completed receipt without submitting another decision', async () => {
  post.mockResolvedValueOnce({ approvalId, status: 'CONFIRMED', resultId: 44 });
  await expect(decideEducationAgentAction(action, true)).resolves.toMatchObject({ approvalId, resultId: 44 });
  expect(post).toHaveBeenCalledTimes(1);
});

it('requests the analysis for the existing approval without a new confirmation', async () => {
  const fetch = vi.fn().mockResolvedValue({
    ok: true, status: 200,
    json: async () => ({ continuation: { status: 'COMPLETED', messageId: 901 } }),
  });
  vi.stubGlobal('fetch', fetch);
  try {
    await expect(waitForEducationApprovalContinuation(approvalId, () => true))
      .resolves.toEqual({ status: 'COMPLETED', messageId: 901 });
    expect(fetch.mock.calls[0]?.[0]).toContain(`/approvals/${approvalId}/continuation`);
    expect(fetch.mock.calls[0]?.[1].method).toBe('POST');
    expect(post).not.toHaveBeenCalled();
  } finally {
    vi.unstubAllGlobals();
  }
});

it('replays from the acknowledged cursor with GET after a dropped connection', async () => {
  const message = (id: string, event: string, data?: unknown) => ({
    data: JSON.stringify({ data, event }),
    id,
  });
  fetchEventSource
    .mockImplementationOnce(async (_url, options) => {
      options.onmessage(message('1', 'status', { assistantMessageId: 99, conversationId: 88 }));
      options.onmessage(message('2', 'token', '已收到'));
      throw new Error('连接中断');
    })
    .mockImplementationOnce(async (_url, options) => {
      options.onmessage(message('2', 'token', '已收到'));
      options.onmessage(message('3', 'result', '已收到草案'));
      options.onmessage(message('4', 'done'));
    });
  const onMessage = vi.fn();
  const onClose = vi.fn();
  const onError = vi.fn();
  await sendEducationAgentStream({
    ctrl: new AbortController(), message: '生成草案', onClose, onError, onMessage,
    requestId: 'test-agent-stream-1',
  });
  expect(fetchEventSource.mock.calls.map((call) => call[1].method)).toEqual(['post', 'get']);
  expect(fetchEventSource.mock.calls[1]?.[0]).toContain(
    '/replay?after=2&assistantMessageId=99&conversationId=88',
  );
  expect(onMessage.mock.calls.map((call) => call[0].id)).toEqual(['1', '2', '3', '4']);
  expect(onClose).toHaveBeenCalledOnce();
  expect(onError).not.toHaveBeenCalled();
});
