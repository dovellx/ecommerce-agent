package com.moyz.adi.cs.memory.kafka;

import com.moyz.adi.common.memory.longterm.MemoryExtractJobStore;
import com.moyz.adi.common.util.JsonUtil;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.ConsumerRecordRecoverer;
import org.springframework.kafka.support.serializer.DeserializationException;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * Publishes a poison or exhausted record to the dead-letter topic, then the error handler
 * commits the source offset. A known source message is marked FAILED and is not retried
 * until a later delivery finds it is not DONE.
 */
@Slf4j
public class BuyerMemoryExtractRecoverer implements ConsumerRecordRecoverer {

    private final KafkaTemplate<String, byte[]> dltTemplate;
    private final MemoryExtractJobStore jobStore;

    public BuyerMemoryExtractRecoverer(KafkaTemplate<String, byte[]> dltTemplate, MemoryExtractJobStore jobStore) {
        this.dltTemplate = dltTemplate;
        this.jobStore = jobStore;
    }

    @Override
    public void accept(ConsumerRecord<?, ?> record, Exception exception) {
        markFailed(record, exception);
        String key = record.key() == null ? null : record.key().toString();
        byte[] body = rawPayload(record, exception);
        try {
            dltTemplate.send(CsBuyerMemoryTopics.DLT, record.partition(), key, body).get(15, TimeUnit.SECONDS);
            log.error("Buyer memory extract moved to dead letter, key={}, partition={}, offset={}",
                    key, record.partition(), record.offset(), exception);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while publishing buyer memory extract dead letter", ex);
        } catch (Exception ex) {
            throw new IllegalStateException("failed to publish buyer memory extract dead letter", ex);
        }
    }

    private void markFailed(ConsumerRecord<?, ?> record, Exception exception) {
        Long sourceMsgId = sourceMsgId(record);
        if (sourceMsgId == null || sourceMsgId <= 0 || jobStore == null) {
            return;
        }
        try {
            String message = exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage();
            jobStore.markFailed(sourceMsgId, message);
        } catch (RuntimeException ex) {
            log.error("Failed to mark buyer memory extract job FAILED, sourceMsgId={}", sourceMsgId, ex);
        }
    }

    private Long sourceMsgId(ConsumerRecord<?, ?> record) {
        if (record.value() instanceof BuyerMemoryExtractMessage message) {
            return message.getSourceMsgId();
        }
        return null;
    }

    private byte[] rawPayload(ConsumerRecord<?, ?> record, Exception exception) {
        for (Throwable current = exception; current != null; current = current.getCause()) {
            if (current instanceof DeserializationException deserialization && deserialization.getData() != null) {
                return deserialization.getData();
            }
        }
        if (record.value() instanceof byte[] bytes) {
            return bytes;
        }
        if (record.value() != null) {
            String json = JsonUtil.toJson(record.value());
            if (json != null) {
                return json.getBytes(StandardCharsets.UTF_8);
            }
        }
        return new byte[0];
    }
}
