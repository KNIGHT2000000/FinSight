package com.finsight.sandbox.dto;

/**
 * One point in an Above-the-Line / Below-the-Line (ATL/BTL) threshold sensitivity sweep.
 */
public record SweepPointResult(
        String ruleId,
        String parameterName,
        double parameterValue,
        EvaluationMetrics metrics
) {}
