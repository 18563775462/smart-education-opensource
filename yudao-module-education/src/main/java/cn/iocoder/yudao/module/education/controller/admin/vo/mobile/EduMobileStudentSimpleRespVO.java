package cn.iocoder.yudao.module.education.controller.admin.vo.mobile;

import lombok.Data;

/**
 * 教师移动端班级名单的最小学生资料。
 *
 * 班级名单只用于进入任教学科下的学习详情，不能把学生的手机、证件号码、生日等主档案
 * 字段带到移动端，后续如需展示额外字段应按用途单独增加并完成权限审查。
 */
@Data
public class EduMobileStudentSimpleRespVO {

    private Long id;
    private String name;
    private String studentNo;

}
