package com.moyz.adi.cs.memory.kafka;

import com.moyz.adi.common.memory.longterm.InMemoryMemoryExtractJobStore;
import com.moyz.adi.common.memory.longterm.MemoryExtractJobStatus;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.serializer.DeserializationException;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BuyerMemoryExtractRecovererTest {

    @Test
    @SuppressWarnings("unchecked")
    void deadLetterKeepsTheRawBytesAndMarksTheJobFailed() throws Exception {
        InMemoryMemoryExtractJobStore jobs = new InMemoryMemoryExtractJobStore();
        jobs.insertReceived(501L, 88L, 12L);
        KafkaTemplate<String, byte[]> template = mock(KafkaTemplate.class);
        when(template.send(any(), anyInt(), any(), any())).thenReturn(CompletableFuture.completedFuture(null));
        BuyerMemoryExtractRecoverer recoverer = new BuyerMemoryExtractRecoverer(template, jobs);

        BuyerMemoryExtractMessage message = new BuyerMemoryExtractMessage();
        message.setSourceMsgId(501L);
        ConsumerRecord<String, BuyerMemoryExtractMessage> record =
                new ConsumerRecord<>(CsBuyerMemoryTopics.EXTRACT, 2, 4L, "88", message);
        recoverer.accept(record, new IllegalStateException("429 rate limit"));

        assertEquals(MemoryExtractJobStatus.FAILED, jobs.findBySourceMsgId(501L).orElseThrow().getStatus());
        verify(template).send(eq(CsBuyerMemoryTopics.DLT), eq(2), eq("88"), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void deserializationFailurePublishesTheOriginalBytesWithoutAJobRow() throws Exception {
        KafkaTemplate<String, byte[]> template = mock(KafkaTemplate.class);
        when(template.send(any(), anyInt(), any(), any())).thenReturn(CompletableFuture.completedFuture(null));
        BuyerMemoryExtractRecoverer recoverer = new BuyerMemoryExtractRecoverer(template, new InMemoryMemoryExtractJobStore());
        byte[] raw = "{bad".getBytes(StandardCharsets.UTF_8);
        ConsumerRecord<String, Object> record = new ConsumerRecord<>(CsBuyerMemoryTopics.EXTRACT, 1, 0L, "91", null);

        recoverer.accept(record, new DeserializationException("bad json", raw, false, new IllegalArgumentException("json")));

        ArgumentCaptor<byte[]> body = ArgumentCaptor.forClass(byte[].class);
        verify(template).send(eq(CsBuyerMemoryTopics.DLT), eq(1), eq("91"), body.capture());
        assertArrayEquals(raw, body.getValue());
    }

    @Test
    @SuppressWarnings("unchecked")
    void doneJobIsNotReopenedByTheDeadLetter() {
        InMemoryMemoryExtractJobStore jobs = new InMemoryMemoryExtractJobStore();
        jobs.insertReceived(501L, 88L, 12L);
        jobs.markDone(501L);
        KafkaTemplate<String, byte[]> template = mock(KafkaTemplate.class);
        when(template.send(any(), anyInt(), any(), any())).thenReturn(CompletableFuture.completedFuture(null));
        BuyerMemoryExtractRecoverer recoverer = new BuyerMemoryExtractRecoverer(template, jobs);
        BuyerMemoryExtractMessage message = new BuyerMemoryExtractMessage();
        message.setSourceMsgId(501L);

        recoverer.accept(new ConsumerRecord<>(CsBuyerMemoryTopics.EXTRACT, 0, 1L, "88", message),
                new IllegalStateException("late"));

        assertEquals(MemoryExtractJobStatus.DONE, jobs.findBySourceMsgId(501L).orElseThrow().getStatus());
    }
}
