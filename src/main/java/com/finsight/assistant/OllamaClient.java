package com.finsight.assistant;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.List;

/**
 * HTTP client for the local Ollama API with bounded connect/read timeouts.
 */
@Component
public class OllamaClient {

    private static final Logger log = LoggerFactory.getLogger(OllamaClient.class);

    private final RestClient restClient;
    private final String     llmModel;
    private final String     embeddingModel;

    public OllamaClient(
            @Value("${finsight.assistant.ollama-base-url:http://localhost:11434}") String baseUrl,
            @Value("${finsight.assistant.llm-model:llama3.1:8b}")                  String llmModel,
            @Value("${finsight.assistant.embedding-model:nomic-embed-text}")        String embeddingModel) {
        this.llmModel       = llmModel;
        this.embeddingModel = embeddingModel;

        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout((int) Duration.ofSeconds(3).toMillis());
        requestFactory.setReadTimeout((int) Duration.ofSeconds(30).toMillis());

        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .build();
        log.info("OllamaClient configured: base={} llm={} embed={}", baseUrl, llmModel, embeddingModel);
    }

    public float[] embed(String text) {
        try {
            EmbeddingResponse response = restClient.post()
                    .uri("/api/embeddings")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new EmbeddingRequest(embeddingModel, text))
                    .retrieve()
                    .body(EmbeddingResponse.class);

            if (response == null || response.embedding() == null) {
                log.warn("Ollama returned null embedding for text of length {}", text.length());
                return new float[0];
            }
            return toFloatArray(response.embedding());
        } catch (ResourceAccessException e) {
            throw new OllamaUnavailableException(
                "Ollama is not reachable at the configured base URL. " +
                "Run: ollama serve && ollama pull " + embeddingModel, e);
        }
    }

    public String generate(String prompt) {
        try {
            GenerateResponse response = restClient.post()
                    .uri("/api/generate")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new GenerateRequest(llmModel, prompt, false))
                    .retrieve()
                    .body(GenerateResponse.class);

            if (response == null || response.response() == null) {
                log.warn("Ollama returned null generate response");
                return "";
            }
            return response.response();
        } catch (ResourceAccessException e) {
            throw new OllamaUnavailableException(
                "Ollama is not reachable. Run: ollama serve && ollama pull " + llmModel, e);
        }
    }

    private static float[] toFloatArray(List<Double> doubles) {
        float[] result = new float[doubles.size()];
        for (int i = 0; i < doubles.size(); i++) {
            result[i] = doubles.get(i).floatValue();
        }
        return result;
    }

    private record EmbeddingRequest(String model, String prompt) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record EmbeddingResponse(List<Double> embedding) {}

    private record GenerateRequest(String model, String prompt, boolean stream) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record GenerateResponse(String model, String response, boolean done) {}

    public static class OllamaUnavailableException extends RuntimeException {
        public OllamaUnavailableException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
