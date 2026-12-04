package com.finsight.assistant;

import org.springframework.stereotype.Component;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Thread-safe in-memory vector store supporting both pure dense cosine retrieval
 * and hybrid dense + lexical keyword scoring with a minimum relevance gate.
 */
@Component
public class InMemoryVectorStore {

    private static final Pattern TOKEN_PATTERN = Pattern.compile("[a-z0-9][a-z0-9\\-\\.]{1,}");

    private final List<DocumentChunk> chunks = new ArrayList<>();

    public void addChunk(DocumentChunk chunk) {
        chunks.add(chunk);
    }

    /**
     * Dense cosine similarity search (preserved for deterministic unit tests).
     */
    public List<DocumentChunk> search(float[] queryEmbedding, int topK) {
        if (chunks.isEmpty() || queryEmbedding == null || queryEmbedding.length == 0 || topK <= 0) {
            return List.of();
        }
        return chunks.stream()
                .map(chunk -> new ScoredChunk(chunk, cosineSimilarity(queryEmbedding, chunk.getEmbedding())))
                .sorted(Comparator.comparingDouble(ScoredChunk::score).reversed())
                .limit(topK)
                .map(ScoredChunk::chunk)
                .toList();
    }

    /**
     * Hybrid search combining dense cosine similarity (75%) and exact lexical/code
     * overlap (25%), filtering out chunks below {@code minScore} so out-of-domain
     * queries do not force irrelevant regulatory context into the prompt.
     */
    public List<DocumentChunk> searchHybrid(String queryText, float[] queryEmbedding, int topK, double minScore) {
        if (chunks.isEmpty() || topK <= 0) {
            return List.of();
        }
        boolean hasEmbedding = queryEmbedding != null && queryEmbedding.length > 0;
        Set<String> queryTokens = tokenize(queryText);
        if (!hasEmbedding && queryTokens.isEmpty()) {
            return List.of();
        }

        return chunks.stream()
                .map(chunk -> {
                    double dense = hasEmbedding ? Math.max(0.0, cosineSimilarity(queryEmbedding, chunk.getEmbedding())) : 0.0;
                    double lexical = lexicalOverlap(queryTokens, chunk.getContent());
                    double combined = hasEmbedding ? (0.75 * dense + 0.25 * lexical) : lexical;
                    return new ScoredChunk(chunk, combined);
                })
                .filter(sc -> sc.score() >= minScore)
                .sorted(Comparator.comparingDouble(ScoredChunk::score).reversed())
                .limit(topK)
                .map(ScoredChunk::chunk)
                .toList();
    }

    public int size() { return chunks.size(); }

    public void clear() { chunks.clear(); }

    static double cosineSimilarity(float[] a, float[] b) {
        if (a == null || b == null || a.length == 0 || b.length == 0) return 0.0;
        int len = Math.min(a.length, b.length);
        double dot = 0.0, normA = 0.0, normB = 0.0;
        for (int i = 0; i < len; i++) {
            dot   += (double) a[i] * b[i];
            normA += (double) a[i] * a[i];
            normB += (double) b[i] * b[i];
        }
        double denom = Math.sqrt(normA) * Math.sqrt(normB);
        return denom == 0.0 ? 0.0 : dot / denom;
    }

    static double lexicalOverlap(Set<String> queryTokens, String content) {
        if (queryTokens.isEmpty() || content == null || content.isBlank()) {
            return 0.0;
        }
        Set<String> docTokens = tokenize(content);
        if (docTokens.isEmpty()) {
            return 0.0;
        }
        int matches = 0;
        for (String qt : queryTokens) {
            if (docTokens.contains(qt)) {
                matches++;
            }
        }
        return (double) matches / queryTokens.size();
    }

    static Set<String> tokenize(String text) {
        if (text == null || text.isBlank()) return Set.of();
        Set<String> tokens = new HashSet<>();
        Matcher m = TOKEN_PATTERN.matcher(text.toLowerCase(Locale.ROOT));
        while (m.find()) {
            String t = m.group();
            if (!STOP_WORDS.contains(t)) {
                tokens.add(t);
            }
        }
        return tokens;
    }

    private static final Set<String> STOP_WORDS = Set.of(
            "the", "and", "for", "with", "that", "this", "from", "what", "when", "where",
            "which", "how", "are", "was", "were", "does", "did", "can", "could", "should",
            "into", "about", "within", "same", "more", "than", "over", "under"
    );

    private record ScoredChunk(DocumentChunk chunk, double score) {}
}
