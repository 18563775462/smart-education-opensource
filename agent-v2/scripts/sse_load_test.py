"""Agent V2 SSE 冒烟/并发压测工具。"""

import argparse
import asyncio
import json
import time
import uuid

import httpx


async def one(client: httpx.AsyncClient, url: str, token: str, tenant_id: int) -> tuple[bool, int]:
    request_id = f"load-{uuid.uuid4()}"
    started = time.perf_counter()
    async with client.stream(
        "POST",
        f"{url.rstrip('/')}/api/v2/education-agent/chat-stream",
        headers={"Authorization": f"Bearer {token}", "tenant-id": str(tenant_id)},
        json={"message": "请返回一句简短的测试结果", "requestId": request_id},
        timeout=None,
    ) as response:
        if response.status_code != 200:
            await response.aread()
            return False, int((time.perf_counter() - started) * 1000)
        done = False
        async for line in response.aiter_lines():
            if line.startswith("data:") and '"event":"done"' in line:
                done = True
        return done, int((time.perf_counter() - started) * 1000)


async def main(args: argparse.Namespace) -> None:
    limits = httpx.Limits(
        max_connections=args.concurrency,
        max_keepalive_connections=args.concurrency,
    )
    async with httpx.AsyncClient(limits=limits, trust_env=False) as client:
        semaphore = asyncio.Semaphore(args.concurrency)

        async def run() -> tuple[bool, int]:
            async with semaphore:
                return await one(client, args.url, args.token, args.tenant_id)

        results = await asyncio.gather(*(run() for _ in range(args.requests)))
    success = sum(item[0] for item in results)
    latencies = [item[1] for item in results]
    ordered = sorted(latencies)
    print(json.dumps({
        "requests": len(results),
        "success": success,
        "failed": len(results) - success,
        "minMs": min(latencies, default=0),
        "p95Ms": ordered[max(0, int(len(ordered) * .95) - 1)] if ordered else 0,
        "maxMs": max(latencies, default=0),
    }, ensure_ascii=False))


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--url", required=True)
    parser.add_argument("--token", required=True)
    parser.add_argument("--tenant-id", type=int, required=True)
    parser.add_argument("--concurrency", type=int, default=10)
    parser.add_argument("--requests", type=int, default=50)
    asyncio.run(main(parser.parse_args()))
