"""Persist in-turn decisions and tool receipts under the active SSE producer lease."""

from collections.abc import Awaitable, Callable
from dataclasses import dataclass
from hashlib import sha256
import json

from langchain_core.messages import AIMessage

from education_agent_v2.stream_journal import PostgresStreamJournal

TURN_WORKFLOW_VERSION = 1
MODEL_BUDGET_NOTICE = "本轮已达到模型调用上限，可缩小查询范围后重试。"


class ModelBudgetExhausted(RuntimeError):
    pass


@dataclass(slots=True)
class ModelCallBudget:
    remaining: int

    def reserve(self) -> None:
        if self.remaining <= 0:
            raise ModelBudgetExhausted
        self.remaining -= 1


@dataclass(frozen=True, slots=True)
class TurnWork:
    journal: PostgresStreamJournal
    key: str
    epoch: int = 0

    async def load_step(self, step: str):
        return await self.journal.load_step(self.key, self.epoch, step)

    async def save_step(self, step: str, payload):
        return await self.journal.save_step(self.key, self.epoch, step, payload)

    async def reserve_model_call(self, limit: int) -> None:
        if not await self.journal.reserve_model_call(self.key, self.epoch, limit):
            raise ModelBudgetExhausted

    async def decision(self, step: str, run: Callable[[], Awaitable[AIMessage]]) -> AIMessage:
        saved = await self.load_step(step)
        if saved is None:
            answer = await run()
            saved = await self.save_step(
                step, answer.model_dump(
                    mode="json",
                    include={"content", "tool_calls", "invalid_tool_calls", "id", "additional_kwargs", "usage_metadata"},
                ),
            )
        return AIMessage.model_validate(saved)

    async def tool(self, signature: str, run: Callable[[], Awaitable[str]]) -> str:
        step = "tool:" + sha256(signature.encode()).hexdigest()
        saved = await self.load_step(step)
        if saved is not None:
            return saved
        result = await run()
        try:
            payload = json.loads(result)
        except (TypeError, ValueError):
            return result
        # A missing upstream acknowledgement is inconclusive. A recovered call
        # uses the exact same proposal fingerprint and can obtain the Java receipt.
        if isinstance(payload, dict) and payload.get("errorType") not in {"INTERNAL_ERROR", "UPSTREAM_UNAVAILABLE"}:
            return await self.save_step(step, result)
        return result

    async def require_lease(self) -> None:
        await self.load_step("")
