"""Expire Agent chat turns and legacy approval follow-ups from the checkpoint store."""

import asyncio
import logging

from psycopg import Error
from psycopg_pool import AsyncConnectionPool

logger = logging.getLogger(__name__)
_RETENTION_LOCK = 1464981277
_TURN_THREAD_PATTERN = r"^[0-9a-f]{24}:chat:[0-9]+:[0-9]+(:approval-followup:[0-9a-f]{32})?$"
_BATCH_SIZE = 128


async def prune_expired_checkpoints(pool: AsyncConnectionPool, retention_days: int) -> None:
    async with pool.connection() as conn, conn.transaction():
        lock = await conn.execute("SELECT pg_try_advisory_xact_lock(%s)", (_RETENTION_LOCK,))
        if not (await lock.fetchone())[0]:
            return
        # Each chat turn has its own thread. Keep the entire thread when any snapshot is
        # recent (including a recovered turn), or its age cannot be determined safely.
        cursor = await conn.execute("""
            SELECT thread_id
            FROM checkpoints
            WHERE thread_id ~ %s
            GROUP BY thread_id
            HAVING bool_and(CASE
                WHEN pg_input_is_valid(checkpoint->>'ts', 'timestamp with time zone')
                THEN (checkpoint->>'ts')::timestamptz < now() - %s * interval '1 day'
                ELSE false
            END)
            ORDER BY thread_id
            LIMIT %s
            """, (_TURN_THREAD_PATTERN, retention_days, _BATCH_SIZE))
        threads = [row[0] for row in await cursor.fetchall()]
        if threads:
            await conn.execute("DELETE FROM checkpoint_writes WHERE thread_id = ANY(%s)", (threads,))
            await conn.execute("DELETE FROM checkpoint_blobs WHERE thread_id = ANY(%s)", (threads,))
            await conn.execute("DELETE FROM checkpoints WHERE thread_id = ANY(%s)", (threads,))


async def sweep_checkpoints(pool: AsyncConnectionPool, retention_days: int) -> None:
    while True:
        try:
            await prune_expired_checkpoints(pool, retention_days)
        except Error as exc:
            logger.warning("Agent checkpoint cleanup failed: %s", type(exc).__name__)
        await asyncio.sleep(60)
