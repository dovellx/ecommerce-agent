package com.moyz.adi.cs.memory.kafka;

import com.moyz.adi.common.memory.longterm.MemoryExtractJobStore;
import com.moyz.adi.common.util.JsonUtil;
import com.moyz.adi.cs.config.CsMemoryExtractProperties;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.serializer.DeserializationException;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.kafka.support.serializer.JacksonJsonDeserializer;
import org.springframework.kafka.support.serializer.JacksonJsonSerializer;
import org.springframework.messaging.converter.MessageConversionException;
import org.springframework.util.backoff.FixedBackOff;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashMap;
import java.util.Map;

/**
 * Buyer-memory Kafka wiring. Beans exist only when {@code adi.cs.memory.extract.transport=kafka},
 * so the default async path and ordinary unit tests do not open a broker connection.
 */
@Configuration
@EnableKafka
@ConditionalOnProperty(name = "adi.cs.memory.extract.transport", havingValue = "kafka")
public class CsBuyerMemoryKafkaConfig {

    @Value("${spring.kafka.bootstrap-servers:localhost:9092}")
    private String bootstrapServers;

    @Bean
    public KafkaAdmin buyerMemoryKafkaAdmin() {
        Map<String, Object> config = new HashMap<>();
        config.put(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        KafkaAdmin admin = new KafkaAdmin(config);
        admin.setFatalIfBrokerNotAvailable(false);
        admin.setAutoCreate(true);
        return admin;
    }

    @Bean
    public org.apache.kafka.clients.admin.NewTopic buyerMemoryExtractTopic() {
        return TopicBuilder.name(CsBuyerMemoryTopics.EXTRACT)
                .partitions(CsBuyerMemoryTopics.PARTITIONS)
                .replicas(1)
                .build();
    }

    @Bean
    public org.apache.kafka.clients.admin.NewTopic buyerMemoryExtractDltTopic() {
        return TopicBuilder.name(CsBuyerMemoryTopics.DLT)
                .partitions(CsBuyerMemoryTopics.PARTITIONS)
                .replicas(1)
                .build();
    }

    @Bean
    public ProducerFactory<String, BuyerMemoryExtractMessage> buyerMemoryExtractProducerFactory() {
        DefaultKafkaProducerFactory<String, BuyerMemoryExtractMessage> factory =
                new DefaultKafkaProducerFactory<>(producerConfig());
        factory.setKeySerializer(new StringSerializer());
        factory.setValueSerializer(new JacksonJsonSerializer<BuyerMemoryExtractMessage>(jsonMapper()).noTypeInfo());
        return factory;
    }

    @Bean
    public KafkaTemplate<String, BuyerMemoryExtractMessage> buyerMemoryExtractKafkaTemplate(
            ProducerFactory<String, BuyerMemoryExtractMessage> buyerMemoryExtractProducerFactory) {
        return new KafkaTemplate<>(buyerMemoryExtractProducerFactory);
    }

    @Bean
    public KafkaTemplate<String, byte[]> buyerMemoryExtractDltTemplate() {
        Map<String, Object> config = producerConfig();
        DefaultKafkaProducerFactory<String, byte[]> factory = new DefaultKafkaProducerFactory<>(config);
        factory.setKeySerializer(new StringSerializer());
        factory.setValueSerializer(new ByteArraySerializer());
        return new KafkaTemplate<>(factory);
    }

    @Bean
    public ConsumerFactory<String, BuyerMemoryExtractMessage> buyerMemoryExtractConsumerFactory() {
        JacksonJsonDeserializer<BuyerMemoryExtractMessage> jsonDeserializer =
                new JacksonJsonDeserializer<>(BuyerMemoryExtractMessage.class, jsonMapper())
                        .ignoreTypeHeaders()
                        .trustedPackages("*");
        DefaultKafkaConsumerFactory<String, BuyerMemoryExtractMessage> factory =
                new DefaultKafkaConsumerFactory<>(consumerConfig());
        factory.setKeyDeserializer(new StringDeserializer());
        factory.setValueDeserializer(new ErrorHandlingDeserializer<>(jsonDeserializer));
        return factory;
    }

    @Bean
    public DefaultErrorHandler buyerMemoryExtractErrorHandler(
            KafkaTemplate<String, byte[]> buyerMemoryExtractDltTemplate,
            MemoryExtractJobStore memoryExtractJobStore,
            CsMemoryExtractProperties properties) {
        BuyerMemoryExtractRecoverer recoverer =
                new BuyerMemoryExtractRecoverer(buyerMemoryExtractDltTemplate, memoryExtractJobStore);
        long interval = Math.max(0L, properties.getRetryIntervalMs());
        long attempts = Math.max(0L, properties.getRetryMaxAttempts());
        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, new FixedBackOff(interval, attempts));
        handler.addNotRetryableExceptions(
                DeserializationException.class,
                IllegalArgumentException.class,
                MessageConversionException.class);
        handler.setAckAfterHandle(true);
        handler.setCommitRecovered(true);
        return handler;
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, BuyerMemoryExtractMessage> buyerMemoryExtractContainerFactory(
            ConsumerFactory<String, BuyerMemoryExtractMessage> buyerMemoryExtractConsumerFactory,
            DefaultErrorHandler buyerMemoryExtractErrorHandler,
            CsMemoryExtractProperties properties) {
        ConcurrentKafkaListenerContainerFactory<String, BuyerMemoryExtractMessage> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(buyerMemoryExtractConsumerFactory);
        factory.setConcurrency(Math.max(1, properties.getConcurrency()));
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.MANUAL);
        factory.setCommonErrorHandler(buyerMemoryExtractErrorHandler);
        return factory;
    }

    private Map<String, Object> producerConfig() {
        Map<String, Object> config = new HashMap<>();
        config.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        config.put(ProducerConfig.ACKS_CONFIG, "all");
        config.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
        config.put(ProducerConfig.LINGER_MS_CONFIG, 0);
        return config;
    }

    private Map<String, Object> consumerConfig() {
        Map<String, Object> config = new HashMap<>();
        config.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        config.put(ConsumerConfig.GROUP_ID_CONFIG, CsBuyerMemoryTopics.GROUP);
        config.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        config.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        config.put(ConsumerConfig.MAX_POLL_RECORDS_CONFIG, 1);
        config.put(ConsumerConfig.MAX_POLL_INTERVAL_MS_CONFIG, 600_000);
        return config;
    }

    private static JsonMapper jsonMapper() {
        ObjectMapper mapper = JsonUtil.getObjectMapper();
        if (mapper instanceof JsonMapper jsonMapper) {
            return jsonMapper;
        }
        throw new IllegalStateException("JsonUtil mapper is not a JsonMapper");
    }
}
