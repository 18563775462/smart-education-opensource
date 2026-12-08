package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.mybatis.core.type.EncryptTypeHandler;
import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@TableName(value = "edu_treehole_post", autoResultMap = true)
@KeySequence("edu_treehole_post_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduTreeholePostDO extends TenantBaseDO {
    @TableId private Long id;
    private Long schoolId;
    private Long studentId;
    private String postNo;
    private String anonymousCode;
    private String category;
    @TableField(typeHandler = EncryptTypeHandler.class) private String contentText;
    private Integer contentLevel;
    private Integer shareMode;
    private Integer shareStatus;
    private Integer riskLevel;
    private Integer auditStatus;
    private Boolean visibleFlag;
    private Integer commentCount;
    private Boolean allowComment;
    private LocalDateTime postedTime;
    @TableField(exist = false) private String studentName;
    @TableField(exist = false) private String studentNo;
}
