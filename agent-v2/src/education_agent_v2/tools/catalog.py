from dataclasses import dataclass
from enum import StrEnum

from education_agent_v2.domain import Audience
from education_agent_v2.tools.write_schemas import WRITE_SCHEMAS


class ToolRisk(StrEnum):
    READ = "READ"
    PROPOSE = "PROPOSE"


class ToolAdapter(StrEnum):
    DIRECT = "DIRECT"
    CONTRACT_ONLY = "CONTRACT_ONLY"
    # 端侧工具：执行发生在教师桌面端（Electron main 进程），云端经 WebSocket
    # 反向回调下发调用。PROPOSE 级工具的逐次授权在桌面端本地弹窗完成。
    DESKTOP = "DESKTOP"


@dataclass(frozen=True, slots=True)
class ToolSpec:
    code: str
    category: str
    risk: ToolRisk
    audiences: frozenset[Audience]
    description: str
    adapter: ToolAdapter = ToolAdapter.CONTRACT_ONLY
    method: str | None = None
    path: str | None = None
    parameters: frozenset[str] = frozenset()
    input_schema: dict | None = None


ALL = frozenset(Audience)
STAFF = frozenset({Audience.STAFF})
PORTAL = frozenset({Audience.STUDENT, Audience.PARENT})
STUDENT = frozenset({Audience.STUDENT})

# Java JsonUtils 会把 Long 序列化成 JSON 字符串，DeepSeek 会把 "9007199254740991"
# 判定为 not of type "number"。Schema 整数上限统一使用 Java Integer 范围内的数值，
# 确保以 JSON number 发送；业务 ID 实际仍由 Java 校验。
MAX_SCHEMA_INTEGER = 2**31 - 1

# 参数类型以 Java 只读适配 Controller 的签名和业务 VO 为准。原来的“按名称后缀猜类型”
# 会把 strictSemantic/warningFlag 声明成字符串、把 limit/id 声明成字符串，模型首轮调用
# 就容易失败。这里集中声明，生成 JSON Schema 时不再猜测。
INTEGER_PARAMETERS = frozenset(
    {
        "pageNo",
        "pageSize",
        "semester",
        "status",
        "bankType",
        "questionType",
        "difficultyLevel",
        "scoreStatus",
        "examType",
        "topK",
        "topN",
        "limit",
        "id",
        "targetStage",
        "riskLevel",
        "warningLevel",
        "warningStatus",
        "consultationStatus",
        "recordType",
        "reviewStatus",
        "evaluationType",
        "schoolYearId",
        "userId",
        "whiteboardType",
        "homeworkId",
        "submissionId",
        "jobId",
        "modelId",
        "randomSeed",
    }
)
BOOLEAN_PARAMETERS = frozenset({"strictSemantic", "warningFlag"})
ENUM_PARAMETERS: dict[str, tuple[str, ...]] = {
    "type": ("campus", "academicYear", "grade", "class", "subject"),
}

PARAMETER_DESCRIPTIONS: dict[str, str] = {
    "pageNo": "页码，从 1 开始；须结合返回的 total/hasMore 判断是否继续翻页",
    "pageSize": "每页条数，默认 20，最多 200；不得用首页结果代表全量",
    "query": "检索问题或关键词，不能为空",
    "keyword": "模糊搜索关键词；留空表示不按关键词过滤",
    "search": "模糊搜索关键词，与 keyword 含义相同",
    "studentId": "学生 ID；教职工须先用授权学生查询工具确认，学生/家长目标由服务端绑定决定",
    "examId": "考试 ID；请先通过考试查询工具获取，不能猜测",
    "subjectId": "学科 ID；可通过 education_query_catalog（type=subject）获取",
    "academicYearId": "学年 ID；可通过 education_query_catalog（type=academicYear）获取",
    "campusId": "校区 ID；可通过 education_query_catalog（type=campus）获取",
    "gradeId": "年级 ID；可通过 education_query_catalog（type=grade）获取",
    "classId": "班级 ID；可通过 education_query_catalog（type=class）获取",
    "curriculumGradeId": "教材年级 ID；取值以知识库或目录接口返回为准",
    "semester": "学期编码；取值以目录或对应业务接口返回为准",
    "semesterId": "学期 ID；仅在服务端授权范围支持时使用",
    "schoolYearId": "学年 ID；用于综合素质评价筛选",
    "status": "状态筛选编码；取值以对应业务列表接口返回为准",
    "bankType": "题库类型编码；取值以题库列表接口返回为准",
    "questionType": "题型编码；取值以题目列表接口返回为准",
    "difficultyLevel": "难度编码；取值以题目列表接口返回为准",
    "scoreStatus": "成绩状态编码；取值以成绩列表接口返回为准",
    "examType": "考试类型编码；取值以考试列表接口返回为准",
    "topK": "混合检索候选池深度，默认 20，范围 1-100",
    "topN": "最终进入上下文的证据数量，默认 5，范围 1-50",
    "limit": "返回条数上限，默认由服务端决定，最多 200",
    "id": "业务对象 ID，例如心理量表 ID；不能猜测",
    "type": "目录类型，只能是 campus、academicYear、grade、class、subject",
    "materialType": "材料类型，默认 TEXTBOOK；取值以知识库配置为准",
    "strictSemantic": "是否只返回语义强相关证据，默认 false",
    "targetStage": "目标学段编码；取值以心理指导接口返回为准",
    "topicCategory": "心理主题分类；取值以心理指导接口返回为准",
    "scaleId": "心理量表 ID；先用 education_query_psych_scales 获取",
    "riskLevel": "心理风险等级编码；取值以测评接口返回为准",
    "warningFlag": "是否只筛选有预警的测评记录",
    "warningLevel": "心理预警等级编码",
    "warningStatus": "心理预警状态编码",
    "consultationStatus": "心理咨询状态编码",
    "recordType": "成长记录类型编码；取值以成长档案接口返回为准",
    "reviewStatus": "审核状态编码；取值以对应业务列表接口返回为准",
    "evaluationType": "综合素质评价类型编码",
    "bankId": "题库 ID；请先通过题库查询工具获取",
    "teacherId": "教师 ID；请先通过教师查询工具获取",
    "whiteboardType": "白板类型：0 个人白板，1 学校公共模板；不传表示全部",
    "homeworkId": "作业 ID；请先通过作业查询工具获取",
    "submissionId": "作业提交 ID；请先通过作业提交查询工具获取",
    "jobId": "自动批改任务 ID；请先通过批改任务查询获取",
    "modelId": "模型 ID；留空表示使用服务端默认模型",
    "randomSeed": "随机种子；用于同一蓝图复现或换一批",
}

# 批量查看/删除候选的工具限制单页数量，避免模型把被截断的一页当成全量。
PAGE_SIZE_MAX_BY_TOOL: dict[str, int] = {
    "education_query_whiteboards": 50,
}

REQUIRED_PARAMETERS: dict[str, tuple[str, ...]] = {
    "education_search_school_knowledge": ("query",),
    "education_search_psych_guidance_rag": ("query",),
    "education_query_my_exam_seat": ("examId",),
    "education_query_exam_rooms": ("examId",),
    "education_query_score_entry_students": ("examId",),
    "education_get_psych_scale": ("id",),
    "education_query_catalog": ("type",),
    "education_query_homework_submissions": ("homeworkId",),
    "education_preview_homework_ai_grade": ("submissionId",),
    "education_query_grading_job": ("jobId",),
}


def _parameter_schema(name: str) -> dict:
    description = PARAMETER_DESCRIPTIONS.get(name, f"业务参数 {name}")
    if name in BOOLEAN_PARAMETERS:
        return {"type": "boolean", "description": description}
    if name.endswith("Id") or name in INTEGER_PARAMETERS:
        is_identifier = name.endswith("Id") or name in {"id", "userId"}
        prop: dict = {
            "type": "integer",
            "minimum": 1,
            "maximum": MAX_SCHEMA_INTEGER if is_identifier else 2**31 - 1,
            "description": description,
        }
        if name == "pageSize":
            prop.update({"minimum": 1, "maximum": 200})
        if name == "topK":
            prop.update({"minimum": 1, "maximum": 100})
        if name == "topN":
            prop.update({"minimum": 1, "maximum": 50})
        if name == "limit":
            prop.update({"minimum": 1, "maximum": 200})
        if name in {
            "status",
            "semester",
            "recordType",
            "reviewStatus",
            "evaluationType",
            "bankType",
            "questionType",
            "difficultyLevel",
            "scoreStatus",
            "examType",
            "targetStage",
            "riskLevel",
            "warningLevel",
            "warningStatus",
            "consultationStatus",
        }:
            # 这些是编码值，0 或负数可能合法，不能按 ID 的正数下限约束。
            prop.pop("minimum", None)
        return prop
    prop = {"type": "string", "description": description}
    if name in ENUM_PARAMETERS:
        prop["enum"] = list(ENUM_PARAMETERS[name])
    if name == "query":
        prop["minLength"] = 1
    return prop


def build_input_schema(code: str, parameters: frozenset[str]) -> dict:
    properties = {name: _parameter_schema(name) for name in sorted(parameters)}
    page_size_max = PAGE_SIZE_MAX_BY_TOOL.get(code)
    if page_size_max is not None and "pageSize" in properties:
        properties["pageSize"] = {**properties["pageSize"], "maximum": page_size_max}
    schema: dict = {
        "type": "object",
        "properties": properties,
        "additionalProperties": False,
    }
    required = [name for name in REQUIRED_PARAMETERS.get(code, ()) if name in properties]
    if required:
        schema["required"] = required
    return schema


def _direct(
    code: str,
    category: str,
    description: str,
    path: str,
    parameters: tuple[str, ...],
    audiences: frozenset[Audience] = STAFF,
    *,
    input_schema: dict | None = None,
) -> ToolSpec:
    declared = frozenset(parameters)
    return ToolSpec(
        code=code,
        category=category,
        risk=ToolRisk.READ,
        audiences=audiences,
        description=description,
        adapter=ToolAdapter.DIRECT,
        method="GET",
        path=path,
        parameters=declared,
        input_schema=input_schema or build_input_schema(code, declared),
    )


_DIRECT = (
    _direct(
        "education_query_learning_plan_students",
        "learning-plan",
        "按目标学科查询学习计划候选学生（仅姓名、学号、班级、年级）；学科管理员可查受管学科全校，教师仅对应任教班级",
        "/education/learning-intervention/plan/students",
        ("subjectId", "keyword", "pageNo", "pageSize"),
        STAFF,
    ),
    _direct(
        "education_get_portal_identity",
        "identity",
        "识别学生或家长门户身份",
        "/ai/education-agent-v2/identity",
        (),
        PORTAL,
    ),
    _direct(
        "education_get_my_portal_profile",
        "identity",
        "查询本人门户档案",
        "/ai/education-agent-v2/read-tool/portal-profile",
        (),
        PORTAL,
    ),
    _direct(
        "education_parent_list_my_children",
        "identity",
        "查询已绑定子女",
        "/ai/education-agent-v2/read-tool/portal-children",
        (),
        frozenset({Audience.PARENT}),
    ),
    _direct(
        "education_query_my_scores",
        "score",
        "查询本人或已绑定子女成绩",
        "/ai/education-agent-v2/read-tool/my-scores",
        ("studentId", "examId", "subjectId", "pageSize"),
        PORTAL,
    ),
    _direct(
        "education_analyze_my_learning",
        "analytics",
        "分析本人或已绑定子女学情",
        "/ai/education-agent-v2/read-tool/my-learning-analysis",
        ("studentId", "academicYearId", "semester", "examId", "examType", "subjectId"),
        PORTAL,
    ),
    _direct(
        "education_query_my_wrong_questions",
        "analytics",
        "查询本人或已绑定子女错题与复练证据；CAPTURED才有历史原题，wrongCount跨版本累计；复练标记不代表掌握",
        "/ai/education-agent-v2/read-tool/my-wrong-questions",
        ("studentId", "subjectId", "status", "pageSize"),
        PORTAL,
    ),
    _direct(
        "education_query_staff_wrong_questions",
        "analytics",
        "只读查询教职工授权错题；服务端决定 dataScope/counterBasis："
        "AUTHORIZED_EXAM_RECORDS/REVIEWED_LOSS_RECORDS 是授权考试已复核失分记录数，非全历史累计；"
        "只有真正全校管理范围才返回 LIFETIME_AGGREGATE/HISTORICAL_COUNTER。"
        "返回 list/total/pageNo/pageSize/returnedCount/hasMore/scopeNote；须说明分页，不能用首N条冒充全量。"
        "授权投影无累计id/masterStatus/reviewEvidence，来源为sourceExamId/sourceRecordId/sourceRecordRevision；"
        "仅CAPTURED的questionStem是冻结原题，latestReviewedTime是最近复核时间而非首次出错时间。"
        "canEditReview/canRecordAttempt均为false，不能写复练或推断掌握；"
        "全校累计不支持examId/semesterId，后端拒绝后不得静默移除筛选扩大查询。",
        "/ai/education-agent-v2/read-tool/staff-wrong-questions",
        (
            "pageNo",
            "pageSize",
            "studentId",
            "subjectId",
            "gradeId",
            "classId",
            "semesterId",
            "examId",
        ),
        STAFF,
        input_schema={
            "type": "object",
            "properties": {
                "pageNo": {
                    "type": "integer",
                    "minimum": 1,
                    "maximum": 2**31 - 1,
                    "description": "页码，从1开始；需逐页读取，不能将本页当全部记录",
                },
                "pageSize": {
                    "type": "integer",
                    "minimum": 1,
                    "maximum": 200,
                    "description": "每页条数，默认20，最多200；不支持不分页导出",
                },
                **{
                    name: {
                        "type": "integer",
                        "minimum": 1,
                        "maximum": MAX_SCHEMA_INTEGER,
                        "description": f"筛选条件 {name}，仅缩小服务端授权范围，不能赋予权限",
                    }
                    for name in (
                        "studentId",
                        "subjectId",
                        "gradeId",
                        "classId",
                        "semesterId",
                        "examId",
                    )
                },
            },
            "additionalProperties": False,
        },
    ),
    _direct(
        "education_query_my_learning_plans",
        "analytics",
        "查询本人或已绑定子女学习计划",
        "/ai/education-agent-v2/read-tool/my-learning-plans",
        ("studentId", "subjectId", "status", "pageSize"),
        PORTAL,
    ),
    _direct(
        "education_query_staff_learning_plans",
        "learning-plan",
        "查询教职工授权范围内学习计划分页，用于定位计划 ID 后再修改或删除；可按学生、学科、状态和关键词筛选",
        "/education/learning-intervention/plan/page",
        ("pageNo", "pageSize", "studentId", "subjectId", "status", "keyword"),
        STAFF,
        input_schema={
            "type": "object",
            "properties": {
                "pageNo": {
                    "type": "integer",
                    "minimum": 1,
                    "maximum": 2**31 - 1,
                    "description": "页码，从 1 开始；须结合 resultMeta.hasMore 翻页",
                },
                "pageSize": {
                    "type": "integer",
                    "minimum": 1,
                    "maximum": 20,
                    "description": "每页条数，默认 10，最多 20；删除候选必须逐页确认",
                },
                **{
                    name: {
                        "type": "integer",
                        "minimum": 1,
                        "maximum": MAX_SCHEMA_INTEGER,
                        "description": f"筛选条件 {name}，仅缩小服务端授权范围，不能赋予权限",
                    }
                    for name in ("studentId", "subjectId")
                },
                "status": {
                    "type": "integer",
                    "description": "计划状态编码；取值以计划列表接口返回为准",
                },
                "keyword": {"type": "string", "description": "计划标题或学生姓名关键词"},
            },
            "additionalProperties": False,
        },
    ),
    _direct(
        "education_query_my_exam_seat",
        "exam-room",
        "查询本人或已绑定子女考位",
        "/ai/education-agent-v2/read-tool/my-exam-seat",
        ("studentId", "examId"),
        PORTAL,
    ),
    _direct(
        "education_search_school_knowledge",
        "knowledge",
        "检索授权学校知识，返回 hits 证据与 diagnostics 状态；向量或重排降级时必须说明，不可将空结果断言为资料不存在",
        "/ai/education-agent-v2/read-tool/school-knowledge-report",
        (
            "query",
            "topK",
            "topN",
            "subjectId",
            "curriculumGradeId",
            "semester",
            "materialType",
            "strictSemantic",
        ),
        ALL,
    ),
    _direct(
        "education_query_teaching_materials",
        "knowledge",
        "按权限、学科、教材年级和学期查询可用于白板或学习辅导的教材课文",
        "/ai/education-agent-v2/read-tool/teaching-materials",
        ("subjectId", "curriculumGradeId", "semester", "materialType", "keyword", "limit"),
        ALL,
    ),
    _direct(
        "education_search_psych_guidance",
        "psychology",
        "查询已人工审核并发布的心理指导内容",
        "/ai/education-agent-v2/read-tool/psych/guidance",
        ("targetStage", "topicCategory", "keyword", "limit"),
        ALL,
    ),
    _direct(
        "education_search_psych_guidance_rag",
        "psychology",
        "使用 Qdrant Embedding 与 BM25 混合召回已发布心理指导，经 RRF 与 Reranker 返回证据",
        "/ai/education-agent-v2/read-tool/psych/guidance-rag",
        ("query", "topK", "topN"),
        ALL,
    ),
    _direct(
        "education_query_psych_assessments",
        "psychology",
        "查询本人或教职工数据范围内心理测评；家长不可用",
        "/ai/education-agent-v2/read-tool/psych/assessments",
        ("studentId", "scaleId", "riskLevel", "warningFlag", "pageSize"),
        frozenset({Audience.STAFF, Audience.STUDENT}),
    ),
    _direct(
        "education_query_psych_scales",
        "psychology",
        "查询可通过 Agent V2 对话完成的已启用心理量表",
        "/ai/education-agent-v2/read-tool/psych/scales",
        (),
        STUDENT,
    ),
    _direct(
        "education_get_psych_scale",
        "psychology",
        "查询指定量表的题目和无分值选项，必须逐题取得学生明确回答",
        "/ai/education-agent-v2/read-tool/psych/scale",
        ("id",),
        STUDENT,
    ),
    _direct(
        "education_query_psych_consultations",
        "psychology",
        "查询学生本人或已授权咨询师的心理咨询；家长不可用",
        "/ai/education-agent-v2/read-tool/psych/consultations",
        ("consultationStatus", "pageSize"),
        frozenset({Audience.STAFF, Audience.STUDENT}),
    ),
    _direct(
        "education_query_psych_warnings",
        "psychology",
        "查询教职工数据权限范围内心理预警",
        "/ai/education-agent-v2/read-tool/psych/warnings",
        ("studentId", "warningLevel", "warningStatus", "pageSize"),
        STAFF,
    ),
    _direct(
        "education_query_my_growth_records",
        "student-development",
        "查询本人、已绑定子女或教职工权限范围内的成长、荣誉和实践记录",
        "/ai/education-agent-v2/read-tool/student-development/growth",
        ("studentId", "recordType", "reviewStatus", "keyword", "pageSize"),
        ALL,
    ),
    _direct(
        "education_query_my_quality_evaluations",
        "student-development",
        "查询本人、已绑定子女或教职工权限范围内的综合素质评价",
        "/ai/education-agent-v2/read-tool/student-development/quality",
        ("studentId", "schoolYearId", "evaluationType", "status", "pageSize"),
        ALL,
    ),
    _direct(
        "education_get_my_data_scope",
        "governance",
        "查询当前教职工核心教育数据范围",
        "/education/learning-analysis/scope",
        (),
    ),
    _direct(
        "education_query_catalog",
        "catalog",
        "查询校区、学年、年级、班级和学科目录",
        "__catalog__",
        ("type", "keyword", "pageNo", "pageSize"),
    ),
    _direct(
        "education_query_hrm_employees",
        "people",
        "查询可用于教师建档的 HRM 教职工",
        "/hrm/employee/simple-page",
        ("pageNo", "pageSize", "search", "keyword"),
    ),
    _direct(
        "education_query_my_teaching",
        "my-teaching",
        "查询当前登录教师本人负责的班级、任教学科和本学期每周课表。published=false是本人待发布排课，必须注明。mainFlag和roleType不是班主任身份依据，禁止据此声称班主任。无需参数，后端自动识别教师，不得猜测教师ID。",
        "/ai/education-agent-v2/read-tool/my-teaching",
        (),
    ),
    _direct(
        "education_query_whiteboards",
        "whiteboard",
        "查询教职工授权范围内白板分页，返回 id、标题、类型、状态和 editable；"
        "删除前必须先调用本工具，逐页列出候选并确认，不能把 truncated 或 hasMore 的一页当全量；"
        "删除候选只能使用 editable=true 的记录",
        "/education/whiteboard/page",
        (
            "pageNo",
            "pageSize",
            "keyword",
            "academicYearId",
            "semester",
            "campusId",
            "gradeId",
            "classId",
            "subjectId",
            "whiteboardType",
            "status",
        ),
        STAFF,
    ),
    _direct(
        "education_query_course_schedules",
        "teaching",
        "查询权限范围内课表",
        "/education/course-schedule/list",
        ("academicYearId", "semester", "campusId", "gradeId", "classId", "teacherId", "subjectId"),
    ),
    _direct(
        "education_query_teaching_assignments",
        "teaching",
        "查询权限范围内任课安排",
        "/education/teaching-assignment/page",
        (
            "pageNo",
            "pageSize",
            "academicYearId",
            "semester",
            "campusId",
            "gradeId",
            "classId",
            "teacherId",
            "subjectId",
            "status",
        ),
    ),
    _direct(
        "education_query_exams",
        "exam",
        "查询授权范围内考试分页列表，用于解析 examId 和考试满分 fullScore；支持学年、学期、校区、年级、班级、学科和状态筛选",
        "/education/exam/page",
        (
            "pageNo",
            "pageSize",
            "keyword",
            "academicYearId",
            "semester",
            "campusId",
            "gradeId",
            "classId",
            "subjectId",
            "status",
        ),
    ),
    _direct(
        "education_query_exam_scores",
        "score",
        "查询授权范围内考试成绩和排名；须先确认 examId，可按班级、学科或学生缩小范围；返回分页成绩列表，不能把首页当全量",
        "/education/assessment/score/page",
        ("pageNo", "pageSize", "examId", "subjectId", "classId", "studentId", "scoreStatus"),
    ),
    _direct(
        "education_analyze_my_teaching_class",
        "score",
        "分析当前登录教师本人任教班级成绩；未指定班级且只有一个有效任教班级/学科时自动选择，多个候选时返回授权选项",
        "/ai/education-agent-v2/read-tool/teacher-class-analysis",
        ("classId", "subjectId"),
    ),
    _direct(
        "education_query_score_entry_students",
        "score",
        "查询有权录入成绩的学生",
        "/education/assessment/score/students",
        ("examId",),
    ),
    _direct(
        "education_query_question_banks",
        "question",
        "查询权限范围内题库",
        "/education/analysis/question-bank/page",
        ("pageNo", "pageSize", "keyword", "subjectId", "gradeId", "bankType", "status"),
    ),
    _direct(
        "education_query_questions",
        "question",
        "查询权限范围内题目",
        "/education/analysis/question/page",
        ("pageNo", "pageSize", "bankId", "keyword", "questionType", "difficultyLevel", "status"),
    ),
    _direct(
        "education_query_knowledge_points",
        "question",
        "查询学科年级知识点树，用于录题和组卷时选择 knowledgePointIds",
        "/education/analysis/knowledge-point/list",
        ("keyword", "subjectId", "gradeId", "semester", "status"),
    ),
    _direct(
        "education_query_homeworks",
        "grading",
        "查询当前教师可管理的作业分页；教师只能看到本人任教范围作业",
        "/ai/education-agent-v2/read-tool/homework-page",
        ("pageNo", "pageSize", "keyword", "subjectId", "classId", "status"),
    ),
    _direct(
        "education_query_homework_submissions",
        "grading",
        "查询指定作业的学生提交与批改状态，包含未提交学生",
        "/ai/education-agent-v2/read-tool/homework-submissions",
        ("homeworkId",),
    ),
    _direct(
        "education_preview_homework_ai_grade",
        "grading",
        "调用 AI 生成某份作业的评分建议；只返回建议，不写入正式分数，教师确认后才能录分",
        "/ai/education-agent-v2/read-tool/homework-ai-grade",
        ("submissionId", "modelId"),
    ),
    _direct(
        "education_query_scan_tasks",
        "grading",
        "查询当前教师最近的扫描原卷任务、版本、学生和文件数量",
        "/ai/education-agent-v2/read-tool/scan-tasks",
        (),
    ),
    _direct(
        "education_query_grading_job",
        "grading",
        "查询本人试卷自动批改任务的状态、阶段、部分结果和错误信息",
        "/ai/education-agent-v2/read-tool/grading-job",
        ("jobId",),
    ),
    _direct(
        "education_query_exam_rooms",
        "exam-room",
        "查询指定考试考场",
        "/education/assessment/room/list",
        ("examId",),
    ),
    _direct(
        "education_query_teachers",
        "people",
        "查询授权范围内教师分页列表，用于按姓名/工号解析 teacherId；支持校区和状态筛选",
        "/education/people/teacher/page",
        ("pageNo", "pageSize", "keyword", "campusId", "status"),
    ),
    _direct(
        "education_query_students",
        "people",
        "查询授权范围内学生分页列表，用于按姓名/学号解析 studentId；支持校区、学年、年级、班级和状态筛选",
        "/education/people/student/page",
        (
            "pageNo",
            "pageSize",
            "keyword",
            "campusId",
            "academicYearId",
            "gradeId",
            "classId",
            "status",
        ),
    ),
)


def _write(
    code: str,
    category: str,
    audiences: frozenset[Audience],
    description: str,
) -> ToolSpec:
    schema = WRITE_SCHEMAS[code]
    return ToolSpec(
        code=code,
        category=category,
        risk=ToolRisk.PROPOSE,
        audiences=audiences,
        description=description,
        adapter=ToolAdapter.DIRECT,
        method="POST",
        path="/ai/education-agent-v2/write-tool/propose",
        parameters=frozenset(schema["properties"]),
        input_schema=schema,
    )


_WRITES = (
    _write(
        "education_propose_learning_plan_create",
        "learning-plan",
        STAFF,
        "为有权管理的学生和任教学科创建学习计划草案；先查明学生及成绩依据，再生成任务，必须等待人工确认才能保存",
    ),
    _write(
        "education_propose_my_growth_record",
        "student-development",
        STUDENT,
        "为当前学生本人提出实践活动、志愿服务或成长反思草案，需人工确认和教师审核",
    ),
    _write(
        "education_propose_psych_consultation",
        "psychology",
        STUDENT,
        "为当前学生本人提出心理咨询请求草案，需人工确认",
    ),
    _write(
        "education_propose_treehole_post",
        "psychology",
        STUDENT,
        "为当前学生本人提出树洞内容草案，需人工确认",
    ),
    _write(
        "education_propose_psych_assessment",
        "psychology",
        STUDENT,
        "将学生在对话中明确确认的完整量表答案提交为待确认心理测评草案；AI 不计分、不诊断",
    ),
    _write("education_propose_my_contact_update", "identity", PORTAL, "提出本人联系方式修改草案"),
    _write(
        "education_propose_my_learning_progress_update",
        "analytics",
        STUDENT,
        "提出本人学习进度修改草案",
    ),
    _write("education_propose_course_schedule", "teaching", STAFF, "提出排课草案"),
    _write("education_propose_teacher_create", "people", STAFF, "提出教师建档草案"),
    _write("education_propose_score_batch_save", "score", STAFF, "提出成绩批量保存草案"),
    _write("education_propose_student_create", "people", STAFF, "提出学生建档草案"),
    _write("education_propose_exam_create", "exam", STAFF, "提出考试创建草案"),
    _write("education_propose_question_bank_create", "question", STAFF, "提出题库创建草案"),
    _write("education_propose_exam_room_create", "exam-room", STAFF, "提出考场创建草案"),
    _write("education_propose_student_save", "people", STAFF, "提出学生新增或修改草案"),
    _write("education_propose_exam_save", "exam", STAFF, "提出考试新增或修改草案"),
    _write("education_propose_question_bank_save", "question", STAFF, "提出题库新增或修改草案"),
    _write("education_propose_question_save", "question", STAFF, "提出题目新增或修改草案"),
    _write(
        "education_propose_questions_batch_save",
        "question",
        STAFF,
        "将附件或资料整理出的多道题目一次性提交为待确认批量录题草案；"
        "bankId 为空时，必须同时提供 bankName、subjectId、gradeId、bankType，"
        "确认后会在同一事务里先建题库再写入题目；"
        "已有题库时直接提供 bankId。必须逐题给出知识点 ID、答案和分值，确认后才会写入题库",
    ),
    _write("education_propose_exam_paper_save", "exam", STAFF, "提出试卷组卷草案"),
    _write(
        "education_propose_exam_paper_blueprint_generate",
        "exam",
        STAFF,
        "按题型、题数、分值和难度蓝图从已审核题库自动选题，生成待确认试卷草案；"
        "各大题题数和总分必须达标，指定知识点时不会选用范围外的题目，确认后写入正式试卷",
    ),
    _write(
        "education_propose_grading_job_start",
        "grading",
        STAFF,
        "为已上传原卷的扫描任务启动后台自动批改草案；确认后才入队，结果仍需教师复核",
    ),
    _write(
        "education_propose_homework_grade",
        "grading",
        STAFF,
        "教师核对 AI 建议后，提出作业评分草案；确认后写入正式作业分数并通知学生",
    ),
    _write("education_propose_exam_room_save", "exam-room", STAFF, "提出考场新增或修改草案"),
    _write("education_propose_exam_seats_generate", "exam-room", STAFF, "提出考场座位生成草案"),
    _write(
        "education_propose_delete",
        "crud",
        STAFF,
        "为白板或学习计划创建受控删除草案；ids 必须来自授权查询结果，单次最多20项；"
        "确认后由服务端重新鉴权并执行，未确认前不得声称已删除",
    ),
)


def _desktop(
    code: str,
    category: str,
    description: str,
    parameters: frozenset[str],
    *,
    risk: ToolRisk = ToolRisk.READ,
    input_schema: dict | None = None,
) -> ToolSpec:
    """端侧工具 spec：模型可见名 desktop_*，执行经 WebSocket 回调到桌面端。

    桌面端工具代码（如 fs.read）与云端 spec.code 通过 DESKTOP_TO_DESKTOP_CODE
    映射转换；输入 schema 与桌面端 builtin.ts 保持一致，桌面端仍会做最终校验。
    """
    return ToolSpec(
        code=code,
        category=category,
        risk=risk,
        audiences=STAFF,
        description=description,
        adapter=ToolAdapter.DESKTOP,
        parameters=parameters,
        input_schema=input_schema or build_input_schema(code, parameters),
    )


# 云端 spec.code → 桌面端工具代码。
DESKTOP_TO_DESKTOP_CODE: dict[str, str] = {
    "desktop_fs_read": "fs.read",
    "desktop_fs_list": "fs.list",
    "desktop_fs_write": "fs.write",
    "desktop_fs_stat": "fs.stat",
    "desktop_fs_open": "fs.open",
    "desktop_fs_reveal": "fs.reveal",
    "desktop_fs_save_as": "fs.save_as",
    "desktop_clipboard_read": "clipboard.read",
    "desktop_clipboard_write": "clipboard.write",
    "desktop_app_open_url": "app.open_url",
    "desktop_screen_capture": "screen.capture",
    "desktop_scan_document": "scan.document",
    "desktop_print_page": "print.page",
    "desktop_device_serial_list": "device.serial_list",
    "desktop_device_scanner_list": "device.scanner_list",
    "desktop_device_printer_list": "device.printer_list",
}

_PATH_DESCRIPTION = "白名单目录内的相对路径或绝对路径；须来自 fs.list 结果或用户明示，不能猜测"
_DESKTOP = (
    _desktop(
        "desktop_fs_read",
        "desktop",
        "读取教师桌面端白名单目录内文件内容（文本或 base64）；仅本地存储、文档、下载目录",
        frozenset({"path", "maxBytes"}),
        input_schema={
            "type": "object",
            "properties": {
                "path": {"type": "string", "description": _PATH_DESCRIPTION},
                "maxBytes": {
                    "type": "integer",
                    "minimum": 1,
                    "maximum": 4 * 1024 * 1024,
                    "description": "最大读取字节数，默认 2MB，上限 4MB",
                },
            },
            "required": ["path"],
            "additionalProperties": False,
        },
    ),
    _desktop(
        "desktop_fs_list",
        "desktop",
        "列出教师桌面端白名单目录内的条目（目录优先，最多 500 项）",
        frozenset({"path"}),
        input_schema={
            "type": "object",
            "properties": {"path": {"type": "string", "description": _PATH_DESCRIPTION}},
            "required": ["path"],
            "additionalProperties": False,
        },
    ),
    _desktop(
        "desktop_fs_write",
        "desktop",
        "向教师桌面端白名单目录写入（或追加）UTF-8 文本文件；每次写入都需教师在桌面端确认",
        frozenset({"path", "content", "append"}),
        risk=ToolRisk.PROPOSE,
        input_schema={
            "type": "object",
            "properties": {
                "path": {"type": "string", "description": _PATH_DESCRIPTION},
                "content": {"type": "string", "description": "写入的 UTF-8 文本内容，上限 4MB"},
                "append": {"type": "boolean", "description": "true 追加写入，false 覆盖写入"},
            },
            "required": ["path", "content"],
            "additionalProperties": False,
        },
    ),
    _desktop(
        "desktop_clipboard_write",
        "desktop",
        "把文本写入教师桌面端系统剪贴板；每次调用都需教师在桌面端确认",
        frozenset({"text"}),
        risk=ToolRisk.PROPOSE,
        input_schema={
            "type": "object",
            "properties": {
                "text": {"type": "string", "description": "写入剪贴板的文本，上限 20 万字符"}
            },
            "required": ["text"],
            "additionalProperties": False,
        },
    ),
    _desktop(
        "desktop_screen_capture",
        "desktop",
        "截取教师桌面端主屏画面，返回本地保存路径与 JPEG base64（可交给 OCR 流程）；需教师在桌面端确认",
        frozenset(),
        risk=ToolRisk.PROPOSE,
        input_schema={"type": "object", "properties": {}, "additionalProperties": False},
    ),
    _desktop(
        "desktop_scan_document",
        "desktop",
        "使用教师桌面端已连接扫描仪扫描文档，返回 PDF/PNG base64；需教师在桌面端确认",
        frozenset({"deviceId", "dpi", "source"}),
        risk=ToolRisk.PROPOSE,
        input_schema={
            "type": "object",
            "properties": {
                "deviceId": {"type": "string", "description": "扫描仪设备 ID，来自桌面端设备列表"},
                "dpi": {"type": "integer", "description": "扫描分辨率 DPI，如 200、300"},
                "source": {
                    "type": "string",
                    "enum": ["auto", "adf", "duplex", "flatbed"],
                    "description": "进纸方式；auto 表示自动",
                },
            },
            "required": ["deviceId"],
            "additionalProperties": False,
        },
    ),
    _desktop(
        "desktop_print_page",
        "desktop",
        "打印桌面端 Agent 窗口当前页面；默认弹出系统打印对话框由教师二次确认",
        frozenset({"deviceName", "silent"}),
        risk=ToolRisk.PROPOSE,
        input_schema={
            "type": "object",
            "properties": {
                "deviceName": {"type": "string", "description": "打印机名称；留空使用系统默认"},
                "silent": {"type": "boolean", "description": "true 静默打印，默认 false"},
            },
            "additionalProperties": False,
        },
    ),
    _desktop(
        "desktop_device_serial_list",
        "desktop",
        "列出教师桌面端本机可用串口设备",
        frozenset(),
        input_schema={"type": "object", "properties": {}, "additionalProperties": False},
    ),
    _desktop(
        "desktop_fs_stat",
        "desktop",
        "查询教师桌面端白名单目录内路径的存在性、类型、大小与修改时间；"
        "用于确认文件是否已存在，不能凭猜测断言",
        frozenset({"path"}),
        input_schema={
            "type": "object",
            "properties": {"path": {"type": "string", "description": _PATH_DESCRIPTION}},
            "required": ["path"],
            "additionalProperties": False,
        },
    ),
    _desktop(
        "desktop_fs_open",
        "desktop",
        "用教师桌面端系统默认应用打开白名单目录内的文件或文件夹；"
        "需教师在桌面端确认。不能用于启动任意程序",
        frozenset({"path"}),
        risk=ToolRisk.PROPOSE,
        input_schema={
            "type": "object",
            "properties": {"path": {"type": "string", "description": _PATH_DESCRIPTION}},
            "required": ["path"],
            "additionalProperties": False,
        },
    ),
    _desktop(
        "desktop_fs_reveal",
        "desktop",
        "在教师桌面端的系统文件管理器中定位文件，便于用户找到产物",
        frozenset({"path"}),
        input_schema={
            "type": "object",
            "properties": {"path": {"type": "string", "description": _PATH_DESCRIPTION}},
            "required": ["path"],
            "additionalProperties": False,
        },
    ),
    _desktop(
        "desktop_fs_save_as",
        "desktop",
        "弹出系统另存为对话框，把文本内容保存到教师亲自选择的位置；"
        "路径由教师在原生对话框中确认，因此不受白名单限制。"
        "适合把生成的报告、名单、教案落到用户指定目录",
        frozenset({"content", "defaultName"}),
        risk=ToolRisk.PROPOSE,
        input_schema={
            "type": "object",
            "properties": {
                "content": {"type": "string", "description": "保存的 UTF-8 文本内容，上限 4MB"},
                "defaultName": {
                    "type": "string",
                    "description": "建议文件名（不含目录），如「学情报告.md」",
                },
            },
            "required": ["content"],
            "additionalProperties": False,
        },
    ),
    _desktop(
        "desktop_clipboard_read",
        "desktop",
        "读取教师桌面端系统剪贴板中的文本，超长自动截断；"
        "用于读取教师刚复制的题目、名单或成绩片段。不要用它反复轮询剪贴板",
        frozenset({"maxChars"}),
        input_schema={
            "type": "object",
            "properties": {
                "maxChars": {
                    "type": "integer",
                    "minimum": 1,
                    "maximum": 20000,
                    "description": "最多返回的字符数，默认 20000",
                }
            },
            "additionalProperties": False,
        },
    ),
    _desktop(
        "desktop_app_open_url",
        "desktop",
        "用教师桌面端系统默认浏览器打开 http/https 链接；需教师在桌面端确认。"
        "仅支持 http、https、mailto，不能打开本地文件或执行程序",
        frozenset({"url"}),
        risk=ToolRisk.PROPOSE,
        input_schema={
            "type": "object",
            "properties": {
                "url": {"type": "string", "description": "要打开的链接，必须带 http:// 或 https:// 前缀"}
            },
            "required": ["url"],
            "additionalProperties": False,
        },
    ),
    _desktop(
        "desktop_device_scanner_list",
        "desktop",
        "列出教师桌面端已连接的扫描仪设备；"
        "调用 desktop_scan_document 前必须先用它取得 deviceId，不能猜测",
        frozenset(),
        input_schema={"type": "object", "properties": {}, "additionalProperties": False},
    ),
    _desktop(
        "desktop_device_printer_list",
        "desktop",
        "列出教师桌面端可用打印机；"
        "调用 desktop_print_page 前用它取得 deviceName，留空表示系统默认",
        frozenset(),
        input_schema={"type": "object", "properties": {}, "additionalProperties": False},
    ),
)


TOOLS: dict[str, ToolSpec] = {
    item.code: item for item in (*_DIRECT, *_WRITES, *_DESKTOP)
}
