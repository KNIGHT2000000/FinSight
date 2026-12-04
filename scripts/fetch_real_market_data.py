#!/usr/bin/env python3
"""
Fetches real public market data from multiple live exchanges/feeds (no API keys required)
for FinSight's Champion-Challenger surveillance benchmarks and failure-mode testing:

1. Binance Public aggTrades (tick-by-tick real executions with ms timestamps, price, qty, side)
   - BTCUSDT (high-notional, fractional qty)
   - SOLUSDT (high-throughput altcoin)
   - DOGEUSDT (low-price, high-share-count regime)
2. Yahoo Finance 1-minute intraday bars (last 5 trading days) across starkly different equity regimes:
   - AAPL (mega-cap liquid)
   - NVDA (high-volatility mega-cap)
   - BRK-A (ultra-high-price ~$700k/share, tiny lot sizes)
   - F (low-price high-share-count equity)
   - GME (retail/spike-prone equity)

Outputs normalized CSV files under data/real_market/ ready for FinSight replay & benchmarking.
"""

import csv
import json
import urllib.request
from datetime import datetime, timezone
from pathlib import Path

OUT_DIR = Path(__file__).resolve().parent.parent / "data" / "real_market"
OUT_DIR.mkdir(parents=True, exist_ok=True)

HEADERS = {"User-Agent": "FinSight-Benchmark/1.0"}


def fetch_json(url: str):
    req = urllib.request.Request(url, headers=HEADERS)
    with urllib.request.urlopen(req, timeout=20) as resp:
        return json.loads(resp.read().decode("utf-8"))


def fetch_binance_agg_trades(symbol: str, total_trades: int = 2000):
    """Fetch recent real tick-level aggregated trades from Binance."""
    all_trades = []
    end_time = None
    while len(all_trades) < total_trades:
        url = f"https://api.binance.com/api/v3/aggTrades?symbol={symbol}&limit=1000"
        if end_time is not None:
            url += f"&endTime={end_time}"
        batch = fetch_json(url)
        if not batch:
            break
        all_trades = batch + all_trades
        earliest_ts = batch[0]["T"]
        end_time = earliest_ts - 1
        if len(batch) < 1000:
            break

    all_trades = all_trades[-total_trades:]
    out_path = OUT_DIR / f"binance_{symbol}_ticks.csv"
    with open(out_path, "w", newline="", encoding="utf-8") as f:
        writer = csv.writer(f)
        writer.writerow(["agg_trade_id", "symbol", "side", "raw_quantity", "price", "timestamp", "is_buyer_maker"])
        for t in all_trades:
            # m=true means buyer was maker (sell aggressor), m=false means buy aggressor
            side = "SELL" if t["m"] else "BUY"
            ts = datetime.fromtimestamp(t["T"] / 1000.0, tz=timezone.utc).isoformat()
            writer.writerow([t["a"], symbol, side, t["q"], t["p"], ts, t["m"]])
    print(f"[Binance] Wrote {len(all_trades)} real tick trades to {out_path}")
    return len(all_trades)


def fetch_yahoo_1m_bars(symbol: str, range_str: str = "5d"):
    """Fetch real 1-minute intraday OHLCV bars from Yahoo Finance."""
    safe_sym = symbol.replace("-", "_")
    url = f"https://query1.finance.yahoo.com/v8/finance/chart/{symbol}?interval=1m&range={range_str}"
    data = fetch_json(url)
    result = data["chart"]["result"][0]
    timestamps = result.get("timestamp", [])
    quote = result["indicators"]["quote"][0]
    opens = quote.get("open", [])
    highs = quote.get("high", [])
    lows = quote.get("low", [])
    closes = quote.get("close", [])
    volumes = quote.get("volume", [])

    out_path = OUT_DIR / f"yahoo_{safe_sym}_1m.csv"
    rows = 0
    with open(out_path, "w", newline="", encoding="utf-8") as f:
        writer = csv.writer(f)
        writer.writerow(["symbol", "timestamp", "open", "high", "low", "close", "volume"])
        for i, ts_sec in enumerate(timestamps):
            c = closes[i] if i < len(closes) else None
            v = volumes[i] if i < len(volumes) else None
            if c is None or v is None or v <= 0:
                continue
            ts = datetime.fromtimestamp(ts_sec, tz=timezone.utc).isoformat()
            writer.writerow([
                symbol,
                ts,
                opens[i],
                highs[i],
                lows[i],
                round(float(c), 4),
                int(v),
            ])
            rows += 1
    print(f"[Yahoo] Wrote {rows} real 1m bars for {symbol} to {out_path}")
    return rows


if __name__ == "__main__":
    summary = {}
    for sym in ["BTCUSDT", "SOLUSDT", "DOGEUSDT"]:
        try:
            summary[f"binance_{sym}"] = fetch_binance_agg_trades(sym, total_trades=2000)
        except Exception as e:
            print(f"[Binance] Failed {sym}: {e}")

    for sym in ["AAPL", "NVDA", "BRK-A", "F", "GME"]:
        try:
            summary[f"yahoo_{sym}"] = fetch_yahoo_1m_bars(sym, range_str="5d")
        except Exception as e:
            print(f"[Yahoo] Failed {sym}: {e}")

    print("Fetch complete:", json.dumps(summary, indent=2))
