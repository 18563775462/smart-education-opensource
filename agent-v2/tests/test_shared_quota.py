"""跨进程共享额度与模型熔断的回归测试。"""

import asyncio
import os
import sys
from pathlib import Path

import pytest

from education_agent_v2.observability import AdmissionRejected, StreamAdmission
from education_agent_v2.shared_quota import FileSharedQuota


def test_shared_quota_rejects_relative_path() -> None:
    with pytest.raises(ValueError, match="绝对路径"):
        FileSharedQuota("relative/quota.json")


@pytest.mark.asyncio
async def test_shared_quota_is_enforced_across_admission_instances(tmp_path) -> None:
    """两个进程实例必须共用同一份额度，而不是各自计数。"""
    path = tmp_path / "quota.json"
    first = StreamAdmission(
        max_concurrent=2, requests_per_minute=1, store=FileSharedQuota(str(path))
    )
    second = StreamAdmission(
        max_concurrent=2, requests_per_minute=1, store=FileSharedQuota(str(path))
    )

    lease = await first.acquire("same-user")
    with pytest.raises(AdmissionRejected, match="频率"):
        await second.acquire("same-user")

    await first.release(lease)
    assert second.active == 0


@pytest.mark.asyncio
async def test_shared_quota_enforces_global_concurrency(tmp_path) -> None:
    path = tmp_path / "quota.json"
    first = StreamAdmission(
        max_concurrent=1, requests_per_minute=100, store=FileSharedQuota(str(path))
    )
    second = StreamAdmission(
        max_concurrent=1, requests_per_minute=100, store=FileSharedQuota(str(path))
    )

    lease = await first.acquire("user-a")
    with pytest.raises(AdmissionRejected, match="并发"):
        await second.acquire("user-b")
    await first.release(lease)
    other = await second.acquire("user-b")
    await first.release(lease)
    assert second.active == 1
    await second.release(other)


@pytest.mark.asyncio
async def test_shared_slot_is_recovered_after_worker_is_killed(tmp_path):
    path = tmp_path / "quota.json"
    source_dir = Path(__file__).resolve().parents[1] / "src"
    worker_code = """
import asyncio
import sys
from education_agent_v2.shared_quota import FileSharedQuota

async def main():
    slot, reason = await FileSharedQuota(sys.argv[1]).acquire_stream("worker", 1, 1)
    assert slot is not None and reason is None
    print("ready", flush=True)
    await asyncio.Event().wait()

asyncio.run(main())
"""
    worker = await asyncio.create_subprocess_exec(
        sys.executable, "-c", worker_code, str(path),
        env={**os.environ, "PYTHONPATH": str(source_dir)}, stdout=asyncio.subprocess.PIPE,
    )
    admission = StreamAdmission(max_concurrent=1, requests_per_minute=1, store=FileSharedQuota(
        str(path)
    ))
    try:
        assert await asyncio.wait_for(worker.stdout.readline(), 10) == b"ready\n"
        with pytest.raises(AdmissionRejected, match="并发"):
            await admission.acquire("replacement")
    finally:
        if worker.returncode is None:
            worker.kill()
        await worker.wait()
    assert admission.active == 0
    with pytest.raises(AdmissionRejected, match="频率"):
        await admission.acquire("worker")
    replacement = await admission.acquire("replacement")
    await admission.release(replacement)


@pytest.mark.asyncio
async def test_provider_circuit_is_shared_and_resets_on_success(tmp_path) -> None:
    path = tmp_path / "quota.json"
    quota = FileSharedQuota(str(path))

    opened = await quota.note_provider_failure("primary", 1, 30)
    assert opened["failures"] == 1
    assert await FileSharedQuota(str(path)).provider_blocked("primary") is True

    await FileSharedQuota(str(path)).note_provider_success("primary")
    assert await FileSharedQuota(str(path)).provider_blocked("primary") is False


@pytest.mark.asyncio
async def test_provider_rate_slot_is_shared(tmp_path) -> None:
    path = tmp_path / "quota.json"
    assert await FileSharedQuota(str(path)).take_provider_slot("primary", 1) is True
    assert await FileSharedQuota(str(path)).take_provider_slot("primary", 1) is False


@pytest.mark.asyncio
async def test_corrupted_quota_file_does_not_crash_admission(tmp_path) -> None:
    """配额文件被截断或写坏时按空额处理，而不是让整个服务起不来。"""
    path = tmp_path / "quota.json"
    path.write_text("{not-json", encoding="utf-8")
    quota = FileSharedQuota(str(path))
    slot, reason = await quota.acquire_stream("teacher", 1, 1)
    assert slot is not None and reason is None
    slot.close()
    assert quota.active_count() == 0
