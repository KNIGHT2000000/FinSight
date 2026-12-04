package com.finsight.surveillance;

import com.finsight.event.TradeCreatedEvent;
import com.finsight.sandbox.RuleRegistryService;
import com.finsight.sandbox.ShadowEvaluationService;
import com.finsight.surveillance.engine.RuleEnginePipeline;
import com.finsight.surveillance.engine.RuleSpec;
import com.finsight.surveillance.engine.SurveillanceState;
import com.finsight.websocket.AlertWebSocketHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.stream.Collectors;

/**
 * Real-time trade surveillance consumer listening to 'trades.created' Kafka topic.
 * Evaluates streaming trade events against active Champion rule specs and runs
 * Shadow-Mode Challenger evaluation in parallel without affecting live alerts.
 */
@Component
public class SurveillanceConsumer {

    private static final Logger log = LoggerFactory.getLogger(SurveillanceConsumer.class);

    public static final long     VOLUME_THRESHOLD               = 5000L;
    public static final int      VELOCITY_TRADE_COUNT_THRESHOLD = 5;
    public static final Duration VELOCITY_WINDOW                = Duration.ofSeconds(60);
    private static final int     MAX_ALERT_BUFFER_SIZE          = 10_000;

    // Bounded thread-safe in-memory alert buffer for compliance inspection & test assertion
    private final ConcurrentLinkedQueue<SurveillanceAlert> alertBuffer = new ConcurrentLinkedQueue<>();

    // Isolated Champion evaluation state
    private final SurveillanceState championState = new SurveillanceState();

    private final AlertPersistenceService alertPersistenceService;
    private final AlertWebSocketHandler   alertWebSocketHandler;
    private final RuleEnginePipeline      ruleEnginePipeline;
    private final RuleRegistryService     ruleRegistryService;
    private final ShadowEvaluationService shadowEvaluationService;

    public SurveillanceConsumer(AlertPersistenceService alertPersistenceService,
                                AlertWebSocketHandler alertWebSocketHandler) {
        this(alertPersistenceService, alertWebSocketHandler, new RuleEnginePipeline(), null, null);
    }

    @Autowired
    public SurveillanceConsumer(AlertPersistenceService alertPersistenceService,
                                AlertWebSocketHandler alertWebSocketHandler,
                                RuleEnginePipeline ruleEnginePipeline,
                                RuleRegistryService ruleRegistryService,
                                ShadowEvaluationService shadowEvaluationService) {
        this.alertPersistenceService = alertPersistenceService;
        this.alertWebSocketHandler   = alertWebSocketHandler;
        this.ruleEnginePipeline      = ruleEnginePipeline != null ? ruleEnginePipeline : new RuleEnginePipeline();
        this.ruleRegistryService     = ruleRegistryService;
        this.shadowEvaluationService = shadowEvaluationService;
    }

    @KafkaListener(topics = "trades.created", groupId = "finsight-surveillance-group",
                   autoStartup = "${spring.kafka.listener.auto-startup:true}")
    public void processTradeCreated(TradeCreatedEvent event) {
        if (event == null || event.getTradeId() == null) {
            log.warn("Received malformed or null TradeCreatedEvent from Kafka");
            return;
        }

        log.info("Surveillance engine processing TradeCreatedEvent: tradeId={}, symbol={}, quantity={}, price={}, traderId={}",
                event.getTradeId(), event.getSymbol(), event.getQuantity(), event.getPrice(), event.getTraderId());

        List<RuleSpec> championSpecs = resolveChampionSpecs();
        List<SurveillanceAlert> championAlerts = ruleEnginePipeline.evaluateAll(
                event, championSpecs, championState, true
        );

        for (SurveillanceAlert alert : championAlerts) {
            dispatchAlert(alert);
        }

        // Shadow-Mode Challenger evaluation (isolated — never impacts live alerts or WebSockets)
        if (shadowEvaluationService != null) {
            try {
                shadowEvaluationService.evaluateShadow(event, !championAlerts.isEmpty());
            } catch (Exception e) {
                log.error("Shadow-mode evaluation error for tradeId={}: {}", event.getTradeId(), e.getMessage());
            }
        }
    }

    private List<RuleSpec> resolveChampionSpecs() {
        if (ruleRegistryService != null) {
            try {
                return ruleRegistryService.getActiveChampionSpecs();
            } catch (Exception e) {
                log.warn("Falling back to default Champion specs: {}", e.getMessage());
            }
        }
        return RuleEnginePipeline.defaultChampionSpecs();
    }

    // ── Alert dispatch: buffer → persist → broadcast ─────────────────────────

    private void dispatchAlert(SurveillanceAlert alert) {
        alertBuffer.add(alert);
        while (alertBuffer.size() > MAX_ALERT_BUFFER_SIZE) {
            alertBuffer.poll();
        }
        log.warn("[SURVEILLANCE ALERT] Rule: {} | Severity: {} | Trader: {} | Symbol: {} | TradeID: {} | {}",
                alert.getRuleName(), alert.getSeverity(), alert.getTraderId(),
                alert.getSymbol(), alert.getTradeId(), alert.getDescription());

        // Persist to PostgreSQL (idempotent — skips duplicate on Kafka redelivery)
        try {
            alertPersistenceService.persistAlert(alert);
        } catch (Exception e) {
            log.error("Failed to persist SurveillanceAlert [alertId={}]: {}", alert.getAlertId(), e.getMessage(), e);
        }

        // Push to connected WebSocket compliance clients
        try {
            alertWebSocketHandler.broadcastAlert(alert);
        } catch (Exception e) {
            log.error("Failed to broadcast SurveillanceAlert [alertId={}] via WebSocket: {}", alert.getAlertId(), e.getMessage(), e);
        }
    }

    // ── In-memory query accessors (used by tests & AlertController) ──────────

    public List<SurveillanceAlert> getAlerts() {
        return List.copyOf(alertBuffer);
    }

    public List<SurveillanceAlert> getAlertsByTraderId(String traderId) {
        if (traderId == null) return List.of();
        return alertBuffer.stream()
                .filter(a -> traderId.equalsIgnoreCase(a.getTraderId()))
                .collect(Collectors.toList());
    }

    public List<SurveillanceAlert> getAlertsByRule(String ruleName) {
        if (ruleName == null) return List.of();
        return alertBuffer.stream()
                .filter(a -> ruleName.equalsIgnoreCase(a.getRuleName()))
                .collect(Collectors.toList());
    }

    public void clearAlerts() {
        alertBuffer.clear();
        championState.clear();
    }
}
