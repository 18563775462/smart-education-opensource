package cn.iocoder.yudao.module.ai.enums;

import cn.iocoder.yudao.framework.common.exception.ErrorCode;

/**
 * AI 错误码枚举类
 * <p>
 * ai 系统，使用 1-040-000-000 段
 */
public interface ErrorCodeConstants {

    // ========== API 密钥 1-040-000-000 ==========
    ErrorCode API_KEY_NOT_EXISTS = new ErrorCode(1_040_000_000, "API 密钥不存在");
    ErrorCode API_KEY_DISABLE = new ErrorCode(1_040_000_001, "API 密钥已禁用！");
    ErrorCode API_CONFIG_PLACEHOLDER_NOT_RESOLVED = new ErrorCode(1_040_000_002, "AI 配置({})无法解析，请检查环境变量或配置项");

    // ========== API 模型 1-040-001-000 ==========
    ErrorCode MODEL_NOT_EXISTS = new ErrorCode(1_040_001_000, "模型不存在!");
    ErrorCode MODEL_DISABLE = new ErrorCode(1_040_001_001, "模型({})已禁用!");
    ErrorCode MODEL_DEFAULT_NOT_EXISTS = new ErrorCode(1_040_001_002, "操作失败，找不到默认模型");
    ErrorCode MODEL_USE_TYPE_ERROR = new ErrorCode(1_040_001_003, "操作失败，该模型的模型类型不正确");

    // ========== API 聊天角色 1-040-002-000 ==========
    ErrorCode CHAT_ROLE_NOT_EXISTS = new ErrorCode(1_040_002_000, "聊天角色不存在");
    ErrorCode CHAT_ROLE_DISABLE = new ErrorCode(1_040_001_001, "聊天角色({})已禁用!");

    // ========== API 聊天会话 1-040-003-000 ==========
    ErrorCode CHAT_CONVERSATION_NOT_EXISTS = new ErrorCode(1_040_003_000, "对话不存在!");
    ErrorCode CHAT_CONVERSATION_MODEL_ERROR = new ErrorCode(1_040_003_001, "操作失败，该聊天模型的配置不完整");

    // ========== API 聊天消息 1-040-004-000 ==========
    ErrorCode CHAT_MESSAGE_NOT_EXIST = new ErrorCode(1_040_004_000, "消息不存在!");
    ErrorCode CHAT_STREAM_ERROR = new ErrorCode(1_040_004_001, "对话生成异常!");
    ErrorCode CHAT_MESSAGE_IMAGE_READ_FAIL = new ErrorCode(1_040_004_002, "读取图片附件({})失败，请重新上传后重试");

    // ========== API 绘画 1-040-005-000 ==========
    ErrorCode IMAGE_NOT_EXISTS = new ErrorCode(1_040_005_000, "图片不存在!");
    ErrorCode IMAGE_MIDJOURNEY_SUBMIT_FAIL = new ErrorCode(1_040_005_001, "Midjourney 提交失败!原因：{}");
    ErrorCode IMAGE_CUSTOM_ID_NOT_EXISTS = new ErrorCode(1_040_005_002, "Midjourney 按钮 customId 不存在! {}");

    // ========== API 音乐 1-040-006-000 ==========
    ErrorCode MUSIC_NOT_EXISTS = new ErrorCode(1_040_006_000, "音乐不存在!");

    // ========== API 写作 1-040-007-000 ==========
    ErrorCode WRITE_NOT_EXISTS = new ErrorCode(1_040_007_000, "作文不存在!");
    ErrorCode WRITE_STREAM_ERROR = new ErrorCode(1_040_07_001, "写作生成异常!");

    // ========== API 思维导图 1-040-008-000 ==========
    ErrorCode MIND_MAP_NOT_EXISTS = new ErrorCode(1_040_008_000, "思维导图不存在!");

    // ========== API 知识库 1-040-009-000 ==========
    ErrorCode KNOWLEDGE_NOT_EXISTS = new ErrorCode(1_040_009_000, "知识库不存在!");

    ErrorCode KNOWLEDGE_DOCUMENT_NOT_EXISTS = new ErrorCode(1_040_009_101, "文档不存在!");
    ErrorCode KNOWLEDGE_DOCUMENT_FILE_EMPTY = new ErrorCode(1_040_009_102, "文档内容为空!");
    ErrorCode KNOWLEDGE_DOCUMENT_FILE_DOWNLOAD_FAIL = new ErrorCode(1_040_009_102, "文件下载失败!");
    ErrorCode KNOWLEDGE_DOCUMENT_FILE_READ_FAIL = new ErrorCode(1_040_009_102, "文档加载失败!");

    ErrorCode KNOWLEDGE_SEGMENT_NOT_EXISTS = new ErrorCode(1_040_009_202, "段落不存在!");
    ErrorCode KNOWLEDGE_SEGMENT_CONTENT_TOO_LONG = new ErrorCode(1_040_009_203, "内容 Token 数为 {}，超过最大限制 {}");

    // ========== AI 工具 1-040-010-000 ==========
    ErrorCode TOOL_NOT_EXISTS = new ErrorCode(1_040_010_000, "工具不存在");
    ErrorCode TOOL_NAME_NOT_EXISTS = new ErrorCode(1_040_010_001, "工具({})找不到 Bean");

    // ========== AI 工作流 1-040-011-000 ==========
    ErrorCode WORKFLOW_NOT_EXISTS = new ErrorCode(1_040_011_000, "工作流不存在");
    ErrorCode WORKFLOW_CODE_EXISTS = new ErrorCode(1_040_011_001, "工作流标识已存在");

    // ========== 智慧教育 Agent 操作草案 1-040-012-000 ==========
    ErrorCode EDUCATION_ACTION_PERMISSION_DENIED = new ErrorCode(1_040_012_000, "没有执行该 Agent 操作所需的业务权限");
    ErrorCode EDUCATION_ACTION_NOT_EXISTS = new ErrorCode(1_040_012_001, "Agent 操作草案不存在");
    ErrorCode EDUCATION_ACTION_STATUS_INVALID = new ErrorCode(1_040_012_002, "Agent 操作草案已处理，不能重复操作");
    ErrorCode EDUCATION_ACTION_EXPIRED = new ErrorCode(1_040_012_003, "Agent 操作草案已过期，请重新生成");
    ErrorCode EDUCATION_ACTION_OWNER_INVALID = new ErrorCode(1_040_012_004, "只能操作本人创建的 Agent 草案");
    ErrorCode EDUCATION_FEEDBACK_RATING_INVALID = new ErrorCode(1_040_012_005, "Agent 回答评价只能是有帮助或需要改进");
    ErrorCode EDUCATION_FEEDBACK_MESSAGE_INVALID = new ErrorCode(1_040_012_006, "只能评价本人会话中的 Agent 回答");
    ErrorCode EDUCATION_ATTACHMENT_EMPTY = new ErrorCode(1_040_012_007, "上传附件不能为空");
    ErrorCode EDUCATION_ATTACHMENT_TOO_LARGE = new ErrorCode(1_040_012_008, "单个附件不能超过 {} MB");
    ErrorCode EDUCATION_ATTACHMENT_TYPE_UNSUPPORTED = new ErrorCode(1_040_012_009, "不支持该附件类型");
    ErrorCode EDUCATION_ATTACHMENT_PARSE_FAILED = new ErrorCode(1_040_012_010, "附件 {} 处理失败");
    ErrorCode EDUCATION_ATTACHMENT_NO_TEXT = new ErrorCode(1_040_012_011, "附件 {} 未提取到可分析文字");
    ErrorCode EDUCATION_ATTACHMENT_TOO_MANY = new ErrorCode(1_040_012_012, "一次最多使用 {} 个附件");
    ErrorCode EDUCATION_ATTACHMENT_NOT_EXISTS = new ErrorCode(1_040_012_013, "附件不存在或不属于当前账号");
    ErrorCode EDUCATION_ATTACHMENT_ALREADY_USED = new ErrorCode(1_040_012_014, "附件已绑定到其他消息，请重新上传");

}
