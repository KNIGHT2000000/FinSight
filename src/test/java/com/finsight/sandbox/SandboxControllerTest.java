package com.finsight.sandbox;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finsight.model.TradeSide;
import com.finsight.sandbox.dto.CompileDraftRequest;
import com.finsight.sandbox.dto.ReplayRequest;
import com.finsight.sandbox.dto.ReplayTradeEvent;
import com.finsight.surveillance.engine.RuleEnginePipeline;
import com.finsight.surveillance.engine.RuleMode;
import com.finsight.surveillance.engine.RuleSpec;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(SandboxController.class)
@Import({DraftRuleCompiler.class, RuleEnginePipeline.class})
class SandboxControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private RuleRegistryService ruleRegistryService;

    @MockBean
    private ReplaySandboxService replaySandboxService;

    @MockBean
    private ShadowEvaluationService shadowEvaluationService;

    @Test
    @DisplayName("POST /api/v1/sandbox/compile-draft returns DRAFT RuleSpec")
    void compileDraftReturnsDraftSpec() throws Exception {
        CompileDraftRequest req = new CompileDraftRequest(
                "Flag same trader buying and selling same symbol within 120 seconds",
                "01_fatf_wash_trading.md"
        );

        mockMvc.perform(post("/api/v1/sandbox/compile-draft")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode", is("DRAFT")))
                .andExpect(jsonPath("$.ruleType", is("WASH_TRADE")))
                .andExpect(jsonPath("$.washTradeWindowSeconds", is(120)));
    }

    @Test
    @DisplayName("POST /api/v1/sandbox/rules rejects direct CHAMPION registration with 400 Bad Request")
    void registerChampionDirectlyIsRejected() throws Exception {
        RuleSpec spec = RuleSpec.defaultChampionVolume();
        spec.setMode(RuleMode.CHAMPION);

        when(ruleRegistryService.registerRule(any(), any()))
                .thenThrow(new IllegalArgumentException("New rules cannot be registered directly as CHAMPION."));

        mockMvc.perform(post("/api/v1/sandbox/rules")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(spec)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status", is(400)));
    }

    @Test
    @DisplayName("POST /api/v1/sandbox/replay delegates and returns ComparisonReport")
    void replayReturnsReport() throws Exception {
        ReplaySandboxService standalone = ReplaySandboxService.standalone();
        List<ReplayTradeEvent> events = List.of(
                new ReplayTradeEvent(1L, "BRK-A", TradeSide.BUY, 5L, new BigDecimal("870000"), "T1", Instant.now(), true, "HIGH_NOTIONAL")
        );
        ReplayRequest req = new ReplayRequest("unit-test", events, null,
                RuleEnginePipeline.defaultChampionSpecs(), RuleEnginePipeline.defaultChallengerSpecs(), null, null, null);

        when(replaySandboxService.runReplay(any())).thenReturn(standalone.runReplay(req));

        mockMvc.perform(post("/api/v1/sandbox/replay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.datasetName", is("unit-test")))
                .andExpect(jsonPath("$.verdict", is("PROMOTE_RECOMMENDED")));
    }
}
