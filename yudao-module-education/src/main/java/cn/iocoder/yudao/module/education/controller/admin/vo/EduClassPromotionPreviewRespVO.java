package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.Data;

import java.util.List;

/** 学年升年级预览：管理员确认前查看每个班级的升级结果。 */
@Data
public class EduClassPromotionPreviewRespVO {

    private Long academicYearId;
    private String academicYearName;
    private Integer targetYear;
    private Integer promoteCount;
    private Integer skipCount;
    private Long studentCount;
    private List<Item> items;

    @Data
    public static class Item {
        private Long classId;
        private String className;
        private Long campusId;
        private Long currentGradeId;
        private String currentGradeName;
        private Long targetGradeId;
        private String targetGradeName;
        private Integer entryYear;
        private Long studentCount;
        /** PROMOTE 升级；SKIP 跳过。 */
        private String action;
        private String reason;
    }
}
