package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 教学白板页面，contentJson 保存与渲染框架无关的元素数组。 */
@TableName("edu_whiteboard_page")
@KeySequence("edu_whiteboard_page_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduWhiteboardPageDO extends TenantBaseDO {
    @TableId
    private Long id;
    private Long whiteboardId;
    private Integer pageNo;
    private String title;
    private Integer backgroundType;
    private String backgroundValue;
    private String contentJson;
    private String thumbnailUrl;
    private Integer version;
}
