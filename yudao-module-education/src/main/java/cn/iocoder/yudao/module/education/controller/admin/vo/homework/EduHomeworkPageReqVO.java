package cn.iocoder.yudao.module.education.controller.admin.vo.homework;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDateTime;

@Data
@EqualsAndHashCode(callSuper = true)
public class EduHomeworkPageReqVO extends PageParam {
    private Integer status;
    private Long subjectId;
    private Long classId;
    @Size(max = 200) private String keyword;
    @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime[] deadline;
}
