package com.finsight.surveillance.engine;

import com.finsight.event.TradeCreatedEvent;
import com.finsight.surveillance.SurveillanceAlert;

import java.util.Optional;

/**
 * Strategy interface for evaluating a single trade event against a {@link RuleSpec}
 * within an isolated {@link SurveillanceState}.
 */
public interface RuleEvaluator {

    RuleType supportedType();

    Optional<SurveillanceAlert> evaluate(TradeCreatedEvent event, RuleSpec spec, SurveillanceState state);
}
