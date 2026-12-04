package com.finsight.sandbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finsight.exception.ResourceNotFoundException;
import com.finsight.surveillance.engine.RuleEnginePipeline;
import com.finsight.surveillance.engine.RuleMode;
import com.finsight.surveillance.engine.RuleSpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Manages versioned surveillance rule specifications stored in PostgreSQL
 * and provides fast read access to active Champion and Challenger specs.
 */
@Service
@Transactional(readOnly = true)
public class RuleRegistryService {

    private static final Logger log = LoggerFactory.getLogger(RuleRegistryService.class);

    private final RuleSpecRepository repository;
    private final ObjectMapper objectMapper;

    public RuleRegistryService(RuleSpecRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    public List<RuleSpecEntity> listAllEntities() {
        return repository.findAllByOrderByCreatedAtDesc();
    }

    public List<RuleSpec> getActiveChampionSpecs() {
        List<RuleSpecEntity> entities = repository.findByModeOrderByCreatedAtDesc(RuleMode.CHAMPION);
        if (entities.isEmpty()) {
            return RuleEnginePipeline.defaultChampionSpecs();
        }
        return entities.stream()
                .map(this::deserializeSpec)
                .filter(Objects::nonNull)
                .collect(Collectors.toList());
    }

    public List<RuleSpec> getActiveChallengerSpecs() {
        List<RuleSpecEntity> entities = repository.findByModeOrderByCreatedAtDesc(RuleMode.CHALLENGER);
        if (entities.isEmpty()) {
            return RuleEnginePipeline.defaultChallengerSpecs();
        }
        return entities.stream()
                .map(this::deserializeSpec)
                .filter(Objects::nonNull)
                .collect(Collectors.toList());
    }

    @Transactional
    public RuleSpecEntity registerRule(RuleSpec spec, String createdBy) {
        if (spec.getMode() == RuleMode.CHAMPION) {
            throw new IllegalArgumentException(
                    "New rules cannot be registered directly as CHAMPION. Register as DRAFT or CHALLENGER and promote after replay validation.");
        }
        if (spec.getMode() == null) {
            spec.setMode(RuleMode.DRAFT);
        }
        if (spec.getRuleId() == null || spec.getRuleId().isBlank()) {
            spec.setRuleId("rule-" + System.currentTimeMillis());
        }

        int nextVersion = repository.findTopByRuleIdOrderByVersionDesc(spec.getRuleId())
                .map(existing -> existing.getVersion() + 1)
                .orElse(1);
        spec.setVersion(nextVersion);

        RuleSpecEntity entity = new RuleSpecEntity();
        entity.setRuleId(spec.getRuleId());
        entity.setRuleName(spec.getRuleName());
        entity.setVersion(nextVersion);
        entity.setRuleType(spec.getRuleType());
        entity.setMode(spec.getMode());
        entity.setSeverity(spec.getSeverity() != null ? spec.getSeverity() : "HIGH");
        entity.setSourceReference(spec.getSourceReference());
        entity.setCreatedBy(createdBy != null && !createdBy.isBlank() ? createdBy : "QA_ENGINEER");
        entity.setConfigJson(serializeSpec(spec));

        RuleSpecEntity saved = repository.save(entity);
        log.info("Registered rule spec [ruleId={}, version={}, mode={}, type={}]",
                saved.getRuleId(), saved.getVersion(), saved.getMode(), saved.getRuleType());
        return saved;
    }

    /**
     * Explicit human sign-off promotion: moves a CHALLENGER or DRAFT rule to CHAMPION
     * and archives any existing CHAMPION rule sharing the same ruleName or ruleId.
     */
    @Transactional
    public RuleSpecEntity promoteToChampion(Long specEntityId) {
        RuleSpecEntity target = repository.findById(specEntityId)
                .orElseThrow(() -> new ResourceNotFoundException("RuleSpec not found with ID: " + specEntityId));

        if (target.getMode() == RuleMode.ARCHIVED) {
            throw new IllegalStateException("Cannot promote an ARCHIVED rule spec");
        }

        List<RuleSpecEntity> currentChampions = repository.findByModeOrderByCreatedAtDesc(RuleMode.CHAMPION);
        for (RuleSpecEntity champ : currentChampions) {
            if (champ.getRuleId().equals(target.getRuleId()) || champ.getRuleName().equals(target.getRuleName())) {
                champ.setMode(RuleMode.ARCHIVED);
                RuleSpec parsed = deserializeSpec(champ);
                if (parsed != null) {
                    parsed.setMode(RuleMode.ARCHIVED);
                    champ.setConfigJson(serializeSpec(parsed));
                }
                repository.save(champ);
            }
        }

        target.setMode(RuleMode.CHAMPION);
        target.setPromotedAt(Instant.now());
        RuleSpec parsedTarget = deserializeSpec(target);
        if (parsedTarget != null) {
            parsedTarget.setMode(RuleMode.CHAMPION);
            target.setConfigJson(serializeSpec(parsedTarget));
        }

        RuleSpecEntity promoted = repository.save(target);
        log.warn("GOVERNANCE PROMOTION: Rule [id={}, ruleId={}, v{}] promoted to CHAMPION",
                promoted.getId(), promoted.getRuleId(), promoted.getVersion());
        return promoted;
    }

    private String serializeSpec(RuleSpec spec) {
        try {
            return objectMapper.writeValueAsString(spec);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize RuleSpec", e);
        }
    }

    private RuleSpec deserializeSpec(RuleSpecEntity entity) {
        try {
            return objectMapper.readValue(entity.getConfigJson(), RuleSpec.class);
        } catch (JsonProcessingException e) {
            log.error("Failed to deserialize RuleSpec [id={}]: {}", entity.getId(), e.getMessage());
            return null;
        }
    }
}
