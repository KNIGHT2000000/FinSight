# FinSight — Real-Time Trade Surveillance, Shadow Sandbox & Market Abuse Detection Platform

[![Java](https://img.shields.io/badge/Java-17+-orange)](https://openjdk.org/projects/jdk/17/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.2.5-brightgreen)](https://spring.io/projects/spring-boot)
[![PostgreSQL](https://img.shields.io/badge/PostgreSQL-18-blue)](https://www.postgresql.org/)
[![Apache Kafka](https://img.shields.io/badge/Apache%20Kafka-3.7-black)](https://kafka.apache.org/)
[![Redis](https://img.shields.io/badge/Redis-7-red)](https://redis.io/)
[![Databricks](https://img.shields.io/badge/Databricks-Community%20Edition-orange)](https://community.cloud.databricks.com/)
[![Ollama](https://img.shields.io/badge/Ollama-llama3.1:8b-purple)](https://ollama.com/)

---

## What is FinSight?

FinSight is an end-to-end **real-time trade surveillance, Champion–Challenger validation, and market abuse detection platform** built with Spring Boot, Apache Kafka, PostgreSQL (Flyway), Redis, PySpark/NetworkX, and a governed on-prem RAG assistant.

It addresses four core engineering problems in financial compliance systems (such as NICE Actimize and institutional surveillance platforms):
1. **Idempotent, Event-Driven Surveillance:** High-integrity trade capture (`Redis SET NX EX`) streaming over Kafka (`trades.created`) to PostgreSQL (`NUMERIC(18,8)` fractional lot precision) and live WebSocket compliance clients.
2. **Champion–Challenger Shadow Sandbox & Deterministic Replay:** Dark-launch Challenger evaluation on live Kafka traffic plus deterministic QA scenario replay and ATL/BTL threshold sweeps to prove Precision/Recall/F1 improvements before human sign-off promotion.
3. **Hardened Graph Collusion Detection:** Batch Louvain community detection with overlapping windows and Newman inverse-clique normalization (`spark/trade_analysis.py`), paired with real-time streaming cross-account `COLLUSION_PAIR` detection.
4. **Governed On-Prem Typology RAG & Draft Compiler:** Section-aware hybrid retrieval (dense + lexical) with verbatim regulatory citation verification and build-time reflection governance (`AssistantGovernanceTest`), compiling natural-language typology proposals into sandboxed `DRAFT` rule specs.

---

## Architecture

```
                                FinSight — Full Platform Architecture
                                =====================================

 ┌───────────────────────────────────────────────────────────────────────────────────────────────────┐
 │  CLIENT & QA TESTING LAYER                                                                        │
 │  Trade REST Clients (/api/v1/trades)  •  Compliance WS (/ws/alerts)  •  QA Sandbox (/api/v1/sandbox)│
 └──────────────┬───────────────────────────────────────┬──────────────────────────┬─────────────────┘
                │ HTTP                                  │ WS                       │ HTTP
                ▼                                       ▼                          ▼
 ┌───────────────────────────────────────────────────────────────────────────────────────────────────┐
 │  SPRING BOOT APPLICATION (port 8080)                                                              │
 │                                                                                                   │
 │  ┌────────────────────┐   ┌────────────────────────┐   ┌───────────────────────────────────────┐  │
 │  │ TradeController    │   │ AlertController        │   │ SandboxController (/api/v1/sandbox)   │  │
 │  │ /api/v1/trades     │   │ /api/v1/alerts         │   │  • RuleRegistryService (V3/V4 specs)  │  │
 │  │ IdempotencyService │   │ AlertPersistenceService│   │  • DraftRuleCompiler (stateless)      │  │
 │  └─────────┬──────────┘   └───────────▲────────────┘   │  • ReplaySandboxService (ATL/BTL QA)  │  │
 │            │                          │                │  • ShadowEvaluationService (isolated) │  │
 │            ▼                          │                └───────────────────▲───────────────────┘  │
 │  ┌────────────────────┐               │                                    │                      │
 │  │ TradeEventPublisher│               │                                    │                      │
 │  └─────────┬──────────┘               │                                    │                      │
 │            │ Kafka ('trades.created') │                                    │                      │
 │            ▼                          │                                    │                      │
 │  ┌────────────────────────────────────┴────────────────────────────────────┴───────────────────┐  │
 │  │ SurveillanceConsumer (@KafkaListener) → RuleEnginePipeline                                  │  │
 │  │  • CHAMPION (live alerts + WS):  LARGE_VOLUME_SPIKE | RAPID_ORDER_BURST                     │  │
 │  │  • CHALLENGER (shadow-only DB):  ADAPTIVE_VOLUME_ANOMALY | SUSTAINED_ORDER_BURST            │  │
 │  │                                  WASH_TRADE_CANDIDATE    | COLLUSION_PAIR_CANDIDATE         │  │
 │  └─────────────────────────────────────────────────────────────────────────────────────────────┘  │
 │                                                                                                   │
 │  ┌─────────────────────────────────────────────────────────────────────────────────────────────┐  │
 │  │ AssistantController (/api/v1/assistant/query) → AssistantService (NO JpaRepository deps)    │  │
 │  │  TypologyLoader (6 docs, section breadcrumbs) → InMemoryVectorStore (Hybrid + minScore)     │  │
 │  │  OllamaClient (connect/read timeouts) → Verbatim Citation Verification                      │  │
 │  └─────────────────────────────────────────────────────────────────────────────────────────────┘  │
 └──────────────┬─────────────────────────┬──────────────────────────┬───────────────────────────────┘
                │                         │                          │
                ▼                         ▼                          ▼
       ┌─────────────────┐       ┌──────────────────┐       ┌─────────────────────────┐
       │ Apache Kafka 3.7│       │ PostgreSQL 18    │       │ Ollama (localhost:11434)│
       │ Redis 7 (SETNX) │       │ Flyway V1–V4     │       │ llama3.1:8b             │
       └─────────────────┘       └──────────────────┘       │ nomic-embed-text        │
                                                            └─────────────────────────┘

 ┌───────────────────────────────────────────────────────────────────────────────────────────────────┐
 │  OFFLINE BATCH & REAL-MARKET BENCHMARKING                                                         │
 │  • spark/trade_analysis.py: PySpark z-score + Newman-normalized Louvain collusion ring detection   │
 │  • scripts/fetch_real_market_data.py & data/real_market/: 6,000 Binance ticks + 7,392 Yahoo 1m    │
 │  • scripts/test_graph_collusion_failures.py & RealMarketBenchmarkTest: V1 vs V2/V3 failure proofs │
 └───────────────────────────────────────────────────────────────────────────────────────────────────┘
```

---

## Project Phases & Capabilities

### Phase 1 — Trade Lifecycle REST API (complete)
- Full REST API (`POST /api/v1/trades`, `GET`, `PUT`, `DELETE`, `PATCH /status`, filter by `/symbol/{symbol}` and `/trader/{traderId}`)
- Bean Validation (`@Valid`) on all request bodies
- [GlobalExceptionHandler.java](file:///d:/FinSight/src/main/java/com/finsight/exception/GlobalExceptionHandler.java) — sanitized JSON error responses (`400`, `404`, `409`, `500`) without stack trace leakage

### Phase 2 — PostgreSQL 18, Flyway & Redis Idempotency (complete)
- **PostgreSQL 18 + Flyway (`V1`–`V4`)** — `ddl-auto: none`, `BIGSERIAL` PKs, `CHECK` constraints, surveillance indexes
- **Redis distributed idempotency (`IdempotencyService`)** — atomic `SET NX EX` (24h TTL) locking + cached `TradeResponse` replay with graceful fallback if Redis is unavailable
- HikariCP connection pool (`10` max, `5` idle, `30s` leak detection)

### Phase 3 — Kafka Event Streaming, Alert Persistence & Live WebSockets (complete)
- `trades.created` Kafka topic with `@KafkaListener` ([SurveillanceConsumer.java](file:///d:/FinSight/src/main/java/com/finsight/surveillance/SurveillanceConsumer.java))
- Baseline Champion rules: `LARGE_VOLUME_SPIKE` (`quantity >= 5000`) and `RAPID_ORDER_BURST` (`>= 5` trades in `60s`)
- Deterministic `UUID.nameUUIDFromBytes` alert IDs for at-least-once Kafka redelivery deduplication in [AlertPersistenceService.java](file:///d:/FinSight/src/main/java/com/finsight/surveillance/AlertPersistenceService.java)
- Live WebSocket broadcast ([AlertWebSocketHandler.java](file:///d:/FinSight/src/main/java/com/finsight/websocket/AlertWebSocketHandler.java) at `/ws/alerts`) and query/acknowledge REST API ([AlertController.java](file:///d:/FinSight/src/main/java/com/finsight/controller/AlertController.java))
- Error-isolated dispatch: DB failures never block WebSocket delivery

### Phase 4 — Champion–Challenger Shadow Sandbox, Hardened RAG & Real-Market Calibration (complete)
- **Versioned Declarative Rule Engine (`com.finsight.surveillance.engine`):**
  - [RuleSpec.java](file:///d:/FinSight/src/main/java/com/finsight/surveillance/engine/RuleSpec.java) & [RuleRegistryService.java](file:///d:/FinSight/src/main/java/com/finsight/sandbox/RuleRegistryService.java) manage `CHAMPION`, `CHALLENGER`, `DRAFT`, and `ARCHIVED` rule lifecycles in PostgreSQL (`surveillance_rule_specs`).
  - **Challenger Rule Suite:**
    - `ADAPTIVE_VOLUME_ANOMALY` ([AdaptiveVolumeZScoreRuleEvaluator.java](file:///d:/FinSight/src/main/java/com/finsight/surveillance/engine/AdaptiveVolumeZScoreRuleEvaluator.java)): USD notional normalization + 30-min UTC intraday-slot Welford z-score (`>= 15` slot warmup) + cold-start notional safety net.
    - `SUSTAINED_ORDER_BURST` ([CooldownVelocityRuleEvaluator.java](file:///d:/FinSight/src/main/java/com/finsight/surveillance/engine/CooldownVelocityRuleEvaluator.java)): High-watermark-safe `TreeMap` sliding window, `50ms` micro-sweep coalescing, and `30s` per-trader alert cooldown.
    - `WASH_TRADE_CANDIDATE` ([WashTradeRuleEvaluator.java](file:///d:/FinSight/src/main/java/com/finsight/surveillance/engine/WashTradeRuleEvaluator.java)): Same-trader opposite-side (`BUY`/`SELL`) self-dealing detection within configurable time window and price tolerance.
    - `COLLUSION_PAIR_CANDIDATE` ([CollusionPairRuleEvaluator.java](file:///d:/FinSight/src/main/java/com/finsight/surveillance/engine/CollusionPairRuleEvaluator.java)): Real-time cross-account split-wash detector with `O(1)` participant-cap hairball guard (`<= 8` active traders), `[0.80, 1.25]` qty ratio, and `60s` per-pair cooldown.
- **Native Fractional Quantities (`V4` Migration):** `quantity` migrated from `BIGINT` to `NUMERIC(18, 8)` / `BigDecimal` end-to-end across REST DTOs, JPA entities, Kafka events, and replay pipelines.
- **Live Shadow Mode ([ShadowEvaluationService.java](file:///d:/FinSight/src/main/java/com/finsight/sandbox/ShadowEvaluationService.java)):** Evaluates active `CHALLENGER` specs on `trades.created` in an isolated [SurveillanceState.java](file:///d:/FinSight/src/main/java/com/finsight/surveillance/engine/SurveillanceState.java), persisting divergence to `shadow_evaluation_alerts` with zero live alert or WebSocket leakage.
- **Deterministic QA Replay & ATL/BTL Sweep Engine ([ReplaySandboxService.java](file:///d:/FinSight/src/main/java/com/finsight/sandbox/ReplaySandboxService.java)):** Replays labeled trade tapes (JSON or CSV) in isolated sandboxes, runs ATL/BTL parameter sweeps, computes Precision/Recall/F1/FPR/throughput, and enforces a noise-aware promotion verdict (`PROMOTE_RECOMMENDED`, `NEEDS_TUNING`, `NO_GAIN_OVER_CHAMPION`).
- **Stateless AI-to-Sandbox Bridge ([DraftRuleCompiler.java](file:///d:/FinSight/src/main/java/com/finsight/sandbox/DraftRuleCompiler.java)):** Compiles natural-language `AssistantService` rule proposals into `DRAFT` `RuleSpec` payloads (`POST /api/v1/sandbox/compile-draft`) with zero repository dependencies.

---

## Database Schema (Flyway Migrations)

| Migration | File | Purpose |
|---|---|---|
| `V1` | [V1__create_trades_table.sql](file:///d:/FinSight/src/main/resources/db/migration/V1__create_trades_table.sql) | `trades` table, `CHECK` constraints, symbol & trader window indexes |
| `V2` | [V2__create_surveillance_alerts_table.sql](file:///d:/FinSight/src/main/resources/db/migration/V2__create_surveillance_alerts_table.sql) | `surveillance_alerts` table (`alert_id` dedup, acknowledgement audit, query indexes) |
| `V3` | [V3__create_sandbox_tables.sql](file:///d:/FinSight/src/main/resources/db/migration/V3__create_sandbox_tables.sql) | `surveillance_rule_specs`, `shadow_evaluation_alerts`, `sandbox_replay_runs` + default seeds |
| `V4` | [V4__fractional_quantity_and_collusion_rule.sql](file:///d:/FinSight/src/main/resources/db/migration/V4__fractional_quantity_and_collusion_rule.sql) | `NUMERIC(18, 8)` fractional `quantity` across all tables + `COLLUSION_PAIR_CANDIDATE` seed |

---

## Section B — Spark / Databricks Batch Analytics & Hardened Graph Collusion

> **Scope:** Offline batch analysis of historically exported trade data in [trade_analysis.py](file:///d:/FinSight/spark/trade_analysis.py) (see [DATABRICKS_SETUP.md](file:///d:/FinSight/spark/DATABRICKS_SETUP.md)). Not connected directly to local PostgreSQL when run on Databricks Community Edition.

### Analytics Modules
1. **Trade Volume per Trader per Day:** Aggregated shares, USD notional, count, average price.
2. **Price Volatility per Symbol:** Mean, std dev, coefficient of variation, volatility flag.
3. **Trader-Relative Z-Score Anomalies:** Flags trades where `z_score > 1.5` relative to each trader's full historical distribution.
4. **Hardened Graph-Based Collusion Ring Detection (V2):**
   - **Overlapping 60-minute windows (`30-minute` stride):** Eliminates `:59:55Z` / `:00:05Z` fixed-hour boundary evasion.
   - **Newman Inverse-Clique Weighting `1/(k - 1)` + Window Cap (`MAX_TRADERS_PER_WINDOW = 40`):** Suppresses liquid-symbol hairball false positives on `AAPL`/`NVDA`/`SPY` while preserving full weight on small illiquid rings.
   - **Edge Pruning + Louvain Community Flagging:** Prunes background edges (`< 1.5` normalized weight) and evaluates rings over **Louvain sub-communities** rather than raw `connected_components`, preventing a single accidental bridge edge from diluting density and hiding an embedded clique.

### Files & Export
| File | Purpose |
|---|---|
| [`spark/sample_trades.csv`](file:///d:/FinSight/spark/sample_trades.csv) | 60-row baseline dataset (2 coordinated pairs + volume spiker) |
| [`spark/trade_analysis.py`](file:///d:/FinSight/spark/trade_analysis.py) | Databricks notebook (PySpark + NetworkX + Louvain V2) |
| [`spark/DATABRICKS_SETUP.md`](file:///d:/FinSight/spark/DATABRICKS_SETUP.md) | Step-by-step Community Edition setup |

```sql
\COPY (
    SELECT id, symbol, side, quantity, price, trader_id, timestamp, status, created_at
    FROM trades WHERE status = 'EXECUTED' ORDER BY timestamp
) TO '/tmp/finsight_trades.csv' WITH CSV HEADER;
```

---

## Section C — Hardened Typology Intelligence Assistant (On-Prem RAG)

> **Scope:** Governed on-prem RAG assistant (`com.finsight.assistant`) over curated regulatory typology and market microstructure summaries. Proposes `UNREVIEWED` rules for QA replay and human sign-off. **Never** auto-applies rules and has **zero** JPA repository access ([AssistantGovernanceTest.java](file:///d:/FinSight/src/test/java/com/finsight/assistant/AssistantGovernanceTest.java)).

### Hardened RAG Pipeline
1. **Section-Aware Markdown Chunking ([TypologyLoader.java](file:///d:/FinSight/src/main/java/com/finsight/assistant/TypologyLoader.java)):** Tracks `#` / `##` / `###` heading breadcrumbs, groups concise rules and bullet lists without dropping `< 80`-character paragraphs, and splits long blocks at `900` chars with `120`-char overlap.
2. **Hybrid Dense + Lexical Store with Relevance Gate ([InMemoryVectorStore.java](file:///d:/FinSight/src/main/java/com/finsight/assistant/InMemoryVectorStore.java)):** Combines `0.75 * cosine + 0.25 * lexicalOverlap` and rejects chunks scoring below `minRelevanceScore` (`0.20`), returning empty context on out-of-domain queries.
3. **Resilient Extraction & Verbatim Citation Guard ([AssistantService.java](file:///d:/FinSight/src/main/java/com/finsight/assistant/AssistantService.java)):**
   - Marks `ready = vectorStore.size() > 0` (refuses ready state if embeddings fail).
   - Multi-line regex extracts `SUGGESTED RULE:`, `**SUGGESTED RULE:**`, and bulleted rule proposals.
   - `findUnverifiedCitations(...)` verifies regulatory citations (`SEC Rule ...`, `FINRA Rule ...`, `MiFID II ...`, `MAR ...`) against retrieved chunks and flags hallucinations in `unverifiedCitations`.
   - Bounded HTTP timeouts (`3s` connect, `30s` read) in [OllamaClient.java](file:///d:/FinSight/src/main/java/com/finsight/assistant/OllamaClient.java).

### Typology Corpus (6 documents)
| File | Pattern |
|---|---|
| [`01_fatf_wash_trading.md`](file:///d:/FinSight/src/main/resources/typologies/01_fatf_wash_trading.md) | Wash trading / self-dealing / circular trading |
| [`02_fincen_layering_spoofing.md`](file:///d:/FinSight/src/main/resources/typologies/02_fincen_layering_spoofing.md) | Layering, spoofing, order book deception |
| [`03_sec_front_running.md`](file:///d:/FinSight/src/main/resources/typologies/03_sec_front_running.md) | Front-running / trading ahead of block orders |
| [`04_fatf_collusion_rings.md`](file:///d:/FinSight/src/main/resources/typologies/04_fatf_collusion_rings.md) | Coordinated trading rings / collusion networks |
| [`05_finra_cross_market_manipulation.md`](file:///d:/FinSight/src/main/resources/typologies/05_finra_cross_market_manipulation.md) | Cross-market manipulation (equity-options, futures-to-equity) |
| [`06_market_microstructure_regimes.md`](file:///d:/FinSight/src/main/resources/typologies/06_market_microstructure_regimes.md) | Cross-asset notional scaling, fractional lots, `50ms` sweeps, U-curve seasonality, split wash |

### Setup (Optional Ollama)
```bash
ollama serve
ollama pull nomic-embed-text   # 768-dim embeddings
ollama pull llama3.1:8b        # generation model
```
If Ollama is offline, all other FinSight endpoints work normally and `POST /api/v1/assistant/query` returns `503 Service Unavailable`.

---

## Section D — Real-Market Benchmarks & Honest Failure-Point Audit

All streaming, graph, and RAG benchmarks were executed directly against real public market feeds fetched by [`scripts/fetch_real_market_data.py`](file:///d:/FinSight/scripts/fetch_real_market_data.py) (stored under [`data/real_market/`](file:///d:/FinSight/data/real_market)):
- **Binance Public Tick Feeds (`6,000` real ticks):** `BTCUSDT` (`2,000`), `SOLUSDT` (`2,000`), `DOGEUSDT` (`2,000`)
- **Yahoo Finance 1m Intraday US Equities (`7,392` real bars):** `AAPL` (`1,770`), `NVDA` (`1,769`), `BRK-A` (`344`), `F` (`1,756`), `GME` (`1,753`)

### 1. Streaming Surveillance on Real Market Data ([RealMarketBenchmarkTest.java](file:///d:/FinSight/src/test/java/com/finsight/sandbox/RealMarketBenchmarkTest.java))
- **Binance Fractional Ticks (Native `BigDecimal`, zero scaling hacks):**
  - `BTCUSDT` (`1,992/2,000` sub-`1.0` ticks preserved `100%`): Champion `1,992` alerts → Challenger **`49` alerts** (**`97.5%` noise reduction**).
  - `SOLUSDT` (`1,581/2,000` sub-`1.0` ticks preserved `100%`): Champion `1,992` alerts → Challenger **`69` alerts** (**`96.5%` noise reduction**).
  - `DOGEUSDT` (`2,000` ticks): Champion `2,408` alerts → Challenger **`246` alerts** (**`89.8%` noise reduction**).
- **Multi-Regime US Equities (`BRK-A` @ `~$870k/sh` vs `F` @ `~$11/sh`):**
  - Static 5,000-share Champion triggers `100%` false positives on `AAPL` (`1,770`), `NVDA` (`1,769`), and `F` (`1,756`), while remaining **`0%` blind on `BRK-A` (`0` alerts)**.
  - Intraday-seasonality Challenger (`SeasonalZ`) fires on **`2.7%`–`6.0%`** of bars (`AAPL=68`, `NVDA=95`, `BRK-A=19`, `F=105`, `GME=47`).
- **Labeled Multi-Regime + Cross-Account Split-Wash Proof (`540+` events, `20` labeled abuse events across `BRK-A` blocks, retail spikes, wash trades, and split-account wash):**
  - **Champion (V1 static):** `TP=0, FP=300, FN=20` → Precision `0.0000`, Recall `0.0000`, F1 `0.0000`
  - **Challenger (V3 hardened):** `TP=19, FP=28, FN=1` → **Precision `0.4043`, Recall `0.9500`, F1 `0.5672`** (**`90.7%` FP reduction**, `+0.9500` Recall, `PROMOTE_RECOMMENDED`)
- **Faulty Stream Resilience & Stress Throughput:**
  - Null/empty/zero/negative/missing-field trade events: **`0` exceptions**; deterministic Kafka redelivery `alertId` deduplication verified.
  - **100,000-event benchmark:** Champion `158.27 ms` (`631,830 events/sec`), Challenger (`4` active rules) `1,030.28 ms` (**`97,061 events/sec`**, `~10.3 µs/event`).

### 2. Batch Graph Collusion: V1 vs. V2 ([test_graph_collusion_failures.py](file:///d:/FinSight/scripts/test_graph_collusion_failures.py))
| Scenario | V1 (Original) | V2 (Hardened) |
|---|---|---|
| `spark/sample_trades.csv` | `2` rings | **`2` rings** |
| Real `AAPL` + `NVDA` Liquid Hairball (`100` honest traders) | Flagged **`100` honest traders** (`4,932` edges) | **`0` false positives** (`0` edges) |
| Bridge Evasion (`5`-trader clique + `15` sparse + `1` bridge) | `[]` (`0%` recall) | **`['RING_0'..'RING_4']` (`100%` recall)** |
| `:59:55Z`/`:00:05Z` Boundary Straddling (`10s` apart) | `[]` (`0` edges) | **`['RING_A', 'RING_B']` (`100%` recall)** |
| `10,000`-trade `SPY` Hairball (`500` traders) | `1.6s–2.0s`, `124,750` edges, `1` FP ring | **`~200–340 ms`, `0` edges, `0` FP** |

### 3. Honest Residual Limitations
- **Gradual Linear Baseline Drift ("Boiling the Frog"):** Increasing order sizes in slow linear steps (`100 → 1,050` shares in `+50` increments) still evades streaming Welford z-score (`Recall = 0.00`, `FN = 1`) because online mean/stdDev adapt upward with the drift (requires a frozen baseline or CUSUM/Page-Hinkley detector).
- **Live Infrastructure Verification:** Docker Engine and Ollama server are required to execute the Testcontainers Postgres/Redis integration tests, Flyway `V1`–`V4` migrations against Postgres 18, and live Ollama LLM inference.

---

## Running Locally

### Prerequisites
- Java 17+ (verified with JDK 17 compilation target on JDK 22)
- Docker Desktop (for Postgres, Redis, Kafka via `docker-compose.yml`)
- Python 3.11+ with `pandas`, `numpy`, `networkx` (for real-market data & graph diagnostics)
- Optional: Ollama (for `POST /api/v1/assistant/query`)

### Start Infrastructure & App
```bash
docker-compose up -d
./mvnw spring-boot:run
```

Flyway (`V1`–`V4`) runs automatically on startup. Application listens on `http://localhost:8080`.

### REST & WebSocket Endpoints

| Method | Path | Description |
|---|---|---|
| `POST` | `/api/v1/trades` | Submit a trade (`Idempotency-Key` header supported) |
| `GET` | `/api/v1/trades` | List trades (optional `?symbol=` or `?traderId=`) |
| `GET` | `/api/v1/trades/{id}` | Get single trade |
| `GET` | `/api/v1/trades/trader/{traderId}` | Get trades by trader |
| `GET` | `/api/v1/trades/symbol/{symbol}` | Get trades by symbol |
| `PUT` | `/api/v1/trades/{id}` | Full trade update |
| `PATCH` | `/api/v1/trades/{id}/status` | Update trade status |
| `DELETE` | `/api/v1/trades/{id}` | Delete trade |
| `GET` | `/api/v1/alerts` | List persisted alerts (`?traderId=`, `?symbol=`, `?ruleName=`, `?severity=`) |
| `GET` | `/api/v1/alerts/range?from=&to=` | Query alerts by ISO-8601 time range |
| `PATCH` | `/api/v1/alerts/{id}/acknowledge` | Acknowledge an alert for compliance audit |
| `GET` | `/api/v1/alerts/status` | Active WebSocket session count & endpoint status |
| `POST` | `/api/v1/assistant/query` | Query the hardened on-prem typology RAG assistant |
| `GET` | `/api/v1/sandbox/rules` | List versioned Champion/Challenger/Draft rules |
| `POST` | `/api/v1/sandbox/rules` | Register a Draft/Challenger rule spec (rejects direct `CHAMPION`) |
| `POST` | `/api/v1/sandbox/rules/{id}/promote` | Human sign-off promotion of rule spec to Champion |
| `POST` | `/api/v1/sandbox/compile-draft` | Compile assistant rule text into a `DRAFT` `RuleSpec` |
| `POST` | `/api/v1/sandbox/replay` | Run deterministic Champion vs. Challenger replay & ATL/BTL sweep |
| `GET` | `/api/v1/sandbox/runs` | List recent QA replay validation audit runs |
| `GET` | `/api/v1/sandbox/shadow/diff` | Inspect live Shadow-Mode Challenger divergence |
| `WS` | `/ws/alerts` | Subscribe to real-time live Champion compliance alerts |

---

## Test Coverage & Verification Commands

```
Hermetic Unit, RAG, Shadow Kafka & Real-Market Benchmark Tests (65 tests, 0 failures):
  AssistantGovernanceTest   — 3 tests  (reflection governance: zero JPA repository deps)
  AssistantServiceTest      — 9 tests  (cosine similarity, top-K ordering, edge cases)
  RagMarketFailureTest      — 5 tests  (section chunking, hybrid minScore, empty-index guard, verbatim citations)
  SurveillanceConsumerTest  — 6 tests  (rule engine, sliding window eviction, error isolation)
  TradeServiceImplTest      — 11 tests (CRUD, idempotency, concurrency)
  IdempotencyServiceTest    — 8 tests  (Redis SETNX gate & fallback)
  TradeControllerTest       — 11 tests (HTTP layer & validation)
  SandboxRuleEngineTest     — 7 tests  (adaptive z-score, cooldown velocity, wash trade, collusion pair, BigDecimal, replay proof)
  SandboxControllerTest     — 3 tests  (sandbox REST API & promotion guardrails)
  SandboxShadowKafkaTest    — 1 test   (EmbeddedKafka live Champion + Shadow Challenger isolation)
  RealMarketBenchmarkTest   — 1 suite  (6,000 Binance BigDecimal ticks + 7,392 Yahoo 1m bars + faulty stream + 100k stress)

Integration Tests (Docker / Testcontainers required):
  TradeIntegrationTest               — full REST + Postgres + Redis lifecycle
  PostgresPersistenceIntegrationTest — Flyway migrations, V1/V2 constraints & indexes
  AlertPersistenceIntegrationTest    — Postgres V2 alert persistence & acknowledgement
  TradeKafkaIntegrationTest          — REST → Postgres → EmbeddedKafka → SurveillanceConsumer
```

Run all 65 hermetic, shadow-Kafka, RAG, and real-market benchmark tests:
```bash
./mvnw test -Dtest="AssistantGovernanceTest,AssistantServiceTest,RagMarketFailureTest,SurveillanceConsumerTest,TradeServiceImplTest,IdempotencyServiceTest,TradeControllerTest,SandboxRuleEngineTest,SandboxControllerTest,SandboxShadowKafkaTest,RealMarketBenchmarkTest"
```
*(Note: On JDK 22+, pass `-DargLine="-javaagent:<path-to-byte-buddy-agent-1.14.13.jar>"` if dynamic Mockito agent attach is restricted.)*

Run Python graph benchmarks & market microstructure diagnostics:
```bash
python scripts/test_graph_collusion_failures.py
python scripts/analyze_real_market_diagnostics.py
```

Run Docker/Testcontainers integration tests:
```bash
./mvnw test -Dtest="TradeIntegrationTest,PostgresPersistenceIntegrationTest,AlertPersistenceIntegrationTest,TradeKafkaIntegrationTest"
```

---

## Technology Stack

| Layer | Technology |
|---|---|
| API Framework | Spring Boot 3.2.5 (Java 17) |
| Persistence | PostgreSQL 18, Spring Data JPA, Flyway (`V1`–`V4`) |
| Caching / Idempotency | Redis 7 (`SET NX EX`) |
| Event Streaming | Apache Kafka 3.7, Spring Kafka |
| Real-Time Alerts | Spring WebSocket (raw WS) |
| QA & Validation Sandbox | Versioned `RuleSpec` Engine, Isolated `SurveillanceState`, ATL/BTL Replay Harness, Shadow Mode |
| Batch & Graph Analytics | PySpark, Databricks Community Edition, NetworkX, Louvain (Newman-normalized + overlapping windows) |
| On-Prem RAG & Grounding | Ollama (`llama3.1:8b`, `nomic-embed-text`), Hybrid Dense+Lexical `InMemoryVectorStore`, Verbatim Citation Check |
| Real-Market Test Feeds | Binance Public `aggTrades` + Yahoo Finance `1m` Equities (`data/real_market/`) |
| Testing | JUnit 5, Mockito, Testcontainers, Spring Kafka Test (`@EmbeddedKafka`), Pyflakes |
| Build | Maven Wrapper (`mvnw`) |
