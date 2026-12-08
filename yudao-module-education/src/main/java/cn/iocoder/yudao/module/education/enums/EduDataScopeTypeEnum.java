package cn.iocoder.yudao.module.education.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 教育数据范围。多角色采用并集；没有配置时强制退化为 RELATED，禁止默认全校可见。
 */
@Getter
@AllArgsConstructor
public enum EduDataScopeTypeEnum {
    SCHOOL(1, "全校"),
    CAMPUS(2, "指定校区"),
    GRADE(3, "指定年级"),
    CLASS(4, "指定班级"),
    RELATED(5, "本人任教/管理关系"),
    SELF(6, "仅本人"),
    SUBJECT(7, "指定学科（全部年级）");

    private final Integer type;
    private final String name;
}
