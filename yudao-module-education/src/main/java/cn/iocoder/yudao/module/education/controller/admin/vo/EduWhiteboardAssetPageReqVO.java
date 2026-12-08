package cn.iocoder.yudao.module.education.controller.admin.vo;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class EduWhiteboardAssetPageReqVO extends PageParam {
    private String keyword;
    private Integer assetType;
    private String componentType;
    private Long subjectId;
    private Long gradeId;
    private Integer semester;
    private Long knowledgePointId;
    private Integer status;
}
