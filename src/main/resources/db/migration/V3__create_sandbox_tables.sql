-- V3__create_sandbox_tables.sql
-- FinSight Phase 4: Champion-Challenger Rule Registry, Shadow Mode Alerts & QA Replay Audit Trail

CREATE TABLE IF NOT EXISTS surveillance_rule_specs (
    id               BIGSERIAL PRIMARY KEY,
    rule_id          VARCHAR(64)  NOT NULL,
    rule_name        VARCHAR(80)  NOT NULL,
    version          INT          NOT NULL DEFAULT 1,
    rule_type        VARCHAR(40)  NOT NULL,
    mode             VARCHAR(20)  NOT NULL,
    severity         VARCHAR(20)  NOT NULL,
    config_json      TEXT         NOT NULL,
    source_reference VARCHAR(160),
    created_by       VARCHAR(60)  NOT NULL DEFAULT 'SYSTEM',
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    promoted_at      TIMESTAMPTZ,
    CONSTRAINT uq_rule_id_version UNIQUE (rule_id, version),
    CONSTRAINT chk_rule_mode CHECK (mode IN ('CHAMPION', 'CHALLENGER', 'DRAFT', 'ARCHIVED')),
    CONSTRAINT chk_rule_severity CHECK (severity IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL'))
);

CREATE INDEX IF NOT EXISTS idx_rule_specs_mode ON surveillance_rule_specs (mode);

CREATE TABLE IF NOT EXISTS shadow_evaluation_alerts (
    id               BIGSERIAL PRIMARY KEY,
    eval_id          VARCHAR(36)  NOT NULL UNIQUE,
    rule_id          VARCHAR(64)  NOT NULL,
    rule_version     INT          NOT NULL,
    trade_id         BIGINT       NOT NULL,
    trader_id        VARCHAR(50)  NOT NULL,
    symbol           VARCHAR(20)  NOT NULL,
    rule_name        VARCHAR(80)  NOT NULL,
    severity         VARCHAR(20)  NOT NULL,
    description      TEXT         NOT NULL,
    price            NUMERIC(18, 4),
    quantity         BIGINT,
    event_time       TIMESTAMPTZ  NOT NULL,
    champion_matched BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_shadow_alerts_trade_id   ON shadow_evaluation_alerts (trade_id);
CREATE INDEX IF NOT EXISTS idx_shadow_alerts_rule_name  ON shadow_evaluation_alerts (rule_name);
CREATE INDEX IF NOT EXISTS idx_shadow_alerts_created_at ON shadow_evaluation_alerts (created_at DESC);

CREATE TABLE IF NOT EXISTS sandbox_replay_runs (
    id                       BIGSERIAL PRIMARY KEY,
    run_id                   VARCHAR(36)  NOT NULL UNIQUE,
    dataset_name             VARCHAR(120) NOT NULL,
    total_events             BIGINT       NOT NULL,
    duration_ms              BIGINT       NOT NULL,
    verdict                  VARCHAR(40)  NOT NULL,
    champion_summary_json    TEXT         NOT NULL,
    challenger_summary_json  TEXT         NOT NULL,
    comparison_report_json   TEXT         NOT NULL,
    created_at               TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_replay_runs_created_at ON sandbox_replay_runs (created_at DESC);

-- Seed baseline Champion rules (exact Phase 3 parity) and initial Challenger suite
INSERT INTO surveillance_rule_specs
    (rule_id, rule_name, version, rule_type, mode, severity, config_json, source_reference, created_by)
VALUES
    ('champ-volume-v1', 'LARGE_VOLUME_SPIKE', 1, 'STATIC_VOLUME', 'CHAMPION', 'HIGH',
     '{"ruleId":"champ-volume-v1","ruleName":"LARGE_VOLUME_SPIKE","version":1,"ruleType":"STATIC_VOLUME","mode":"CHAMPION","severity":"HIGH","volumeThreshold":5000}',
     'FinSight Phase 3 baseline', 'SYSTEM'),
    ('champ-velocity-v1', 'RAPID_ORDER_BURST', 1, 'STATIC_VELOCITY', 'CHAMPION', 'CRITICAL',
     '{"ruleId":"champ-velocity-v1","ruleName":"RAPID_ORDER_BURST","version":1,"ruleType":"STATIC_VELOCITY","mode":"CHAMPION","severity":"CRITICAL","velocityCountThreshold":5,"velocityWindowSeconds":60}',
     'FinSight Phase 3 baseline', 'SYSTEM'),
    ('chal-adaptive-vol-v1', 'ADAPTIVE_VOLUME_ANOMALY', 1, 'ADAPTIVE_VOLUME_ZSCORE', 'CHALLENGER', 'HIGH',
     '{"ruleId":"chal-adaptive-vol-v1","ruleName":"ADAPTIVE_VOLUME_ANOMALY","version":1,"ruleType":"ADAPTIVE_VOLUME_ZSCORE","mode":"CHALLENGER","severity":"HIGH","notionalThresholdUsd":500000.00,"zScoreThreshold":2.5,"minBaselineSamples":5}',
     'spark/trade_analysis.py z-score + notional normalization', 'SYSTEM'),
    ('chal-cooldown-vel-v1', 'SUSTAINED_ORDER_BURST', 1, 'COOLDOWN_VELOCITY', 'CHALLENGER', 'CRITICAL',
     '{"ruleId":"chal-cooldown-vel-v1","ruleName":"SUSTAINED_ORDER_BURST","version":1,"ruleType":"COOLDOWN_VELOCITY","mode":"CHALLENGER","severity":"CRITICAL","velocityCountThreshold":5,"velocityWindowSeconds":60,"sweepCoalesceMillis":50,"alertCooldownSeconds":30}',
     '02_fincen_layering_spoofing.md (sweep-aware velocity)', 'SYSTEM'),
    ('chal-wash-trade-v1', 'WASH_TRADE_CANDIDATE', 1, 'WASH_TRADE', 'CHALLENGER', 'HIGH',
     '{"ruleId":"chal-wash-trade-v1","ruleName":"WASH_TRADE_CANDIDATE","version":1,"ruleType":"WASH_TRADE","mode":"CHALLENGER","severity":"HIGH","washTradeWindowSeconds":300,"washTradePriceTolerancePct":0.5}',
     '01_fatf_wash_trading.md', 'SYSTEM')
ON CONFLICT (rule_id, version) DO NOTHING;
