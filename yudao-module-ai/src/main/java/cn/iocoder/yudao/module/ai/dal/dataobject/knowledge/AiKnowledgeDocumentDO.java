package cn.iocoder.yudao.module.ai.dal.dataobject.knowledge;

import cn.iocoder.yudao.framework.common.enums.CommonStatusEnum;
import cn.iocoder.yudao.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import cn.iocoder.yudao.framework.mybatis.core.type.LongListTypeHandler;
import lombok.Data;

import java.util.List;

/**
 * AI 知识库-文档 DO
 *
 * @author xiaoxin
 */
@TableName(value = "ai_knowledge_document", autoResultMap = true)
@KeySequence("ai_knowledge_document_seq") // 用于 Oracle、PostgreSQL、Kingbase、DB2、H2 数据库的主键自增。如果是 MySQL 等数据库，可不写。
@Data
public class AiKnowledgeDocumentDO extends BaseDO {

    public static final int SCOPE_SCHOOL = 1;
    public static final int SCOPE_CUSTOM = 2;

    /**
     * 编号
     */
    @TableId
    private Long id;
    /**
     * 知识库编号
     * <p>
     * 关联 {@link AiKnowledgeDO#getId()}
     */
    private Long knowledgeId;
    /**
     * 文档名称
     */
    private String name;
    /**
     * 文件 URL
     */
    private String url;
    /**
     * 内容
     */
    private String content;
    /**
     * 文档长度
     */
    private Integer contentLength;

    /**
     * 文档 token 数量
     */
    private Integer tokens;
    /**
     * 分片最大 Token 数
     */
    private Integer segmentMaxTokens;

    /**
     * 召回次数
     */
    private Integer retrievalCount;

    /**
     * 状态
     * <p>
     * 枚举 {@link CommonStatusEnum}
     */
    private Integer status;

    /** 可见范围：1 全校，2 指定教育组织范围。 */
    private Integer scopeType;
    @TableField(typeHandler = LongListTypeHandler.class)
    private List<Long> campusIds;
    @TableField(typeHandler = LongListTypeHandler.class)
    private List<Long> gradeIds;
    @TableField(typeHandler = LongListTypeHandler.class)
    private List<Long> classIds;

    /** 教学语义元数据。与上面的可见范围完全独立，只用于教材内容匹配。 */
    @TableField(typeHandler = LongListTypeHandler.class)
    private List<Long> subjectIds;
    @TableField(typeHandler = LongListTypeHandler.class)
    private List<Long> curriculumGradeIds;
    /** 1 上学期，2 下学期；为空表示不限学期。 */
    private Integer semester;
    /** TEXTBOOK/TEACHER_GUIDE/LESSON_PLAN/EXERCISE/POLICY/PSYCHOLOGY_GUIDANCE/OTHER。 */
    private String materialType;
    private String textbookVersion;
    private String volume;
    private String unitName;
    private String lessonName;

}
