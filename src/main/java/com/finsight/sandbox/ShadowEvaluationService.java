package com.finsight.sandbox;

import com.finsight.event.TradeCreatedEvent;
import com.finsight.sandbox.dto.ShadowDiffResponse;
import com.finsight.surveillance.SurveillanceAlert;
import com.finsight.surveillance.engine.RuleEnginePipeline;
import com.finsight.surveillance.engine.RuleSpec;
import com.finsight.surveillance.engine.SurveillanceState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Live Shadow-Mode Challenger evaluation service ("dark launch").
 *
 * <p>Evaluates every incoming {@link TradeCreatedEvent} against active {@code CHALLENGER}
 * rules in an isolated {@link SurveillanceState}. Shadow alerts are stored separately from
 * production {@code surveillance_alerts} and NEVER trigger WebSocket compliance broadcasts.
 */
@Service
public class ShadowEvaluationService {

    private static final Logger log = LoggerFactory.getLogger(ShadowEvaluationService.class);
    private static final int MAX_IN_MEMORY_SHADOW_ALERTS = 2000;

    private final RuleEnginePipeline pipeline;
    private final RuleRegistryService ruleRegistryService;
    private final ShadowEvaluationAlertRepository shadowRepository;
    private final SurveillanceState shadowState = new SurveillanceState();
    private final ConcurrentLinkedQueue<SurveillanceAlert> recentShadowBuffer = new ConcurrentLinkedQueue<>();

    public ShadowEvaluationService(
            RuleEnginePipeline pipeline,
            RuleRegistryService ruleRegistryService,
            ShadowEvaluationAlertRepository shadowRepository) {
        this.pipeline = pipeline;
        this.ruleRegistryService = ruleRegistryService;
        this.shadowRepository = shadowRepository;
    }

    /**
     * Evaluate Challenger rules in shadow mode. Always error-isolated from live surveillance.
     */
    @Transactional
    public List<SurveillanceAlert> evaluateShadow(TradeCreatedEvent event, boolean championMatched) {
        if (event == null || event.getTradeId() == null) {
            return List.of();
        }

        List<RuleSpec> challengers = ruleRegistryService.getActiveChallengerSpecs();
        List<SurveillanceAlert> shadowAlerts = pipeline.evaluateAll(event, challengers, shadowState, true);

        for (SurveillanceAlert alert : shadowAlerts) {
            recentShadowBuffer.add(alert);
            while (recentShadowBuffer.size() > MAX_IN_MEMORY_SHADOW_ALERTS) {
                recentShadowBuffer.poll();
            }
            persistShadowAlert(alert, challengers, championMatched);
        }
        return shadowAlerts;
    }

    public ShadowDiffResponse getShadowDiff() {
        List<ShadowEvaluationAlertEntity> recent = shadowRepository.findTop100ByOrderByCreatedAtDesc();
        long agreed = shadowRepository.countByChampionMatchedTrue();
        long challengerOnly = shadowRepository.countByChampionMatchedFalse();

        Map<String, Long> byRule = new LinkedHashMap<>();
        for (ShadowEvaluationAlertEntity e : recent) {
            byRule.merge(e.getRuleName(), 1L, Long::sum);
        }

        return new ShadowDiffResponse(
                agreed + challengerOnly,
                agreed,
                challengerOnly,
                byRule,
                recent
        );
    }

    public List<SurveillanceAlert> getInMemoryShadowAlerts() {
        return List.copyOf(recentShadowBuffer);
    }

    public void resetShadowState() {
        shadowState.clear();
        recentShadowBuffer.clear();
    }

    private void persistShadowAlert(SurveillanceAlert alert, List<RuleSpec> challengers, boolean championMatched) {
        try {
            if (shadowRepository.existsByEvalId(alert.getAlertId())) {
                return;
            }
            RuleSpec matchedSpec = challengers.stream()
                    .filter(s -> s.getRuleName().equals(alert.getRuleName()))
                    .findFirst()
                    .orElse(null);

            ShadowEvaluationAlertEntity entity = new ShadowEvaluationAlertEntity();
            entity.setEvalId(alert.getAlertId());
            entity.setRuleId(matchedSpec != null ? matchedSpec.getRuleId() : alert.getRuleName());
            entity.setRuleVersion(matchedSpec != null ? matchedSpec.getVersion() : 1);
            entity.setTradeId(alert.getTradeId());
            entity.setTraderId(alert.getTraderId() != null ? alert.getTraderId() : "UNKNOWN");
            entity.setSymbol(alert.getSymbol() != null ? alert.getSymbol() : "UNKNOWN");
            entity.setRuleName(alert.getRuleName());
            entity.setSeverity(alert.getSeverity());
            entity.setDescription(alert.getDescription());
            entity.setPrice(alert.getPrice());
            entity.setQuantity(alert.getQuantity());
            entity.setEventTime(alert.getTimestamp() != null ? alert.getTimestamp() : Instant.now());
            entity.setChampionMatched(championMatched);
            shadowRepository.save(entity);
        } catch (Exception e) {
            log.warn("Shadow alert persistence skipped [evalId={}]: {}", alert.getAlertId(), e.getMessage());
        }
    }
}
