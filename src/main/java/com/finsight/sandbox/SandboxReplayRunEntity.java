package com.finsight.sandbox;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * Audit trail for QA / Model Validation replay validation runs.
 */
@Entity
@Table(name = "sandbox_replay_runs")
public class SandboxReplayRunEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "run_id", nullable = false, unique = true, length = 36)
    private String runId;

    @Column(name = "dataset_name", nullable = false, length = 120)
    private String datasetName;

    @Column(name = "total_events", nullable = false)
    private long totalEvents;

    @Column(name = "duration_ms", nullable = false)
    private long durationMs;

    @Column(name = "verdict", nullable = false, length = 40)
    private String verdict;

    @Column(name = "champion_summary_json", nullable = false, columnDefinition = "TEXT")
    private String championSummaryJson;

    @Column(name = "challenger_summary_json", nullable = false, columnDefinition = "TEXT")
    private String challengerSummaryJson;

    @Column(name = "comparison_report_json", nullable = false, columnDefinition = "TEXT")
    private String comparisonReportJson;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    protected void onCreate() {
        if (this.createdAt == null) {
            this.createdAt = Instant.now();
        }
    }

    public Long getId() { return id; }
    public String getRunId() { return runId; }
    public void setRunId(String runId) { this.runId = runId; }
    public String getDatasetName() { return datasetName; }
    public void setDatasetName(String datasetName) { this.datasetName = datasetName; }
    public long getTotalEvents() { return totalEvents; }
    public void setTotalEvents(long totalEvents) { this.totalEvents = totalEvents; }
    public long getDurationMs() { return durationMs; }
    public void setDurationMs(long durationMs) { this.durationMs = durationMs; }
    public String getVerdict() { return verdict; }
    public void setVerdict(String verdict) { this.verdict = verdict; }
    public String getChampionSummaryJson() { return championSummaryJson; }
    public void setChampionSummaryJson(String championSummaryJson) { this.championSummaryJson = championSummaryJson; }
    public String getChallengerSummaryJson() { return challengerSummaryJson; }
    public void setChallengerSummaryJson(String challengerSummaryJson) { this.challengerSummaryJson = challengerSummaryJson; }
    public String getComparisonReportJson() { return comparisonReportJson; }
    public void setComparisonReportJson(String comparisonReportJson) { this.comparisonReportJson = comparisonReportJson; }
    public Instant getCreatedAt() { return createdAt; }
}
