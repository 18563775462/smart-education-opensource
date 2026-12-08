"""Short-lived SSE history shared by Agent instances using the checkpoint database."""

import asyncio
import logging
from collections.abc import AsyncIterator, Awaitable, Callable

from psycopg import Error
from psycopg.types.json import Jsonb
from psycopg_pool import AsyncConnectionPool

from education_agent_v2.stream_replay import (
    STOP_REQUEST_TTL,
    ReplayCursorError,
    ReplayEvent,
    ReplayProducerLost,
    StreamStopRequests,
)

logger = logging.getLogger(__name__)
_PRODUCER_LEASE_SECONDS = 35
_READER_LEASE_SECONDS = 15
_POLL_SECONDS = 0.25
_SCHEMA_LOCK = 1464981276
_RECOVERABLE_STREAM = """
    SELECT stream.last_seq, stream.stream_key, stream.resume_context FROM education_agent_stream stream
    WHERE stream.stream_key = %s AND NOT stream.finished
      AND stream.producer_until <= now() AND stream.expires_at > now()
      AND stream.stop_key IS NOT NULL
      AND NOT EXISTS (
          SELECT 1 FROM education_agent_stream_stop stop
          WHERE stop.stop_key = stream.stop_key AND stop.expires_at > now()
      )
      AND NOT EXISTS (
          SELECT 1 FROM education_agent_stream_event event
          WHERE event.stream_key = stream.stream_key AND starts_with(event.payload, 'event: error' || chr(10))
      )
"""


class PostgresStreamJournal:
    def __init__(self, pool: AsyncConnectionPool) -> None:
        self.pool = pool

    async def setup(self, setup_checkpoints: Callable[[], Awaitable[None]] | None = None) -> None:
        async with self.pool.connection() as conn:
            while True:
                result = await conn.execute("SELECT pg_try_advisory_lock(%s)", (_SCHEMA_LOCK,))
                if (await result.fetchone())[0]:
                    break
                # An idle or waiting transaction can block the saver's concurrent index migration.
                await asyncio.sleep(0.1)
            try:
                if setup_checkpoints is not None:
                    await setup_checkpoints()
                async with conn.transaction():
                    await conn.execute("""
                        CREATE TABLE IF NOT EXISTS education_agent_stream (
                            stream_key text PRIMARY KEY,
                            last_seq bigint NOT NULL DEFAULT 0,
                            finished boolean NOT NULL DEFAULT false,
                            producer_until timestamptz NOT NULL,
                            reader_until timestamptz,
                            expires_at timestamptz NOT NULL
                        )
                        """)
                    await conn.execute("""
                        ALTER TABLE education_agent_stream
                            ADD COLUMN IF NOT EXISTS stop_key text,
                            ADD COLUMN IF NOT EXISTS producer_epoch integer NOT NULL DEFAULT 0,
                            ADD COLUMN IF NOT EXISTS model_calls integer NOT NULL DEFAULT 0,
                            ADD COLUMN IF NOT EXISTS model_call_limit integer,
                            ADD COLUMN IF NOT EXISTS producer_pid integer,
                            ADD COLUMN IF NOT EXISTS producer_started_at timestamptz,
                            ADD COLUMN IF NOT EXISTS resume_context jsonb
                        """)
                    await conn.execute("""
                        CREATE INDEX IF NOT EXISTS education_agent_stream_expiry_idx
                            ON education_agent_stream(expires_at)
                        """)
                    await conn.execute("""
                        CREATE TABLE IF NOT EXISTS education_agent_stream_event (
                            stream_key text NOT NULL
                                REFERENCES education_agent_stream ON DELETE CASCADE,
                            seq bigint NOT NULL,
                            payload text NOT NULL,
                            PRIMARY KEY (stream_key, seq)
                        )
                        """)
                    await conn.execute("""
                        CREATE TABLE IF NOT EXISTS education_agent_stream_stop (
                            stop_key text PRIMARY KEY,
                            owner_namespace text NOT NULL,
                            expires_at timestamptz NOT NULL
                        )
                        """)
                    await conn.execute("""
                        CREATE TABLE IF NOT EXISTS education_agent_stream_step (
                            stream_key text NOT NULL REFERENCES education_agent_stream ON DELETE CASCADE,
                            step_key text NOT NULL,
                            payload jsonb NOT NULL,
                            PRIMARY KEY (stream_key, step_key)
                        )
                        """)
                    await conn.execute("""
                        CREATE INDEX IF NOT EXISTS education_agent_stream_stop_owner_idx
                            ON education_agent_stream_stop(owner_namespace, expires_at)
                        """)
                    await conn.execute("""
                        CREATE INDEX IF NOT EXISTS education_agent_stream_stop_expiry_idx
                            ON education_agent_stream_stop(expires_at)
                        """)
            finally:
                await conn.execute("SELECT pg_advisory_unlock(%s)", (_SCHEMA_LOCK,))

    async def _execute(self, sql: str, args: tuple = ()) -> list[tuple]:
        async with self.pool.connection() as conn:
            cursor = await conn.execute(sql, args)
            return await cursor.fetchall() if cursor.description is not None else []

    async def create(self, key: str, ttl: float, *, stop_key: str | None = None) -> None:
        await self._execute("""
            INSERT INTO education_agent_stream(stream_key, producer_until, expires_at, stop_key)
            VALUES (%s, now() + %s * interval '1 second', now() + %s * interval '1 second', %s)
            """, (key, _PRODUCER_LEASE_SECONDS, _PRODUCER_LEASE_SECONDS + ttl, stop_key or ""))

    async def can_recover_result(self, key: str) -> bool:
        return bool(await self._execute(_RECOVERABLE_STREAM, (key,)))

    async def register_resumable_turn(self, key: str, backend_pid: int, context: dict) -> bool:
        rows = await self._execute("""
            UPDATE education_agent_stream stream SET producer_pid = backend.pid,
                producer_started_at = backend.backend_start, resume_context = %s
            FROM pg_stat_activity backend
            WHERE backend.pid = %s AND backend.backend_start IS NOT NULL
                AND stream.stream_key = %s AND stream.producer_epoch = 0 AND stream.producer_until > now()
                AND NOT stream.finished AND stream.resume_context IS NULL
            RETURNING stream.stream_key
            """, (Jsonb(context), backend_pid, key))
        return bool(rows)

    async def resumable_context(self, key: str) -> dict | None:
        rows = await self._execute(_RECOVERABLE_STREAM, (key,))
        return rows[0][2] if rows else None

    async def claim_turn(self, key: str, backend_pid: int, ttl: float) -> tuple[int, str] | None:
        rows = await self._execute(f"""
            WITH orphan AS ({_RECOVERABLE_STREAM} FOR UPDATE OF stream)
            UPDATE education_agent_stream stream SET producer_epoch = stream.producer_epoch + 1,
                producer_pid = replacement.pid, producer_started_at = replacement.backend_start,
                producer_until = now() + %s * interval '1 second', expires_at = now() + %s * interval '1 second'
            FROM orphan, pg_stat_activity replacement
            WHERE stream.stream_key = orphan.stream_key AND orphan.resume_context IS NOT NULL
                AND replacement.pid = %s AND replacement.backend_start IS NOT NULL
                AND stream.producer_epoch < 3 AND stream.producer_until <= now()
                AND NOT EXISTS (
                    SELECT 1 FROM pg_stat_activity previous
                    WHERE previous.pid = stream.producer_pid AND previous.backend_start = stream.producer_started_at
                )
                AND NOT EXISTS (
                    SELECT 1 FROM education_agent_stream_event event WHERE event.stream_key = stream.stream_key
                    AND (starts_with(event.payload, 'event: result' || chr(10))
                         OR starts_with(event.payload, 'event: done' || chr(10)))
                )
            RETURNING stream.producer_epoch, stream.stop_key
            """, (key, _PRODUCER_LEASE_SECONDS, _PRODUCER_LEASE_SECONDS + ttl, backend_pid))
        return rows[0] if rows else None

    async def load_step(self, key: str, epoch: int, step: str):
        rows = await self._execute("""
            SELECT receipt.payload FROM education_agent_stream stream
            LEFT JOIN education_agent_stream_step receipt ON receipt.stream_key = stream.stream_key
                AND receipt.step_key = %s
            WHERE stream.stream_key = %s AND stream.producer_epoch = %s AND NOT stream.finished
                AND stream.producer_until > now()
            """, (step, key, epoch))
        if not rows:
            raise ReplayProducerLost
        return rows[0][0]

    async def reserve_model_call(self, key: str, epoch: int, limit: int) -> bool:
        rows = await self._execute("""
            UPDATE education_agent_stream SET model_calls = model_calls + 1,
                model_call_limit = COALESCE(model_call_limit, %s)
            WHERE stream_key = %s AND producer_epoch = %s AND NOT finished
                AND producer_until > now() AND model_calls < COALESCE(model_call_limit, %s)
            RETURNING model_calls
            """, (limit, key, epoch, limit))
        if not rows:
            await self.load_step(key, epoch, "")
            return False
        return True

    async def release_turn(self, key: str, epoch: int) -> None:
        await self._execute("""
            UPDATE education_agent_stream SET producer_until = now(),
                producer_pid = NULL, producer_started_at = NULL
            WHERE stream_key = %s AND producer_epoch = %s AND NOT finished
            """, (key, epoch))

    async def save_step(self, key: str, epoch: int, step: str, payload):
        rows = await self._execute("""
            WITH active AS (
                SELECT stream_key FROM education_agent_stream WHERE stream_key = %s AND producer_epoch = %s
                    AND NOT finished AND producer_until > now() FOR UPDATE
            )
            INSERT INTO education_agent_stream_step(stream_key, step_key, payload)
                SELECT stream_key, %s, %s FROM active
            ON CONFLICT (stream_key, step_key) DO UPDATE SET payload = education_agent_stream_step.payload
            RETURNING payload
            """, (key, epoch, step, Jsonb(payload)))
        if not rows:
            raise ReplayProducerLost
        return rows[0][0]

    async def publish_recovered_result(
        self, key: str, result: str, done: str, limit: int, ttl: float, *, epoch: int | None = None,
    ) -> bool:
        async with self.pool.connection() as conn, conn.transaction():
            if epoch is None:
                cursor = await conn.execute(_RECOVERABLE_STREAM + " FOR UPDATE OF stream", (key,))
            else:
                cursor = await conn.execute("""
                    SELECT last_seq FROM education_agent_stream
                    WHERE stream_key = %s AND producer_epoch = %s AND NOT finished AND producer_until > now()
                    FOR UPDATE
                    """, (key, epoch))
            row = await cursor.fetchone()
            if row is None:
                return False
            cursor = await conn.execute("""
                SELECT COALESCE(bool_or(starts_with(payload, 'event: result' || chr(10))), false),
                       COALESCE(bool_or(starts_with(payload, 'event: done' || chr(10))), false)
                FROM education_agent_stream_event WHERE stream_key = %s
                """, (key,))
            has_result, has_done = await cursor.fetchone()
            last_seq = row[0]
            for frame, already_written in ((result, has_result or has_done), (done, has_done)):
                if not already_written:
                    last_seq += 1
                    await conn.execute("""
                        INSERT INTO education_agent_stream_event(stream_key, seq, payload) VALUES (%s, %s, %s)
                        """, (key, last_seq, frame))
            await conn.execute("""
                UPDATE education_agent_stream SET last_seq = %s, finished = true,
                    expires_at = now() + %s * interval '1 second' WHERE stream_key = %s
                """, (last_seq, ttl, key))
            await conn.execute("""
                DELETE FROM education_agent_stream_event WHERE stream_key = %s AND seq <= %s
                """, (key, last_seq - limit))
            return True

    async def request_stop(self, key: str, max_pending: int) -> bool:
        owner = key.partition(":")[0]
        async with self.pool.connection() as conn, conn.transaction():
            await conn.execute(
                "SELECT pg_advisory_xact_lock(hashtextextended(%s, 0))",
                (f"education-stream-stop:{owner}",),
            )
            cursor = await conn.execute("""
                INSERT INTO education_agent_stream_stop(stop_key, owner_namespace, expires_at)
                SELECT %s, %s, now() + %s * interval '1 second'
                WHERE EXISTS (
                    SELECT 1 FROM education_agent_stream_stop WHERE stop_key = %s
                ) OR (
                    SELECT count(*) FROM education_agent_stream_stop
                    WHERE owner_namespace = %s AND expires_at > now()
                ) < %s
                ON CONFLICT (stop_key) DO UPDATE SET expires_at = excluded.expires_at
                RETURNING stop_key
                """, (key, owner, STOP_REQUEST_TTL, key, owner, max_pending))
            return await cursor.fetchone() is not None

    async def requested_stops(self, keys: list[str]) -> set[str]:
        rows = await self._execute("""
            SELECT stop_key FROM education_agent_stream_stop
            WHERE stop_key = ANY(%s) AND expires_at > now()
            """, (keys,))
        return {row[0] for row in rows}

    async def watch_stop_requests(self, stops: StreamStopRequests) -> None:
        while True:
            await asyncio.sleep(0.5)
            keys = list(stops.active)
            if not keys:
                continue
            try:
                for key in await self.requested_stops(keys):
                    # The request may finish during the query.
                    if key in stops.active:
                        stops.request(key)
            except Error as exc:
                logger.warning("SSE stop request check failed: %s", type(exc).__name__)
                await asyncio.sleep(2)

    async def append(self, key: str, payload: str, max_events: int, ttl: float, *, epoch: int = 0) -> None:
        written = await self._execute("""
            WITH advanced AS (
                UPDATE education_agent_stream
                SET last_seq = last_seq + 1,
                    producer_until = now() + %s * interval '1 second',
                    expires_at = now() + %s * interval '1 second'
                WHERE stream_key = %s AND producer_epoch = %s AND NOT finished AND producer_until > now()
                RETURNING stream_key, last_seq
            ), written AS (
                INSERT INTO education_agent_stream_event(stream_key, seq, payload)
                SELECT stream_key, last_seq, %s FROM advanced
                RETURNING seq
            ), trimmed AS (
                DELETE FROM education_agent_stream_event
                WHERE stream_key = %s AND seq <= (SELECT seq FROM written) - %s
            )
            SELECT seq FROM written
            """, (_PRODUCER_LEASE_SECONDS, _PRODUCER_LEASE_SECONDS + ttl, key, epoch,
                  payload, key, max_events))
        if not written:
            raise ReplayProducerLost

    async def keep_alive(self, key: str, ttl: float, *, epoch: int = 0) -> None:
        while True:
            await asyncio.sleep(_PRODUCER_LEASE_SECONDS / 3)
            try:
                await self._execute("""
                    UPDATE education_agent_stream
                    SET producer_until = now() + %s * interval '1 second',
                        expires_at = now() + %s * interval '1 second'
                    WHERE stream_key = %s AND producer_epoch = %s AND NOT finished AND producer_until > now()
                    """, (_PRODUCER_LEASE_SECONDS, _PRODUCER_LEASE_SECONDS + ttl, key, epoch))
            except Error as exc:
                logger.warning("SSE producer lease renewal failed: %s", type(exc).__name__)

    async def finish(self, key: str, ttl: float, *, epoch: int = 0) -> None:
        await self._execute("""
            UPDATE education_agent_stream
            SET finished = true, expires_at = now() + %s * interval '1 second'
            WHERE stream_key = %s AND producer_epoch = %s AND producer_until > now()
            """, (ttl, key, epoch))

    async def has_reader(self, key: str) -> bool:
        return bool(await self._execute("""
            SELECT 1 FROM education_agent_stream WHERE stream_key = %s AND reader_until > now()
            """, (key,)))

    async def _renew_reader(self, key: str) -> None:
        await self._execute("""
            UPDATE education_agent_stream SET reader_until = now() + %s * interval '1 second'
            WHERE stream_key = %s AND NOT finished AND producer_until > now()
            """, (_READER_LEASE_SECONDS, key))

    async def read(self, key: str, after: int) -> tuple[list[ReplayEvent], bool, bool] | None:
        rows = await self._execute("""
            SELECT stream.last_seq, stream.finished, stream.producer_until <= now(),
                   event.seq, event.payload
            FROM education_agent_stream stream
            LEFT JOIN LATERAL (
                SELECT seq, payload FROM education_agent_stream_event
                WHERE stream_key = stream.stream_key AND seq > %s ORDER BY seq LIMIT 100
            ) event ON true
            WHERE stream.stream_key = %s AND stream.expires_at > now()
            ORDER BY event.seq
            """, (after, key))
        if not rows:
            return None
        last, finished, lost, first, _ = rows[0]
        if after > last or (first is not None and first != after + 1):
            raise ReplayCursorError
        events = [
            ReplayEvent(seq, f"{payload}id: {seq}\n\n") for _, _, _, seq, payload in rows
            if seq is not None
        ]
        return events, finished and (not events or events[-1].seq == last), lost

    async def tail(
        self, key: str, after: int, page: tuple[list[ReplayEvent], bool, bool],
    ) -> AsyncIterator[ReplayEvent]:
        next_renewal = 0.0
        clock = asyncio.get_running_loop().time
        while True:
            events, finished, lost = page
            if not finished and not lost and clock() >= next_renewal:
                await self._renew_reader(key)
                next_renewal = clock() + _READER_LEASE_SECONDS / 3
            for event in events:
                after = event.seq
                yield event
            if finished:
                return
            if lost and len(events) < 100:
                raise ReplayProducerLost
            if not events:
                await asyncio.sleep(_POLL_SECONDS)
            page = await self.read(key, after)
            if page is None:
                raise ReplayCursorError

    async def prune_expired(self) -> None:
        await self._execute("""
            DELETE FROM education_agent_stream WHERE stream_key IN (
                SELECT stream_key FROM education_agent_stream WHERE expires_at <= now()
                ORDER BY expires_at LIMIT 256 FOR UPDATE SKIP LOCKED
            )
            """)
        await self._execute("""
            DELETE FROM education_agent_stream_stop WHERE stop_key IN (
                SELECT stop_key FROM education_agent_stream_stop WHERE expires_at <= now()
                ORDER BY expires_at LIMIT 1024 FOR UPDATE SKIP LOCKED
            )
            """)

    async def sweep(self) -> None:
        while True:
            try:
                await self.prune_expired()
            except Error as exc:
                logger.warning("SSE journal cleanup failed: %s", type(exc).__name__)
            await asyncio.sleep(15)
