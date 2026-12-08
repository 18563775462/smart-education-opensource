package cn.iocoder.yudao.module.education.controller.admin.vo.mobile;

import lombok.Data;

import java.time.LocalDate;

/** 教师移动端学生详情中的公开成长摘要，不暴露证书、审核及档案标识信息。 */
@Data
public class EduMobileGrowthSimpleRespVO {

    private Long id;
    private Integer recordType;
    private String recordTitle;
    private String recordContent;
    private LocalDate recordDate;
    private String organizationName;

}
