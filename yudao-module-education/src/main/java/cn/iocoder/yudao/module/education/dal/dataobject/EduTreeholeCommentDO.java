package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.mybatis.core.type.EncryptTypeHandler;
import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

@TableName(value = "edu_treehole_comment", autoResultMap = true)
@KeySequence("edu_treehole_comment_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduTreeholeCommentDO extends TenantBaseDO {
    @TableId private Long id;
    private Long schoolId;
    private Long postId;
    private Long studentId;
    private Long parentCommentId;
    private String anonymousCode;
    @TableField(typeHandler = EncryptTypeHandler.class) private String contentText;
    private Integer status;
}
