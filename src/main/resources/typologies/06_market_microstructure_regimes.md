# Market Microstructure Regimes & Adaptive Surveillance Calibration

**Source type:** Empirical market-structure calibration guide (modeled on SEC, FINRA, and exchange microstructure research)
**Pattern category:** Cross-Asset Normalization — Notional Scaling, Sweep Coalescing, and Intraday Seasonality

---

## Pattern Description

Static share-quantity thresholds fail across heterogeneous instruments. A 5,000-share threshold triggers constant false positives on low-priced equities (e.g., Ford at $10–$12/share) and fractional-lot crypto ticks (`BTCUSDT` with sub-1.0 quantities and `DOGEUSDT` with tens of thousands of units), while missing multi-million-dollar block manipulation in high-priced equities (e.g., `BRK-A` at ~$870,000/share).

## Observable Microstructure Indicators

- **Notional and Trader-Relative Z-Score:** Evaluate trade size in USD notional (`price * quantity`) normalized against the trader's own historical baseline (`z-score >= 2.5`) rather than raw share counts.
- **Fractional Lot Precision:** Spot crypto and FX feeds regularly execute sub-unit quantities (`0.0001`–`0.5` units); surveillance schemas must preserve `BigDecimal` precision instead of integer `Long` truncation.
- **Micro-Sweep Coalescing:** A single aggressive parent order sweeping multiple resting limit levels generates 5–50 fills within `<= 50ms`. Coalescing same-side fills within `50ms` prevents false `RAPID_ORDER_BURST` alert storms.
- **Intraday U-Curve Seasonality:** Equity market open (`14:30 UTC`) and close (`20:30–21:00 UTC`) exhibit `20x–47x` higher volume than midday (`17:00 UTC`). Time-of-day bucketed baselines prevent routine opening-bell liquidity from triggering volume anomalies.
- **Cross-Account Split Wash Rings:** Colluding traders splitting opposite-side legs (`BUY` on Account A, `SELL` on Account B) within tight price (`<= 0.25%`) and time windows (`<= 120s`) require cross-account co-occurrence tracking normalized by symbol liquidity.

## Surveillance Rule Candidates

- Flag trades where intraday-slot-adjusted notional z-score exceeds `2.5` after baseline warmup, or cold-start notional exceeds `$500,000`.
- Flag sustained order bursts (`>= 5` logical orders in `60s`) after coalescing same-symbol, same-side fills within `50ms` and applying a `30s` per-trader cooldown.
- Flag cross-account opposite-side fills on the same symbol within `120s` and `0.25%` price spread when paired across `>= 2` independent windows (`COLLUSION_PAIR`).
