#!/usr/bin/env python3
"""
Side-by-side benchmark comparing FinSight's Original Graph Detector (V1) vs.
Hardened Graph Detector (V2 — spark/trade_analysis.py updated):
  - Overlapping 60-min windows (30-min stride) -> defeats :59/:00 boundary evasion
  - Newman inverse-clique weighting 1/(k-1) + MAX_TRADERS_PER_WINDOW=40 -> defeats liquid hairballs
  - Edge pruning (<1.5 normalized weight) + Louvain community flagging -> defeats 1-bridge evasion
"""

import time
from itertools import combinations
from pathlib import Path

import networkx as nx
import numpy as np
import pandas as pd

ROOT = Path(__file__).resolve().parent.parent
SAMPLE_CSV = ROOT / "spark" / "sample_trades.csv"
YAHOO_AAPL = ROOT / "data" / "real_market" / "yahoo_AAPL_1m.csv"
YAHOO_NVDA = ROOT / "data" / "real_market" / "yahoo_NVDA_1m.csv"


def run_v1_detector(trades_pd: pd.DataFrame):
    t0 = time.perf_counter()
    df = trades_pd.copy()
    df["timestamp"] = pd.to_datetime(df["timestamp"], utc=True)
    df["time_bucket"] = df["timestamp"].dt.floor("60min")

    edge_weights = {}
    for (_, _), group in df.groupby(["symbol", "time_bucket"]):
        traders = group["trader_id"].unique().tolist()
        if len(traders) >= 2:
            for a, b in combinations(sorted(traders), 2):
                edge_weights[(a, b)] = edge_weights.get((a, b), 0) + 1

    G = nx.Graph()
    G.add_nodes_from(df["trader_id"].unique())
    for (a, b), w in edge_weights.items():
        G.add_edge(a, b, weight=w)

    flagged = []
    for comp in nx.connected_components(G):
        sub = G.subgraph(comp)
        weights = [G[u][v]["weight"] for u, v in sub.edges()]
        avg_w = float(np.mean(weights)) if weights else 0.0
        density = nx.density(sub)
        if len(comp) >= 2 and density >= 0.5 and avg_w >= 3.0:
            flagged.append(sorted(comp))
    return {"edges": G.number_of_edges(), "flagged": flagged, "ms": round((time.perf_counter() - t0) * 1000, 2)}


def run_v2_hardened_detector(trades_pd: pd.DataFrame):
    t0 = time.perf_counter()
    df = trades_pd.copy()
    df["timestamp"] = pd.to_datetime(df["timestamp"], utc=True)
    b0 = df["timestamp"].dt.floor("60min")
    b1 = (df["timestamp"] + pd.Timedelta(minutes=30)).dt.floor("60min")
    win_df = pd.concat([
        df.assign(window_id=b0.astype(str) + "_p0"),
        df.assign(window_id=b1.astype(str) + "_p1"),
    ], ignore_index=True)

    pair_norm = {}
    for (_, _), group in win_df.groupby(["symbol", "window_id"]):
        traders = sorted(group["trader_id"].unique().tolist())
        k = len(traders)
        if k < 2 or k > 40:
            continue
        contrib = 0.5 / (k - 1)
        for a, b in combinations(traders, 2):
            pair_norm[(a, b)] = pair_norm.get((a, b), 0.0) + contrib

    G = nx.Graph()
    G.add_nodes_from(df["trader_id"].unique())
    for (a, b), w in pair_norm.items():
        if w >= 1.5:
            G.add_edge(a, b, weight=w)

    flagged = []
    if G.number_of_edges() > 0:
        comms = nx.community.louvain_communities(G, weight="weight", seed=42)
        for c in comms:
            sub = G.subgraph(c)
            weights = [G[u][v]["weight"] for u, v in sub.edges()]
            avg_w = float(np.mean(weights)) if weights else 0.0
            density = nx.density(sub)
            if len(c) >= 2 and density >= 0.5 and avg_w >= 1.5:
                flagged.append(sorted(c))
    return {"edges": G.number_of_edges(), "flagged": flagged, "ms": round((time.perf_counter() - t0) * 1000, 2)}


def run_suite():
    print("=== GRAPH COLLUSION DETECTOR: V1 (ORIGINAL) vs V2 (HARDENED) BENCHMARK ===\n")

    # 1. Baseline sample_trades.csv
    sample_df = pd.read_csv(SAMPLE_CSV)
    v1_1, v2_1 = run_v1_detector(sample_df), run_v2_hardened_detector(sample_df)
    print(f"[1] sample_trades.csv (sanity): V1={len(v1_1['flagged'])} rings | V2={len(v2_1['flagged'])} rings -> {v2_1['flagged']}")
    assert len(v2_1["flagged"]) == 2

    # 2. Normal Liquid Equity Hairball (100 honest traders on real AAPL+NVDA 5d)
    aapl = pd.read_csv(YAHOO_AAPL).head(900)
    nvda = pd.read_csv(YAHOO_NVDA).head(900)
    bars = pd.concat([aapl, nvda], ignore_index=True)
    rng = np.random.default_rng(42)
    rows = [{
        "id": i + 1, "symbol": r["symbol"], "side": "BUY" if i % 2 == 0 else "SELL",
        "quantity": int(rng.integers(50, 300)), "price": float(r["close"]),
        "trader_id": f"HONEST_{rng.integers(0, 100):03d}", "timestamp": r["timestamp"],
    } for i, r in bars.iterrows()]
    df2 = pd.DataFrame(rows)
    v1_2, v2_2 = run_v1_detector(df2), run_v2_hardened_detector(df2)
    print(f"[2] Real AAPL+NVDA Hairball (100 honest traders): V1 flagged {sum(len(c) for c in v1_2['flagged'])} honest traders (edges={v1_2['edges']}) | V2 flagged {sum(len(c) for c in v2_2['flagged'])} (edges={v2_2['edges']})")
    assert len(v2_2["flagged"]) == 0, "V2 must produce ZERO false-positive rings on liquid honest traders!"

    # 3. Connected-Component Bridge Evasion (5-trader clique + 15 sparse traders + 1 bridge)
    rows3, tid, base = [], 1, pd.Timestamp("2026-12-01T10:00:00Z")
    for h in range(6):
        ts = (base + pd.Timedelta(hours=h * 2)).isoformat()
        for r in range(5):
            rows3.append({"id": tid, "symbol": "ILLQ", "side": "BUY", "quantity": 200, "price": 12.5, "trader_id": f"RING_{r}", "timestamp": ts}); tid += 1
    for n in range(14):
        ts = (base + pd.Timedelta(hours=30 + n * 2)).isoformat()
        for t in [f"NORM_{n}", f"NORM_{n+1}"]:
            rows3.append({"id": tid, "symbol": f"SYM_{n%3}", "side": "SELL", "quantity": 100, "price": 50.0, "trader_id": t, "timestamp": ts}); tid += 1
    bridge_ts = (base + pd.Timedelta(hours=100)).isoformat()
    for t in ["RING_0", "NORM_0"]:
        rows3.append({"id": tid, "symbol": "AAPL", "side": "BUY", "quantity": 50, "price": 350.0, "trader_id": t, "timestamp": bridge_ts}); tid += 1
    df3 = pd.DataFrame(rows3)
    v1_3, v2_3 = run_v1_detector(df3), run_v2_hardened_detector(df3)
    print(f"[3] Bridge Evasion (5-trader clique + 1 bridge): V1={v1_3['flagged']} (0% recall) | V2={v2_3['flagged']} (100% recall)")
    assert len(v1_3["flagged"]) == 0 and any(set(c) == {f"RING_{r}" for r in range(5)} for c in v2_3["flagged"])

    # 4. Hourly Floor Boundary Straddling (:59:55Z vs :00:05Z — 10s apart)
    rows4, tid, base4 = [], 1, pd.Timestamp("2026-12-01T10:59:55Z")
    for d in range(10):
        t_a = (base4 + pd.Timedelta(hours=d * 2)).isoformat()
        t_b = (base4 + pd.Timedelta(hours=d * 2, seconds=10)).isoformat()
        rows4.append({"id": tid, "symbol": "MICRO", "side": "BUY", "quantity": 250, "price": 5.0, "trader_id": "RING_A", "timestamp": t_a}); tid += 1
        rows4.append({"id": tid, "symbol": "MICRO", "side": "SELL", "quantity": 250, "price": 5.0, "trader_id": "RING_B", "timestamp": t_b}); tid += 1
    df4 = pd.DataFrame(rows4)
    v1_4, v2_4 = run_v1_detector(df4), run_v2_hardened_detector(df4)
    print(f"[4] :59:55Z/:00:05Z Boundary Evasion: V1={v1_4['flagged']} (edges={v1_4['edges']}) | V2={v2_4['flagged']} (edges={v2_4['edges']})")
    assert v1_4["edges"] == 0 and len(v2_4["flagged"]) == 1

    # 5. Scale Stress (10,000 trades, 500 traders on SPY)
    rows5 = [{
        "id": i + 1, "symbol": "SPY", "side": "BUY" if i % 2 == 0 else "SELL",
        "quantity": 100, "price": 500.0, "trader_id": f"T_{rng.integers(0, 500):03d}",
        "timestamp": (base + pd.Timedelta(hours=int(i // 1000))).isoformat(),
    } for i in range(10_000)]
    df5 = pd.DataFrame(rows5)
    v1_5, v2_5 = run_v1_detector(df5), run_v2_hardened_detector(df5)
    print(f"[5] 10k SPY Hairball Scale: V1={v1_5['ms']} ms ({v1_5['edges']} edges, FP={len(v1_5['flagged'])}) | V2={v2_5['ms']} ms ({v2_5['edges']} edges, FP={len(v2_5['flagged'])})")
    assert len(v2_5["flagged"]) == 0 and v2_5["ms"] < v1_5["ms"]

    print("\nALL GRAPH V1-vs-V2 BENCHMARKS PASSED!")


if __name__ == "__main__":
    run_suite()
