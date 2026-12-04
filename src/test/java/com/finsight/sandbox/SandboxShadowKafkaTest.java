package com.finsight.sandbox;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.finsight.event.TradeCreatedEvent;
import com.finsight.model.TradeSide;
import com.finsight.surveillance.AlertPersistenceService;
import com.finsight.surveillance.SurveillanceAlert;
import com.finsight.surveillance.SurveillanceConsumer;
import com.finsight.surveillance.engine.RuleEnginePipeline;
import com.finsight.surveillance.engine.RuleMode;
import com.finsight.websocket.AlertWebSocketHandler;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.serializer.JsonSerializer;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.annotation.DirtiesContext;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Hermetic EmbeddedKafka integration test verifying end-to-end event flow:
 * Kafka 'trades.created' -> SurveillanceConsumer (Champion live alerts + WebSocket/DB)
 *                        -> ShadowEvaluationService (Challenger isolated alerts, zero WebSocket leak)
 */
@SpringBootTest(
        classes = {
                SurveillanceConsumer.class,
                RuleEnginePipeline.class,
                RuleRegistryService.class,
                ShadowEvaluationService.class,
                SandboxShadowKafkaTest.Config.class
        },
        properties = {
                "spring.kafka.consumer.auto-offset-reset=earliest",
                "spring.kafka.consumer.value-deserializer=org.springframework.kafka.support.serializer.JsonDeserializer",
                "spring.kafka.consumer.properties.spring.json.trusted.packages=com.finsight.*"
        }
)
@ImportAutoConfiguration(KafkaAutoConfiguration.class)
@EmbeddedKafka(partitions = 1, topics = {"trades.created"}, bootstrapServersProperty = "spring.kafka.bootstrap-servers")
@DirtiesContext
class SandboxShadowKafkaTest {

    @TestConfiguration
    static class Config {
        @Bean
        ObjectMapper objectMapper() {
            ObjectMapper om = new ObjectMapper();
            om.registerModule(new JavaTimeModule());
            return om;
        }

        @Bean
        KafkaTemplate<String, TradeCreatedEvent> kafkaTemplate(EmbeddedKafkaBroker broker) {
            Map<String, Object> props = Map.of(
                    ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, broker.getBrokersAsString(),
                    ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                    ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, JsonSerializer.class
            );
            return new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(props));
        }
    }

    @Autowired
    private KafkaTemplate<String, TradeCreatedEvent> kafkaTemplate;

    @Autowired
    private SurveillanceConsumer surveillanceConsumer;

    @Autowired
    private ShadowEvaluationService shadowEvaluationService;

    @MockBean
    private AlertPersistenceService alertPersistenceService;

    @MockBean
    private AlertWebSocketHandler alertWebSocketHandler;

    @MockBean
    private RuleSpecRepository ruleSpecRepository;

    @MockBean
    private ShadowEvaluationAlertRepository shadowAlertRepository;

    @BeforeEach
    void setUp() {
        surveillanceConsumer.clearAlerts();
        shadowEvaluationService.resetShadowState();
        when(ruleSpecRepository.findByModeOrderByCreatedAtDesc(RuleMode.CHAMPION)).thenReturn(List.of());
        when(ruleSpecRepository.findByModeOrderByCreatedAtDesc(RuleMode.CHALLENGER)).thenReturn(List.of());
        when(shadowAlertRepository.existsByEvalId(anyString())).thenReturn(false);
    }

    @Test
    @DisplayName("EmbeddedKafka Shadow Mode: BRK-A $4.35M block triggers Challenger Shadow Alert with ZERO live WebSocket pollution")
    void kafkaEventTriggersShadowChallengerWithoutLiveLeak() throws Exception {
        // 5 shares of BRK-A @ $870,000 = $4.35M notional (below static 5000-share Champion threshold)
        TradeCreatedEvent brkaEvent = new TradeCreatedEvent(
                777L, "BRK-A", TradeSide.BUY, 5L, new BigDecimal("870000.00"),
                "DESK_INST_1", Instant.now()
        );

        kafkaTemplate.send("trades.created", "777", brkaEvent).get(5, TimeUnit.SECONDS);

        long deadline = System.currentTimeMillis() + 8000;
        while (System.currentTimeMillis() < deadline && shadowEvaluationService.getInMemoryShadowAlerts().isEmpty()) {
            Thread.sleep(100);
        }

        List<SurveillanceAlert> shadowAlerts = shadowEvaluationService.getInMemoryShadowAlerts();
        assertEquals(1, shadowAlerts.size(), "Challenger shadow engine must catch $4.35M BRK-A event over Kafka");
        assertEquals("ADAPTIVE_VOLUME_ANOMALY", shadowAlerts.get(0).getRuleName());

        // Live Champion must remain silent (5 < 5000 shares) and WebSocket must NOT receive shadow alerts
        assertTrue(surveillanceConsumer.getAlerts().isEmpty());
        verifyNoInteractions(alertPersistenceService, alertWebSocketHandler);
        verify(shadowAlertRepository, times(1)).save(argThat(e -> !e.isChampionMatched() && e.getTradeId() == 777L));
    }
}
