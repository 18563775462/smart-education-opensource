import { describe, expect, it } from 'vitest';

import { reconcileStreamResult, selectedAgentStep, streamTerminalError } from './stream-state';

describe('Agent 原生分片与最终回答协调', () => {
  it('选中专项只标记处理中，不虚报完成或降级', () => {
    expect(selectedAgentStep('general')).toEqual({ code: 'general', name: '对话助手', pending: true, success: true });
    expect(selectedAgentStep('knowledge').pending).toBe(true);
    expect(selectedAgentStep('file_vision').name).toBe('文件与图片');
  });
  it('保留待显示分片，只追加服务端诊断后缀一次', () => {
    const canonical = '你好🙂\n\n检索提示：召回可能不完整。';
    const value = reconcileStreamResult('你', ['好', '🙂'], canonical);
    expect(value.displayed).toBe('你');
    expect(value.displayed + value.pending.join('')).toBe(canonical);
    expect(reconcileStreamResult(value.displayed, value.pending, canonical)).toEqual(value);
  });

  it('纠正、截短或清空答案时丢弃旧分片，不追加重复全文', () => {
    for (const canonical of ['更正后的回答', '旧', '']) {
      expect(reconcileStreamResult('旧回答', ['未', '显示'], canonical)).toEqual({
        displayed: canonical,
        pending: [],
      });
    }
  });

  it('确定性最终回答仍按原打字机节奏进入队列', () => {
    expect(reconcileStreamResult('', [], '经校验的回答🙂')).toEqual({
      displayed: '', pending: Array.from('经校验的回答🙂'),
    });
  });

  it('队列属于各会话，另一会话的最终结果不会影响本会话', () => {
    const first = ['甲', '🙂'];
    const second = reconcileStreamResult('乙', ['丙'], '乙丙丁');
    expect(first).toEqual(['甲', '🙂']);
    expect(second.displayed + second.pending.join('')).toBe('乙丙丁');
  });

  it('错误或缺少终态的 EOF 不能当作成功，手动停止除外', () => {
    const completed = { manualStopped: false, receivedDone: true, receivedResult: true };
    expect(streamTerminalError(completed)).toBeUndefined();
    expect(streamTerminalError({ ...completed, errorMessage: '上游中断' })).toBe('上游中断');
    expect(streamTerminalError({ ...completed, receivedDone: false })).toContain('中断');
    expect(streamTerminalError({ ...completed, receivedResult: false })).toContain('中断');
    expect(streamTerminalError({ ...completed, manualStopped: true, receivedDone: false })).toBeUndefined();
  });
});
