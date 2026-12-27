#!/usr/bin/env python3
"""Lightweight zero-dependency HTTP load tester for FinFlow-Core.

Usage:
    python3 scripts/load_test.py --url http://localhost:8080/api/health --requests 500 --concurrency 25
"""

from __future__ import annotations

import argparse
import concurrent.futures
import json
import math
import statistics
import time
import urllib.error
import urllib.request
from collections import Counter


def percentile(sorted_vals: list[float], pct: float) -> float:
    if not sorted_vals:
        return 0.0
    idx = max(0, min(len(sorted_vals) - 1, math.ceil((pct / 100.0) * len(sorted_vals)) - 1))
    return sorted_vals[idx]


def send_request(url: str, method: str, payload: bytes | None, timeout: float) -> tuple[int, float]:
    headers = {"Content-Type": "application/json"} if payload is not None else {}
    req = urllib.request.Request(url, data=payload, headers=headers, method=method)
    start = time.perf_counter()
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            resp.read()
            status = resp.status
    except urllib.error.HTTPError as err:
        err.read()
        status = err.code
    except Exception:
        status = 0
    elapsed_ms = (time.perf_counter() - start) * 1000.0
    return status, elapsed_ms


def run_benchmark(
    url: str,
    total_requests: int,
    concurrency: int,
    method: str = "GET",
    payload: bytes | None = None,
    timeout: float = 10.0,
) -> dict[str, object]:
    latencies: list[float] = []
    statuses: Counter[int] = Counter()

    wall_start = time.perf_counter()
    with concurrent.futures.ThreadPoolExecutor(max_workers=concurrency) as pool:
        futures = [
            pool.submit(send_request, url, method, payload, timeout)
            for _ in range(total_requests)
        ]
        for fut in concurrent.futures.as_completed(futures):
            status, elapsed_ms = fut.result()
            statuses[status] += 1
            latencies.append(elapsed_ms)
    wall_secs = time.perf_counter() - wall_start

    latencies.sort()
    errors = sum(count for code, count in statuses.items() if code == 0 or code >= 400)
    return {
        "url": url,
        "method": method,
        "requests": total_requests,
        "concurrency": concurrency,
        "duration_s": round(wall_secs, 3),
        "rps": round(total_requests / wall_secs, 1) if wall_secs > 0 else 0.0,
        "error_rate_pct": round((errors / total_requests) * 100.0, 2) if total_requests else 0.0,
        "min_ms": round(latencies[0], 2) if latencies else 0.0,
        "p50_ms": round(percentile(latencies, 50), 2),
        "p95_ms": round(percentile(latencies, 95), 2),
        "p99_ms": round(percentile(latencies, 99), 2),
        "max_ms": round(latencies[-1], 2) if latencies else 0.0,
        "mean_ms": round(statistics.fmean(latencies), 2) if latencies else 0.0,
        "statuses": dict(sorted(statuses.items())),
    }


def main() -> None:
    parser = argparse.ArgumentParser(description="FinFlow-Core HTTP load test")
    parser.add_argument("--url", default="http://localhost:8080/api/health")
    parser.add_argument("--requests", "-n", type=int, default=500)
    parser.add_argument("--concurrency", "-c", type=int, default=25)
    parser.add_argument("--method", "-X", default="GET")
    parser.add_argument("--body", help="Optional JSON request body string")
    parser.add_argument("--timeout", type=float, default=10.0)
    parser.add_argument("--json", action="store_true", help="Print JSON output")
    args = parser.parse_args()

    payload = args.body.encode("utf-8") if args.body is not None else None
    result = run_benchmark(args.url, args.requests, args.concurrency, args.method, payload, args.timeout)

    if args.json:
        print(json.dumps(result, indent=2))
        return

    print(f"Target:      {result['method']} {result['url']}")
    print(f"Requests:    {result['requests']} (concurrency={result['concurrency']})")
    print(f"Duration:    {result['duration_s']} s")
    print(f"Throughput:  {result['rps']} req/s")
    print(f"Error rate:  {result['error_rate_pct']}%")
    print(
        f"Latency ms:  min={result['min_ms']}  p50={result['p50_ms']}  "
        f"p95={result['p95_ms']}  p99={result['p99_ms']}  max={result['max_ms']}  mean={result['mean_ms']}"
    )
    print(f"Statuses:    {result['statuses']}")


if __name__ == "__main__":
    main()
