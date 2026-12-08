from enum import StrEnum
from typing import Annotated, Any, Literal

from pydantic import BaseModel, Field, model_validator


class Audience(StrEnum):
    STAFF = "STAFF"
    STUDENT = "STUDENT"
    PARENT = "PARENT"


class TeachingContext(BaseModel):
    """服务端按有效任课/班主任关系和当前学年计算出的任教上下文。"""

    subject_id: int | None = Field(default=None, alias="subjectId")
    subject_name: str | None = Field(default=None, alias="subjectName")
    grade_id: int | None = Field(default=None, alias="gradeId")
    grade_name: str | None = Field(default=None, alias="gradeName")
    class_id: int | None = Field(default=None, alias="classId")
    class_name: str | None = Field(default=None, alias="className")
    role_type: str | None = Field(default=None, alias="roleType")

    model_config = {"populate_by_name": True}


class Identity(BaseModel):
    user_id: int | None = Field(default=None, gt=0, alias="userId")
    audience: Audience
    agent_code: str = Field(alias="agentCode")
    student_id: int | None = Field(default=None, alias="studentId")
    guardian_id: int | None = Field(default=None, alias="guardianId")
    child_student_ids: list[int] = Field(default_factory=list, alias="childStudentIds")
    allowed_tools: list[str] = Field(default_factory=list, alias="allowedTools")
    tool_allowlist_enforced: bool = Field(default=False, alias="toolAllowlistEnforced")
    multimodal_enabled: bool = Field(default=False, alias="multimodalEnabled")
    # 仅用于向本人说明账号角色；不参与权限判断，业务权限仍由 Java 工具校验。
    display_name: str | None = Field(default=None, alias="displayName")
    role_codes: list[str] = Field(default_factory=list, alias="roleCodes")
    role_names: list[str] = Field(default_factory=list, alias="roleNames")
    admin: bool = False
    teacher: bool = False
    teacher_no: str | None = Field(default=None, alias="teacherNo")
    professional_title: str | None = Field(default=None, alias="professionalTitle")
    subject_names: list[str] = Field(default_factory=list, alias="subjectNames")
    class_names: list[str] = Field(default_factory=list, alias="classNames")
    teaching_contexts: list[TeachingContext] = Field(
        default_factory=list, alias="teachingContexts"
    )
    default_teaching_context: TeachingContext | None = Field(
        default=None, alias="defaultTeachingContext"
    )

    model_config = {"populate_by_name": True}

    @model_validator(mode="before")
    @classmethod
    def _normalize_null_lists(cls, data: Any) -> Any:
        """Java 侧学生/家长身份没有任教上下文时会返回 null，统一归一为空列表。"""
        if isinstance(data, dict):
            for key in (
                "childStudentIds", "allowedTools", "roleCodes", "roleNames",
                "subjectNames", "classNames", "teachingContexts",
            ):
                if key in data and data[key] is None:
                    data = {**data, key: []}
        return data


class ChatRequest(BaseModel):
    message: str = Field(min_length=1, max_length=4000)
    conversation_id: int | None = Field(default=None, gt=0, alias="conversationId")
    selected_student_id: int | None = Field(default=None, gt=0, alias="selectedStudentId")
    model_id: int | None = Field(default=None, gt=0, alias="modelId")
    attachment_ids: list[Annotated[int, Field(gt=0, strict=True)]] = Field(
        default_factory=list, max_length=5, alias="attachmentIds"
    )
    action_conversation_id: int | None = Field(default=None, gt=0, alias="actionConversationId")
    action_message_id: int | None = Field(default=None, gt=0, alias="actionMessageId")
    request_id: str | None = Field(default=None, min_length=8, max_length=80, alias="requestId")
    resume_on_disconnect: bool = Field(default=False, alias="resumeOnDisconnect")
    task_type: Literal["CHAT", "EXAM_GRADING"] = Field(default="CHAT", alias="taskType")
    scan_task_id: int | None = Field(default=None, alias="scanTaskId", gt=0)

    model_config = {"populate_by_name": True}

    @model_validator(mode="after")
    def validate_action_context(self) -> "ChatRequest":
        if (self.action_conversation_id is None) != (self.action_message_id is None):
            raise ValueError("actionConversationId 和 actionMessageId 必须同时提供")
        if self.resume_on_disconnect and self.request_id is None:
            raise ValueError("断线后续跑需要 requestId")
        return self


class AgentEvent(BaseModel):
    event: Literal["status", "token", "result", "error", "done"]
    agent: str | None = None
    data: Any = None


class StopStreamRequest(BaseModel):
    request_id: str = Field(min_length=8, max_length=80, alias="requestId")


class ToolInvokeRequest(BaseModel):
    tool_code: str = Field(alias="toolCode")
    arguments: dict[str, Any] = Field(default_factory=dict)
    conversation_id: int | None = Field(default=None, gt=0, alias="conversationId")
    message_id: int | None = Field(default=None, gt=0, alias="messageId")

    model_config = {"populate_by_name": True}

    @model_validator(mode="after")
    def validate_action_context(self) -> "ToolInvokeRequest":
        if (self.conversation_id is None) != (self.message_id is None):
            raise ValueError("conversationId 和 messageId 必须同时提供")
        return self


class DraftContext(BaseModel):
    conversation_id: int = Field(gt=0, alias="conversationId")
    message_id: int = Field(gt=0, alias="messageId")

    model_config = {"populate_by_name": True}


class ApprovalRequest(BaseModel):
    action_id: int = Field(gt=0, alias="actionId")
    conversation_id: int = Field(gt=0, alias="conversationId")

    model_config = {"populate_by_name": True}


class ApprovalResumeRequest(BaseModel):
    approved: bool
    reason: str = Field(default="", max_length=500)


class WhiteboardIntelligenceRequest(BaseModel):
    whiteboard_id: int = Field(gt=0, alias="whiteboardId")
    page_no: int = Field(gt=0, alias="pageNo")
    element_ids: list[str] = Field(min_length=1, max_length=100, alias="elementIds")
    action: Literal[
        "CHINESE_CLASSICAL_TRANSLATE",
        "CHINESE_TEXT_EXPLAIN",
        "ENGLISH_TRANSLATE",
        "ENGLISH_GRAMMAR_ANALYZE",
        "PHYSICS_FORMULA_ANALYZE",
        "CHEMISTRY_EQUATION_ANALYZE",
        "BIOLOGY_PROCESS_EXPLAIN",
        "HISTORY_TIMELINE",
        "GEOGRAPHY_CONCEPT_EXPLAIN",
        "CIVICS_CASE_ANALYZE",
        "INFORMATION_TECH_CODE_EXPLAIN",
        "KNOWLEDGE_EXPLAIN",
    ]
    confirmed_text: str | None = Field(default=None, max_length=4000, alias="confirmedText")
    formula_text: str | None = Field(default=None, max_length=4000, alias="formulaText")

    model_config = {"populate_by_name": True}


class WhiteboardQuestionRequest(BaseModel):
    whiteboard_id: int = Field(gt=0, alias="whiteboardId")
    page_no: int = Field(gt=0, alias="pageNo")
    element_ids: list[str] = Field(min_length=1, max_length=100, alias="elementIds")

    model_config = {"populate_by_name": True}


class WhiteboardRecognitionRequest(BaseModel):
    whiteboard_id: int = Field(gt=0, alias="whiteboardId")
    page_no: int = Field(gt=0, alias="pageNo")
    element_ids: list[str] = Field(min_length=1, max_length=100, alias="elementIds")
    image_attachment_id: int = Field(gt=0, alias="imageAttachmentId")
    include_formulas: bool = Field(default=False, alias="includeFormulas")
    target_action: Literal[
        "MATH_FUNCTION_GRAPH",
        "CHINESE_CLASSICAL_TRANSLATE",
        "CHINESE_TEXT_EXPLAIN",
        "ENGLISH_TRANSLATE",
        "ENGLISH_GRAMMAR_ANALYZE",
        "PHYSICS_FORMULA_ANALYZE",
        "CHEMISTRY_EQUATION_ANALYZE",
        "BIOLOGY_PROCESS_EXPLAIN",
        "HISTORY_TIMELINE",
        "GEOGRAPHY_CONCEPT_EXPLAIN",
        "CIVICS_CASE_ANALYZE",
        "INFORMATION_TECH_CODE_EXPLAIN",
        "KNOWLEDGE_EXPLAIN",
    ] = Field(alias="targetAction")

    model_config = {"populate_by_name": True}


class WhiteboardVisualIntelligenceRequest(BaseModel):
    whiteboard_id: int = Field(gt=0, alias="whiteboardId")
    page_no: int = Field(gt=0, alias="pageNo")
    element_ids: list[str] = Field(min_length=1, max_length=100, alias="elementIds")
    image_attachment_id: int = Field(gt=0, alias="imageAttachmentId")
    action: Literal[
        "PHYSICS_CIRCUIT_ANALYZE",
        "CHEMISTRY_APPARATUS_ANALYZE",
        "BIOLOGY_DIAGRAM_ANALYZE",
        "GEOGRAPHY_MAP_ANALYZE",
        "ARTWORK_ANALYZE",
        "MUSIC_SCORE_ANALYZE",
        "PE_MOVEMENT_ANALYZE",
    ]

    model_config = {"populate_by_name": True}


class WhiteboardClassroomSummaryRequest(BaseModel):
    session_id: int = Field(gt=0, alias="sessionId")

    model_config = {"populate_by_name": True}
