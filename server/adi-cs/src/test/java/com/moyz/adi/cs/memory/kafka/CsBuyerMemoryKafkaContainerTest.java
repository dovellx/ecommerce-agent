package com.moyz.adi.cs.memory.kafka;

import com.moyz.adi.common.entity.AiModel;
import com.moyz.adi.common.entity.ModelPlatform;
import com.moyz.adi.common.helper.LLMContext;
import com.moyz.adi.common.languagemodel.AbstractLLMService;
import com.moyz.adi.common.memory.longterm.EpisodicMemoryService;
import com.moyz.adi.common.memory.longterm.InMemoryMemoryExtractJobStore;
import com.moyz.adi.common.memory.longterm.InstructionMemoryService;
import com.moyz.adi.common.memory.longterm.LongTermMemoryService;
import com.moyz.adi.common.memory.longterm.MemoryExtractJobState;
import com.moyz.adi.common.memory.longterm.MemoryExtractJobStatus;
import com.moyz.adi.common.memory.longterm.MemoryExtractJobStore;
import com.moyz.adi.common.memory.longterm.MergeCandidates;
import com.moyz.adi.common.memory.longterm.SemanticMemoryService;
import com.moyz.adi.common.memory.vo.MemoryAddParam;
import com.moyz.adi.common.memory.vo.MemoryScope;
import com.moyz.adi.common.service.ModelHealthService;
import com.moyz.adi.cs.config.CsMemoryExtractProperties;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.model.chat.response.ChatResponse;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.util.ReflectionTestUtils;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Broker-backed checks for the buyer-memory topic: partition key, duplicate delivery,
 * a poison record moving to the dead-letter topic, and no instruction writes.
 */
@EnabledIf("dockerAvailable")
@SpringJUnitConfig
@ContextConfiguration(classes = {CsBuyerMemoryKafkaConfig.class, CsBuyerMemoryKafkaContainerTest.TestBeans.class})
@TestPropertySource(properties = {
        "adi.cs.memory.extract.transport=kafka",
        "adi.cs.memory.extract.concurrency=1",
        "adi.cs.memory.extract.retry-interval-ms=0",
        "adi.cs.memory.extract.retry-max-attempts=0"
})
class CsBuyerMemoryKafkaContainerTest {

    private static final boolean DOCKER = dockerAvailable();
    private static final KafkaContainer KAFKA = startKafka();
    private static final String EXTRACTED = """
            {"semantic_facts":["喜欢顺丰"],"episodic_events":[{"summary":"咨询耳机物流","eventType":"GENERAL","importance":3}],"instructions":["禁止私下返现"]}
            """;
    private static final InMemoryMemoryExtractJobStore JOBS = new InMemoryMemoryExtractJobStore();
    private static final EpisodicMemoryService EPISODIC = mock(EpisodicMemoryService.class);
    private static final SemanticMemoryService SEMANTIC = mock(SemanticMemoryService.class);
    private static final InstructionMemoryService INSTRUCTION = mock(InstructionMemoryService.class);
    private static final LongTermMemoryService MEMORY = wiredMemory();

    @DynamicPropertySource
    static void kafkaProperties(DynamicPropertyRegistry registry) {
        if (KAFKA != null) {
            registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        }
    }

    static boolean dockerAvailable() {
        try {
            return DockerClientFactory.instance().isDockerAvailable();
        } catch (Throwable ex) {
            return false;
        }
    }

    @AfterAll
    static void stopKafka() {
        if (KAFKA != null) {
            KAFKA.stop();
        }
    }

    @Autowired
    private BuyerMemoryExtractProducer producer;
    @Value("${spring.kafka.bootstrap-servers}")
    private String bootstrapServers;

    private AbstractLLMService llm;
    private Object previousHealth;

    @BeforeEach
    void prepareModel() {
        previousHealth = ReflectionTestUtils.getField(LLMContext.class, "healthService");
        ModelHealthService health = mock(ModelHealthService.class);
        when(health.isHealthy(any())).thenReturn(true);
        ReflectionTestUtils.setField(LLMContext.class, "healthService", health);
        llm = mock(AbstractLLMService.class);
        ModelPlatform platform = new ModelPlatform();
        platform.setName("openai");
        AiModel model = new AiModel();
        model.setName("fast");
        when(llm.getPlatform()).thenReturn(platform);
        when(llm.getAiModel()).thenReturn(model);
        when(llm.chat(any())).thenReturn(ChatResponse.builder().aiMessage(AiMessage.from(EXTRACTED)).build());
        LLMContext.getAllServices().removeIf(service -> "fast".equalsIgnoreCase(service.getAiModel().getName()));
        LLMContext.addLLMService(llm);
        reset(EPISODIC, SEMANTIC, INSTRUCTION);
        clearInvocations(MEMORY);
        when(SEMANTIC.searchMergeCandidates(anyList(), any(MemoryScope.class))).thenReturn(new MergeCandidates(Map.of(), Map.of()));
    }

    @AfterEach
    void restoreModel() {
        if (llm != null) {
            LLMContext.getAllServices().remove(llm);
        }
        ReflectionTestUtils.setField(LLMContext.class, "healthService", previousHealth);
    }

    @Test
    void messageKeyIsCustomerIdAndDuplicateDeliveryKeepsOneEpisodicSet() throws Exception {
        long sourceMsgId = 8101L;
        MemoryAddParam param = buyerParam(88L, sourceMsgId);
        producer.send(param);
        producer.send(param);

        verify(MEMORY, timeout(30_000).times(2)).add(any());
        verify(EPISODIC, times(1)).replaceBySourceMsgId(any(), anyLong(), eq(sourceMsgId), anyList(), anyBoolean());
        verify(INSTRUCTION, never()).searchMergeCandidates(anyList(), any(MemoryScope.class));
        verify(INSTRUCTION, never()).applyActions(any(), any(MemoryScope.class), anyLong(), anyLong(), any());
        assertEquals("88", record(CsBuyerMemoryTopics.EXTRACT, "88").key());
        assertEquals(MemoryExtractJobStatus.DONE, JOBS.findBySourceMsgId(sourceMsgId).orElseThrow().getStatus());
    }

    @Test
    void badMessageReachesDeadLetterAndTheNextRecordStillCommits() throws Exception {
        byte[] raw = "{bad".getBytes(StandardCharsets.UTF_8);
        publishRaw("91", raw);
        assertArrayEquals(raw, record(CsBuyerMemoryTopics.DLT, "91").value());

        long sourceMsgId = 8102L;
        producer.send(buyerParam(91L, sourceMsgId));
        verify(MEMORY, timeout(30_000)).add(argThat(param ->
                param.getSourceMsgId() != null && param.getSourceMsgId() == sourceMsgId));
        Awaitility.await().atMost(Duration.ofSeconds(20)).until(() ->
                JOBS.findBySourceMsgId(sourceMsgId).map(MemoryExtractJobState::done).orElse(false));
        MemoryExtractJobState job = JOBS.findBySourceMsgId(sourceMsgId).orElseThrow();
        assertEquals(MemoryExtractJobStatus.DONE, job.getStatus());
        verify(INSTRUCTION, never()).applyActions(any(), any(MemoryScope.class), anyLong(), anyLong(), any());
    }

    private MemoryAddParam buyerParam(long customerId, long sourceMsgId) {
        MemoryScope customer = MemoryScope.ofCustomer(customerId);
        return MemoryAddParam.builder()
                .semanticScope(customer)
                .episodicScope(customer)
                .instructionScope(MemoryScope.ofBot(12L))
                .skipInstructionExtraction(true)
                .modelPlatform("openai")
                .modelName("fast")
                .userMessage("耳机到哪了")
                .assistantMessage("正在运输")
                .sourceMsgId(sourceMsgId)
                .isFreeToken(true)
                .build();
    }

    private void publishRaw(String key, byte[] body) throws Exception {
        Properties props = new Properties();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, ByteArraySerializer.class);
        props.put(ProducerConfig.ACKS_CONFIG, "all");
        try (KafkaProducer<String, byte[]> rawProducer = new KafkaProducer<>(props)) {
            rawProducer.send(new ProducerRecord<>(CsBuyerMemoryTopics.EXTRACT, key, body)).get(10, TimeUnit.SECONDS);
        }
    }

    private ConsumerRecord<String, byte[]> record(String topic, String key) {
        Properties props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "observer-" + UUID.randomUUID());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, ByteArrayDeserializer.class);
        props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "true");
        try (KafkaConsumer<String, byte[]> consumer = new KafkaConsumer<>(props)) {
            consumer.subscribe(List.of(topic));
            long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
            while (System.nanoTime() < deadline) {
                for (ConsumerRecord<String, byte[]> record : consumer.poll(Duration.ofMillis(400))) {
                    if (key.equals(record.key())) {
                        return record;
                    }
                }
            }
        }
        return fail("no record on " + topic + " for key " + key);
    }

    private static KafkaContainer startKafka() {
        if (!DOCKER) {
            return null;
        }
        KafkaContainer container = new KafkaContainer(DockerImageName.parse("apache/kafka:3.9.1"))
                .withStartupTimeout(Duration.ofMinutes(3));
        container.start();
        return container;
    }

    @SuppressWarnings("unchecked")
    private static LongTermMemoryService wiredMemory() {
        LongTermMemoryService service = org.mockito.Mockito.spy(new LongTermMemoryService());
        ObjectProvider<MemoryExtractJobStore> jobs = mock(ObjectProvider.class);
        when(jobs.getIfAvailable()).thenReturn(JOBS);
        ReflectionTestUtils.setField(service, "extractJobStore", jobs);
        ReflectionTestUtils.setField(service, "episodicMemoryService", EPISODIC);
        ReflectionTestUtils.setField(service, "semanticMemoryService", SEMANTIC);
        ReflectionTestUtils.setField(service, "instructionMemoryService", INSTRUCTION);
        return service;
    }

    @Configuration
    static class TestBeans {

        @Bean
        CsMemoryExtractProperties memoryExtractProperties() {
            CsMemoryExtractProperties properties = new CsMemoryExtractProperties();
            properties.setTransport("kafka");
            properties.setConcurrency(1);
            properties.setRetryIntervalMs(0);
            properties.setRetryMaxAttempts(0);
            return properties;
        }

        @Bean
        MemoryExtractJobStore memoryExtractJobStore() {
            return JOBS;
        }

        @Bean
        BuyerMemoryExtractListener buyerMemoryExtractListener() {
            return new BuyerMemoryExtractListener(MEMORY);
        }

        @Bean
        BuyerMemoryExtractProducer buyerMemoryExtractProducer(
                KafkaTemplate<String, BuyerMemoryExtractMessage> buyerMemoryExtractKafkaTemplate) {
            return new BuyerMemoryExtractProducer(buyerMemoryExtractKafkaTemplate, MEMORY);
        }
    }
}
