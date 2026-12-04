package com.finsight.surveillance.engine;

import com.finsight.event.TradeCreatedEvent;
import com.finsight.surveillance.SurveillanceAlert;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Legacy Champion rule: sliding-window trade frequency without sweep coalescing or cooldown.
 */
public class StaticVelocityRuleEvaluator implements RuleEvaluator {

    @Override
    public RuleType supportedType() {
        return RuleType.STATIC_VELOCITY;
    }

    @Override
    public Optional<SurveillanceAlert> evaluate(TradeCreatedEvent event, RuleSpec spec, SurveillanceState state) {
        if (event.getTraderId() == null || event.getTraderId().isBlank()) {
            return Optional.empty();
        }
        int threshold = spec.getVelocityCountThreshold() != null ? spec.getVelocityCountThreshold() : 5;
        long windowSecs = spec.getVelocityWindowSeconds() != null ? spec.getVelocityWindowSeconds() : 60L;
        Duration window = Duration.ofSeconds(windowSecs);
        Instant ts = event.getTimestamp() != null ? event.getTimestamp() : Instant.now();

        int count = state.recordLegacyVelocity(event.getTraderId(), ts, window);
        if (count >= threshold) {
            String desc = String.format("Trader %s executed %d trades within %d seconds window (Threshold: %d)",
                    event.getTraderId(), count, window.toSeconds(), threshold);
            return Optional.of(new SurveillanceAlert(
                    event.getTradeId(), event.getTraderId(), event.getSymbol(),
                    spec.getRuleName(), spec.getSeverity(), desc,
                    event.getPrice(), event.getQuantity(), ts
            ));
        }
        return Optional.empty();
    }
}
