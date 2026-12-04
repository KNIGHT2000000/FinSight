package com.finsight.sandbox;

import com.finsight.surveillance.engine.RuleMode;
import com.finsight.surveillance.engine.RuleSpec;
import com.finsight.surveillance.engine.RuleType;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure, stateless compiler translating Typology Intelligence Assistant text suggestions
 * into structured {@link RuleSpec} DRAFT objects for QA Sandbox evaluation.
 *
 * <p>Governance invariant: Has ZERO repository dependencies and ALWAYS sets mode = DRAFT.
 * Draft rules cannot generate live alerts until tested in replay/shadow mode and explicitly promoted.
 */
@Component
public class DraftRuleCompiler {

    private static final Pattern NUMBER_PATTERN = Pattern.compile("(\\d+(?:\\.\\d+)?)");

    public RuleSpec compileDraft(String suggestedRuleText, String sourceReference) {
        if (suggestedRuleText == null || suggestedRuleText.isBlank()) {
            throw new IllegalArgumentException("suggestedRule text cannot be blank");
        }

        String lower = suggestedRuleText.toLowerCase(Locale.ROOT);
        RuleSpec spec = new RuleSpec();
        String shortId = UUID.randomUUID().toString().substring(0, 8);
        spec.setVersion(1);
        spec.setMode(RuleMode.DRAFT);
        spec.setSourceReference(sourceReference != null ? sourceReference : "AssistantService proposal");

        if (lower.contains("collusion") || lower.contains("cross-account") || lower.contains("split wash")
                || lower.contains("different accounts") || lower.contains("ring")) {
            spec.setRuleId("draft-collusion-" + shortId);
            spec.setRuleName("DRAFT_COLLUSION_PAIR");
            spec.setRuleType(RuleType.COLLUSION_PAIR);
            spec.setSeverity("HIGH");
            spec.setCollusionWindowSeconds(extractWindowSeconds(lower, 120L));
            spec.setCollusionPriceTolerancePct(0.25);
            spec.setCollusionMaxParticipants(8);
        } else if (lower.contains("wash") || (lower.contains("buy") && lower.contains("sell")) || lower.contains("both sides")) {
            spec.setRuleId("draft-wash-" + shortId);
            spec.setRuleName("DRAFT_WASH_TRADE_CHECK");
            spec.setRuleType(RuleType.WASH_TRADE);
            spec.setSeverity("HIGH");
            spec.setWashTradeWindowSeconds(extractWindowSeconds(lower, 300L));
            spec.setWashTradePriceTolerancePct(0.50);
        } else if (lower.contains("z-score") || lower.contains("zscore") || lower.contains("sigma")
                || lower.contains("notional") || lower.contains("baseline") || lower.contains("deviation")) {
            spec.setRuleId("draft-adaptive-" + shortId);
            spec.setRuleName("DRAFT_ADAPTIVE_ANOMALY");
            spec.setRuleType(RuleType.ADAPTIVE_VOLUME_ZSCORE);
            spec.setSeverity("HIGH");
            Double num = extractFirstNumber(lower);
            if (num != null && num >= 1.0 && num <= 10.0) {
                spec.setZScoreThreshold(num);
            } else {
                spec.setZScoreThreshold(2.5);
            }
            spec.setNotionalThresholdUsd(new BigDecimal("500000.00"));
            spec.setMinBaselineSamples(5);
        } else if (lower.contains("burst") || lower.contains("spoof") || lower.contains("layer")
                || lower.contains("rapid") || lower.contains("velocity") || lower.contains("cancel")) {
            spec.setRuleId("draft-velocity-" + shortId);
            spec.setRuleName("DRAFT_VELOCITY_BURST");
            spec.setRuleType(RuleType.COOLDOWN_VELOCITY);
            spec.setSeverity("CRITICAL");
            spec.setVelocityCountThreshold(5);
            spec.setVelocityWindowSeconds(extractWindowSeconds(lower, 60L));
            spec.setSweepCoalesceMillis(50L);
            spec.setAlertCooldownSeconds(30L);
        } else {
            spec.setRuleId("draft-volume-" + shortId);
            spec.setRuleName("DRAFT_VOLUME_THRESHOLD");
            spec.setRuleType(RuleType.STATIC_VOLUME);
            spec.setSeverity("HIGH");
            Double num = extractFirstNumber(lower);
            spec.setVolumeThreshold(num != null && num >= 100 ? num.longValue() : 5000L);
        }
        return spec;
    }

    private long extractWindowSeconds(String lower, long fallback) {
        Matcher m = Pattern.compile("(\\d+)\\s*(seconds?|secs?|s|minutes?|mins?|m|hours?|hrs?|h)\\b").matcher(lower);
        if (m.find()) {
            long val = Long.parseLong(m.group(1));
            String unit = m.group(2);
            if (unit.startsWith("m")) return val * 60L;
            if (unit.startsWith("h")) return val * 3600L;
            return val;
        }
        return fallback;
    }

    private Double extractFirstNumber(String lower) {
        Matcher m = NUMBER_PATTERN.matcher(lower);
        if (m.find()) {
            try {
                return Double.parseDouble(m.group(1));
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }
}
