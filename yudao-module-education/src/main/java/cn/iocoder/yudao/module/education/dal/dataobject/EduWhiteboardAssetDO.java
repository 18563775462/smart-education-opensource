package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;

/** 可从白板反复插入的学科组件素材。 */
@TableName("edu_whiteboard_asset")
@KeySequence("edu_whiteboard_asset_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduWhiteboardAssetDO extends TenantBaseDO {
    @TableId private Long id;
    private Long schoolId;
    private Long ownerUserId;
    /** 0=个人素材，1=学校公共素材。 */
    private Integer assetType;
    private String name;
    private String componentType;
    private Long subjectId;
    private Long gradeId;
    private Integer semester;
    private String textbookVersion;
    private String volume;
    private String unitName;
    private String lessonName;
    private Long sourceWhiteboardId;
    private Integer sourcePageNo;
    /** WhiteboardElement 或组件及其来源元素组成的 JSON 数组。 */
    private String elementJson;
    private Integer useCount;
    /** 0=启用，1=停用。 */
    private Integer status;
    private String remark;

    @TableField(exist = false) private List<Long> knowledgePointIds;
    @TableField(exist = false) private List<String> knowledgePointNames;
    @TableField(exist = false) private Boolean editable;
}
