package cn.iocoder.yudao.module.ai.controller.admin.education.v2;

/** SSE 只允许公开正文增量、模型标识和脱敏错误，不序列化供应商响应或异常。 */
public final class EducationAgentV2ModelStreamFrameVO {

    private EducationAgentV2ModelStreamFrameVO() {
    }

    public record Token(String content, Long modelId, String platform, String model) {
    }

    public record Error(String message, int code) {
    }
}
