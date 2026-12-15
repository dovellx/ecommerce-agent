package com.moyz.adi.cs.memory;

import com.moyz.adi.common.entity.AiModel;
import com.moyz.adi.common.languagemodel.AbstractLLMService;
import com.moyz.adi.common.memory.longterm.LongTermMemoryService;
import com.moyz.adi.common.memory.vo.MemoryAddParam;
import com.moyz.adi.cs.auth.CsVisitorPrincipal;
import com.moyz.adi.cs.config.CsMemoryExtractProperties;
import com.moyz.adi.cs.engine.CsSessionContext;
import com.moyz.adi.cs.entity.CsBot;
import com.moyz.adi.cs.memory.kafka.BuyerMemoryExtractProducer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CsBuyerMemoryExtractTransportTest {

    private CsLongTermMemoryService service;
    private LongTermMemoryService longTermMemoryService;
    private BuyerMemoryExtractProducer producer;
    private CsMemoryExtractProperties properties;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        service = new CsLongTermMemoryService();
        longTermMemoryService = mock(LongTermMemoryService.class);
        producer = mock(BuyerMemoryExtractProducer.class);
        properties = new CsMemoryExtractProperties();
        ObjectProvider<BuyerMemoryExtractProducer> producers = mock(ObjectProvider.class);
        when(producers.getIfAvailable()).thenReturn(producer);
        ReflectionTestUtils.setField(service, "longTermMemoryService", longTermMemoryService);
        ReflectionTestUtils.setField(service, "memoryExtractProperties", properties);
        ReflectionTestUtils.setField(service, "buyerMemoryExtractProducer", producers);
    }

    @Test
    void defaultTransportStaysOnAsync() {
        assertEquals("async", properties.getTransport());
        service.extractBuyerMemoryAsync(context(501L), "正在运输", llm());

        ArgumentCaptor<MemoryAddParam> captor = ArgumentCaptor.forClass(MemoryAddParam.class);
        verify(longTermMemoryService).asyncAdd(captor.capture());
        assertTrue(captor.getValue().isSkipInstructionExtraction());
        assertEquals("正在运输", captor.getValue().getAssistantMessage());
        assertEquals(501L, captor.getValue().getSourceMsgId());
        verify(producer, never()).send(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void kafkaTransportPublishesAndDoesNotWaitOnAsync() {
        properties.setTransport("kafka");
        service.extractBuyerMemoryAsync(context(502L), "已发顺丰", llm());

        verify(producer).send(org.mockito.ArgumentMatchers.any(MemoryAddParam.class));
        verify(longTermMemoryService, never()).asyncAdd(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void nonPositiveSourceMessageIsNotEnqueued() {
        properties.setTransport("kafka");
        service.extractBuyerMemoryAsync(context(0L), "已发顺丰", llm());

        verify(producer, never()).send(org.mockito.ArgumentMatchers.any());
        verify(longTermMemoryService).asyncAdd(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void missingProducerFallsBackToAsync() {
        properties.setTransport("kafka");
        ReflectionTestUtils.setField(service, "buyerMemoryExtractProducer", null);
        service.extractBuyerMemoryAsync(context(503L), "已发顺丰", llm());

        verify(longTermMemoryService).asyncAdd(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void producerFailureFallsBackToAsync() {
        properties.setTransport("kafka");
        org.mockito.Mockito.doThrow(new IllegalStateException("broker down"))
                .when(producer).send(org.mockito.ArgumentMatchers.any());
        service.extractBuyerMemoryAsync(context(504L), "已发顺丰", llm());

        verify(longTermMemoryService).asyncAdd(org.mockito.ArgumentMatchers.any());
    }

    private CsSessionContext context(long sourceMsgId) {
        CsBot bot = new CsBot();
        bot.setId(12L);
        return CsSessionContext.builder()
                .visitor(CsVisitorPrincipal.builder().customerId(88L).build())
                .bot(bot)
                .userMessage("耳机到哪了")
                .customerMessageId(sourceMsgId)
                .build();
    }

    private AbstractLLMService llm() {
        AbstractLLMService llm = org.mockito.Mockito.mock(AbstractLLMService.class);
        when(llm.isEnabled()).thenReturn(true);
        AiModel model = new AiModel();
        model.setPlatform("openai");
        model.setName("fast");
        model.setIsFree(true);
        when(llm.getAiModel()).thenReturn(model);
        return llm;
    }
}
