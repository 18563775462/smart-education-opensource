export interface AgentCollaborationStep {
  code: string;
  name: string;
  pending?: boolean;
  success: boolean;
}

export function newEducationAgentRequestId(): string {
  return Array.from(crypto.getRandomValues(new Uint8Array(16)), (byte) =>
    byte.toString(16).padStart(2, '0'),
  ).join('');
}

export function selectedAgentStep(code: string): AgentCollaborationStep {
  const names: Record<string, string> = {
    analytics: '学情分析', exam_arrangement: '考试与考场',
    file_vision: '文件与图片', general: '对话助手',
    governance: '权限核对', knowledge: '学校知识库', learning_plan: '学习计划',
    operations: '教务处理', parent: '家长服务',
    psychology: '心理支持', score_entry: '成绩录入',
    student: '学业助手', timetable: '课表与任课',
    wrong_question: '错题诊断',
  };
  // 被路由选中不等于工作已完成，也不是调用降级。
  return { code, name: names[code] || '相关处理', pending: true, success: true };
}

/** Reconcile the authoritative answer without replaying already received chunks. */
export function reconcileStreamResult(
  displayed: string,
  pending: readonly string[],
  canonical: string,
): { displayed: string; pending: string[] } {
  const received = displayed + pending.join('');
  if (canonical.startsWith(received)) {
    return {
      displayed,
      pending: [...pending, ...Array.from(canonical.slice(received.length))],
    };
  }
  // A correction must also discard stale, not-yet-painted text.
  return { displayed: canonical, pending: [] };
}

export function streamTerminalError(state: {
  errorMessage?: string;
  manualStopped: boolean;
  receivedDone: boolean;
  receivedResult: boolean;
}): string | undefined {
  if (state.manualStopped) return undefined;
  if (state.errorMessage) return state.errorMessage;
  if (!state.receivedDone || !state.receivedResult) {
    return '连接已中断，回答可能不完整，请查看历史记录后重试。';
  }
  return undefined;
}
