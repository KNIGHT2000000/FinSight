package com.finsight.sandbox.dto;

import com.finsight.event.TradeCreatedEvent;
import com.finsight.model.TradeSide;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Labeled trade event used in deterministic scenario replay & QA benchmarking.
 * Supports fractional BigDecimal quantities (crypto/FX) as well as integer equity lots.
 */
public record ReplayTradeEvent(
        Long tradeId,
        String symbol,
        TradeSide side,
        BigDecimal quantity,
        BigDecimal price,
        String traderId,
        Instant timestamp,
        boolean groundTruthAbuse,
        String abuseLabel
) {
    public ReplayTradeEvent(Long tradeId, String symbol, TradeSide side, Long quantity,
                            BigDecimal price, String traderId, Instant timestamp,
                            boolean groundTruthAbuse, String abuseLabel) {
        this(tradeId, symbol, side, quantity != null ? BigDecimal.valueOf(quantity) : null,
                price, traderId, timestamp, groundTruthAbuse, abuseLabel);
    }

    public TradeCreatedEvent toTradeCreatedEvent() {
        return new TradeCreatedEvent(tradeId, symbol, side, quantity, price, traderId, timestamp);
    }
}
