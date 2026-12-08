package cn.iocoder.yudao.module.education.controller.admin.vo.homework;

import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDateTime;

@Data
public class EduHomeworkCopyReqVO {
    @Size(max = 200) private String title;
    private LocalDateTime deadline;
}
