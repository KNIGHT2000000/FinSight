package com.finsight.sandbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finsight.model.TradeSide;
import com.finsight.sandbox.dto.*;
import com.finsight.surveillance.SurveillanceAlert;
import com.finsight.surveillance.engine.RuleEnginePipeline;
import com.finsight.surveillance.engine.RuleSpec;
import com.finsight.surveillance.engine.SurveillanceState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Deterministic Scenario Replay & Champion-Challenger Proof Engine.
 *
 * <p>Runs Champion and Challenger rules in completely isolated {@link SurveillanceState}
 * sandboxes against labeled historical or synthetic trade tapes, computes confusion-matrix
 * proof metrics (Precision, Recall, F1, False-Positive Reduction), and optionally executes
 * Above-the-Line / Below-the-Line (ATL/BTL) parameter sensitivity sweeps.
 */
@Service
public class ReplaySandboxService {

    private static final Logger log = LoggerFactory.getLogger(ReplaySandboxService.class);

    private final RuleEnginePipeline pipeline;
    private final RuleRegistryService ruleRegistryService;
    private final SandboxReplayRunRepository replayRunRepository;
    private final ObjectMapper objectMapper;

    @Autowired
    public ReplaySandboxService(
            RuleEnginePipeline pipeline,
            RuleRegistryService ruleRegistryService,
            SandboxReplayRunRepository replayRunRepository,
            ObjectMapper objectMapper) {
        this.pipeline = pipeline;
        this.ruleRegistryService = ruleRegistryService;
        this.replayRunRepository = replayRunRepository;
        this.objectMapper = objectMapper;
    }

    /** Factory for fast hermetic tests & standalone real-market benchmarks without Spring/DB. */
    public static ReplaySandboxService standalone() {
        return new ReplaySandboxService(new RuleEnginePipeline(), null, null, new ObjectMapper());
    }

    public ComparisonReport runReplay(ReplayRequest request) {
        List<ReplayTradeEvent> events = resolveEvents(request);
        if (events.isEmpty()) {
            throw new IllegalArgumentException("Replay request contains no trade events");
        }

        List<RuleSpec> champions = (request.championRules() != null && !request.championRules().isEmpty())
                ? request.championRules()
                : (ruleRegistryService != null ? ruleRegistryService.getActiveChampionSpecs() : RuleEnginePipeline.defaultChampionSpecs());

        List<RuleSpec> challengers = (request.challengerRules() != null && !request.challengerRules().isEmpty())
                ? request.challengerRules()
                : (ruleRegistryService != null ? ruleRegistryService.getActiveChallengerSpecs() : RuleEnginePipeline.defaultChallengerSpecs());

        EvaluationMetrics champMetrics = evaluatePipeline(events, champions);
        EvaluationMetrics chalMetrics = evaluatePipeline(events, challengers);

        Set<Long> caughtByChalMissedByChamp = new LinkedHashSet<>(chalMetrics.flaggedAbuseTradeIds());
        caughtByChalMissedByChamp.removeAll(champMetrics.flaggedAbuseTradeIds());

        Set<Long> eliminatedFPs = new LinkedHashSet<>(champMetrics.falsePositiveTradeIds());
        eliminatedFPs.removeAll(chalMetrics.falsePositiveTradeIds());

        Set<Long> allAbuseIds = events.stream()
                .filter(ReplayTradeEvent::groundTruthAbuse)
                .map(ReplayTradeEvent::tradeId)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        Set<Long> missedByBoth = new LinkedHashSet<>(allAbuseIds);
        missedByBoth.removeAll(champMetrics.flaggedAbuseTradeIds());
        missedByBoth.removeAll(chalMetrics.flaggedAbuseTradeIds());

        double fpReductionPct = champMetrics.falsePositives() > 0
                ? ((double) (champMetrics.falsePositives() - chalMetrics.falsePositives()) / champMetrics.falsePositives()) * 100.0
                : 0.0;
        double recallDelta = chalMetrics.recall() - champMetrics.recall();
        double f1Delta = chalMetrics.f1Score() - champMetrics.f1Score();

        String verdict;
        String verdictReason;
        boolean acceptableNoise = chalMetrics.falsePositives() <= champMetrics.falsePositives()
                || chalMetrics.precision() >= 0.50;
        if ((f1Delta > 0.01 && acceptableNoise) || (recallDelta >= 0.0 && fpReductionPct >= 10.0)) {
            verdict = "PROMOTE_RECOMMENDED";
            verdictReason = String.format(
                    "Challenger improved F1 by %+.3f (recall %+.3f, FP reduction %.1f%%).",
                    f1Delta, recallDelta, fpReductionPct);
        } else if (recallDelta > 0.0 || f1Delta > 0.0) {
            verdict = "NEEDS_TUNING";
            verdictReason = String.format(
                    "Challenger raised recall by %+.3f (precision %.3f) with %d false positives vs Champion %d; run ATL/BTL sweep.",
                    recallDelta, chalMetrics.precision(), chalMetrics.falsePositives(), champMetrics.falsePositives());
        } else {
            verdict = "NO_GAIN_OVER_CHAMPION";
            verdictReason = String.format(
                    "Challenger F1 delta (%+.3f) did not outperform Champion.", f1Delta);
        }

        List<SweepPointResult> sweepResults = runAtlBtlSweep(events, challengers, request);

        String runId = UUID.randomUUID().toString();
        String datasetName = request.datasetName() != null && !request.datasetName().isBlank()
                ? request.datasetName()
                : "ad-hoc-replay";

        ComparisonReport report = new ComparisonReport(
                runId,
                datasetName,
                champMetrics,
                chalMetrics,
                caughtByChalMissedByChamp,
                eliminatedFPs,
                missedByBoth,
                round2(fpReductionPct),
                round4(recallDelta),
                round4(f1Delta),
                verdict,
                verdictReason,
                sweepResults
        );

        persistRunIfConfigured(report);
        return report;
    }

    public EvaluationMetrics evaluatePipeline(List<ReplayTradeEvent> events, List<RuleSpec> specs) {
        SurveillanceState state = new SurveillanceState(50_000);
        Map<String, Long> alertsByRule = new LinkedHashMap<>();
        Set<Long> flaggedTradeIds = new LinkedHashSet<>();

        long totalAlerts = 0;
        long startNs = System.nanoTime();

        for (ReplayTradeEvent event : events) {
            List<SurveillanceAlert> alerts = pipeline.evaluateAll(
                    event.toTradeCreatedEvent(), specs, state, true
            );
            if (!alerts.isEmpty()) {
                flaggedTradeIds.add(event.tradeId());
                totalAlerts += alerts.size();
                for (SurveillanceAlert alert : alerts) {
                    alertsByRule.merge(alert.getRuleName(), 1L, Long::sum);
                }
            }
        }

        long elapsedNs = Math.max(1L, System.nanoTime() - startNs);
        double elapsedMs = elapsedNs / 1_000_000.0;
        double eventsPerSec = events.size() / (elapsedNs / 1_000_000_000.0);

        long tp = 0, fp = 0, fn = 0, tn = 0, labeledAbuse = 0;
        Set<Long> tpIds = new LinkedHashSet<>();
        Set<Long> fpIds = new LinkedHashSet<>();

        for (ReplayTradeEvent event : events) {
            boolean flagged = flaggedTradeIds.contains(event.tradeId());
            if (event.groundTruthAbuse()) {
                labeledAbuse++;
                if (flagged) {
                    tp++;
                    tpIds.add(event.tradeId());
                } else {
                    fn++;
                }
            } else {
                if (flagged) {
                    fp++;
                    fpIds.add(event.tradeId());
                } else {
                    tn++;
                }
            }
        }

        double precision = (tp + fp) > 0 ? (double) tp / (tp + fp) : 0.0;
        double recall = (tp + fn) > 0 ? (double) tp / (tp + fn) : 0.0;
        double f1 = (precision + recall) > 0 ? (2.0 * precision * recall) / (precision + recall) : 0.0;
        double fpr = (fp + tn) > 0 ? (double) fp / (fp + tn) : 0.0;

        return new EvaluationMetrics(
                events.size(),
                labeledAbuse,
                totalAlerts,
                flaggedTradeIds.size(),
                tp, fp, fn, tn,
                round4(precision),
                round4(recall),
                round4(f1),
                round4(fpr),
                round2(elapsedMs),
                round2(eventsPerSec),
                alertsByRule,
                tpIds,
                fpIds
        );
    }

    private List<SweepPointResult> runAtlBtlSweep(
            List<ReplayTradeEvent> events,
            List<RuleSpec> baseChallengers,
            ReplayRequest request) {

        if (request.sweepParameter() == null || request.sweepValues() == null || request.sweepValues().isEmpty()) {
            return List.of();
        }

        String targetRuleId = request.sweepTargetRuleId();
        List<SweepPointResult> results = new ArrayList<>();

        for (Double val : request.sweepValues()) {
            if (val == null) continue;
            List<RuleSpec> tweaked = new ArrayList<>(baseChallengers.size());
            String matchedRuleId = targetRuleId;

            for (RuleSpec spec : baseChallengers) {
                boolean shouldOverride = targetRuleId == null
                        || targetRuleId.isBlank()
                        || targetRuleId.equals(spec.getRuleId());
                if (shouldOverride) {
                    try {
                        tweaked.add(spec.copyWithOverride(request.sweepParameter(), val));
                        if (matchedRuleId == null) matchedRuleId = spec.getRuleId();
                    } catch (IllegalArgumentException ignored) {
                        tweaked.add(spec);
                    }
                } else {
                    tweaked.add(spec);
                }
            }

            EvaluationMetrics metrics = evaluatePipeline(events, tweaked);
            results.add(new SweepPointResult(matchedRuleId, request.sweepParameter(), val, metrics));
        }
        return results;
    }

    private List<ReplayTradeEvent> resolveEvents(ReplayRequest request) {
        if (request.events() != null && !request.events().isEmpty()) {
            return request.events();
        }
        if (request.csvContent() != null && !request.csvContent().isBlank()) {
            return parseCsvEvents(request.csvContent());
        }
        return List.of();
    }

    /**
     * Parses labeled replay CSVs or standard FinSight trade CSVs (such as spark/sample_trades.csv).
     * Supported header columns (order-flexible):
     * id/tradeId/trade_id, symbol, side, quantity, price, trader_id/traderId, timestamp,
     * ground_truth_abuse/is_abuse, abuse_label.
     */
    public List<ReplayTradeEvent> parseCsvEvents(String csvContent) {
        String[] lines = csvContent.split("\\r?\\n");
        if (lines.length < 2) {
            return List.of();
        }

        String[] headers = lines[0].split(",");
        Map<String, Integer> colIdx = new HashMap<>();
        for (int i = 0; i < headers.length; i++) {
            colIdx.put(headers[i].trim().toLowerCase(Locale.ROOT), i);
        }

        List<ReplayTradeEvent> events = new ArrayList<>(lines.length - 1);
        long fallbackId = 1L;
        for (int r = 1; r < lines.length; r++) {
            String line = lines[r].trim();
            if (line.isEmpty()) continue;
            String[] cols = line.split(",", -1);

            Long id = parseLong(getCol(cols, colIdx, "trade_id", "tradeid", "id"), fallbackId++);
            String symbol = getCol(cols, colIdx, "symbol");
            String sideStr = getCol(cols, colIdx, "side");
            TradeSide side = "SELL".equalsIgnoreCase(sideStr) ? TradeSide.SELL : TradeSide.BUY;
            BigDecimal qty = parseDecimal(getCol(cols, colIdx, "quantity", "raw_quantity", "volume"), BigDecimal.ONE);
            BigDecimal price = parseDecimal(getCol(cols, colIdx, "price", "close"), BigDecimal.ONE);
            String traderId = getCol(cols, colIdx, "trader_id", "traderid");
            if (traderId == null || traderId.isBlank()) traderId = "MARKET_TAPE";
            Instant ts = parseInstant(getCol(cols, colIdx, "timestamp", "event_time"));
            boolean isAbuse = Boolean.parseBoolean(getCol(cols, colIdx, "ground_truth_abuse", "is_abuse", "abuse"));
            String label = getCol(cols, colIdx, "abuse_label", "label");

            events.add(new ReplayTradeEvent(id, symbol, side, qty, price, traderId, ts, isAbuse, label));
        }
        return events;
    }

    public List<SandboxReplayRunEntity> getRecentRuns() {
        if (replayRunRepository == null) return List.of();
        return replayRunRepository.findTop20ByOrderByCreatedAtDesc();
    }

    private void persistRunIfConfigured(ComparisonReport report) {
        if (replayRunRepository == null) return;
        try {
            SandboxReplayRunEntity entity = new SandboxReplayRunEntity();
            entity.setRunId(report.runId());
            entity.setDatasetName(report.datasetName());
            entity.setTotalEvents(report.champion().totalEvents());
            entity.setDurationMs((long) (report.champion().evalTimeMs() + report.challenger().evalTimeMs()));
            entity.setVerdict(report.verdict());
            entity.setChampionSummaryJson(objectMapper.writeValueAsString(report.champion()));
            entity.setChallengerSummaryJson(objectMapper.writeValueAsString(report.challenger()));
            entity.setComparisonReportJson(objectMapper.writeValueAsString(report));
            replayRunRepository.save(entity);
        } catch (JsonProcessingException e) {
            log.warn("Could not serialize replay run {} for DB persistence: {}", report.runId(), e.getMessage());
        } catch (Exception e) {
            log.warn("Failed to persist replay run {}: {}", report.runId(), e.getMessage());
        }
    }

    private String getCol(String[] cols, Map<String, Integer> idxMap, String... aliases) {
        for (String alias : aliases) {
            Integer idx = idxMap.get(alias);
            if (idx != null && idx < cols.length) {
                return cols[idx].trim();
            }
        }
        return null;
    }

    private Long parseLong(String s, long def) {
        if (s == null || s.isBlank()) return def;
        try { return Long.parseLong(s); } catch (NumberFormatException e) { return def; }
    }

    private BigDecimal parseDecimal(String s, BigDecimal def) {
        if (s == null || s.isBlank()) return def;
        try { return new BigDecimal(s); } catch (NumberFormatException e) { return def; }
    }

    private Instant parseInstant(String s) {
        if (s == null || s.isBlank()) return Instant.now();
        try { return Instant.parse(s); } catch (Exception e) { return Instant.now(); }
    }

    private double round2(double v) { return Math.round(v * 100.0) / 100.0; }
    private double round4(double v) { return Math.round(v * 10000.0) / 10000.0; }
}
