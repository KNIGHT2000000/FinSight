package com.finsight.sandbox;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface SandboxReplayRunRepository extends JpaRepository<SandboxReplayRunEntity, Long> {
    List<SandboxReplayRunEntity> findTop20ByOrderByCreatedAtDesc();
}
