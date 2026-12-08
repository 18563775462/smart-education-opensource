package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class EduWhiteboardSessionStartReqVO {
    @NotNull private Long whiteboardId;
    private Long timetableItemId;
}
