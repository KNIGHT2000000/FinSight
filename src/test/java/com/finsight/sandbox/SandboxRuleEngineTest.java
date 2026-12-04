package com.finsight.sandbox;

import com.finsight.event.TradeCreatedEvent;
import com.finsight.model.TradeSide;
import com.finsight.sandbox.dto.ComparisonReport;
import com.finsight.sandbox.dto.ReplayRequest;
import com.finsight.sandbox.dto.ReplayTradeEvent;
import com.finsight.surveillance.SurveillanceAlert;
import com.finsight.surveillance.engine.*;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.JpaRepository;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Hermetic unit & governance tests for the Phase 4 Champion-Challenger Sandbox engine.
 */
class SandboxRuleEngineTest {

    private final RuleEnginePipeline pipeline = new RuleEnginePipeline();
    private final ReplaySandboxService replayService = ReplaySandboxService.standalone();
    private final DraftRuleCompiler draftCompiler = new DraftRuleCompiler();

    @Test
    @DisplayName("GOVERNANCE: DraftRuleCompiler must have NO JPA repository dependencies")
    void draftCompilerHasNoRepositoryDependencies() {
        for (Field field : DraftRuleCompiler.class.getDeclaredFields()) {
            assertFalse(JpaRepository.class.isAssignableFrom(field.getType()),
                    "DraftRuleCompiler must remain stateless with zero repository access");
            assertFalse(field.getType().getSimpleName().endsWith("Repository"));
        }
    }

    @Test
    @DisplayName("DraftRuleCompiler translates wash-trading and adaptive z-score text into DRAFT specs")
    void draftCompilerParsesTypologySuggestions() {
        RuleSpec wash = draftCompiler.compileDraft(
                "Flag trades where the same trader executes BUY and SELL on same symbol within 5 minutes",
                "01_fatf_wash_trading.md"
        );
        assertEquals(RuleMode.DRAFT, wash.getMode());
        assertEquals(RuleType.WASH_TRADE, wash.getRuleType());
        assertEquals(300L, wash.getWashTradeWindowSeconds());

        RuleSpec adaptive = draftCompiler.compileDraft(
                "Flag trades with z-score above 2.0 relative to trader baseline",
                "spark/trade_analysis.py"
        );
        assertEquals(RuleMode.DRAFT, adaptive.getMode());
        assertEquals(RuleType.ADAPTIVE_VOLUME_ZSCORE, adaptive.getRuleType());
        assertEquals(2.0, adaptive.getZScoreThreshold());
    }

    @Test
    @DisplayName("Adaptive Volume Challenger catches BRK-A high-notional low-share trade missed by static 5000-share Champion")
    void adaptiveRuleCatchesHighPriceLowShareNotionalSpike() {
        TradeCreatedEvent brkaBlock = new TradeCreatedEvent(
                10L, "BRK-A", TradeSide.BUY, 10L, new BigDecimal("872760.00"), "TRADER_INST", Instant.now()
        );

        List<SurveillanceAlert> champ = pipeline.evaluateAll(
                brkaBlock, List.of(RuleSpec.defaultChampionVolume()), new SurveillanceState(), true
        );
        List<SurveillanceAlert> chal = pipeline.evaluateAll(
                brkaBlock, List.of(RuleSpec.defaultChallengerAdaptiveVolume()), new SurveillanceState(), true
        );

        assertTrue(champ.isEmpty(), "Static 5000-share Champion misses $8.72M BRK-A trade");
        assertEquals(1, chal.size(), "Adaptive notional Challenger must catch $8.72M BRK-A trade");
        assertEquals("ADAPTIVE_VOLUME_ANOMALY", chal.get(0).getRuleName());
    }

    @Test
    @DisplayName("Cooldown Velocity Challenger coalesces micro-sweeps and prevents alert storms")
    void cooldownVelocityCoalescesSweepsAndSuppressesStorms() {
        Instant t0 = Instant.parse("2026-12-04T10:00:00Z");
        List<TradeCreatedEvent> events = new ArrayList<>();
        long id = 1L;

        // 1 parent order sweeping 8 resting fills within 12ms -> should coalesce into 1 logical order
        for (int i = 0; i < 8; i++) {
            events.add(new TradeCreatedEvent(
                    id++, "BTCUSDT", TradeSide.BUY, 100L, new BigDecimal("51570.00"),
                    "ALGO_SWEEP", t0.plusMillis(i * 2)
            ));
        }

        SurveillanceState champState = new SurveillanceState();
        SurveillanceState chalState = new SurveillanceState();
        int champAlerts = 0;
        int chalAlerts = 0;

        for (TradeCreatedEvent e : events) {
            champAlerts += pipeline.evaluateAll(e, List.of(RuleSpec.defaultChampionVelocity()), champState, true).size();
            chalAlerts += pipeline.evaluateAll(e, List.of(RuleSpec.defaultChallengerCooldownVelocity()), chalState, true).size();
        }

        assertEquals(4, champAlerts, "Legacy Champion triggers 4 redundant CRITICAL alerts on 1 single 14ms sweep");
        assertEquals(0, chalAlerts, "Sweep-aware Challenger recognizes 8 micro-fills as 1 logical order");
    }

    @Test
    @DisplayName("Cooldown Velocity Challenger handles out-of-order timestamps safely")
    void cooldownVelocityHandlesOutOfOrderEvents() {
        Instant base = Instant.parse("2026-12-04T10:00:00Z");
        RuleSpec spec = RuleSpec.defaultChallengerCooldownVelocity();
        SurveillanceState state = new SurveillanceState();

        // 4 events at t+0..3s, then an old event from t-120s arriving late, then 1 event at t+4s
        List<TradeCreatedEvent> stream = List.of(
                new TradeCreatedEvent(1L, "AAPL", TradeSide.BUY, 100L, new BigDecimal("185"), "T_OOO", base),
                new TradeCreatedEvent(2L, "AAPL", TradeSide.BUY, 100L, new BigDecimal("185"), "T_OOO", base.plusSeconds(1)),
                new TradeCreatedEvent(3L, "AAPL", TradeSide.BUY, 100L, new BigDecimal("185"), "T_OOO", base.plusSeconds(2)),
                new TradeCreatedEvent(4L, "AAPL", TradeSide.BUY, 100L, new BigDecimal("185"), "T_OOO", base.plusSeconds(3)),
                new TradeCreatedEvent(5L, "AAPL", TradeSide.BUY, 100L, new BigDecimal("185"), "T_OOO", base.minusSeconds(120)),
                new TradeCreatedEvent(6L, "AAPL", TradeSide.BUY, 100L, new BigDecimal("185"), "T_OOO", base.plusSeconds(4))
        );

        int alerts = 0;
        for (TradeCreatedEvent e : stream) {
            alerts += pipeline.evaluateAll(e, List.of(spec), state, true).size();
        }
        assertEquals(1, alerts, "TreeMap window must evict late t-120s event and still fire cleanly on 5th in-window trade");
    }

    @Test
    @DisplayName("Deterministic Replay & ATL/BTL Sweep proves Challenger superiority over Champion")
    void deterministicReplayAndSweepProvesImprovement() {
        Instant t0 = Instant.parse("2026-12-04T09:30:00Z");
        List<ReplayTradeEvent> tape = new ArrayList<>();
        long id = 1L;

        // 1. Institutional desk routinely trading 6000 shares of cheap stock $10 -> Normal flow (Champion FPs!)
        for (int i = 0; i < 8; i++) {
            tape.add(new ReplayTradeEvent(
                    id++, "F", TradeSide.BUY, 6000L, new BigDecimal("10.00"),
                    "INST_DESK", t0.plus(i * 2L, ChronoUnit.MINUTES), false, null
            ));
        }

        // 2. Retail trader baseline: 6 small trades of 50 shares AAPL ($180)
        for (int i = 0; i < 6; i++) {
            tape.add(new ReplayTradeEvent(
                    id++, "AAPL", TradeSide.BUY, 50L, new BigDecimal("180.00"),
                    "RETAIL_01", t0.plus(i * 3L, ChronoUnit.MINUTES), false, null
            ));
        }

        // 3. True Abuse A: Retail trader spikes to 2000 shares AAPL ($360k, z >> 2.5, < 5000 shares!)
        long retailSpikeId = id++;
        tape.add(new ReplayTradeEvent(
                retailSpikeId, "AAPL", TradeSide.BUY, 2000L, new BigDecimal("180.00"),
                "RETAIL_01", t0.plus(30, ChronoUnit.MINUTES), true, "RETAIL_ANOMALY_SPIKE"
        ));

        // 4. True Abuse B: Wash trading pair (same trader BUY then SELL NVDA within 30s at near-identical price)
        tape.add(new ReplayTradeEvent(
                id++, "NVDA", TradeSide.BUY, 400L, new BigDecimal("125.00"),
                "WASH_ACTOR", t0.plus(40, ChronoUnit.MINUTES), false, null
        ));
        long washSellId = id++;
        tape.add(new ReplayTradeEvent(
                washSellId, "NVDA", TradeSide.SELL, 400L, new BigDecimal("125.10"),
                "WASH_ACTOR", t0.plus(40, ChronoUnit.MINUTES).plusSeconds(20), true, "WASH_TRADE"
        ));

        ReplayRequest req = new ReplayRequest(
                "qa-synthetic-proof",
                tape,
                null,
                RuleEnginePipeline.defaultChampionSpecs(),
                RuleEnginePipeline.defaultChallengerSpecs(),
                "chal-adaptive-vol-v1",
                "zScoreThreshold",
                List.of(1.5, 2.5, 4.0)
        );

        ComparisonReport report = replayService.runReplay(req);

        assertEquals(0, report.champion().truePositives());
        assertEquals(8, report.champion().falsePositives());
        assertEquals(2, report.challenger().truePositives());
        assertEquals(0, report.challenger().falsePositives());
        assertEquals(1.0, report.challenger().f1Score(), 0.001);
        assertEquals(100.0, report.falsePositiveReductionPct(), 0.1);
        assertTrue(report.caughtByChallengerMissedByChampion().containsAll(List.of(retailSpikeId, washSellId)));
        assertEquals("PROMOTE_RECOMMENDED", report.verdict());
        assertEquals(3, report.atlBtlSweep().size());
    }

    @Test
    @DisplayName("Hardened BigDecimal & COLLUSION_PAIR catch fractional ticks and split-account wash")
    void bigDecimalAndCollusionPairCatchSplitWash() {
        Instant t0 = Instant.parse("2026-12-04T10:00:00Z");
        SurveillanceState state = new SurveillanceState();

        // 1. Fractional crypto tick (0.002 BTC @ $51,570) executes without truncation
        TradeCreatedEvent btcTick = new TradeCreatedEvent(
                501L, "BTCUSDT", TradeSide.BUY, new BigDecimal("0.00200000"),
                new BigDecimal("51570.00"), "CRYPTO_DESK", t0
        );
        assertDoesNotThrow(() -> pipeline.evaluateAll(btcTick, RuleEnginePipeline.defaultChallengerSpecs(), state, true));

        // 2. Split-account wash (ACCT_A buys, ACCT_B sells within 10s at 0.04% spread)
        TradeCreatedEvent legA = new TradeCreatedEvent(
                601L, "MICRO", TradeSide.BUY, new BigDecimal("400"), new BigDecimal("25.00"), "ACCT_A", t0
        );
        TradeCreatedEvent legB = new TradeCreatedEvent(
                602L, "MICRO", TradeSide.SELL, new BigDecimal("400"), new BigDecimal("25.01"), "ACCT_B", t0.plusSeconds(10)
        );
        pipeline.evaluateAll(legA, List.of(RuleSpec.defaultChallengerCollusionPair()), state, true);
        List<SurveillanceAlert> alerts = pipeline.evaluateAll(legB, List.of(RuleSpec.defaultChallengerCollusionPair()), state, true);
        assertEquals(1, alerts.size());
        assertEquals("COLLUSION_PAIR_CANDIDATE", alerts.get(0).getRuleName());
    }
}
