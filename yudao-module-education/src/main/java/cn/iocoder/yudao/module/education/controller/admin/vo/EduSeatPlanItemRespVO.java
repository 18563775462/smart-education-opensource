package cn.iocoder.yudao.module.education.controller.admin.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Schema(description = "管理后台 - 座位预览 Response VO")
@Data
public class EduSeatPlanItemRespVO {
    private Long studentId;
    private String studentNo;
    private String studentName;
    private String seatNo;
    private Integer rowNo;
    private Integer colNo;
    private String groupName;
}
