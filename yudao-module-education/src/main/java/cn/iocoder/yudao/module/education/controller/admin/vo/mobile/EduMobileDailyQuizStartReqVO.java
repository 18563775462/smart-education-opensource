package cn.iocoder.yudao.module.education.controller.admin.vo.mobile;

import lombok.Data;

@Data
public class EduMobileDailyQuizStartReqVO {
    /** 是否尝试联网智能出题；模型不可用时自动降级为知识库选题。 */
    private Boolean online;
}
