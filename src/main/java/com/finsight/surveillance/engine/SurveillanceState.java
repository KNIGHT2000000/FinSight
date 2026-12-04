package com.finsight.surveillance.engine;

import com.finsight.event.TradeCreatedEvent;
import com.finsight.model.TradeSide;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;

/**
 * Isolated, bounded surveillance state container.
 *
 * <p>Supports:
 * <ul>
 *   <li>Watermark-safe sliding velocity windows with micro-sweep coalescing and cooldowns</li>
 *   <li>Global + 30-minute UTC intraday-slot Welford online statistics (U-curve seasonality normalization)</li>
 *   <li>Same-trader opposite-side wash-trade tracking (with BigDecimal quantity)</li>
 *   <li>Cross-account streaming collusion-pair tracking with liquid-market participant cap</li>
 * </ul>
 */
public class SurveillanceState {

    private final int maxTrackedTraders;

    private final Map<String, ConcurrentLinkedDeque<Instant>> legacyVelocityWindows = new ConcurrentHashMap<>();
    private final Map<String, TreeMap<Instant, Integer>> sortedVelocityWindows = new ConcurrentHashMap<>();
    private final Map<String, Instant> windowHighWatermarks = new ConcurrentHashMap<>();
    private final Map<String, Instant> lastSweepEventTime = new ConcurrentHashMap<>();
    private final Map<String, Instant> lastAlertCooldown = new ConcurrentHashMap<>();

    // Global & time-of-day slot Welford stats
    private final Map<String, RunningStats> traderNotionalStats = new ConcurrentHashMap<>();
    private final Map<String, RunningStats> slotNotionalStats = new ConcurrentHashMap<>();

    // Per-(trader, symbol) fills for same-account wash-trade matching
    private final Map<String, Deque<FillRecord>> recentFills = new ConcurrentHashMap<>();

    // Per-symbol fills + O(1) active participant counts for cross-account streaming collusion-pair detection
    private final Map<String, Deque<SymbolFillRecord>> symbolRecentFills = new ConcurrentHashMap<>();
    private final Map<String, Map<String, Integer>> symbolActiveTraderCounts = new ConcurrentHashMap<>();
    private final Map<String, Instant> collusionPairCooldowns = new ConcurrentHashMap<>();

    public SurveillanceState() {
        this(10_000);
    }

    public SurveillanceState(int maxTrackedTraders) {
        this.maxTrackedTraders = Math.max(100, maxTrackedTraders);
    }

    public int recordLegacyVelocity(String traderId, Instant eventTime, Duration window) {
        ConcurrentLinkedDeque<Instant> timestamps = legacyVelocityWindows.computeIfAbsent(
                traderId, k -> new ConcurrentLinkedDeque<>()
        );
        timestamps.addLast(eventTime);
        Instant cutoff = eventTime.minus(window);
        while (!timestamps.isEmpty() && timestamps.peekFirst().isBefore(cutoff)) {
            timestamps.pollFirst();
        }
        evictIfNeeded(legacyVelocityWindows);
        return timestamps.size();
    }

    public synchronized int recordCoalescedVelocity(
            String ruleKey, String traderId, String symbol, TradeSide side,
            Instant eventTime, Duration window, long sweepCoalesceMs) {

        String windowKey = ruleKey + "|" + traderId;
        Instant prevWatermark = windowHighWatermarks.get(windowKey);
        Instant watermark = (prevWatermark == null || eventTime.isAfter(prevWatermark))
                ? eventTime
                : prevWatermark;
        windowHighWatermarks.put(windowKey, watermark);

        Instant cutoff = watermark.minus(window);
        TreeMap<Instant, Integer> bucket = sortedVelocityWindows.computeIfAbsent(windowKey, k -> new TreeMap<>());
        bucket.headMap(cutoff, false).clear();

        if (!eventTime.isBefore(cutoff)) {
            String sweepKey = ruleKey + "|" + traderId + "|" + symbol + "|" + side;
            Instant prevTime = lastSweepEventTime.get(sweepKey);
            boolean coalesced = prevTime != null
                    && sweepCoalesceMs > 0
                    && Math.abs(Duration.between(prevTime, eventTime).toMillis()) <= sweepCoalesceMs;

            if (!coalesced) {
                if (prevTime == null || eventTime.isAfter(prevTime)) {
                    lastSweepEventTime.put(sweepKey, eventTime);
                }
                bucket.merge(eventTime, 1, Integer::sum);
            }
        }

        evictIfNeeded(sortedVelocityWindows);
        evictIfNeeded(windowHighWatermarks);
        int count = 0;
        for (int c : bucket.values()) {
            count += c;
        }
        return count;
    }

    public synchronized boolean tryAcquireCooldown(String ruleKey, String traderId, Instant eventTime, Duration cooldown) {
        if (cooldown == null || cooldown.isZero() || cooldown.isNegative()) {
            return true;
        }
        String key = ruleKey + "|" + traderId;
        Instant last = lastAlertCooldown.get(key);
        if (last != null && Duration.between(last, eventTime).compareTo(cooldown) < 0) {
            return false;
        }
        lastAlertCooldown.put(key, eventTime);
        evictIfNeeded(lastAlertCooldown);
        return true;
    }

    /**
     * Evaluates z-score against prior baseline BEFORE updating accumulators.
     * When {@code useSeasonality} is enabled and the 30-min UTC intraday slot has
     * {@code >= minSamples}, evaluates against that intraday slot to suppress
     * market-open/close U-curve false positives.
     */
    public synchronized ZScoreReading evaluateAndUpdateNotional(
            String traderId, Instant eventTime, double notional, int minSamples, boolean useSeasonality) {

        RunningStats global = traderNotionalStats.computeIfAbsent(traderId, k -> new RunningStats());
        ZScoreReading globalReading = global.peekZScore(notional);

        ZScoreReading chosen = globalReading;
        if (useSeasonality && eventTime != null) {
            ZonedDateTime zdt = ZonedDateTime.ofInstant(eventTime, ZoneOffset.UTC);
            int slot = zdt.getHour() * 2 + (zdt.getMinute() / 30);
            String slotKey = traderId + "|slot" + slot;
            RunningStats slotStats = slotNotionalStats.computeIfAbsent(slotKey, k -> new RunningStats());
            int slotWarmup = Math.max(15, minSamples);
            if (slotStats.count >= slotWarmup && notional >= slotStats.mean * 1.5) {
                chosen = slotStats.peekZScore(notional);
            }
            slotStats.update(notional);
            evictIfNeeded(slotNotionalStats);
        }

        global.update(notional);
        evictIfNeeded(traderNotionalStats);
        return chosen;
    }

    public synchronized Optional<FillRecord> findAndRecordWashMatch(
            TradeCreatedEvent event, Instant eventTime, Duration window, double priceTolerancePct) {

        if (event.getTraderId() == null || event.getSymbol() == null || event.getSide() == null || event.getPrice() == null) {
            return Optional.empty();
        }
        String key = event.getTraderId() + "|" + event.getSymbol();
        Deque<FillRecord> deque = recentFills.computeIfAbsent(key, k -> new ArrayDeque<>());

        Instant cutoff = eventTime.minus(window);
        while (!deque.isEmpty() && deque.peekFirst().timestamp().isBefore(cutoff)) {
            deque.pollFirst();
        }

        double curPrice = event.getPrice().doubleValue();
        FillRecord matched = null;
        for (FillRecord prior : deque) {
            if (prior.side() != event.getSide() && prior.price() != null) {
                double prevPrice = prior.price().doubleValue();
                if (prevPrice > 0) {
                    double pctDiff = Math.abs(curPrice - prevPrice) / prevPrice * 100.0;
                    if (pctDiff <= priceTolerancePct) {
                        matched = prior;
                        break;
                    }
                }
            }
        }

        deque.addLast(new FillRecord(event.getTradeId(), event.getSide(), event.getQuantity(), event.getPrice(), eventTime));
        if (deque.size() > 500) {
            deque.pollFirst();
        }
        evictIfNeeded(recentFills);
        return Optional.ofNullable(matched);
    }

    /**
     * Streaming cross-account split-wash / collusion-pair detector.
     * Uses O(1) participant count tracking, tight [0.80, 1.25] quantity-ratio matching,
     * and a 60s per-(symbol, pair) cooldown to avoid alert storms on 2-desk tick feeds.
     */
    public synchronized Optional<SymbolFillRecord> findAndRecordCollusionPair(
            TradeCreatedEvent event, Instant eventTime, Duration window,
            double priceTolerancePct, int maxParticipants) {

        if (event.getTraderId() == null || event.getSymbol() == null || event.getSide() == null
                || event.getPrice() == null || event.getQuantity() == null) {
            return Optional.empty();
        }

        Deque<SymbolFillRecord> deque = symbolRecentFills.computeIfAbsent(event.getSymbol(), k -> new ArrayDeque<>());
        Map<String, Integer> counts = symbolActiveTraderCounts.computeIfAbsent(event.getSymbol(), k -> new HashMap<>());

        Instant cutoff = eventTime.minus(window);
        while (!deque.isEmpty() && deque.peekFirst().timestamp().isBefore(cutoff)) {
            SymbolFillRecord evicted = deque.pollFirst();
            counts.computeIfPresent(evicted.traderId(), (k, v) -> v <= 1 ? null : v - 1);
        }

        int activeParticipants = counts.containsKey(event.getTraderId()) ? counts.size() : counts.size() + 1;
        SymbolFillRecord matched = null;

        if (activeParticipants <= maxParticipants && counts.size() >= (counts.containsKey(event.getTraderId()) ? 2 : 1)) {
            double curPrice = event.getPrice().doubleValue();
            double curQty = event.getQuantity().doubleValue();
            for (SymbolFillRecord prior : deque) {
                if (!prior.traderId().equals(event.getTraderId())
                        && prior.side() != event.getSide()
                        && prior.price() != null && prior.quantity() != null) {
                    double prevPrice = prior.price().doubleValue();
                    double prevQty = prior.quantity().doubleValue();
                    if (prevPrice > 0 && prevQty > 0) {
                        double pctDiff = Math.abs(curPrice - prevPrice) / prevPrice * 100.0;
                        double qtyRatio = curQty / prevQty;
                        if (pctDiff <= priceTolerancePct && qtyRatio >= 0.80 && qtyRatio <= 1.25) {
                            String a = event.getTraderId().compareTo(prior.traderId()) < 0 ? event.getTraderId() : prior.traderId();
                            String b = event.getTraderId().compareTo(prior.traderId()) < 0 ? prior.traderId() : event.getTraderId();
                            String pairKey = event.getSymbol() + "|" + a + "|" + b;
                            Instant lastFired = collusionPairCooldowns.get(pairKey);
                            if (lastFired == null || Duration.between(lastFired, eventTime).toSeconds() >= 60L) {
                                collusionPairCooldowns.put(pairKey, eventTime);
                                matched = prior;
                            }
                            break;
                        }
                    }
                }
            }
        }

        deque.addLast(new SymbolFillRecord(
                event.getTradeId(), event.getTraderId(), event.getSide(),
                event.getQuantity(), event.getPrice(), eventTime
        ));
        counts.merge(event.getTraderId(), 1, Integer::sum);

        while (deque.size() > 64) {
            SymbolFillRecord evicted = deque.pollFirst();
            counts.computeIfPresent(evicted.traderId(), (k, v) -> v <= 1 ? null : v - 1);
        }
        evictIfNeeded(symbolRecentFills);
        evictIfNeeded(collusionPairCooldowns);
        return Optional.ofNullable(matched);
    }

    public void clear() {
        legacyVelocityWindows.clear();
        sortedVelocityWindows.clear();
        windowHighWatermarks.clear();
        lastSweepEventTime.clear();
        lastAlertCooldown.clear();
        traderNotionalStats.clear();
        slotNotionalStats.clear();
        recentFills.clear();
        symbolRecentFills.clear();
        symbolActiveTraderCounts.clear();
        collusionPairCooldowns.clear();
    }

    public int trackedTraderCount() {
        return Math.max(legacyVelocityWindows.size(), traderNotionalStats.size());
    }

    private <K, V> void evictIfNeeded(Map<K, V> map) {
        if (map.size() > maxTrackedTraders) {
            Iterator<K> it = map.keySet().iterator();
            int toRemove = map.size() - maxTrackedTraders;
            while (it.hasNext() && toRemove-- > 0) {
                it.next();
                it.remove();
            }
        }
    }

    public record FillRecord(Long tradeId, TradeSide side, BigDecimal quantity, BigDecimal price, Instant timestamp) {}

    public record SymbolFillRecord(Long tradeId, String traderId, TradeSide side, BigDecimal quantity, BigDecimal price, Instant timestamp) {}

    public record ZScoreReading(long sampleCount, double mean, double stdDev, double zScore) {}

    private static final class RunningStats {
        private long count = 0;
        private double mean = 0.0;
        private double m2 = 0.0;

        ZScoreReading peekZScore(double x) {
            if (count < 2) {
                return new ZScoreReading(count, mean, 0.0, 0.0);
            }
            double variance = m2 / (count - 1);
            double stdDev = Math.sqrt(Math.max(0.0, variance));
            double z = stdDev > 1e-9 ? (x - mean) / stdDev : 0.0;
            return new ZScoreReading(count, mean, stdDev, z);
        }

        void update(double x) {
            count++;
            double delta = x - mean;
            mean += delta / count;
            double delta2 = x - mean;
            m2 += delta * delta2;
        }
    }
}
