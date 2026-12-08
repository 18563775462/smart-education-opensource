"""跨进程共享的流式额度与模型熔断。

未配置文件时，准入和模型路由仍使用各自的进程内计数。
配置绝对路径后，多个进程通过文件锁共用同一份额度。
"""

import asyncio
import fcntl
import json
import os
import tempfile
import time
from contextlib import contextmanager
from pathlib import Path
from typing import BinaryIO


class FileSharedQuota:
    def __init__(self, path: str) -> None:
        file_path = Path(path)
        if not file_path.is_absolute():
            raise ValueError("共享配额文件必须使用绝对路径")
        self.path = file_path
        self._state_lock = file_path.with_name(f"{file_path.name}.lock")
        self._slot_dir = file_path.with_name(f"{file_path.name}.slots")

    def active_count(self) -> int:
        if not self._slot_dir.exists():
            return 0
        active = 0
        with self._locked_state():
            for path in self._slot_dir.glob("*.slot"):
                with path.open("rb") as handle:
                    try:
                        fcntl.flock(handle, fcntl.LOCK_EX | fcntl.LOCK_NB)
                    except BlockingIOError:
                        active += 1
        return active

    async def acquire_stream(
        self, key: str, max_concurrent: int, requests_per_minute: int,
    ) -> tuple[BinaryIO | None, str | None]:
        task = asyncio.create_task(
            asyncio.to_thread(self._acquire_stream, key, max_concurrent, requests_per_minute)
        )
        try:
            return await asyncio.shield(task)
        except asyncio.CancelledError:
            # A thread may still acquire a slot after its caller is cancelled.
            task.add_done_callback(_close_abandoned_slot)
            raise

    def _acquire_stream(
        self, key: str, max_concurrent: int, requests_per_minute: int,
    ) -> tuple[BinaryIO | None, str | None]:
        def mutate(data: dict, now: float) -> bool:
            _prune(data, now)
            stamps = [item for item in data["buckets"].get(key, []) if item > now - 60]
            if len(stamps) >= requests_per_minute:
                data["buckets"][key] = stamps
                return False
            stamps.append(now)
            data["buckets"][key] = stamps
            return True

        with self._locked_state():
            slot = self._lock_slot(max_concurrent)
            if slot is None:
                return None, "concurrent"
            try:
                if self._update_locked(mutate):
                    return slot, None
            except BaseException:
                slot.close()
                raise
            slot.close()
            return None, "rate"

    def _lock_slot(self, limit: int) -> BinaryIO | None:
        self._slot_dir.mkdir(parents=True, exist_ok=True)
        for index in range(limit):
            handle = (self._slot_dir / f"{index}.slot").open("a+b")
            try:
                fcntl.flock(handle, fcntl.LOCK_EX | fcntl.LOCK_NB)
            except BlockingIOError:
                handle.close()
            except BaseException:
                handle.close()
                raise
            else:
                # The kernel also releases the lock if this worker exits abruptly.
                return handle
        return None

    async def take_provider_slot(self, name: str, requests_per_minute: int) -> bool:
        def mutate(data: dict, now: float) -> bool:
            provider = _provider(data, name)
            provider["times"] = [item for item in provider["times"] if item > now - 60]
            if len(provider["times"]) >= requests_per_minute:
                return False
            provider["times"].append(now)
            return True

        return await asyncio.to_thread(self._update, mutate)

    async def provider_blocked(self, name: str) -> bool:
        def mutate(data: dict, now: float) -> bool:
            provider = _provider(data, name)
            return float(provider.get("open_until") or 0) > now

        return await asyncio.to_thread(self._update, mutate)

    async def note_provider_failure(
        self, name: str, failure_threshold: int, cooldown_seconds: float,
    ) -> dict:
        def mutate(data: dict, now: float) -> dict:
            provider = _provider(data, name)
            provider["failures"] = int(provider.get("failures") or 0) + 1
            if provider["failures"] >= failure_threshold:
                provider["open_until"] = now + cooldown_seconds
            return {"failures": provider["failures"], "open_until": provider["open_until"]}

        return await asyncio.to_thread(self._update, mutate)

    async def note_provider_success(self, name: str) -> None:
        def mutate(data: dict, now: float) -> None:
            del now
            provider = _provider(data, name)
            provider["failures"] = 0
            provider["open_until"] = 0

        await asyncio.to_thread(self._update, mutate)

    def _update(self, mutate):
        with self._locked_state():
            return self._update_locked(mutate)

    @contextmanager
    def _locked_state(self):
        self.path.parent.mkdir(parents=True, exist_ok=True)
        # Lock a separate inode so atomic replacement never invalidates the lock.
        with self._state_lock.open("a+b") as lock:
            fcntl.flock(lock, fcntl.LOCK_EX)
            yield

    def _update_locked(self, mutate):
        try:
            data = json.loads(self.path.read_text(encoding="utf-8") or "{}")
        except (FileNotFoundError, json.JSONDecodeError):
            data = {}
        if not isinstance(data, dict):
            data = {}
        data.pop("active", None)
        data.setdefault("buckets", {})
        data.setdefault("providers", {})
        result = mutate(data, time.time())
        staged = tempfile.NamedTemporaryFile(
            mode="w", encoding="utf-8", dir=self.path.parent, delete=False,
        )
        try:
            with staged:
                json.dump(data, staged, ensure_ascii=False)
                staged.flush()
                os.fsync(staged.fileno())
            os.replace(staged.name, self.path)
        finally:
            Path(staged.name).unlink(missing_ok=True)
        return result


def _close_abandoned_slot(task: asyncio.Task) -> None:
    if not task.cancelled() and task.exception() is None:
        slot, _ = task.result()
        if slot is not None:
            slot.close()


def _provider(data: dict, name: str) -> dict:
    providers = data["providers"]
    current = providers.get(name)
    if not isinstance(current, dict):
        current = {"failures": 0, "open_until": 0, "times": []}
        providers[name] = current
    current.setdefault("failures", 0)
    current.setdefault("open_until", 0)
    current.setdefault("times", [])
    return current


def _prune(data: dict, now: float) -> None:
    buckets = data["buckets"]
    stale = []
    for key, stamps in list(buckets.items()):
        fresh = [item for item in stamps if isinstance(item, (int, float)) and item > now - 60]
        if fresh:
            buckets[key] = fresh
        else:
            stale.append(key)
    for key in stale:
        buckets.pop(key, None)
