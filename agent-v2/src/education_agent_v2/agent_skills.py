"""可信技能（Skill），按角色和身份按需加载；技能永不授予权限。

参考 ai-sprites 的“角色 + 分阶段技能”结构：工作流细则放在独立的 Markdown 中，
角色提示只负责指明有哪些技能可加载。技能内容只描述步骤、输出与完成检查。
"""

from dataclasses import dataclass
from pathlib import Path
import json
from typing import TYPE_CHECKING

from langchain_core.tools import StructuredTool

from education_agent_v2.domain import Audience, Identity

if TYPE_CHECKING:
    from education_agent_v2.harness.config import HarnessConfig


@dataclass(frozen=True)
class Skill:
    id: str
    description: str
    categories: tuple[str, ...]
    audiences: tuple[Audience, ...] = tuple(Audience)
    # 为空表示所有角色可用；否则只对这些专项 Agent 开放。
    agents: tuple[str, ...] = ()


SKILLS = (
    Skill("math-investigation", "数学表达式、函数与关系图像、数值核验和反例", ("math", "general")),
    Skill(
        "evidence-research",
        "多步骤知识检索、来源核验、引用与不确定性",
        ("knowledge",),
        tuple(Audience),
        ("knowledge",),
    ),
    Skill(
        "learning-coach",
        "以问题引导学生，按证据诊断与分层练习",
        ("analytics", "score"),
        tuple(Audience),
        ("analytics", "student", "parent"),
    ),
    Skill(
        "lesson-design",
        "按学科、年级和目标设计课程，生成可核验课堂任务",
        ("teaching", "catalog"),
        (Audience.STAFF,),
        ("operations", "timetable", "learning_plan"),
    ),
    Skill(
        "school-data-analysis",
        "按授权范围分析考试和成绩，区分空数据与统计结论",
        ("analytics", "score", "exam"),
        (Audience.STAFF,),
        ("analytics",),
    ),
    Skill(
        "class-analysis",
        "班级学情分析：确认校区、取最近考试、汇总指标与缺口",
        ("analytics", "score"),
        (Audience.STAFF,),
        ("analytics",),
    ),
    Skill(
        "wrong-question-diagnosis",
        "错题诊断：范围确认、授权查询、复练证据与分页口径",
        ("analytics",),
        (Audience.STAFF,),
        ("wrong_question",),
    ),
    Skill(
        "learning-plan-design",
        "学习计划：要素确认、重复检查、依据查询与待确认草案",
        ("learning-plan",),
        (Audience.STAFF,),
        ("learning_plan",),
    ),
    Skill(
        "score-entry-workflow",
        "成绩录入：考试解析、学生核对、异常标注与批量草案",
        ("score", "exam"),
        (Audience.STAFF,),
        ("score_entry",),
    ),
    Skill(
        "exam-arrangement",
        "考试与考场：概览、指定考试查询与未安排说明",
        ("exam", "exam-room"),
        (Audience.STAFF,),
        ("exam_arrangement",),
    ),
    Skill(
        "timetable-query",
        "课表与任课：本人任课关系、课时汇总与档案缺失说明",
        ("my-teaching", "teaching"),
        (Audience.STAFF,),
        ("timetable",),
    ),
    Skill(
        "question-bank-import",
        "题库录题：题库与知识点核对、题目整理、批量待确认草案与分批说明",
        ("question",),
        (Audience.STAFF,),
        ("question_bank",),
    ),
    Skill(
        "paper-generation",
        "智能组卷：考试与满分确认、蓝图整理、自动选题、缺口提示与待确认草案",
        ("exam", "question"),
        (Audience.STAFF,),
        ("paper_generation",),
    ),
    Skill(
        "teaching-plan-to-blueprint",
        "教学计划转蓝图：提取章节与已教范围、匹配真实知识点、生成可编辑题型分组",
        ("exam", "question", "teaching"),
        (Audience.STAFF,),
        ("paper_generation",),
    ),
    Skill(
        "paper-grading",
        "试卷自动批改：扫描任务核对、后台任务启动、状态查询与教师复核边界",
        ("grading", "exam", "score"),
        (Audience.STAFF,),
        ("grading",),
    ),
    Skill(
        "homework-grading",
        "作业 AI 预批改：作业与提交核对、评分建议、风险提示与待确认评分草案",
        ("grading",),
        (Audience.STAFF,),
        ("grading",),
    ),
)


def available_skills(
    identity: Identity,
    agent_code: str | None = None,
    *,
    all_roles: bool = False,
    config: "HarnessConfig | None" = None,
) -> list[Skill]:
    """按身份与当前角色过滤技能；all_roles 仅用于能力展示，不参与执行。"""
    result: list[Skill] = []
    for skill in SKILLS:
        override = config.skills.get(skill.id) if config else None
        if override is not None and not override.enabled:
            continue
        agents = (
            tuple(override.agents)
            if override is not None and override.agents is not None
            else skill.agents
        )
        if identity.audience not in skill.audiences:
            continue
        if all_roles or not agents or (agent_code is not None and agent_code in agents):
            result.append(skill)
    return result


def skill_tool(
    identity: Identity,
    agent_code: str | None = None,
    *,
    config: "HarnessConfig | None" = None,
) -> StructuredTool:
    allowed = {
        s.id: s for s in available_skills(identity, agent_code, config=config)
    }

    async def load(skillId: str) -> str:
        if skillId not in allowed:
            raise ValueError("当前身份或角色没有该技能")
        try:
            text = (Path(__file__).parent / "skills" / f"{skillId}.md").read_text()
        except OSError:
            return json.dumps(
                {
                    "success": False,
                    "errorType": "TOOL_UNAVAILABLE",
                    "retryable": False,
                    "error": "技能指引暂不可用",
                    "hint": "不要重复加载，直接按现有工具和系统规则继续。",
                },
                ensure_ascii=False,
            )
        return json.dumps(
            {
                "skillId": skillId,
                "instructions": text,
                "scope": "workflow guidance only; existing tool permissions still apply",
            },
            ensure_ascii=False,
        )

    return StructuredTool.from_function(
        coroutine=load,
        name="education_load_skill",
        description="按需加载当前角色的工作流指引。技能不会授予任何新权限，也不会执行脚本。",
        args_schema={
            "type": "object",
            "properties": {"skillId": {"type": "string", "enum": list(allowed)}},
            "required": ["skillId"],
            "additionalProperties": False,
        },
        metadata={"risk": "READ", "category": "skills"},
    )


def skill_summary(
    identity: Identity,
    agent_code: str | None = None,
    *,
    config: "HarnessConfig | None" = None,
) -> str:
    return "\n".join(
        f"- {s.id}: {s.description}"
        for s in available_skills(identity, agent_code, config=config)
    )
