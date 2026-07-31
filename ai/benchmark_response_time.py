"""
端到端响应时间压测脚本
模拟多并发用户依次调用 NER / 证候分类 / 问诊接口，测量完整的 HTTP 链路延迟。
依赖：pip install aiohttp

用法：
  python benchmark_response_time.py --base_url http://localhost:8080 --concurrency 50 --turns 3
"""

import argparse
import asyncio
import json
import time
import sys
import os
from collections import defaultdict

try:
    import aiohttp
except ImportError:
    print("请先安装 aiohttp: pip install aiohttp", file=sys.stderr)
    sys.exit(1)


# ---------- 测试数据 ----------
TEST_SYMPTOMS = ["头痛", "发热", "咳嗽", "失眠", "乏力", "腹痛", "胸闷", "口干", "恶心", "鼻塞"]
TEST_USER_TEXTS = [
    "我头痛两天了，还有点发烧",
    "咳嗽有痰，晚上睡不好",
    "肚子疼，拉肚子",
    "浑身没力气，口干",
    "胸闷气短，心慌",
]


async def call_ner(session, base_url, text, sem):
    async with sem:
        start = time.perf_counter()
        try:
            async with session.post(
                f"{base_url}/api/ai/ner/extract",
                json={"text": text},
                timeout=aiohttp.ClientTimeout(total=30),
            ) as resp:
                await resp.json()
            return (time.perf_counter() - start) * 1000
        except Exception as e:
            return None


async def call_syndrome(session, base_url, symptoms, sem):
    async with sem:
        start = time.perf_counter()
        try:
            async with session.post(
                f"{base_url}/api/ai/syndrome/classify",
                json={"symptoms": symptoms, "topK": 5},
                timeout=aiohttp.ClientTimeout(total=30),
            ) as resp:
                await resp.json()
            return (time.perf_counter() - start) * 1000
        except Exception as e:
            return None


async def call_rag_turn(session, base_url, session_id, user_id, symptoms, sem):
    async with sem:
        start = time.perf_counter()
        try:
            async with session.post(
                f"{base_url}/api/rag/turn",
                json={"sessionId": session_id, "userId": user_id, "symptoms": symptoms, "userText": ""},
                timeout=aiohttp.ClientTimeout(total=60),
            ) as resp:
                await resp.json()
            return (time.perf_counter() - start) * 1000
        except Exception as e:
            return None


async def call_recommend(session, base_url, user_id, sem):
    async with sem:
        start = time.perf_counter()
        try:
            async with session.get(
                f"{base_url}/api/recommend?userId={user_id}&limit=5",
                timeout=aiohttp.ClientTimeout(total=30),
            ) as resp:
                await resp.json()
            return (time.perf_counter() - start) * 1000
        except Exception as e:
            return None


async def benchmark_ner(args):
    print(f"\n{'='*60}")
    print(f"  NER 实体抽取 — 并发数={args.concurrency}  请求数={args.concurrency * len(TEST_USER_TEXTS)}")
    print(f"{'='*60}")
    sem = asyncio.Semaphore(args.concurrency)
    async with aiohttp.ClientSession() as session:
        tasks = []
        for i in range(args.concurrency):
            text = TEST_USER_TEXTS[i % len(TEST_USER_TEXTS)]
            tasks.append(call_ner(session, args.base_url, text, sem))
        results = await asyncio.gather(*tasks)
    latencies = [r for r in results if r is not None]
    errors = [r for r in results if r is None]
    print_stats("NER 端到端延迟 (ms)", latencies, errors)


async def benchmark_syndrome(args):
    print(f"\n{'='*60}")
    print(f"  证候分类 — 并发数={args.concurrency}  请求数={args.concurrency * 2}")
    print(f"{'='*60}")
    sem = asyncio.Semaphore(args.concurrency)
    async with aiohttp.ClientSession() as session:
        tasks = []
        for i in range(args.concurrency):
            syms = TEST_SYMPTOMS[i % len(TEST_SYMPTOMS):(i % len(TEST_SYMPTOMS)) + 3]
            tasks.append(call_syndrome(session, args.base_url, syms, sem))
        results = await asyncio.gather(*tasks)
    latencies = [r for r in results if r is not None]
    errors = [r for r in results if r is None]
    print_stats("证候分类 端到端延迟 (ms)", latencies, errors)


async def benchmark_rag(args):
    print(f"\n{'='*60}")
    print(f"  RAG 问诊回合 — 并发数={args.concurrency}  轮次/用户={args.turns}")
    print(f"{'='*60}")
    sem = asyncio.Semaphore(args.concurrency)
    async with aiohttp.ClientSession() as session:
        tasks = []
        for i in range(args.concurrency):
            uid = f"bench_user_{i}"
            sid = ""
            for t in range(args.turns):
                syms = TEST_SYMPTOMS[(i + t) % len(TEST_SYMPTOMS):(i + t) % len(TEST_SYMPTOMS) + 2]
                tasks.append(call_rag_turn(session, args.base_url, sid, uid, syms, sem))
        results = await asyncio.gather(*tasks)
    latencies = [r for r in results if r is not None]
    errors = [r for r in results if r is None]
    print_stats("RAG 问诊 端到端延迟 (ms)", latencies, errors)


async def benchmark_recommend(args):
    print(f"\n{'='*60}")
    print(f"  推荐接口 — 并发数={args.concurrency}  请求数={args.concurrency}")
    print(f"{'='*60}")
    sem = asyncio.Semaphore(args.concurrency)
    async with aiohttp.ClientSession() as session:
        tasks = []
        for i in range(args.concurrency):
            tasks.append(call_recommend(session, args.base_url, f"bench_user_{i}", sem))
        results = await asyncio.gather(*tasks)
    latencies = [r for r in results if r is not None]
    errors = [r for r in results if r is None]
    print_stats("推荐接口 端到端延迟 (ms)", latencies, errors)


def print_stats(name, latencies, errors):
    latencies = [x for x in latencies if isinstance(x, (int, float))]
    if not latencies:
        print(f"  [FAIL] 所有请求均失败 ({len(errors)} 错误)")
        return
    latencies.sort()
    n = len(latencies)
    avg = sum(latencies) / n
    p50 = latencies[int(n * 0.50)]
    p90 = latencies[int(n * 0.90)]
    p99 = latencies[int(n * 0.99)]
    passed_1500 = sum(1 for x in latencies if x < 1500)
    print(f"  {'指标':<20} {'值':>12}")
    print(f"  {'─'*32}")
    print(f"  {'请求总数':<20} {n:>12}")
    print(f"  {'成功':<20} {n:>12}")
    print(f"  {'失败':<20} {len(errors):>12}")
    print(f"  {'平均延迟 (ms)':<20} {avg:>10.1f}")
    print(f"  {'P50 (ms)':<20} {p50:>10.1f}")
    print(f"  {'P90 (ms)':<20} {p90:>10.1f}")
    print(f"  {'P99 (ms)':<20} {p99:>10.1f}")
    print(f"  {'最小 (ms)':<20} {latencies[0]:>10.1f}")
    print(f"  {'最大 (ms)':<20} {latencies[-1]:>10.1f}")
    print(f"  {'< 1.5s 占比':<20} {passed_1500/n*100:>9.1f}%")
    if avg < 1500:
        print(f"  [PASS] 平均延迟 {avg:.1f}ms < 1.5s 目标 ✓")
    else:
        print(f"  [FAIL] 平均延迟 {avg:.1f}ms 超过 1.5s 目标 ✗")
    print()


def export_latex_table(all_results):
    """导出 LaTeX 表格，可直接复制到论文"""
    lines = [
        "\\begin{table}[htbp]",
        "\\centering",
        "\\caption{端到端响应时间测试结果（并发数=100）}",
        "\\label{tab:latency}",
        "\\begin{tabular}{lcccccc}",
        "\\toprule",
        "接口 & 请求数 & 平均(ms) & P50(ms) & P90(ms) & P99(ms) & $<1.5$s \\\\",
        "\\midrule",
    ]
    for name, latencies in all_results:
        latencies = [x for x in latencies if isinstance(x, (int, float))]
        if not latencies:
            continue
        latencies.sort()
        n = len(latencies)
        avg = sum(latencies) / n
        p50 = latencies[int(n * 0.50)]
        p90 = latencies[int(n * 0.90)]
        p99 = latencies[int(n * 0.99)]
        passed = sum(1 for x in latencies if x < 1500)
        lines.append(
            f"  {name} & {n} & {avg:.1f} & {p50:.1f} & {p90:.1f} & {p99:.1f} & {passed/n*100:.1f}\\% \\\\"
        )
    lines.extend([
        "\\bottomrule",
        "\\end{tabular}",
        "\\end{table}",
    ])
    print("\n" + "=" * 60)
    print("  LaTeX 表格（可直接复制到论文）")
    print("=" * 60)
    for l in lines:
        print(l)
    print()


async def main():
    ap = argparse.ArgumentParser(description="端到端响应时间压测")
    ap.add_argument("--base_url", default="http://localhost:8080")
    ap.add_argument("--concurrency", type=int, default=50, help="并发用户数")
    ap.add_argument("--turns", type=int, default=3, help="每个用户的 RAG 轮次")
    args = ap.parse_args()

    print(f"压测目标: {args.base_url}")
    print(f"并发数: {args.concurrency}, RAG 轮次: {args.turns}")
    print(f"时间: {time.strftime('%Y-%m-%d %H:%M:%S')}")

    # 快速健康检查
    try:
        async with aiohttp.ClientSession() as s:
            async with s.get(f"{args.base_url}/api/health", timeout=aiohttp.ClientTimeout(total=5)) as resp:
                assert resp.status == 200
        print("  [OK] 后端服务可达")
    except Exception as e:
        print(f"  [FAIL] 后端不可达: {e}")
        sys.exit(1)

    # 预热（让 Python 进程和缓存准备好）
    print("\n--- 预热阶段 ---")
    sem = asyncio.Semaphore(5)
    async with aiohttp.ClientSession() as s:
        tasks = []
        for sym in TEST_SYMPTOMS[:3]:
            tasks.append(call_syndrome(s, args.base_url, [sym], sem))
        for txt in TEST_USER_TEXTS[:3]:
            tasks.append(call_ner(s, args.base_url, txt, sem))
        tasks.append(call_recommend(s, args.base_url, "warmup", sem))
        await asyncio.gather(*tasks)
    print("  预热完成")

    all_data = []

    # 逐个测试
    ner_data = await benchmark_ner(args)
    all_data.append(("NER", ner_data or []))

    syn_data = await benchmark_syndrome(args)
    all_data.append(("证候分类", syn_data or []))

    rag_data = await benchmark_rag(args)
    all_data.append(("RAG", rag_data or []))

    rec_data = await benchmark_recommend(args)
    all_data.append(("推荐", rec_data or []))

    export_latex_table(all_data)


if __name__ == "__main__":
    asyncio.run(main())
