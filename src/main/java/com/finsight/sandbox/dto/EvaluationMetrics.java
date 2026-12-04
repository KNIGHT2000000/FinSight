package com.finsight.sandbox.dto;

import java.util.Map;
import java.util.Set;

/**
 * Confusion-matrix & performance telemetry for one rule pipeline during replay.
 */
public record EvaluationMetrics(
        long totalEvents,
        long labeledAbuseEvents,
        long totalAlertsGenerated,
        long uniqueTradesFlagged,
        long truePositives,
        long falsePositives,
        long falseNegatives,
        long trueNegatives,
        double precision,
        double recall,
        double f1Score,
        double falsePositiveRate,
        double evalTimeMs,
        double eventsPerSecond,
        Map<String, Long> alertsByRule,
        Set<Long> flaggedAbuseTradeIds,
        Set<Long> falsePositiveTradeIds
) {}
