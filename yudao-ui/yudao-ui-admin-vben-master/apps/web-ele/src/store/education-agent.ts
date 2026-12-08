import { onScopeDispose, watch } from 'vue';

import { useAccessStore, useUserStore } from '@vben/stores';
import { defineStore } from 'pinia';

import {
  getEducationAgentActions,
  getEducationAgentCapabilities,
  getEducationAgentConversations,
  getEducationAgentIdentity,
  getEducationAgentMessages,
  recoverEducationApprovalContinuations,
  sendEducationAgentStream,
  stopEducationAgentStream,
  uploadEducationAgentAttachment,
  waitForEducationApprovalContinuation,
} from '#/api/ai/education-agent';

import {
  createEducationAgentSessionService,
  educationAgentOwnerScope,
} from './education-agent-session-service';

export const useEducationAgentStore = defineStore(
  'education-agent-sessions',
  () => {
    const access = useAccessStore();
    const user = useUserStore();
    const service = createEducationAgentSessionService({
      actions: getEducationAgentActions,
      capabilities: getEducationAgentCapabilities,
      conversations: getEducationAgentConversations,
      identity: getEducationAgentIdentity,
      messages: getEducationAgentMessages,
      recoverApprovals: recoverEducationApprovalContinuations,
      stop: stopEducationAgentStream,
      stream: sendEducationAgentStream,
      upload: uploadEducationAgentAttachment,
      waitForApproval: waitForEducationApprovalContinuation,
    });
    const { setScope, dispose, ...state } = service;
    // Pinia owns this watcher: component unmount does not dispose it. Token values
    // are deliberately excluded; refreshing the same principal does not cancel work.
    watch(
      () =>
        educationAgentOwnerScope({
          userId: user.userInfo?.id,
          tenantId: access.tenantId,
          visitTenantId: access.visitTenantId,
          authenticated: !!access.accessToken,
          expired: access.loginExpired,
        }),
      setScope,
      { immediate: true, flush: 'sync' },
    );
    onScopeDispose(dispose);
    return state;
  },
  { persist: false },
); // Business data is memory-only, even if global persistence defaults change.
