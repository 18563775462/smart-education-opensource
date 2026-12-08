"""Resume the read-only part of a checkpointed plan after its drafts are committed."""

import asyncio
import json
import logging
from contextlib import asynccontextmanager
from dataclasses import replace
from hashlib import sha256
from typing import TYPE_CHECKING

from psycopg import AsyncConnection

from langchain_core.messages import HumanMessage

from education_agent_v2.agents.tool_policy import tool_categories
from education_agent_v2.domain import DraftContext
from education_agent_v2.graph.orchestrator import (
    PlanStep,
    RequirementAnalysis,
    TaskPlan,
)
from education_agent_v2.security.policy import RequestContext, scoped_thread_id

if TYPE_CHECKING:
    from education_agent_v2.graph.runtime import AgentRuntime

logger = logging.getLogger(__name__)
_MAX_RUNNING_FOLLOWUPS = 4
_EXECUTED = 2
_CANCELLED = 3
_RECOVERY_PAGE_SIZE = 16
_POST_TOOL_NODES = frozenset({"sufficiency_judge", "response_synthesizer"})


class ApprovalContinuations:
    def __init__(self, runtime: "AgentRuntime") -> None:
        self.runtime = runtime
        self.tasks: dict[str, asyncio.Task] = {}

    async def recover(
        self, context: RequestContext, conversation_id: int, after_message_id: int,
    ) -> dict:
        if context.principal_user_id is None:
            raise ValueError("Approval recovery requires the authenticated principal")
        gateway = self.runtime.gateway
        sources = await gateway.recovery_sources(context, conversation_id, after_message_id)
        page = sources[:_RECOVERY_PAGE_SIZE]
        continuations = []
        for message_id in page:
            source = DraftContext(conversationId=conversation_id, messageId=message_id)
            thread = self._source_thread(context, source)
            snapshot = await self.runtime.graph.aget_state({"configurable": {"thread_id": thread}})
            plan = TaskPlan.from_dict(snapshot.values.get("orchestration_plan"))
            if plan is None or (
                not any(step.wait_for_approval for step in plan.steps)
                and not self._is_paper_plan(plan)
            ):
                continue
            _latest, observed_ids = self._observations(snapshot.values)
            actions = await gateway.list_actions(context, conversation_id, message_id=message_id)
            candidate = next((
                item for item in actions
                if item.get("messageId") == message_id and item.get("actionStatus") == _EXECUTED
                and item.get("approvalId")
                and (item["id"] in observed_ids or (snapshot.next and not observed_ids))
            ), None)
            if candidate is None:
                continue
            status = await self.advance(
                context,
                {
                    "status": "CONFIRMED", "approvalId": candidate["approvalId"],
                    "source": {**source.model_dump(by_alias=True), "actionId": candidate["id"]},
                },
                snapshot=snapshot, actions=actions,
            )
            if status and status["status"] not in {"SKIPPED", "WAITING_APPROVAL"}:
                continuations.append({
                    "approvalId": candidate["approvalId"], "sourceMessageId": message_id, **status,
                })
        return {
            "continuations": continuations,
            "nextAfterMessageId": page[-1] if len(sources) > len(page) else None,
        }

    def _source_thread(self, context: RequestContext, source: DraftContext) -> str:
        return scoped_thread_id(
            context, f"chat:{source.conversation_id}:{source.message_id}",
            self.runtime.settings.namespace_secret(),
        )

    @staticmethod
    def _observations(values: dict) -> tuple[dict, set[int]]:
        latest = {item["agent"]: item for item in values.get("orchestration_observations", [])}
        return latest, {
            draft_id for item in latest.values() for draft_id in item.get("draftIds", [])
        }

    @staticmethod
    def _is_paper_plan(plan: TaskPlan | None) -> bool:
        return bool(
            plan and any(step.agent_code == "paper_generation" for step in plan.steps)
        )

    @classmethod
    def _created_exam_id(
        cls, plan: TaskPlan | None, prerequisites: dict,
    ) -> int | None:
        """考试草案执行成功后，用真实 resultId 作为组卷的 examId。"""
        if not cls._is_paper_plan(plan):
            return None
        for action in prerequisites.values():
            if action.get("actionType") != "CREATE_EXAM":
                continue
            result_id = action.get("resultId")
            if type(result_id) is int and result_id > 0:
                return result_id
        return None

    @staticmethod
    def _paper_followup_plan(
        snapshot, exam_id: int, exam_name: str = "",
    ) -> TaskPlan | None:
        values = snapshot.values or {}
        raw_identity = values.get("identity")
        if not raw_identity:
            return None
        question = str(values.get("resolved_question") or "").strip()
        if not question:
            messages = values.get("messages") or []
            question = next(
                (
                    str(message.content)
                    for message in reversed(messages)
                    if isinstance(message, HumanMessage)
                ),
                "生成试卷",
            )
        label = f"考试名称：{exam_name}；" if exam_name else ""
        focus = (
            f"{question}\n已确认创建的考试 {label}examId={exam_id}。"
            "请直接为该考试生成待确认试卷草案，不要再询问考试名称或编号。"
        )
        return TaskPlan(
            analysis=RequirementAnalysis(
                question=question,
                clauses=(question,),
                intents=("write",),
                composite=False,
                write_intent=True,
                analyze_intent=False,
                query_intent=False,
            ),
            steps=(
                PlanStep(
                    step_id="step-1",
                    agent_code="paper_generation",
                    goal="生成待确认试卷草案",
                    focus=focus,
                    tool_categories=tool_categories("paper_generation", question),
                    write_tools=("education_propose_exam_paper_blueprint_generate",),
                    wait_for_approval=False,
                ),
            ),
            agents=("paper_generation",),
            expanded=False,
        )

    async def advance(
        self, context: RequestContext, receipt: dict, *, snapshot=None, actions=None,
    ) -> dict | None:
        if receipt.get("status") != "CONFIRMED" or not receipt.get("source"):
            return None
        if context.principal_user_id is None:
            raise ValueError("Approval continuation requires the authenticated principal")
        source = DraftContext.model_validate(receipt["source"])
        approval_id = receipt["approvalId"]
        gateway = self.runtime.gateway
        previous = await gateway.continuation_result(context, approval_id)
        if previous is not None:
            return {"status": "COMPLETED", **previous}

        source_thread = self._source_thread(context, source)
        if snapshot is None:
            snapshot = await self.runtime.graph.aget_state({
                "configurable": {"thread_id": source_thread},
            })
        plan = TaskPlan.from_dict(snapshot.values.get("orchestration_plan"))
        if plan is None:
            return None
        latest, draft_ids = self._observations(snapshot.values)
        # A committed specialist checkpoint contains the observed draft receipts. With
        # those receipts, the judge can only finalize and the dependent read can proceed
        # even if the source worker exited before the final presentation was saved.
        if snapshot.next and (not draft_ids or not set(snapshot.next) <= _POST_TOOL_NODES):
            return {"status": "WAITING_SOURCE"}
        if receipt["source"].get("actionId") not in draft_ids:
            return None

        if actions is None:
            actions = await gateway.list_actions(
                context, source.conversation_id, message_id=source.message_id,
            )
        prerequisites = {
            item["id"]: item for item in actions
            if item.get("id") in draft_ids and item.get("messageId") == source.message_id
        }
        if prerequisites.keys() != draft_ids or any(
            item.get("actionStatus") == _CANCELLED for item in prerequisites.values()
        ):
            return {"status": "SKIPPED", "message": "前置草案已取消或不存在，后续分析未执行。"}
        if any(item.get("actionStatus") != _EXECUTED for item in prerequisites.values()):
            return {"status": "WAITING_APPROVAL"}

        # 只有“刚确认的就是考试创建草案”才继续组卷；后续再确认试卷草案时
        # 不能重复触发同一轮组卷。
        current_action_id = receipt["source"].get("actionId")
        current_action = prerequisites.get(current_action_id)
        paper_exam_id = (
            self._created_exam_id(
                plan, {current_action_id: current_action},
            )
            if current_action is not None else None
        )
        steps = tuple(step for step in plan.steps if step.wait_for_approval)
        if not steps and paper_exam_id is None:
            return None
        failures = snapshot.values.get("specialist_failures") or {}
        if paper_exam_id is None:
            incomplete_drafts = any(
                item.get("missingResult") == "draft" or item.get("failedDraftTools")
                for item in latest.values()
            )
            failed_writer = any(
                step.write_tools and step.agent_code in failures for step in plan.steps
            )
            if incomplete_drafts or failed_writer:
                return {"status": "SKIPPED", "message": "原任务仍有草案未能生成，后续分析未执行。"}

        if paper_exam_id is not None:
            exam_name = ""
            try:
                preview = json.loads(current_action.get("preview") or "{}")
                exam_name = str(preview.get("name") or preview.get("examName") or "")
            except (TypeError, ValueError):
                exam_name = ""
            followup_plan = self._paper_followup_plan(snapshot, paper_exam_id, exam_name)
            if followup_plan is None:
                return {
                    "status": "SKIPPED",
                    "message": "已确认的考试缺少可继续的信息，试卷未生成。",
                }
            scores_only = False
            # 组卷后续不需要成绩种子轮；examId 已写入计划焦点，交给组卷专项
            # 自己调用考试查询和组卷蓝图工具，避免把成绩读取工具混入组卷。
            exam_ids = []
        else:
            exam_ids = set()
            for action in prerequisites.values():
                if action.get("actionType") != "BATCH_SAVE_SCORE":
                    continue
                try:
                    exam_id = json.loads(action["preview"])["examId"]
                    if type(exam_id) is not int or exam_id <= 0:
                        raise ValueError("Invalid exam ID")
                except (KeyError, TypeError, ValueError):
                    return {"status": "SKIPPED", "message": "已确认草案缺少考试编号，无法自动分析。"}
                exam_ids.add(exam_id)
            source_categories = tuple(
                category for step in plan.steps
                if not step.wait_for_approval and latest.get(step.agent_code, {}).get("draftIds")
                for category in step.tool_categories
            )
            followup_plan = replace(
                plan,
                steps=tuple(
                    replace(
                        step, wait_for_approval=False,
                        tool_categories=tuple(dict.fromkeys((*step.tool_categories, *source_categories))),
                    )
                    for step in steps
                ),
                agents=tuple(step.agent_code for step in steps),
            )
            scores_only = all(
                action.get("actionType") == "BATCH_SAVE_SCORE"
                for action in prerequisites.values()
            )
            exam_ids = sorted(exam_ids)

        key = f"{source_thread}:approval-followup"
        if key not in self.tasks and len(self.tasks) < _MAX_RUNNING_FOLLOWUPS:
            task = asyncio.create_task(
                self._run(key, context, approval_id, source, followup_plan, scores_only, exam_ids)
            )
            self.tasks[key] = task
            task.add_done_callback(lambda _: self.tasks.pop(key, None))
        return {"status": "RUNNING"}

    @asynccontextmanager
    async def _claim(self, key: str):
        dsn = self.runtime.settings.checkpoint_database_url
        if not dsn:
            yield True
            return
        lock_id = int.from_bytes(sha256(key.encode()).digest()[:8], signed=True)
        # A dedicated session holds the lock until it exits, including a worker crash.
        async with await AsyncConnection.connect(dsn, autocommit=True) as conn:
            cursor = await conn.execute("SELECT pg_try_advisory_lock(%s)", (lock_id,))
            yield (await cursor.fetchone())[0]

    async def _run(
        self, key: str, context: RequestContext, approval_id: str, source: DraftContext,
        plan: TaskPlan, scores_only: bool, exam_ids: list[int],
    ) -> None:
        gateway = self.runtime.gateway
        try:
            async with self._claim(key) as acquired:
                if not acquired or await gateway.continuation_result(context, approval_id) is not None:
                    return
                answer = await self.runtime.run_approved_followup(
                    context, source, plan, scores_only, exam_ids,
                )
                await gateway.save_continuation_result(context, approval_id, answer[:100_000])
        except Exception as exc:
            # A repeated poll can retry with a current token; the approval is already committed.
            logger.warning("Approval continuation interrupted: %s", type(exc).__name__)

    async def close(self) -> None:
        tasks = list(self.tasks.values())
        for task in tasks:
            task.cancel()
        await asyncio.gather(*tasks, return_exceptions=True)
