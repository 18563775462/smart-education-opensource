"""专项可用的工具类别与写工具白名单。

这一层是编排的安全边界：编排只能决定"调用哪个专项、用哪一组只读类别、
是否可以生成待确认草案"，不能扩大任何专项的能力。

- 类别表按专项给出最小必要的只读工具类别，避免模型误选无关工具；
- 写工具白名单按专项逐一列出，类别相同不代表两个专项应当看到对方的写工具
  （例如成绩录入专项不应看到组卷草案，知识库专项没有任何写工具）。
"""

from typing import Iterable

AGENT_TOOL_CATEGORIES: dict[str, tuple[str, ...]] = {
    "general": (),
    # 学情工具普遍需要 studentId/classId/examId；同时暴露解析工具，避免模型只能猜 ID。
    "analytics": ("score", "exam", "analytics", "people", "catalog"),
    # 固定工作流 Agent 只暴露完成该任务所需的最小工具集，减少误选和重复推理。
    "wrong_question": ("analytics", "my-teaching", "people", "catalog"),
    "learning_plan": ("learning-plan", "catalog", "score", "my-teaching", "people", "crud"),
    "score_entry": ("exam", "score", "catalog", "people"),
    "question_bank": ("question", "catalog", "exam"),
    "paper_generation": ("exam", "question", "score", "catalog"),
    "grading": ("grading", "exam", "score", "question", "my-teaching"),
    "exam_arrangement": ("exam", "exam-room", "catalog", "my-teaching"),
    "timetable": ("my-teaching", "teaching", "catalog"),
    "operations": (
        "catalog",
        "teaching",
        "my-teaching",
        "exam",
        "score",
        "question",
        "exam-room",
        "people",
        "student-development",
        "learning-plan",
        "whiteboard",
        "crud",
        # 端侧工具（桌面端文件/剪贴板/截屏/扫描等）；PROPOSE 级由桌面本地弹窗授权
        "desktop",
    ),
    "governance": ("governance",),
    "knowledge": ("knowledge",),
    "psychology": ("psychology", "knowledge"),
    "student": ("identity", "score", "analytics", "exam-room", "knowledge", "student-development"),
    "parent": ("identity", "score", "analytics", "exam-room", "knowledge", "student-development"),
}

# 写工具白名单：专项只允许看到自己职责范围内的草案工具。
# 类别相同不等于应当共享写工具，必须逐个专项显式授权。
AGENT_WRITE_TOOLS: dict[str, tuple[str, ...]] = {
    "operations": (
        "education_propose_learning_plan_create",
        "education_propose_course_schedule",
        "education_propose_teacher_create",
        "education_propose_student_create",
        "education_propose_student_save",
        "education_propose_score_batch_save",
        "education_propose_exam_create",
        "education_propose_exam_save",
        "education_propose_question_bank_create",
        "education_propose_question_bank_save",
        "education_propose_question_save",
        "education_propose_questions_batch_save",
        "education_propose_exam_paper_save",
        "education_propose_exam_paper_blueprint_generate",
        "education_propose_exam_room_create",
        "education_propose_exam_room_save",
        "education_propose_exam_seats_generate",
        "education_propose_delete",
    ),
    "score_entry": ("education_propose_score_batch_save",),
    "learning_plan": (
        "education_propose_learning_plan_create",
        "education_propose_delete",
    ),
    "question_bank": (
        "education_propose_question_bank_create",
        "education_propose_question_bank_save",
        "education_propose_question_save",
        "education_propose_questions_batch_save",
    ),
    "paper_generation": (
        # 组卷必须依托一场考试。系统里没有考试时，组卷专项可以直接提出考试创建草案，
        # 避免把“先建考试再组卷”变成一轮轮的追问。
        "education_propose_exam_create",
        "education_propose_exam_paper_blueprint_generate",
    ),
    "grading": (
        "education_propose_grading_job_start",
        "education_propose_homework_grade",
    ),
    "exam_arrangement": (
        "education_propose_exam_room_create",
        "education_propose_exam_room_save",
        "education_propose_exam_seats_generate",
    ),
    "student": (
        "education_propose_my_growth_record",
        "education_propose_my_contact_update",
        "education_propose_my_learning_progress_update",
    ),
    "parent": ("education_propose_my_contact_update",),
    "psychology": (
        "education_propose_psych_consultation",
        "education_propose_treehole_post",
        "education_propose_psych_assessment",
    ),
}

OPERATIONS_TOOL_ROUTES: tuple[tuple[str, tuple[str, ...], tuple[str, ...]], ...] = (
    ("whiteboard", ("白板", "课件", "板书", "画板"), ("whiteboard", "crud")),
    (
        "student-development",
        ("成长", "荣誉", "实践", "志愿", "综合素质", "五育", "成长档案", "表现", "获奖", "评价"),
        ("student-development", "people", "catalog"),
    ),
    ("catalog", ("校区", "学年", "年级", "班级", "学科", "目录"), ("catalog",)),
    (
        "teaching",
        (
            "课表",
            "排课",
            "任课",
            "课程",
            "课时",
            "上课",
            "几节课",
            "几节",
            "教案",
            "教学设计",
            "备课",
            "课件",
            "讲义",
            "课堂设计",
        ),
        ("teaching", "catalog"),
    ),
    ("exam", ("考试", "测验", "考试安排"), ("exam", "catalog")),
    (
        "score",
        ("成绩", "分数", "排名", "录入", "成绩录入", "成绩导入"),
        ("score", "exam", "catalog"),
    ),
    (
        "question",
        ("题库", "题目", "试题", "组卷", "试卷", "出题", "练习题", "练习卷"),
        ("question", "catalog"),
    ),
    ("exam-room", ("考场", "座位", "座位表"), ("exam-room", "exam", "catalog")),
    (
        "people",
        ("教师", "老师", "学生", "档案", "建档", "教职工", "联系方式", "名单", "花名册"),
        ("people", "catalog"),
    ),
)


def tool_categories(agent_code: str, question: str) -> tuple[str, ...]:
    """专项在本轮可用的只读工具类别。

    operations 的类别随问题收窄（例如"删除学习计划"只给学习计划与删除相关类别），
    其余专项使用固定的最小类别集合。
    """
    categories = AGENT_TOOL_CATEGORIES.get(agent_code, ())
    if agent_code != "operations":
        return categories
    if "学习计划" in question:
        return ("learning-plan", "catalog", "score", "my-teaching", "crud")
    if any(word in question for word in ("白板", "课件", "板书", "画板")):
        return ("whiteboard", "crud")
    if "成绩" in question and any(word in question for word in ("录入", "导入")):
        return ("exam", "score")
    if (
        any(
            word in question
            for word in ("任课", "任教", "课表", "上课", "负责的班级", "几节课", "几节", "我的课")
        )
        and not any(word in question for word in ("排课", "新增", "修改", "删除", "调整"))
        and ("我" in question or "负责的班级" in question or "任课是" in question)
    ):
        return ("my-teaching",)
    # "任课班级和学科"同时含目录名词与明确的任课意图。明确业务动作应优先，
    # 避免给模型暴露无关的目录工具后误传 catalog.type。
    if any(keyword in question for keyword in ("任课", "课表", "排课", "课程")):
        return ("teaching",)
    selected = [
        resolved
        for _category, keywords, resolved in OPERATIONS_TOOL_ROUTES
        if any(keyword in question for keyword in keywords)
        for resolved in resolved
    ]
    return tuple(dict.fromkeys(selected)) or categories


# 兼容既有调用方使用的私有名。
_tool_categories = tool_categories


def write_tools_for(agent_code: str) -> tuple[str, ...]:
    """专项可用的写工具；未授权时返回空元组，表示该专项不能生成任何草案。"""
    return AGENT_WRITE_TOOLS.get(agent_code, ())


def restrict_write_tools(agent_code: str, candidates: Iterable[str]) -> tuple[str, ...]:
    """把候选写工具收敛到该专项的白名单内。"""
    allowed = set(AGENT_WRITE_TOOLS.get(agent_code, ()))
    return tuple(code for code in candidates if code in allowed)


# 端侧工具白名单：按专项显式授权，避免「hub 在线就全量可见」。
#
# 背景：langchain_adapter 对 DESKTOP 适配器原本跳过类别裁剪，只要有在线连接
# 就把全部 desktop_* 工具发给模型，导致 general / knowledge 也能看到 fs.write
# 与 clipboard.read。这里改为与写工具同思路的显式白名单：
#   - 不在表中的专项：完全看不到端侧工具；
#   - 在表中的专项：只看到列出的工具。
# PROPOSE 级授权仍在桌面端本地弹窗逐次完成，本表只收窄「可见面」。
AGENT_DESKTOP_TOOLS: dict[str, tuple[str, ...]] = {
    # 教务执行：需要读写文件、导出、打开链接、定位产物
    "operations": (
        "desktop_fs_list",
        "desktop_fs_read",
        "desktop_fs_stat",
        "desktop_fs_save_as",
        "desktop_fs_open",
        "desktop_fs_reveal",
        "desktop_fs_write",
        "desktop_clipboard_read",
        "desktop_clipboard_write",
        "desktop_app_open_url",
        "desktop_print_page",
        "desktop_device_printer_list",
    ),
    # 判卷：扫描、截屏、另存结果；不需要写任意文件或剪贴板
    "grading": (
        "desktop_fs_list",
        "desktop_fs_read",
        "desktop_fs_stat",
        "desktop_fs_save_as",
        "desktop_fs_open",
        "desktop_fs_reveal",
        "desktop_screen_capture",
        "desktop_scan_document",
        "desktop_device_scanner_list",
        "desktop_print_page",
        "desktop_device_printer_list",
    ),
    # 文件与视觉：读取与截屏，用于把本地图片纳入分析
    "file_vision": (
        "desktop_fs_list",
        "desktop_fs_read",
        "desktop_fs_stat",
        "desktop_screen_capture",
        "desktop_clipboard_read",
    ),
    # 通用助理与知识库不接触本地文件系统
    "general": (),
    "knowledge": (),
}


def desktop_tools_for(agent_code: str) -> tuple[str, ...]:
    """专项可见的端侧工具；未授权时返回空元组。"""
    return AGENT_DESKTOP_TOOLS.get(agent_code, ())


def restrict_desktop_tools(agent_code: str, candidates: Iterable[str]) -> tuple[str, ...]:
    """把候选端侧工具收敛到该专项的白名单内。"""
    allowed = set(AGENT_DESKTOP_TOOLS.get(agent_code, ()))
    return tuple(code for code in candidates if code in allowed)
