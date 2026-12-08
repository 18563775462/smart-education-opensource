import asyncio

import pytest

from education_agent_v2.api import _with_heartbeat


@pytest.mark.asyncio
async def test_slow_stream_survives_multiple_heartbeats():
    async def source():
        await asyncio.sleep(0.05)
        yield ("updates", {"answer": "ok"})
        await asyncio.sleep(0.03)
        yield ("messages", "end")

    events = [event async for event in _with_heartbeat(source(), 0.01)]
    assert sum(event[0] == "__heartbeat__" for event in events) >= 3
    assert [event for event in events if event[0] != "__heartbeat__"] == [
        ("updates", {"answer": "ok"}),
        ("messages", "end"),
    ]


@pytest.mark.asyncio
async def test_closing_stream_cancels_pending_read():
    closed = asyncio.Event()

    async def source():
        try:
            await asyncio.sleep(60)
            yield ("updates", {})
        finally:
            closed.set()

    stream = _with_heartbeat(source(), 0.01)
    assert (await anext(stream))[0] == "__heartbeat__"
    await stream.aclose()
    assert closed.is_set()
