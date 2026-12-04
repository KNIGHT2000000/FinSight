-- V4__fractional_quantity_and_collusion_rule.sql
-- FinSight Hardening:
-- 1. Support fractional quantities (NUMERIC(18,8)) for crypto/FX/odd-lot ticks.
-- 2. Seed streaming COLLUSION_PAIR Challenger rule (cross-account split-wash detector).

ALTER TABLE trades
    ALTER COLUMN quantity TYPE NUMERIC(18, 8);

ALTER TABLE surveillance_alerts
    ALTER COLUMN quantity TYPE NUMERIC(18, 8);

ALTER TABLE shadow_evaluation_alerts
    ALTER COLUMN quantity TYPE NUMERIC(18, 8);

INSERT INTO surveillance_rule_specs
    (rule_id, rule_name, version, rule_type, mode, severity, config_json, source_reference, created_by)
VALUES
    ('chal-collusion-pair-v1', 'COLLUSION_PAIR_CANDIDATE', 1, 'COLLUSION_PAIR', 'CHALLENGER', 'HIGH',
     '{"ruleId":"chal-collusion-pair-v1","ruleName":"COLLUSION_PAIR_CANDIDATE","version":1,"ruleType":"COLLUSION_PAIR","mode":"CHALLENGER","severity":"HIGH","collusionWindowSeconds":120,"collusionPriceTolerancePct":0.25,"collusionMaxParticipants":8}',
     '04_fatf_collusion_rings.md + spark/trade_analysis.py streaming bridge', 'SYSTEM')
ON CONFLICT (rule_id, version) DO NOTHING;
