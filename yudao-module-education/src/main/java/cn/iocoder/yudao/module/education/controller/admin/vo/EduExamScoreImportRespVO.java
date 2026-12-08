package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class EduExamScoreImportRespVO {
    private int successCount;
    private int failureCount;
    private List<String> errors = new ArrayList<>();
}
