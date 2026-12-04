package com.finsight.surveillance.engine;

import com.finsight.event.TradeCreatedEvent;
import com.finsight.surveillance.SurveillanceAlert;

import java.time.Instant;
import java.util.Optional;

/**
 * Hardened Challenger rule normalizing across vastly different price/liquidity regimes
 * (e.g. BRK-A @ $870k/sh, Ford @ $11/sh, fractional BTCUSDT @ 0.002 BTC) by combining:
 * 1. Cold-start USD notional ceiling before trader baseline matures
 * 2. 30-min UTC intraday-slot-adjusted Welford z-score (suppresses 14:30Z open U-curve FPs).
 */
public class AdaptiveVolumeZScoreRuleEvaluator implements RuleEvaluator {

    @Override
    public RuleType supportedType() {
        return RuleType.ADAPTIVE_VOLUME_ZSCORE;
    }

    @Override
    public Optional<SurveillanceAlert> evaluate(TradeCreatedEvent event, RuleSpec spec, SurveillanceState state) {
        if (event.getQuantity() == null || event.getPrice() == null || event.getTraderId() == null) {
            return Optional.empty();
        }

        double notional = event.getPrice().doubleValue() * event.getQuantity().doubleValue();
        double notionalCap = spec.getNotionalThresholdUsd() != null
                ? spec.getNotionalThresholdUsd().doubleValue()
                : 500_000.0;
        double zLimit = spec.getZScoreThreshold() != null ? spec.getZScoreThreshold() : 2.5;
        int minSamples = spec.getMinBaselineSamples() != null ? spec.getMinBaselineSamples() : 5;
        boolean useSeasonality = !Boolean.FALSE.equals(spec.getUseTimeOfDaySeasonality());
        Instant ts = event.getTimestamp() != null ? event.getTimestamp() : Instant.now();

        SurveillanceState.ZScoreReading reading = state.evaluateAndUpdateNotional(
                event.getTraderId(), ts, notional, minSamples, useSeasonality
        );

        boolean hasBaseline = reading.sampleCount() >= minSamples;
        boolean notionalBreach = !hasBaseline && notional >= notionalCap;
        boolean zScoreBreach = hasBaseline && reading.stdDev() > 1e-6 && reading.zScore() >= zLimit;
        boolean zeroVarianceSpike = hasBaseline && reading.stdDev() <= 1e-6
                && reading.mean() > 0 && notional >= reading.mean() * 3.0;

        if (!notionalBreach && !zScoreBreach && !zeroVarianceSpike) {
            return Optional.empty();
        }

        String reason = zScoreBreach
                ? String.format("notional $%.2f exceeded trader baseline (z=%.2f >= %.2f, mean=$%.2f)",
                        notional, reading.zScore(), zLimit, reading.mean())
                : (zeroVarianceSpike
                    ? String.format("notional $%.2f jumped >=3x constant trader baseline (mean=$%.2f)",
                            notional, reading.mean())
                    : String.format("notional $%.2f breached cold-start USD cap $%.2f", notional, notionalCap));

        String desc = String.format("Adaptive volume anomaly for %s on %s: %s",
                event.getTraderId(), event.getSymbol(), reason);

        return Optional.of(new SurveillanceAlert(
                event.getTradeId(), event.getTraderId(), event.getSymbol(),
                spec.getRuleName(), spec.getSeverity(), desc,
                event.getPrice(), event.getQuantity(), ts
        ));
    }
}
