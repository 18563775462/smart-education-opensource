package cn.iocoder.yudao.module.education.controller.admin.vo;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class EduTreeholePageReqVO extends PageParam {
    private String category;
    /** true 仅本人发布；false/空为同校学生匿名广场。 */
    private Boolean mine;
}
