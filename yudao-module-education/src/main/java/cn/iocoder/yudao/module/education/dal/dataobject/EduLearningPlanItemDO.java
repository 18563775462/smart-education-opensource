package cn.iocoder.yudao.module.education.dal.dataobject;

import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@TableName("edu_learning_plan_item")
@KeySequence("edu_learning_plan_item_seq")
@Data
public class EduLearningPlanItemDO {
    @TableId private Long id;
    private Long tenantId;
    private Long schoolId;
    private Long planId;
    private Integer itemType;
    private Long refId;
    private String itemTitle;
    private Integer expectedCount;
    private Integer completedCount;
    private Integer sort;
}
