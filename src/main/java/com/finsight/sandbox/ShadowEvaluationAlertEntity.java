package com.finsight.sandbox;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Isolated persistence for live Shadow-Mode Challenger alerts.
 * Kept strictly separate from 'surveillance_alerts' so compliance queues remain unpolluted.
 */
@Entity
@Table(name = "shadow_evaluation_alerts")
public class ShadowEvaluationAlertEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "eval_id", nullable = false, unique = true, length = 36)
    private String evalId;

    @Column(name = "rule_id", nullable = false, length = 64)
    private String ruleId;

    @Column(name = "rule_version", nullable = false)
    private int ruleVersion;

    @Column(name = "trade_id", nullable = false)
    private Long tradeId;

    @Column(name = "trader_id", nullable = false, length = 50)
    private String traderId;

    @Column(name = "symbol", nullable = false, length = 20)
    private String symbol;

    @Column(name = "rule_name", nullable = false, length = 80)
    private String ruleName;

    @Column(name = "severity", nullable = false, length = 20)
    private String severity;

    @Column(name = "description", nullable = false, columnDefinition = "TEXT")
    private String description;

    @Column(name = "price", precision = 18, scale = 4)
    private BigDecimal price;

    @Column(name = "quantity", precision = 18, scale = 8)
    private BigDecimal quantity;

    @Column(name = "event_time", nullable = false)
    private Instant eventTime;

    @Column(name = "champion_matched", nullable = false)
    private boolean championMatched;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    protected void onCreate() {
        if (this.createdAt == null) {
            this.createdAt = Instant.now();
        }
    }

    public Long getId() { return id; }
    public String getEvalId() { return evalId; }
    public void setEvalId(String evalId) { this.evalId = evalId; }
    public String getRuleId() { return ruleId; }
    public void setRuleId(String ruleId) { this.ruleId = ruleId; }
    public int getRuleVersion() { return ruleVersion; }
    public void setRuleVersion(int ruleVersion) { this.ruleVersion = ruleVersion; }
    public Long getTradeId() { return tradeId; }
    public void setTradeId(Long tradeId) { this.tradeId = tradeId; }
    public String getTraderId() { return traderId; }
    public void setTraderId(String traderId) { this.traderId = traderId; }
    public String getSymbol() { return symbol; }
    public void setSymbol(String symbol) { this.symbol = symbol; }
    public String getRuleName() { return ruleName; }
    public void setRuleName(String ruleName) { this.ruleName = ruleName; }
    public String getSeverity() { return severity; }
    public void setSeverity(String severity) { this.severity = severity; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public BigDecimal getPrice() { return price; }
    public void setPrice(BigDecimal price) { this.price = price; }
    public BigDecimal getQuantity() { return quantity; }
    public void setQuantity(BigDecimal quantity) { this.quantity = quantity; }
    public Instant getEventTime() { return eventTime; }
    public void setEventTime(Instant eventTime) { this.eventTime = eventTime; }
    public boolean isChampionMatched() { return championMatched; }
    public void setChampionMatched(boolean championMatched) { this.championMatched = championMatched; }
    public Instant getCreatedAt() { return createdAt; }
}
