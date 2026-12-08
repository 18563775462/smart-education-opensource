package cn.iocoder.yudao.module.education.controller.admin.vo;

import cn.iocoder.yudao.module.education.dal.dataobject.EduTeachingAssignmentDO;
import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.List;

@Data
@AllArgsConstructor
public class EduExamTeachingScopeRespVO {
    private boolean allSchool;
    private List<EduTeachingAssignmentDO> assignments;
}
