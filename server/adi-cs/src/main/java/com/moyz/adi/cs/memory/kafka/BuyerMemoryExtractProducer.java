package com.moyz.adi.cs.memory.kafka;

import com.moyz.adi.common.memory.longterm.LongTermMemoryService;
import com.moyz.adi.common.memory.vo.MemoryAddParam;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Component;

/**
 * Publishes one buyer-memory extraction without waiting for the broker on the buyer thread.
 * A failed send falls back to the in-process async path.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "adi.cs.memory.extract.transport", havingValue = "kafka")
public class BuyerMemoryExtractProducer {

    private final KafkaTemplate<String, BuyerMemoryExtractMessage> kafkaTemplate;
    private final LongTermMemoryService longTermMemoryService;

    public BuyerMemoryExtractProducer(KafkaTemplate<String, BuyerMemoryExtractMessage> kafkaTemplate,
                                      LongTermMemoryService longTermMemoryService) {
        this.kafkaTemplate = kafkaTemplate;
        this.longTermMemoryService = longTermMemoryService;
    }

    public void send(MemoryAddParam param) {
        BuyerMemoryExtractMessage message;
        try {
            message = BuyerMemoryExtractMessage.from(param);
        } catch (RuntimeException ex) {
            fallback(param, ex);
            return;
        }
        String key = Long.toString(message.getCustomerId());
        try {
            kafkaTemplate.send(CsBuyerMemoryTopics.EXTRACT, key, message)
                    .whenComplete((SendResult<String, BuyerMemoryExtractMessage> result, Throwable ex) -> {
                        if (ex != null) {
                            fallback(param, ex);
                        } else if (log.isDebugEnabled() && result != null && result.getRecordMetadata() != null) {
                            log.debug("Buyer memory extract enqueued, sourceMsgId={}, partition={}",
                                    message.getSourceMsgId(), result.getRecordMetadata().partition());
                        }
                    });
        } catch (RuntimeException ex) {
            fallback(param, ex);
        }
    }

    private void fallback(MemoryAddParam param, Throwable ex) {
        log.error("Buyer memory extract kafka send failed, sourceMsgId={}, fallback to async",
                param.getSourceMsgId(), ex);
        longTermMemoryService.asyncAdd(param);
    }
}
