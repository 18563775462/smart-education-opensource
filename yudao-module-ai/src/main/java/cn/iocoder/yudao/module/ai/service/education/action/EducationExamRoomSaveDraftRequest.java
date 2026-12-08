package cn.iocoder.yudao.module.ai.service.education.action;

import lombok.Data;
import lombok.EqualsAndHashCode;

/** 考场新增或修改草案；id 为空新增，否则修改。 */
@Data
@EqualsAndHashCode(callSuper = true)
public class EducationExamRoomSaveDraftRequest extends EducationExamRoomDraftRequest {
    private Long id;
}
