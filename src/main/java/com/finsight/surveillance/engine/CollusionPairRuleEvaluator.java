package com.finsight.surveillance.engine;

import com.finsight.event.TradeCreatedEvent;
import com.finsight.surveillance.SurveillanceAlert;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Streaming cross-account collusion / split-wash detector (bridges batch graph
 * collusion detection from spark/trade_analysis.py into real-time Kafka evaluation).
 *
 * <p>Guards against liquid-market hairballs via {@code collusionMaxParticipants}:
 * if more than N distinct traders are active on the symbol within the short window,
 * opposite-side matches are treated as normal market liquidity rather than collusion.
 */
public class CollusionPairRuleEvaluator implements RuleEvaluator {

    @Override
    public RuleType supportedType() {
        return RuleType.COLLUSION_PAIR;
    }

    @Override
    public Optional<SurveillanceAlert> evaluate(TradeCreatedEvent event, RuleSpec spec, SurveillanceState state) {
        long windowSecs = spec.getCollusionWindowSeconds() != null ? spec.getCollusionWindowSeconds() : 120L;
        double priceTolPct = spec.getCollusionPriceTolerancePct() != null ? spec.getCollusionPriceTolerancePct() : 0.25;
        int maxParticipants = spec.getCollusionMaxParticipants() != null ? spec.getCollusionMaxParticipants() : 8;
        Instant ts = event.getTimestamp() != null ? event.getTimestamp() : Instant.now();

        Optional<SurveillanceState.SymbolFillRecord> match = state.findAndRecordCollusionPair(
                event, ts, Duration.ofSeconds(windowSecs), priceTolPct, maxParticipants
        );

        if (match.isEmpty()) {
            return Optional.empty();
        }

        SurveillanceState.SymbolFillRecord peer = match.get();
        String desc = String.format(
                "Cross-account collusion candidate on %s: %s (%s qty=%s @ %s) matched opposite %s (%s qty=%s @ %s) within %ds",
                event.getSymbol(),
                event.getTraderId(), event.getSide(), event.getQuantity(), event.getPrice(),
                peer.traderId(), peer.side(), peer.quantity(), peer.price(),
                windowSecs
        );

        return Optional.of(new SurveillanceAlert(
                event.getTradeId(), event.getTraderId(), event.getSymbol(),
                spec.getRuleName(), spec.getSeverity(), desc,
                event.getPrice(), event.getQuantity(), ts
        ));
    }
}
