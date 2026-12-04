package com.finsight.sandbox;

import com.finsight.surveillance.engine.RuleMode;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface RuleSpecRepository extends JpaRepository<RuleSpecEntity, Long> {
    List<RuleSpecEntity> findByModeOrderByCreatedAtDesc(RuleMode mode);
    List<RuleSpecEntity> findAllByOrderByCreatedAtDesc();
    Optional<RuleSpecEntity> findTopByRuleIdOrderByVersionDesc(String ruleId);
}
