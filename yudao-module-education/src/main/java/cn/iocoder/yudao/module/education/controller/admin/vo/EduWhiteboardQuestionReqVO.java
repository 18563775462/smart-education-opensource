package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/** 白板出题：选区重新鉴权与题库检索请求。 */
@Data
public class EduWhiteboardQuestionReqVO {
    @NotNull private Long whiteboardId;
    @NotNull @Min(1) private Integer pageNo;
    @NotEmpty @Size(max = 100) private List<String> elementIds;
}
