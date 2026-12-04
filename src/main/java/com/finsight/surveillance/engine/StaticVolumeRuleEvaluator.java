package com.finsight.surveillance.engine;

import com.finsight.event.TradeCreatedEvent;
import com.finsight.surveillance.SurveillanceAlert;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

/**
 * Legacy Champion rule: triggers when raw quantity >= configured threshold.
 */
public class StaticVolumeRuleEvaluator implements RuleEvaluator {

    @Override
    public RuleType supportedType() {
        return RuleType.STATIC_VOLUME;
    }

    @Override
    public Optional<SurveillanceAlert> evaluate(TradeCreatedEvent event, RuleSpec spec, SurveillanceState state) {
        long threshold = spec.getVolumeThreshold() != null ? spec.getVolumeThreshold() : 5000L;
        if (event.getQuantity() != null && event.getQuantity().compareTo(BigDecimal.valueOf(threshold)) >= 0) {
            Instant ts = event.getTimestamp() != null ? event.getTimestamp() : Instant.now();
            String qtyStr = event.getQuantity().stripTrailingZeros().toPlainString();
            String desc = String.format("Trade quantity %s exceeds block threshold of %d shares",
                    qtyStr, threshold);
            return Optional.of(new SurveillanceAlert(
                    event.getTradeId(), event.getTraderId(), event.getSymbol(),
                    spec.getRuleName(), spec.getSeverity(), desc,
                    event.getPrice(), event.getQuantity(), ts
            ));
        }
        return Optional.empty();
    }
}
