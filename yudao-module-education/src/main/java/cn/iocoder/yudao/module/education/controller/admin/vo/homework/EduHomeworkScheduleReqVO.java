package cn.iocoder.yudao.module.education.controller.admin.vo.homework;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.time.LocalDateTime;

@Data
public class EduHomeworkScheduleReqVO {
    @NotNull(message = "定时发布时间不能为空")
    private LocalDateTime scheduledPublishTime;
}
