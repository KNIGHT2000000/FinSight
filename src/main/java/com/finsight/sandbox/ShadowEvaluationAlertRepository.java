package com.finsight.sandbox;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ShadowEvaluationAlertRepository extends JpaRepository<ShadowEvaluationAlertEntity, Long> {
    boolean existsByEvalId(String evalId);
    List<ShadowEvaluationAlertEntity> findTop100ByOrderByCreatedAtDesc();
    long countByChampionMatchedFalse();
    long countByChampionMatchedTrue();
}
