package com.finsight.sandbox;

import com.finsight.sandbox.dto.ComparisonReport;
import com.finsight.sandbox.dto.CompileDraftRequest;
import com.finsight.sandbox.dto.ReplayRequest;
import com.finsight.sandbox.dto.ShadowDiffResponse;
import com.finsight.surveillance.engine.RuleSpec;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * REST API for NICE / QA Testing & Model Validation workflows:
 * - Manage versioned Champion / Challenger / Draft rule specifications
 * - Compile Typology Assistant suggestions into safe DRAFT specs
 * - Execute deterministic replay & ATL/BTL sweeps with Precision/Recall proof reports
 * - Inspect live Shadow-Mode divergence between Champion and Challenger rules
 */
@RestController
@RequestMapping("/api/v1/sandbox")
public class SandboxController {

    private final RuleRegistryService ruleRegistryService;
    private final DraftRuleCompiler draftRuleCompiler;
    private final ReplaySandboxService replaySandboxService;
    private final ShadowEvaluationService shadowEvaluationService;

    public SandboxController(
            RuleRegistryService ruleRegistryService,
            DraftRuleCompiler draftRuleCompiler,
            ReplaySandboxService replaySandboxService,
            ShadowEvaluationService shadowEvaluationService) {
        this.ruleRegistryService = ruleRegistryService;
        this.draftRuleCompiler = draftRuleCompiler;
        this.replaySandboxService = replaySandboxService;
        this.shadowEvaluationService = shadowEvaluationService;
    }

    @GetMapping("/rules")
    public ResponseEntity<List<RuleSpecEntity>> listRules() {
        return ResponseEntity.ok(ruleRegistryService.listAllEntities());
    }

    @PostMapping("/rules")
    public ResponseEntity<RuleSpecEntity> registerRule(
            @RequestBody RuleSpec spec,
            @RequestHeader(value = "X-Analyst-Id", required = false) String analystId) {
        RuleSpecEntity created = ruleRegistryService.registerRule(spec, analystId);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PostMapping("/rules/{id}/promote")
    public ResponseEntity<RuleSpecEntity> promoteRule(@PathVariable Long id) {
        return ResponseEntity.ok(ruleRegistryService.promoteToChampion(id));
    }

    @PostMapping("/compile-draft")
    public ResponseEntity<RuleSpec> compileDraft(@Valid @RequestBody CompileDraftRequest request) {
        return ResponseEntity.ok(draftRuleCompiler.compileDraft(request.suggestedRule(), request.sourceReference()));
    }

    @PostMapping("/replay")
    public ResponseEntity<ComparisonReport> runReplay(@RequestBody ReplayRequest request) {
        return ResponseEntity.ok(replaySandboxService.runReplay(request));
    }

    @GetMapping("/runs")
    public ResponseEntity<List<SandboxReplayRunEntity>> getRecentReplayRuns() {
        return ResponseEntity.ok(replaySandboxService.getRecentRuns());
    }

    @GetMapping("/shadow/diff")
    public ResponseEntity<ShadowDiffResponse> getShadowDiff() {
        return ResponseEntity.ok(shadowEvaluationService.getShadowDiff());
    }
}
