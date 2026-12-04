package com.finsight.sandbox.dto;

import com.finsight.surveillance.engine.RuleSpec;

import java.util.List;

/**
 * Request payload for POST /api/v1/sandbox/replay.
 * Supports either structured ReplayTradeEvent lists or inline CSV tapes,
 * plus optional ATL/BTL threshold sensitivity sweeps.
 */
public record ReplayRequest(
        String datasetName,
        List<ReplayTradeEvent> events,
        String csvContent,
        List<RuleSpec> championRules,
        List<RuleSpec> challengerRules,
        String sweepTargetRuleId,
        String sweepParameter,
        List<Double> sweepValues
) {}
