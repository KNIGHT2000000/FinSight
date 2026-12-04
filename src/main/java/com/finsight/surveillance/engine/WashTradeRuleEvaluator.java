package com.finsight.surveillance.engine;

import com.finsight.event.TradeCreatedEvent;
import com.finsight.surveillance.SurveillanceAlert;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Challenger rule implementing FATF Wash Trading detection (01_fatf_wash_trading.md):
 * flags when the same traderId appears on opposite sides (BUY and SELL) for the same
 * symbol within a configurable time window and price tolerance percentage.
 */
public class WashTradeRuleEvaluator implements RuleEvaluator {

    @Override
    public RuleType supportedType() {
        return RuleType.WASH_TRADE;
    }

    @Override
    public Optional<SurveillanceAlert> evaluate(TradeCreatedEvent event, RuleSpec spec, SurveillanceState state) {
        long windowSecs = spec.getWashTradeWindowSeconds() != null ? spec.getWashTradeWindowSeconds() : 300L;
        double tolerancePct = spec.getWashTradePriceTolerancePct() != null ? spec.getWashTradePriceTolerancePct() : 0.50;
        Instant ts = event.getTimestamp() != null ? event.getTimestamp() : Instant.now();

        Optional<SurveillanceState.FillRecord> match = state.findAndRecordWashMatch(
                event, ts, Duration.ofSeconds(windowSecs), tolerancePct
        );

        if (match.isEmpty()) {
            return Optional.empty();
        }

        SurveillanceState.FillRecord prior = match.get();
        String desc = String.format(
                "Potential wash trade: %s executed %s %s @ %s within %ds of opposite %s (tradeId=%s @ %s)",
                event.getTraderId(), event.getSide(), event.getSymbol(), event.getPrice(),
                windowSecs, prior.side(), prior.tradeId(), prior.price()
        );

        return Optional.of(new SurveillanceAlert(
                event.getTradeId(), event.getTraderId(), event.getSymbol(),
                spec.getRuleName(), spec.getSeverity(), desc,
                event.getPrice(), event.getQuantity(), ts
        ));
    }
}
