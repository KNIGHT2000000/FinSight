package com.finsight.assistant;

import com.finsight.sandbox.DraftRuleCompiler;
import com.finsight.surveillance.engine.RuleMode;
import com.finsight.surveillance.engine.RuleType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.io.support.ResourcePatternResolver;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Verification suite confirming all 5 former RAG failure modes are fixed and
 * market-regime grounding + FraudBox-style verbatim citation checks are active.
 */
@ExtendWith(MockitoExtension.class)
class RagMarketFailureTest {

    @Mock
    private OllamaClient ollamaClient;

    @Test
    @DisplayName("RAG FIX 1: Section-aware chunking preserves concise SEC bullets and heading hierarchy")
    void sectionAwareChunkerPreservesShortBulletsAndHeadings() throws Exception {
        TypologyLoader realLoader = new TypologyLoader(new PathMatchingResourcePatternResolver());
        List<String[]> realChunks = realLoader.loadDocumentChunks();

        long marketAwareChunks = realChunks.stream()
                .map(c -> c[1].toLowerCase())
                .filter(t -> t.contains("brk-a") || t.contains("btcusdt") || t.contains("notional")
                        || t.contains("z-score") || t.contains("micro-sweep") || t.contains("seasonality"))
                .count();

        System.out.printf("[RAG Fix 1] Total section-aware chunks=%d | Market-regime-aware chunks=%d%n",
                realChunks.size(), marketAwareChunks);
        assertTrue(marketAwareChunks >= 2, "06_market_microstructure_regimes.md must be indexed");

        // Concise SEC advisory bullets (<80 chars each) must NO LONGER be dropped
        String secAdvisory = """
                ## Surveillance Rule Candidates

                - Flag wash trades within 60s.

                ### Scheme 1: BRK-A Odd-Lot Marking

                - Alert when notional > $500k.
                """;
        ResourcePatternResolver mockResolver = mock(ResourcePatternResolver.class);
        when(mockResolver.getResources("classpath:typologies/*.md")).thenReturn(new org.springframework.core.io.Resource[]{
                new ByteArrayResource(secAdvisory.getBytes(StandardCharsets.UTF_8)) {
                    @Override public String getFilename() { return "sec_advisory.md"; }
                }
        });

        List<String[]> parsed = new TypologyLoader(mockResolver).loadDocumentChunks();
        assertEquals(2, parsed.size(), "Both concise sections must be preserved with heading breadcrumbs");
        assertTrue(parsed.get(0)[1].contains("Surveillance Rule Candidates"));
        assertTrue(parsed.get(1)[1].contains("BRK-A Odd-Lot Marking"));
    }

    @Test
    @DisplayName("RAG FIX 2: Hybrid store with minRelevanceScore rejects zero-similarity out-of-domain queries")
    void hybridSearchRejectsIrrelevantQueries() {
        InMemoryVectorStore store = new InMemoryVectorStore();
        store.addChunk(new DocumentChunk("c1", "01_fatf_wash_trading.md", "SEC Rule 10b-5 prohibits wash trading.", new float[]{1, 0, 0}));
        store.addChunk(new DocumentChunk("c2", "03_sec_front_running.md", "FINRA Rule 5270 covers block front-running.", new float[]{0, 1, 0}));

        // Out-of-domain query ("Weather forecast Mumbai") -> zero vector + zero lexical overlap
        List<DocumentChunk> irrelevant = store.searchHybrid("Weather forecast Mumbai", new float[]{0, 0, 0}, 3, 0.20);
        assertTrue(irrelevant.isEmpty(), "Out-of-domain queries must return empty rather than forcing unrelated docs");

        // Exact regulatory code query ("FINRA Rule 5270") boosted via lexical overlap even with weak embedding
        List<DocumentChunk> exactCode = store.searchHybrid("FINRA Rule 5270", new float[]{0.3f, 0.3f, 0}, 1, 0.20);
        assertEquals(1, exactCode.size());
        assertEquals("03_sec_front_running.md", exactCode.get(0).getSource());
    }

    @Test
    @DisplayName("RAG FIX 3: AssistantService refuses ready=true when zero embeddings succeeded")
    void initializeStaysNotReadyWhenVectorStoreEmpty() throws Exception {
        TypologyLoader loader = new TypologyLoader(new PathMatchingResourcePatternResolver());
        InMemoryVectorStore store = new InMemoryVectorStore();
        when(ollamaClient.embed(anyString())).thenReturn(new float[0]);

        AssistantService assistant = new AssistantService(ollamaClient, loader, store);
        assistant.initialize();

        assertFalse(assistant.isReady(), "Service must NOT report ready=true when 0 chunks were embedded");
        assertEquals(0, store.size());
    }

    @Test
    @DisplayName("RAG FIX 4: Tolerant multi-line parser captures bold/bulleted SUGGESTED RULE and compiles COLLUSION_PAIR")
    void tolerantRuleExtractorHandlesMarkdownAndCompilesCollusion() {
        TypologyLoader loader = new TypologyLoader(new PathMatchingResourcePatternResolver());
        InMemoryVectorStore store = new InMemoryVectorStore();
        store.addChunk(new DocumentChunk("c1", "04_fatf_collusion_rings.md",
                "Cross-account split wash trading involves distinct accounts.", new float[]{1, 0, 0}));

        AssistantService assistant = new AssistantService(ollamaClient, loader, store);
        when(ollamaClient.embed(anyString())).thenReturn(new float[]{1, 0, 0});
        when(ollamaClient.generate(anyString())).thenReturn(
                "Cross-account rings split trades across accounts.\n\n" +
                "**SUGGESTED RULE:** Flag cross-account split wash pairs\nwithin 120 seconds on same symbol."
        );

        AssistantResponse resp = assistant.query("How do we catch cross-account split wash?");
        assertNotNull(resp.getSuggestedRule(), "Bold multi-line SUGGESTED RULE must be captured");
        assertTrue(resp.getSuggestedRule().contains("within 120 seconds"));

        var compiled = new DraftRuleCompiler().compileDraft(resp.getSuggestedRule(), "04_fatf_collusion_rings.md");
        assertEquals(RuleMode.DRAFT, compiled.getMode());
        assertEquals(RuleType.COLLUSION_PAIR, compiled.getRuleType());
        assertEquals(120L, compiled.getCollusionWindowSeconds());
    }

    @Test
    @DisplayName("RAG FIX 5: Verbatim citation guard flags fabricated FINRA Rule 9999-Z while passing grounded SEC Rule 10b-5")
    void verbatimCitationGuardFlagsHallucinations() {
        TypologyLoader loader = new TypologyLoader(new PathMatchingResourcePatternResolver());
        InMemoryVectorStore store = new InMemoryVectorStore();
        store.addChunk(new DocumentChunk("c1", "01_fatf_wash_trading.md",
                "SEC Rule 10b-5 prohibits wash trading and circular activity.", new float[]{1, 0}));

        AssistantService assistant = new AssistantService(ollamaClient, loader, store);
        when(ollamaClient.embed(anyString())).thenReturn(new float[]{1, 0});
        when(ollamaClient.generate(anyString())).thenReturn(
                "Under SEC Rule 10b-5 and fabricated FINRA Rule 9999-Z, flag wash trades.\n" +
                "SUGGESTED RULE: Flag opposite sides within 300 seconds."
        );

        AssistantResponse resp = assistant.query("What rules prohibit wash trading?");
        assertEquals(List.of("FINRA Rule 9999-Z"), resp.getUnverifiedCitations(),
                "Grounded SEC Rule 10b-5 must pass while fabricated FINRA Rule 9999-Z is flagged");
        assertTrue(resp.getAnswer().contains("UNVERIFIED CITATIONS DETECTED"));
    }
}
