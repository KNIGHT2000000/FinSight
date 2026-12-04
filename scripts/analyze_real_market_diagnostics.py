#!/usr/bin/env python3
"""
Diagnostic & statistical analyzer for the real market datasets under data/real_market/.
Quantifies real-world failure modes (intraday U-curve volume spikes, fractional-lot
truncation, micro-sweep burst density) independent of the Java rule engine.
"""

import csv
from collections import defaultdict
from datetime import datetime
from pathlib import Path
import statistics

DATA_DIR = Path(__file__).resolve().parent.parent / "data" / "real_market"


def analyze_binance(symbol: str):
    path = DATA_DIR / f"binance_{symbol}_ticks.csv"
    with open(path, encoding="utf-8") as f:
        rows = list(csv.DictReader(f))

    sub_unit = sum(1 for r in rows if float(r["raw_quantity"]) < 1.0)
    notionals = [float(r["raw_quantity"]) * float(r["price"]) for r in rows]
    timestamps_ms = [int(datetime.fromisoformat(r["timestamp"]).timestamp() * 1000) for r in rows]

    same_ms = sum(1 for i in range(1, len(timestamps_ms)) if timestamps_ms[i] == timestamps_ms[i - 1])
    within_50ms = sum(1 for i in range(1, len(timestamps_ms)) if 0 <= timestamps_ms[i] - timestamps_ms[i - 1] <= 50)

    print(
        f"[Binance {symbol}] ticks={len(rows)} | sub_1.0_qty={sub_unit} ({sub_unit/len(rows)*100:.1f}%) "
        f"| same_ms_fills={same_ms} | <=50ms_fills={within_50ms} ({within_50ms/len(rows)*100:.1f}%) "
        f"| notional_median=${statistics.median(notionals):.2f} max=${max(notionals):.2f}"
    )


def analyze_yahoo(symbol: str):
    safe = symbol.replace("-", "_")
    path = DATA_DIR / f"yahoo_{safe}_1m.csv"
    with open(path, encoding="utf-8") as f:
        rows = list(csv.DictReader(f))

    vols = [int(r["volume"]) for r in rows]
    prices = [float(r["close"]) for r in rows]
    by_hour = defaultdict(list)
    for r in rows:
        hr = datetime.fromisoformat(r["timestamp"]).strftime("%H:%M")
        by_hour[hr].append(int(r["volume"]))

    open_vol = statistics.mean(by_hour.get("14:30", [0]))
    midday_vol = statistics.mean(by_hour.get("17:00", [0]))
    ratio = (open_vol / midday_vol) if midday_vol > 0 else 0.0

    print(
        f"[Yahoo {symbol}] bars={len(rows)} | price=${min(prices):.2f}..${max(prices):.2f} "
        f"| vol_median={statistics.median(vols):.0f} max={max(vols)} "
        f"| 14:30Z_open_mean={open_vol:.0f} vs 17:00Z_midday_mean={midday_vol:.0f} ({ratio:.1f}x U-curve)"
    )


if __name__ == "__main__":
    print("=== REAL MARKET DATA MICROSTRUCTURE DIAGNOSTICS ===")
    for s in ["BTCUSDT", "SOLUSDT", "DOGEUSDT"]:
        analyze_binance(s)
    for s in ["AAPL", "NVDA", "BRK-A", "F", "GME"]:
        analyze_yahoo(s)
