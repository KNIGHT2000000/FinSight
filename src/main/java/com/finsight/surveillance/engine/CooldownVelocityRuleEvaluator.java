package com.finsight.surveillance.engine;

import com.finsight.event.TradeCreatedEvent;
import com.finsight.surveillance.SurveillanceAlert;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Challenger velocity rule designed to eliminate two real-market failure modes:
 * 1. Micro-sweep false positives: multiple fills of a single parent order hitting
 *    resting book levels within <= sweepCoalesceMillis count as 1 logical order.
 * 2. Alert storms: after firing, per-trader cooldown suppresses duplicate CRITICAL
 *    alerts for alertCooldownSeconds.
 */
public class CooldownVelocityRuleEvaluator implements RuleEvaluator {

    @Override
    public RuleType supportedType() {
        return RuleType.COOLDOWN_VELOCITY;
    }

    @Override
    public Optional<SurveillanceAlert> evaluate(TradeCreatedEvent event, RuleSpec spec, SurveillanceState state) {
        if (event.getTraderId() == null || event.getTraderId().isBlank()) {
            return Optional.empty();
        }

        int threshold = spec.getVelocityCountThreshold() != null ? spec.getVelocityCountThreshold() : 5;
        long windowSecs = spec.getVelocityWindowSeconds() != null ? spec.getVelocityWindowSeconds() : 60L;
        long coalesceMs = spec.getSweepCoalesceMillis() != null ? spec.getSweepCoalesceMillis() : 50L;
        long cooldownSecs = spec.getAlertCooldownSeconds() != null ? spec.getAlertCooldownSeconds() : 30L;

        Instant ts = event.getTimestamp() != null ? event.getTimestamp() : Instant.now();
        String ruleKey = spec.getRuleId() != null ? spec.getRuleId() : spec.getRuleName();

        int logicalCount = state.recordCoalescedVelocity(
                ruleKey, event.getTraderId(), event.getSymbol(), event.getSide(),
                ts, Duration.ofSeconds(windowSecs), coalesceMs
        );

        if (logicalCount < threshold) {
            return Optional.empty();
        }

        if (!state.tryAcquireCooldown(ruleKey, event.getTraderId(), ts, Duration.ofSeconds(cooldownSecs))) {
            return Optional.empty();
        }

        String desc = String.format(
                "Trader %s executed %d logical orders (coalesced %dms sweeps) within %ds (Threshold: %d, Cooldown: %ds)",
                event.getTraderId(), logicalCount, coalesceMs, windowSecs, threshold, cooldownSecs
        );

        return Optional.of(new SurveillanceAlert(
                event.getTradeId(), event.getTraderId(), event.getSymbol(),
                spec.getRuleName(), spec.getSeverity(), desc,
                event.getPrice(), event.getQuantity(), ts
        ));
    }
}
