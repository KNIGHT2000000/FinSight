package com.finsight.surveillance.engine;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Declarative, versioned specification for a trade surveillance rule.
 * Used across live Champion execution, Shadow-Mode Challenger evaluation,
 * and deterministic QA scenario replay / ATL-BTL threshold sweeps.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class RuleSpec {

    private String ruleId;
    private String ruleName;
    private int version = 1;
    private RuleType ruleType;
    private RuleMode mode = RuleMode.DRAFT;
    private String severity = "HIGH";
    private String sourceReference;

    // ── Thresholds & Window Parameters ────────────────────────────────────────
    private Long volumeThreshold = 5000L;
    private BigDecimal notionalThresholdUsd = new BigDecimal("500000.00");
    private Integer velocityCountThreshold = 5;
    private Long velocityWindowSeconds = 60L;

    // Adaptive z-score & intraday seasonality parameters
    private Double zScoreThreshold = 2.5;
    private Integer minBaselineSamples = 5;
    private Boolean useTimeOfDaySeasonality = true;

    // Velocity hardening parameters (Challenger)
    private Long sweepCoalesceMillis = 50L;
    private Long alertCooldownSeconds = 30L;

    // Wash-trade parameters (Challenger)
    private Long washTradeWindowSeconds = 300L;
    private Double washTradePriceTolerancePct = 0.50;

    // Streaming collusion-pair parameters (Challenger)
    private Long collusionWindowSeconds = 120L;
    private Double collusionPriceTolerancePct = 0.25;
    private Integer collusionMaxParticipants = 8;

    public RuleSpec() {
    }

    public RuleSpec copyWithOverride(String paramName, double value) {
        RuleSpec copy = new RuleSpec();
        copy.ruleId = this.ruleId;
        copy.ruleName = this.ruleName;
        copy.version = this.version;
        copy.ruleType = this.ruleType;
        copy.mode = this.mode;
        copy.severity = this.severity;
        copy.sourceReference = this.sourceReference;
        copy.volumeThreshold = this.volumeThreshold;
        copy.notionalThresholdUsd = this.notionalThresholdUsd;
        copy.velocityCountThreshold = this.velocityCountThreshold;
        copy.velocityWindowSeconds = this.velocityWindowSeconds;
        copy.zScoreThreshold = this.zScoreThreshold;
        copy.minBaselineSamples = this.minBaselineSamples;
        copy.useTimeOfDaySeasonality = this.useTimeOfDaySeasonality;
        copy.sweepCoalesceMillis = this.sweepCoalesceMillis;
        copy.alertCooldownSeconds = this.alertCooldownSeconds;
        copy.washTradeWindowSeconds = this.washTradeWindowSeconds;
        copy.washTradePriceTolerancePct = this.washTradePriceTolerancePct;
        copy.collusionWindowSeconds = this.collusionWindowSeconds;
        copy.collusionPriceTolerancePct = this.collusionPriceTolerancePct;
        copy.collusionMaxParticipants = this.collusionMaxParticipants;

        if (paramName != null) {
            switch (paramName) {
                case "volumeThreshold" -> copy.volumeThreshold = (long) value;
                case "notionalThresholdUsd" -> copy.notionalThresholdUsd = BigDecimal.valueOf(value);
                case "velocityCountThreshold" -> copy.velocityCountThreshold = (int) value;
                case "velocityWindowSeconds" -> copy.velocityWindowSeconds = (long) value;
                case "zScoreThreshold" -> copy.zScoreThreshold = value;
                case "minBaselineSamples" -> copy.minBaselineSamples = (int) value;
                case "sweepCoalesceMillis" -> copy.sweepCoalesceMillis = (long) value;
                case "alertCooldownSeconds" -> copy.alertCooldownSeconds = (long) value;
                case "washTradeWindowSeconds" -> copy.washTradeWindowSeconds = (long) value;
                case "washTradePriceTolerancePct" -> copy.washTradePriceTolerancePct = value;
                default -> throw new IllegalArgumentException("Unsupported sweep parameter: " + paramName);
            }
        }
        return copy;
    }

    // ── Factory presets matching existing FinSight Champion & Challenger rules ─

    public static RuleSpec defaultChampionVolume() {
        RuleSpec s = new RuleSpec();
        s.setRuleId("champ-volume-v1");
        s.setRuleName("LARGE_VOLUME_SPIKE");
        s.setVersion(1);
        s.setRuleType(RuleType.STATIC_VOLUME);
        s.setMode(RuleMode.CHAMPION);
        s.setSeverity("HIGH");
        s.setVolumeThreshold(5000L);
        s.setSourceReference("FinSight Phase 3 baseline");
        return s;
    }

    public static RuleSpec defaultChampionVelocity() {
        RuleSpec s = new RuleSpec();
        s.setRuleId("champ-velocity-v1");
        s.setRuleName("RAPID_ORDER_BURST");
        s.setVersion(1);
        s.setRuleType(RuleType.STATIC_VELOCITY);
        s.setMode(RuleMode.CHAMPION);
        s.setSeverity("CRITICAL");
        s.setVelocityCountThreshold(5);
        s.setVelocityWindowSeconds(60L);
        s.setSourceReference("FinSight Phase 3 baseline");
        return s;
    }

    public static RuleSpec defaultChallengerAdaptiveVolume() {
        RuleSpec s = new RuleSpec();
        s.setRuleId("chal-adaptive-vol-v1");
        s.setRuleName("ADAPTIVE_VOLUME_ANOMALY");
        s.setVersion(1);
        s.setRuleType(RuleType.ADAPTIVE_VOLUME_ZSCORE);
        s.setMode(RuleMode.CHALLENGER);
        s.setSeverity("HIGH");
        s.setNotionalThresholdUsd(new BigDecimal("500000.00"));
        s.setZScoreThreshold(2.5);
        s.setMinBaselineSamples(5);
        s.setSourceReference("spark/trade_analysis.py z-score + notional normalization");
        return s;
    }

    public static RuleSpec defaultChallengerCooldownVelocity() {
        RuleSpec s = new RuleSpec();
        s.setRuleId("chal-cooldown-vel-v1");
        s.setRuleName("SUSTAINED_ORDER_BURST");
        s.setVersion(1);
        s.setRuleType(RuleType.COOLDOWN_VELOCITY);
        s.setMode(RuleMode.CHALLENGER);
        s.setSeverity("CRITICAL");
        s.setVelocityCountThreshold(5);
        s.setVelocityWindowSeconds(60L);
        s.setSweepCoalesceMillis(50L);
        s.setAlertCooldownSeconds(30L);
        s.setSourceReference("02_fincen_layering_spoofing.md (sweep-aware velocity)");
        return s;
    }

    public static RuleSpec defaultChallengerWashTrade() {
        RuleSpec s = new RuleSpec();
        s.setRuleId("chal-wash-trade-v1");
        s.setRuleName("WASH_TRADE_CANDIDATE");
        s.setVersion(1);
        s.setRuleType(RuleType.WASH_TRADE);
        s.setMode(RuleMode.CHALLENGER);
        s.setSeverity("HIGH");
        s.setWashTradeWindowSeconds(300L);
        s.setWashTradePriceTolerancePct(0.50);
        s.setSourceReference("01_fatf_wash_trading.md");
        return s;
    }

    public static RuleSpec defaultChallengerCollusionPair() {
        RuleSpec s = new RuleSpec();
        s.setRuleId("chal-collusion-pair-v1");
        s.setRuleName("COLLUSION_PAIR_CANDIDATE");
        s.setVersion(1);
        s.setRuleType(RuleType.COLLUSION_PAIR);
        s.setMode(RuleMode.CHALLENGER);
        s.setSeverity("HIGH");
        s.setCollusionWindowSeconds(120L);
        s.setCollusionPriceTolerancePct(0.25);
        s.setCollusionMaxParticipants(8);
        s.setSourceReference("04_fatf_collusion_rings.md + spark/trade_analysis.py");
        return s;
    }

    // ── Getters & Setters ─────────────────────────────────────────────────────

    public String getRuleId() { return ruleId; }
    public void setRuleId(String ruleId) { this.ruleId = ruleId; }

    public String getRuleName() { return ruleName; }
    public void setRuleName(String ruleName) { this.ruleName = ruleName; }

    public int getVersion() { return version; }
    public void setVersion(int version) { this.version = version; }

    public RuleType getRuleType() { return ruleType; }
    public void setRuleType(RuleType ruleType) { this.ruleType = ruleType; }

    public RuleMode getMode() { return mode; }
    public void setMode(RuleMode mode) { this.mode = mode; }

    public String getSeverity() { return severity; }
    public void setSeverity(String severity) { this.severity = severity; }

    public String getSourceReference() { return sourceReference; }
    public void setSourceReference(String sourceReference) { this.sourceReference = sourceReference; }

    public Long getVolumeThreshold() { return volumeThreshold; }
    public void setVolumeThreshold(Long volumeThreshold) { this.volumeThreshold = volumeThreshold; }

    public BigDecimal getNotionalThresholdUsd() { return notionalThresholdUsd; }
    public void setNotionalThresholdUsd(BigDecimal notionalThresholdUsd) { this.notionalThresholdUsd = notionalThresholdUsd; }

    public Integer getVelocityCountThreshold() { return velocityCountThreshold; }
    public void setVelocityCountThreshold(Integer velocityCountThreshold) { this.velocityCountThreshold = velocityCountThreshold; }

    public Long getVelocityWindowSeconds() { return velocityWindowSeconds; }
    public void setVelocityWindowSeconds(Long velocityWindowSeconds) { this.velocityWindowSeconds = velocityWindowSeconds; }

    public Double getZScoreThreshold() { return zScoreThreshold; }
    public void setZScoreThreshold(Double zScoreThreshold) { this.zScoreThreshold = zScoreThreshold; }

    public Integer getMinBaselineSamples() { return minBaselineSamples; }
    public void setMinBaselineSamples(Integer minBaselineSamples) { this.minBaselineSamples = minBaselineSamples; }

    public Long getSweepCoalesceMillis() { return sweepCoalesceMillis; }
    public void setSweepCoalesceMillis(Long sweepCoalesceMillis) { this.sweepCoalesceMillis = sweepCoalesceMillis; }

    public Long getAlertCooldownSeconds() { return alertCooldownSeconds; }
    public void setAlertCooldownSeconds(Long alertCooldownSeconds) { this.alertCooldownSeconds = alertCooldownSeconds; }

    public Long getWashTradeWindowSeconds() { return washTradeWindowSeconds; }
    public void setWashTradeWindowSeconds(Long washTradeWindowSeconds) { this.washTradeWindowSeconds = washTradeWindowSeconds; }

    public Double getWashTradePriceTolerancePct() { return washTradePriceTolerancePct; }
    public void setWashTradePriceTolerancePct(Double washTradePriceTolerancePct) { this.washTradePriceTolerancePct = washTradePriceTolerancePct; }

    public Boolean getUseTimeOfDaySeasonality() { return useTimeOfDaySeasonality; }
    public void setUseTimeOfDaySeasonality(Boolean useTimeOfDaySeasonality) { this.useTimeOfDaySeasonality = useTimeOfDaySeasonality; }

    public Long getCollusionWindowSeconds() { return collusionWindowSeconds; }
    public void setCollusionWindowSeconds(Long collusionWindowSeconds) { this.collusionWindowSeconds = collusionWindowSeconds; }

    public Double getCollusionPriceTolerancePct() { return collusionPriceTolerancePct; }
    public void setCollusionPriceTolerancePct(Double collusionPriceTolerancePct) { this.collusionPriceTolerancePct = collusionPriceTolerancePct; }

    public Integer getCollusionMaxParticipants() { return collusionMaxParticipants; }
    public void setCollusionMaxParticipants(Integer collusionMaxParticipants) { this.collusionMaxParticipants = collusionMaxParticipants; }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof RuleSpec that)) return false;
        return version == that.version && Objects.equals(ruleId, that.ruleId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(ruleId, version);
    }
}
