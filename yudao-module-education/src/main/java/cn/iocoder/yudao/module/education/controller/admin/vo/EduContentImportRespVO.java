package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.List;

@Data
@AllArgsConstructor
public class EduContentImportRespVO {
    private Integer successCount;
    private Integer failureCount;
    private List<String> errors;
}
