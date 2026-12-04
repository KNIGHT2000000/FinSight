package com.finsight.sandbox.dto;

import com.finsight.sandbox.ShadowEvaluationAlertEntity;

import java.util.List;
import java.util.Map;

public record ShadowDiffResponse(
        long totalShadowAlerts,
        long agreedWithChampionCount,
        long challengerOnlyDetectionsCount,
        Map<String, Long> shadowAlertsByRule,
        List<ShadowEvaluationAlertEntity> recentShadowAlerts
) {}
