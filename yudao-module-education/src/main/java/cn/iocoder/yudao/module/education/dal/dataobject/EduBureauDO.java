package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.mybatis.core.dataobject.BaseDO;
import cn.iocoder.yudao.framework.tenant.core.aop.TenantIgnore;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 教育局主档；该表为跨学校的基础资料，不使用租户字段。 */
@TableName("edu_bureau")
@KeySequence("edu_bureau_seq")
@TenantIgnore
@Data
@EqualsAndHashCode(callSuper = true)
public class EduBureauDO extends BaseDO {
    @TableId
    private Long id;
    private String bureauName;
    private String bureauCode;
    /** 1=省级，2=市级，3=区县级。 */
    private Integer bureauLevel;
    private String provinceCode;
    private String cityCode;
    private String districtCode;
    private String contactPerson;
    private String contactPhone;
    private Integer status;
    private String remark;
}
