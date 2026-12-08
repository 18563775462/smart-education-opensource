import re

from education_agent_v2.agents.catalog import AGENTS
from education_agent_v2.domain import Audience, Identity
from education_agent_v2.psychology.safety import SafetyLevel, assess_safety

PSYCHOLOGY_KEYWORDS = (
    "心理",
    "情绪",
    "压力",
    "焦虑",
    "抑郁",
    "咨询师",
    "预约咨询",
    "树洞",
    "量表",
    "测评",
    "预警",
    "心情",
    "难过",
    "孤独",
    "失眠",
    "睡眠",
    "睡不着",
    "睡不好",
    "早点睡",
    "熬夜",
    "放松",
    "疲惫",
    "崩溃",
    "绝望",
    "厌学",
    "不愿上学",
    "不愿意上学",
    "不想上学",
    "不想去学校",
    "恐惧",
    "害怕",
    "难受",
    "痛苦",
    "霸凌",
    "欺凌",
    "校园暴力",
    "心累",
    "好累",
    "很累",
    "烦躁",
    "烦闷",
    "烦恼",
    "被排挤",
    "被孤立",
    "被欺负",
    "欺负",
    "殴打",
    "虐待",
    "性侵",
    "怎么和他沟通",
    "怎么和她沟通",
    "怎么跟孩子沟通",
    "怎么和孩子沟通",
    "如何沟通",
    "psychology",
    "anxiety",
    "depression",
    "stress",
    "counseling",
    "lonely",
)
KNOWLEDGE_KEYWORDS = (
    "规定",
    "制度",
    "政策",
    "流程",
    "规范",
    "知识库",
    "依据",
    "rag",
    "请假",
    "校规",
    "规则",
    "守则",
    "指南",
    "办法",
    "通知",
    "公告",
    "要求",
    "标准",
    "教材",
    "课本",
    "课文",
    "材料",
    "知识点",
    "怎么申请",
    "如何申请",
    "转学",
    "休学",
    "学籍",
    "评优",
    "招生",
    "报名",
    "安全",
    "作息",
    "食堂",
    "宿舍",
    "校服",
    "收费",
    "policy",
    "policies",
    "rule",
    "rules",
    "handbook",
    "guideline",
    "knowledge base",
    "leave request",
    "school policy",
)
ANALYTICS_KEYWORDS = (
    "成绩",
    "排名",
    "错题",
    "偏科",
    "学情",
    "平均",
    "及格",
    "优秀",
    "分析",
    "失分题",
    "失分记录",
    "复练记录",
    "wrong question",
    "wrong-question",
    "score",
    "scores",
    "ranking",
    "rank",
    "analyze",
    "analysis",
    "average",
    "分数",
    "得分",
    "多少分",
    "几分",
    "考了",
    "考的",
    "考得",
    "及格率",
    "优秀率",
    "正确率",
    "最高分",
    "最低分",
    "薄弱",
    "掌握",
    "失分",
    "漏分",
    "成绩单",
    "总分",
    "均分",
    "平均分",
    "成绩分析",
    "grade",
    "grades",
    "result",
    "results",
    "mark",
    "marks",
    "pass rate",
    "failed",
    "failing",
    "class average",
    "score analysis",
)
OPERATIONS_KEYWORDS = (
    "校区",
    "学年",
    "年级",
    "班级",
    "学科",
    "课程",
    "任课",
    "课表",
    "排课",
    "考试",
    "题库",
    "题目",
    "组卷",
    "考场",
    "教师",
    "老师",
    "学生",
    "录入",
    "新增",
    "修改",
    "成长",
    "荣誉",
    "实践",
    "志愿",
    "综合素质",
    "五育",
    "课时",
    "几节课",
    "几节",
    "上课",
    "教室",
    "联系方式",
    "教职工",
    "名单",
    "花名册",
    "考场安排",
    "座位表",
    "成绩录入",
    "成绩导入",
    "安排",
    "建立",
    "编排",
    "表现",
    "获奖",
    "志愿服务",
    "实践活动",
    "成长记录",
    "评价",
    "考试安排",
    "教务",
    "教案",
    "教学设计",
    "备课",
    "课件",
    "讲义",
    "课堂设计",
    "出题",
    "练习题",
    "练习卷",
    "白板",
    "板书",
    "画板",
    "timetable",
    "schedule",
    "course",
    "courses",
    "teaching",
    "teacher",
    "teachers",
    "student list",
    "student roster",
    "teacher list",
    "class list",
    "seating",
    "exam room",
    "question bank",
    "lesson plan",
    "curriculum",
    "roster",
    "attendance",
)
# 只收真实“权限询问”语义。导出/删除/清空/重置是业务动作，属于教务专项；
# 全校/敏感是范围修饰词，不能单独把请求拉进权限审查专项，否则会白跑一次
# 模型调用并给出与业务专项冲突的结论。
GOVERNANCE_KEYWORDS = (
    "权限",
    "越权",
    "跨校区",
    "跨班级",
    "数据范围",
    "可见范围",
    "跨校",
    "权限范围",
    "保密",
    "隐私",
    "审批权限",
    "permission",
    "data scope",
)

ROUTES: tuple[tuple[str, tuple[str, ...]], ...] = (
    ("knowledge", KNOWLEDGE_KEYWORDS),
    ("analytics", ANALYTICS_KEYWORDS),
    ("operations", OPERATIONS_KEYWORDS),
    ("governance", GOVERNANCE_KEYWORDS),
)

_SCHOOL_FAQ_TOPICS = ("请假", "转学", "休学", "学籍", "校服", "食堂", "宿舍", "招生", "作息")
_SCHOOL_FAQ_QUESTIONS = (
    "咨询", "流程", "规定", "制度", "政策", "怎么", "如何", "什么", "哪些", "材料", "标准",
)
_PHYSICS_PRESSURE = re.compile(
    r"压强|受力面积|帕斯卡|(?:液体|气体|大气|静水)(?:的)?压力"
    r"|压力.{0,8}(?:公式|单位|计算|怎么算)"
)
_SCORE_READ = re.compile(
    r"(?:查|看|分析|统计|计算|汇总|对比|导出|列出).*(?:成绩|分数|标准差)"
    r"|(?:成绩|分数|标准差).*(?:怎么样|多少|是多少|如何|怎么算)"
)
_MULTIPLE_REQUESTS = re.compile(r"[，,。；;！!？?\n]|然后|随后|并且|另外|同时|顺便|并(?:查|看|列|分析|统计|导出)")
_SCORE_SCOPE_WORDS = frozenset({"年级", "班级", "学科", "考试", "学生"})

# 心理支持是多轮对话，用户经常用“那我今晚…”这类短追问继续。
# 上一轮已是心理诉求时，只要当前不是明确的教务/查询动作，就保持心理专项，
# 避免追问被关键词路由带到考试安排、学情或知识库。
PSYCH_FOLLOWUP_MARKERS = (
    "那", "这", "还有", "然后", "继续", "如果", "我该", "怎么", "可以", "再",
)
PSYCH_FOLLOWUP_BLOCKERS = (
    "查询", "查看", "列出", "统计", "分析", "导出", "新增", "创建", "修改", "删除",
    "排课", "组卷", "出卷", "成绩", "分数", "排名", "班级名单", "学生名单", "教师名单",
    "课表", "题库", "试卷", "考试安排", "考勤", "座位", "通知", "名单", "教案", "课件", "白板",
)
PSYCH_FOLLOWUP_STOP = frozenset(
    {"好", "好的", "好谢谢", "谢谢", "嗯", "知道了", "明白了", "收到"}
)

# 个人“作息 vs 作业”冲突属于不需要学校业务数据的日常建议。
# 它不是心理指导材料检索题，直接交给通用助理，避免心理 RAG 长耗时和
# “心理指导资料没有专门条目”之类与问题无关的说明。
_SLEEP_STUDY_CONFLICT = re.compile(
    r"(?:早点睡|早睡|睡眠|睡觉|作息).{0,16}(?:作业|学习|复习).{0,16}"
    r"(?:写不完|做不完|来不及|没时间|矛盾|怎么办)"
    r"|(?:作业|学习|复习).{0,16}(?:写不完|做不完|来不及|没时间).{0,16}"
    r"(?:睡|休息|作息)"
)
_PSYCH_DISTRESS = re.compile(
    r"焦虑|抑郁|崩溃|绝望|难受|痛苦|孤独|失眠|睡不着|想哭|"
    r"不想活|伤害自己|自残|自杀|轻生"
)
_PSYCH_SERVICE = re.compile(
    r"心理(?:测评|测试|咨询|老师|辅导|指导|课程|讲座|资料)|量表|树洞|预约咨询|心理咨询"
)
_PERSONAL_ADVICE_BUSINESS = (
    "成绩", "分数", "排名", "班级", "学生", "教师", "课表", "题库", "试卷", "考勤", "座位", "名单",
)

# 家长/教师询问“孩子/学生情绪、厌学、人际冲突、怎么沟通”属于心理支持咨询，
# 不能被提示词优化器追问班级，也不应误入教务查询。
PSYCHOLOGY_CONSULTATION_KEYWORDS = (
    "情绪低落", "情绪不好", "情绪差", "心情不好", "心里难受", "孩子情绪", "学生情绪",
    "不想上学", "不愿上学", "不愿意上学", "不想去学校", "厌学",
    "孤立", "被排挤", "欺凌", "霸凌", "自伤", "自杀", "轻生", "焦虑", "抑郁", "孤独",
    "怎么和他沟通", "怎么和她沟通", "怎么跟孩子沟通", "怎么和孩子沟通",
    "如何沟通", "怎么沟通",
)
PSYCHOLOGY_CONSULTATION_BLOCKERS = (
    "查询", "查看", "统计", "分析", "导出", "新增", "创建", "修改", "删除",
    "排课", "组卷", "出卷", "成绩", "分数", "排名", "班级名单", "学生名单",
    "教师名单", "课表", "题库", "试卷", "考勤", "座位", "通知", "名单",
    "学习计划", "作息表", "教案", "课件", "白板",
    "流程", "制度", "规定", "政策", "方案", "预案", "指南", "手册",
    "课程", "讲座", "资料", "文件", "条款", "校规", "守则",
)


def is_psychology_consultation(message: str) -> bool:
    """家长/教师围绕学生情绪、厌学或沟通求助时，优先走心理支持。"""
    text = "".join(str(message or "").lower().split())
    return any(keyword in text for keyword in PSYCHOLOGY_CONSULTATION_KEYWORDS) and not any(
        blocker in text for blocker in PSYCHOLOGY_CONSULTATION_BLOCKERS
    )


def is_psychology_followup(message: str, previous_request: str, identity: Identity) -> bool:
    """判断当前短追问是否应延续上一轮的心理支持上下文。"""
    text = str(message or "").strip()
    previous = str(previous_request or "").strip()
    if not text or not previous or len(text) > 40 or text in PSYCH_FOLLOWUP_STOP:
        return False
    if any(word in text for word in PSYCH_FOLLOWUP_BLOCKERS):
        return False
    if not any(marker in text for marker in PSYCH_FOLLOWUP_MARKERS) and len(text) > 24:
        return False
    return "psychology" in route_agents(previous, identity)

# 学生/家长在心理诉求之外还明确查询学业数据时，允许“本人 Agent + 心理 Agent”并行，
# 避免“焦虑且想看成绩”只走心理专项而拿不到成绩工具。
PORTAL_BUSINESS_KEYWORDS = (
    "成绩",
    "分数",
    "考试",
    "错题",
    "课表",
    "课程",
    "作业",
    "学习计划",
    "成长",
    "档案",
    "考位",
    "座位",
    "任课",
    "题库",
    "题目",
    "score",
    "scores",
    "exam",
    "homework",
    "schedule",
    "course",
)

# 业务意图兜底：当确定性命中完全为空时，至少把带业务对象和查询动作的教职工请求
# 交给教务专项，而不是落到没有任何工具的 general Agent。
BUSINESS_TOPICS = (
    "学生",
    "老师",
    "教师",
    "教职工",
    "班级",
    "年级",
    "校区",
    "学校",
    "成绩",
    "分数",
    "考试",
    "测验",
    "错题",
    "作业",
    "课表",
    "课程",
    "任课",
    "排课",
    "考场",
    "座位",
    "题库",
    "题目",
    "试卷",
    "学习计划",
    "成长",
    "档案",
    "荣誉",
    "心理",
    "咨询",
    "量表",
    "评价",
    "知识点",
    "教材",
    "课本",
    "请假",
    "制度",
    "规定",
    "通知",
    "名单",
    "考勤",
    "出勤",
    "课时",
    "家长",
    "孩子",
    "子女",
    "数据范围",
    "权限",
    "联系方式",
    "表现",
    "获奖",
    "志愿",
    "实践",
    "记录",
    "几节课",
    "多少分",
    "上课",
    "教室",
    "时间表",
    "教研",
    "活动",
    "教案",
    "教学设计",
    "备课",
    "课件",
    "讲义",
    "出题",
    "练习题",
    "白板",
    "板书",
    "画板",
    "student",
    "teacher",
    "class",
    "grade",
    "school",
    "score",
    "exam",
    "homework",
    "schedule",
    "course",
    "question bank",
    "lesson plan",
    "attendance",
    "roster",
    "contact",
    "policy",
    "leave",
    "assessment",
    "performance",
)
QUERY_MARKERS = (
    "查",
    "看",
    "找",
    "统计",
    "分析",
    "多少",
    "几",
    "哪些",
    "什么",
    "谁",
    "怎么",
    "如何",
    "是否",
    "有没有",
    "显示",
    "列出",
    "列一下",
    "帮我",
    "帮忙",
    "给我",
    "导出",
    "生成",
    "新增",
    "新建",
    "创建",
    "建立",
    "加入",
    "加到",
    "添加到",
    "放进",
    "放到",
    "存入",
    "存进",
    "入库",
    "归档",
    "整理到",
    "修改",
    "删除",
    "录入",
    "安排",
    "汇总",
    "对比",
    "情况",
    "怎么样",
    "联系",
    "通知",
    "说明",
    "介绍",
    "show",
    "find",
    "how",
    "what",
    "which",
    "list",
    "summarize",
    "compare",
    "create",
    "update",
    "delete",
    "export",
    "generate",
)


def looks_like_business_request(message: str) -> bool:
    normalized = message.lower()
    return any(topic in normalized for topic in BUSINESS_TOPICS) and any(
        marker in normalized for marker in QUERY_MARKERS
    )


def enrich_route_text(message: str) -> str:
    """补上关键词表容易漏掉的批改说法，不改写评分标准类问题。"""
    text = str(message or "")
    if any(word in text for word in ("批改", "判卷", "阅卷", "评分建议", "自动批改")):
        return text
    if any(word in text for word in ("标准", "细则", "规则")):
        return text
    if any(word in text for word in ("打分", "改卷", "请评分", "帮我评分", "给分")):
        return f"{text} 批改"
    return text


def is_personal_sleep_study_advice(message: str, identity: Identity) -> bool:
    """个人作息与作业冲突的日常建议，不需要心理指导 RAG 或教务写入。"""
    if identity.audience != Audience.STAFF:
        return False
    compact = "".join(str(message or "").lower().split())
    return bool(
        _SLEEP_STUDY_CONFLICT.search(compact)
        and not _PSYCH_DISTRESS.search(compact)
        and not _PSYCH_SERVICE.search(compact)
        and not any(word in compact for word in _PERSONAL_ADVICE_BUSINESS)
    )


def accept_suggested_agent(
    selected: list[str],
    suggestion: str,
    identity: Identity,
    has_attachments: bool = False,
    message: str = "",
) -> list[str]:
    """只在关键词完全落到通用助手时采纳建议专项，且必须通过身份白名单。"""
    if selected not in (["general"], ["file_vision", "general"]):
        return selected
    code = str(suggestion or "").strip()
    spec = AGENTS.get(code)
    if (
        spec is None
        or code in {"general", "file_vision"}
        or identity.audience not in spec.audiences
    ):
        return selected
    # 语义兜底不能把个人作息/作业冲突重新拉回心理指导 RAG。
    if code == "psychology" and is_personal_sleep_study_advice(message, identity):
        return selected
    return ["file_vision", code] if has_attachments else [code]


def route_agents(message: str, identity: Identity, has_attachments: bool = False) -> list[str]:
    """安全优先的确定性路由；模型不能决定自己是否拥有某个 Agent。"""
    normalized = enrich_route_text(message).lower()
    # 风险与明确的支持需求优先进入心理专项，避免同一句中的学业任务先取数。
    if assess_safety(message).level != SafetyLevel.NORMAL:
        if identity.audience in AGENTS["psychology"].audiences:
            return ["psychology"]
    # 心理关键词同时匹配原文与去空白文本，防止“我不 想 活”这类拆写绕过路由侧
    # 检测（安全检测侧会去空白，路由侧此前按原文匹配，两侧词表也不一致）。
    compact = "".join(normalized.split())
    psychology_intent = any(
        keyword in compact for keyword in PSYCHOLOGY_KEYWORDS if keyword != "压力"
    ) or ("压力" in compact and not _PHYSICS_PRESSURE.search(compact))
    if identity.audience == Audience.STAFF and "学习计划" in normalized:
        return (
            ["operations"]
            if any(word in normalized for word in ("删除", "清理", "移除", "删掉"))
            else ["learning_plan"]
        )
    # 个人作息与作业冲突先走通用助理，不进入心理指导 RAG，也不走教务写入流程。
    if is_personal_sleep_study_advice(message, identity):
        return ["general"]
    # 家长/教师询问学生情绪、厌学、人际冲突或沟通方式，直接交给心理支持，
    # 避免被“学生/班级/沟通”等词带到教务查询或澄清。
    if is_psychology_consultation(message):
        return ["psychology"]
    # 白板删除/清理是教务写操作；不要让“删除”同时命中权限审查 Agent。
    if (
        identity.audience == Audience.STAFF
        and any(word in normalized for word in ("白板", "课件", "板书", "画板"))
        and any(word in normalized for word in ("删除", "清理", "移除", "删掉"))
    ):
        return ["operations"]
    # 成绩导入是一个事务型流程：避免文件/统计/教务 Agent 同时重复读取和生成草案。
    # 成绩录入 Agent 已收到经 Java 验权的附件，其他角色仍保持原有身份路由。
    if (
        identity.audience == Audience.STAFF
        and "成绩" in normalized
        and any(word in normalized for word in ("录入", "导入"))
    ):
        return ["score_entry"]
    # 批改、组卷和录题是独立的多步骤任务，优先进入固定工作流，避免在教务通用 Agent 中重复推理。
    if identity.audience == Audience.STAFF:
        if any(
            word in normalized
            for word in (
                "批改",
                "判卷",
                "阅卷",
                "评分建议",
                "自动批改",
                "ai批改",
                "作业批改",
                "grading",
                "grade homework",
            )
        ):
            return ["file_vision", "grading"] if has_attachments else ["grading"]
        # “月考/周测/模拟卷”常出现在成绩查询里，需同时表达出卷意图才进入组卷工作流。
        paper_intent = any(
            word in normalized
            for word in (
                "生成",
                "出一份",
                "出一个",
                "出一套",
                "出个",
                "来一份",
                "做一份",
                "帮我出",
            )
        )
        if (
            any(
                word in normalized
                for word in (
                    "组卷",
                    "智能组卷",
                    "生成试卷",
                    "出卷",
                    "出试卷",
                )
            )
            or ("试卷" in normalized and paper_intent)
            or (
                any(word in normalized for word in ("周测", "月考", "模拟卷"))
                and "卷" in normalized
                and paper_intent
            )
        ):
            return ["file_vision", "paper_generation"] if has_attachments else ["paper_generation"]
        if any(
            word in normalized
            for word in (
                "题库",
                "录题",
                "批量录题",
                "录入题目",
                "命题",
                "出题",
                "整理成题库",
                "question bank",
                "question-bank",
            )
        ):
            return ["file_vision", "question_bank"] if has_attachments else ["question_bank"]
    # 把高频、多步骤的重复工作交给固定工作流 Agent，避免落在通用教务 Agent 里重新推理。
    if identity.audience == Audience.STAFF:
        if any(
            word in normalized
            for word in (
                "错题",
                "失分题",
                "失分记录",
                "复练记录",
                "wrong question",
                "wrong-question",
            )
        ):
            return ["file_vision", "wrong_question"] if has_attachments else ["wrong_question"]
        if any(word in normalized for word in ("考场", "座位表", "座位")) or (
            "考试" in normalized and any(word in normalized for word in ("安排", "时间表", "日程"))
        ):
            return ["file_vision", "exam_arrangement"] if has_attachments else ["exam_arrangement"]
        if any(
            word in normalized for word in ("课表", "任课", "几节课", "几节", "我的课", "课时")
        ) and not any(word in normalized for word in ("排课", "新增", "修改", "删除", "调整")):
            return ["file_vision", "timetable"] if has_attachments else ["timetable"]
    knowledge_text = normalized.replace("标准差", "")
    knowledge_intent = any(keyword in knowledge_text for keyword in KNOWLEDGE_KEYWORDS)
    if identity.audience in {Audience.STUDENT, Audience.PARENT}:
        business_intent = any(keyword in normalized for keyword in PORTAL_BUSINESS_KEYWORDS)
        if psychology_intent and not business_intent:
            selected = ["psychology"]
        elif (
            not psychology_intent and not business_intent
            and any(topic in normalized for topic in _SCHOOL_FAQ_TOPICS)
            and any(marker in normalized for marker in _SCHOOL_FAQ_QUESTIONS)
        ):
            selected = ["knowledge"]
        else:
            selected = [identity.audience.value.lower()]
            if psychology_intent:
                selected.append("psychology")
            elif knowledge_intent:
                selected.append("knowledge")
    else:
        selected = ["psychology"] if psychology_intent else []
        for code, keywords in ROUTES:
            text = knowledge_text if code == "knowledge" else normalized
            if any(keyword in text for keyword in keywords):
                selected.append(code)
        if (
            set(selected) == {"analytics", "operations"}
            and _SCORE_READ.search(normalized)
            and not _MULTIPLE_REQUESTS.search(normalized.rstrip("。！？?!"))
            and not any(word in normalized for word in OPERATIONS_KEYWORDS if word not in _SCORE_SCOPE_WORDS)
        ):
            selected = ["analytics"]
        if not selected:
            selected.append("operations" if looks_like_business_request(normalized) else "general")
    if has_attachments:
        selected.insert(0, "file_vision")
    return [code for code in dict.fromkeys(selected) if identity.audience in AGENTS[code].audiences]
