package cn.iocoder.yudao.module.ai.controller.admin.education.v2;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.regex.Pattern;

/** Additional service identity for writes that are attributed to the Agent runtime. */
@Component
final class EducationAgentRuntimeCredential {

    static final String HEADER = "X-Education-Agent-Runtime-Key";
    private static final Pattern KEY_FORMAT = Pattern.compile("[0-9a-f]{64}");
    private final byte[] expected;

    EducationAgentRuntimeCredential(@Value("${education.agent.runtime-key:${EDU_AGENT_RUNTIME_KEY:}}") String key) {
        String normalized = key.strip();
        expected = KEY_FORMAT.matcher(normalized).matches() ? normalized.getBytes(StandardCharsets.US_ASCII) : null;
    }

    void require(String key) {
        if (expected == null || key == null || !KEY_FORMAT.matcher(key).matches()
                || !MessageDigest.isEqual(expected, key.getBytes(StandardCharsets.US_ASCII))) {
            throw new ServiceException(403, "Agent 运行服务未授权");
        }
    }
}
