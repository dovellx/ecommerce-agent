package com.moyz.adi.cs.memory.kafka;

import com.moyz.adi.common.memory.longterm.LongTermMemoryService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * Consumes buyer-memory extractions on the listener thread and calls the synchronous add.
 * The offset is acknowledged only after the job reaches DONE, or by the error handler after
 * the record is published to the dead-letter topic.
 */
@Component
@ConditionalOnProperty(name = "adi.cs.memory.extract.transport", havingValue = "kafka")
public class BuyerMemoryExtractListener {

    private final LongTermMemoryService longTermMemoryService;

    public BuyerMemoryExtractListener(LongTermMemoryService longTermMemoryService) {
        this.longTermMemoryService = longTermMemoryService;
    }

    @KafkaListener(
            topics = CsBuyerMemoryTopics.EXTRACT,
            groupId = CsBuyerMemoryTopics.GROUP,
            containerFactory = "buyerMemoryExtractContainerFactory"
    )
    public void onMessage(ConsumerRecord<String, BuyerMemoryExtractMessage> record, Acknowledgment acknowledgment) {
        if (record.value() == null) {
            throw new IllegalArgumentException("buyer memory extract payload is empty");
        }
        longTermMemoryService.add(record.value().toParam());
        acknowledgment.acknowledge();
    }
}
