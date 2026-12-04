package com.finsight.surveillance.engine;

import com.finsight.event.TradeCreatedEvent;
import com.finsight.surveillance.SurveillanceAlert;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Executes a collection of {@link RuleSpec}s against an incoming {@link TradeCreatedEvent}
 * using an isolated {@link SurveillanceState}.
 */
@Component
public class RuleEnginePipeline {

    private final Map<RuleType, RuleEvaluator> evaluators;

    public RuleEnginePipeline() {
        Map<RuleType, RuleEvaluator> map = new EnumMap<>(RuleType.class);
        register(map, new StaticVolumeRuleEvaluator());
        register(map, new StaticVelocityRuleEvaluator());
        register(map, new AdaptiveVolumeZScoreRuleEvaluator());
        register(map, new CooldownVelocityRuleEvaluator());
        register(map, new WashTradeRuleEvaluator());
        register(map, new CollusionPairRuleEvaluator());
        this.evaluators = Collections.unmodifiableMap(map);
    }

    private void register(Map<RuleType, RuleEvaluator> map, RuleEvaluator evaluator) {
        map.put(evaluator.supportedType(), evaluator);
    }

    /**
     * Evaluate all supplied rule specs against the event.
     *
     * @param deterministicIds when true, generates deterministic UUIDs keyed on (tradeId, ruleId, version)
     *                         so Kafka redeliveries or repeated replays deduplicate cleanly.
     */
    public List<SurveillanceAlert> evaluateAll(
            TradeCreatedEvent event,
            List<RuleSpec> specs,
            SurveillanceState state,
            boolean deterministicIds) {

        if (event == null || specs == null || specs.isEmpty()) {
            return List.of();
        }

        List<SurveillanceAlert> alerts = new ArrayList<>();
        for (RuleSpec spec : specs) {
            if (spec == null || spec.getRuleType() == null) {
                continue;
            }
            RuleEvaluator evaluator = evaluators.get(spec.getRuleType());
            if (evaluator == null) {
                continue;
            }
            evaluator.evaluate(event, spec, state).ifPresent(alert -> {
                if (deterministicIds && event.getTradeId() != null) {
                    String key = event.getTradeId() + ":" + spec.getRuleId() + ":v" + spec.getVersion();
                    alert.setAlertId(UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).toString());
                }
                alerts.add(alert);
            });
        }
        return alerts;
    }

    public static List<RuleSpec> defaultChampionSpecs() {
        return List.of(
                RuleSpec.defaultChampionVolume(),
                RuleSpec.defaultChampionVelocity()
        );
    }

    public static List<RuleSpec> defaultChallengerSpecs() {
        return List.of(
                RuleSpec.defaultChallengerAdaptiveVolume(),
                RuleSpec.defaultChallengerCooldownVelocity(),
                RuleSpec.defaultChallengerWashTrade(),
                RuleSpec.defaultChallengerCollusionPair()
        );
    }
}
