package com.finsight.surveillance.engine;

/**
 * Supported surveillance evaluator archetypes.
 */
public enum RuleType {
    /** Legacy static share-quantity threshold (e.g. quantity >= 5000). */
    STATIC_VOLUME,
    /** Legacy sliding-window trade count threshold without cooldown or sweep coalescing. */
    STATIC_VELOCITY,
    /** Streaming trader-relative Welford z-score + USD notional spike detector. */
    ADAPTIVE_VOLUME_ZSCORE,
    /** Out-of-order-safe sliding window with micro-sweep coalescing and per-trader alert cooldown. */
    COOLDOWN_VELOCITY,
    /** Same-trader opposite-side (BUY/SELL) self-dealing detector within configurable window & price tolerance. */
    WASH_TRADE,
    /** Streaming cross-account split-wash / collusion pair detector with liquid-market participant cap. */
    COLLUSION_PAIR
}
