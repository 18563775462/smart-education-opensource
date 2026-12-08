package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@TableName("edu_class_notice")
@KeySequence("edu_class_notice_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduClassNoticeDO extends TenantBaseDO {
    @TableId private Long id;
    private Long schoolId;
    private Long teacherId;
    private Long ownerUserId;
    private String title;
    private String content;
    /** 0 草稿，1 已发布，2 已撤回。 */
    private Integer status;
    private LocalDateTime publishTime;
}
