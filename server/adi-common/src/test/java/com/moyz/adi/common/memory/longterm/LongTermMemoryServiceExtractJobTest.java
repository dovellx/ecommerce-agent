package com.moyz.adi.common.memory.longterm;

import com.moyz.adi.common.entity.AiModel;
import com.moyz.adi.common.entity.ModelPlatform;
import com.moyz.adi.common.helper.LLMContext;
import com.moyz.adi.common.languagemodel.AbstractLLMService;
import com.moyz.adi.common.memory.vo.MemoryAddParam;
import com.moyz.adi.common.memory.vo.MemoryScope;
import com.moyz.adi.common.service.CharacterMemoryInstructionService;
import com.moyz.adi.common.service.ModelHealthService;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.model.chat.response.ChatResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Async;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LongTermMemoryServiceExtractJobTest {

    private static final String EPISODE_AND_INSTRUCTION = """
            {"semantic_facts":[],"episodic_events":[{"summary":"咨询耳机物流","eventType":"GENERAL","importance":3}],"instructions":["禁止私下返现"]}
            """;
    private static final String EMPTY_WITH_INSTRUCTION = """
            {"semantic_facts":[],"episodic_events":[],"instructions":["禁止私下返现"]}
            """;
    private static final String FACT_AND_INSTRUCTION = """
            {"semantic_facts":["喜欢顺丰"],"episodic_events":[{"summary":"咨询物流","eventType":"GENERAL","importance":2}],"instructions":["禁止私下返现"]}
            """;
    private static final String MERGE_ACTIONS = """
            {"actions":[{"fact":"喜欢顺丰","id":"0","text":"喜欢顺丰速运","event":"ADD"}]}
            """;

    private LongTermMemoryService service;
    private InMemoryMemoryExtractJobStore jobs;
    private AbstractLLMService llm;
    private EpisodicMemoryService episodic;
    private SemanticMemoryService semantic;
    private InstructionMemoryService instruction;
    private Object previousHealth;
    private final AtomicInteger chats = new AtomicInteger();

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        previousHealth = ReflectionTestUtils.getField(LLMContext.class, "healthService");
        ModelHealthService health = mock(ModelHealthService.class);
        when(health.isHealthy(any())).thenReturn(true);
        ReflectionTestUtils.setField(LLMContext.class, "healthService", health);

        llm = mock(AbstractLLMService.class);
        ModelPlatform platform = new ModelPlatform();
        platform.setName("openai");
        AiModel model = new AiModel();
        model.setName("fast");
        model.setIsEnable(true);
        model.setIsFree(true);
        when(llm.getPlatform()).thenReturn(platform);
        when(llm.getAiModel()).thenReturn(model);
        LLMContext.addLLMService(llm);

        jobs = new InMemoryMemoryExtractJobStore();
        episodic = mock(EpisodicMemoryService.class);
        semantic = mock(SemanticMemoryService.class);
        instruction = mock(InstructionMemoryService.class);
        ObjectProvider<MemoryExtractJobStore> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(jobs);

        service = new LongTermMemoryService();
        ReflectionTestUtils.setField(service, "extractJobStore", provider);
        ReflectionTestUtils.setField(service, "episodicMemoryService", episodic);
        ReflectionTestUtils.setField(service, "semanticMemoryService", semantic);
        ReflectionTestUtils.setField(service, "instructionMemoryService", instruction);
        CharacterMemoryInstructionService instructionRows = mock(CharacterMemoryInstructionService.class);
        when(instructionRows.countAliveByCharacter(anyLong())).thenReturn(0L);
        when(instructionRows.countAliveByScope(any())).thenReturn(0L);
        ReflectionTestUtils.setField(service, "characterMemoryInstructionService", instructionRows);
        chats.set(0);
    }

    @AfterEach
    void tearDown() {
        LLMContext.getAllServices().remove(llm);
        ReflectionTestUtils.setField(LLMContext.class, "healthService", previousHealth);
    }

    @Test
    void asyncAddStaysAsyncAndAddStaysSynchronous() throws Exception {
        Method asyncAdd = LongTermMemoryService.class.getMethod("asyncAdd", MemoryAddParam.class);
        Method add = LongTermMemoryService.class.getMethod("add", MemoryAddParam.class);
        assertNotNull(asyncAdd.getAnnotation(Async.class));
        assertNull(add.getAnnotation(Async.class));
    }

    @Test
    void sameSourceMessageKeepsOneEpisodicSetAndSkipsInstructions() {
        when(llm.chat(any())).thenReturn(chat(EPISODE_AND_INSTRUCTION));
        MemoryAddParam param = buyerParam(701L);

        service.add(param);
        service.add(param);

        verify(llm, times(1)).chat(any());
        verify(episodic, times(1)).replaceBySourceMsgId(
                any(), anyLong(), org.mockito.ArgumentMatchers.eq(701L), anyList(), anyBoolean());
        verify(episodic, never()).batchAdd(any(MemoryScope.class), anyLong(), anyLong(), anyList(), anyBoolean());
        verify(instruction, never()).searchMergeCandidates(anyList(), any(MemoryScope.class));
        verify(instruction, never()).applyActions(any(), any(MemoryScope.class), anyLong(), anyLong(), any());
        assertEquals(MemoryExtractJobStatus.DONE, jobs.findBySourceMsgId(701L).orElseThrow().getStatus());
    }

    @Test
    void emptyExtractionMarksDoneWithoutRetryingTheModel() {
        when(llm.chat(any())).thenReturn(chat(EMPTY_WITH_INSTRUCTION));
        MemoryAddParam param = buyerParam(702L);

        service.add(param);
        service.add(param);

        verify(llm, times(1)).chat(any());
        verify(episodic, never()).replaceBySourceMsgId(any(), anyLong(), anyLong(), anyList(), anyBoolean());
        verify(instruction, never()).applyActions(any(), any(MemoryScope.class), anyLong(), anyLong(), any());
        assertEquals(MemoryExtractJobStatus.DONE, jobs.findBySourceMsgId(702L).orElseThrow().getStatus());
        assertTrue(jobs.findBySourceMsgId(702L).orElseThrow().isSemanticApplied() == false);
    }

    @Test
    void failedAnalysisIsReappliedFromSavedActionsWithoutAnotherModelCall() {
        when(llm.chat(any())).thenAnswer(invocation -> chat(chats.incrementAndGet() == 1 ? FACT_AND_INSTRUCTION : MERGE_ACTIONS));
        when(semantic.searchMergeCandidates(anyList(), any(MemoryScope.class))).thenReturn(new MergeCandidates(
                Map.of("喜欢顺丰", List.of(Map.of("id", "0", "text", "旧事实"))),
                Map.of("喜欢顺丰", Map.of("0", "emb-1"))));
        AtomicInteger applies = new AtomicInteger();
        org.mockito.Mockito.doAnswer(invocation -> {
            if (applies.incrementAndGet() == 1) {
                throw new IllegalStateException("db down");
            }
            return null;
        }).when(semantic).applyActions(any(), any(MemoryScope.class), anyLong(), any());

        MemoryAddParam param = buyerParam(703L);
        IllegalStateException first = assertThrows(IllegalStateException.class, () -> service.add(param));
        assertTrue(first.getMessage().contains("db down"));
        assertEquals(MemoryExtractJobStatus.RECEIVED, jobs.findBySourceMsgId(703L).orElseThrow().getStatus());
        assertTrue(jobs.findBySourceMsgId(703L).orElseThrow().getErrorMsg().contains("db down"));

        service.add(param);

        verify(llm, times(2)).chat(any());
        verify(semantic, times(1)).searchMergeCandidates(anyList(), any(MemoryScope.class));
        verify(semantic, times(2)).applyActions(any(), any(MemoryScope.class), anyLong(), any());
        verify(instruction, never()).searchMergeCandidates(anyList(), any(MemoryScope.class));
        verify(episodic, times(1)).replaceBySourceMsgId(any(), anyLong(), org.mockito.ArgumentMatchers.eq(703L), anyList(), anyBoolean());
        assertEquals(MemoryExtractJobStatus.DONE, jobs.findBySourceMsgId(703L).orElseThrow().getStatus());
        assertTrue(jobs.findBySourceMsgId(703L).orElseThrow().isSemanticApplied());
    }

    @Test
    void modelFailureStaysReceivedUntilALaterAttemptSucceeds() {
        when(llm.chat(any())).thenAnswer(invocation -> {
            if (chats.incrementAndGet() == 1) {
                throw new IllegalStateException("429 rate limit");
            }
            return chat(EMPTY_WITH_INSTRUCTION);
        });
        MemoryAddParam param = buyerParam(704L);

        assertThrows(IllegalStateException.class, () -> service.add(param));
        assertEquals(MemoryExtractJobStatus.RECEIVED, jobs.findBySourceMsgId(704L).orElseThrow().getStatus());

        service.add(param);

        verify(llm, times(2)).chat(any());
        assertEquals(MemoryExtractJobStatus.DONE, jobs.findBySourceMsgId(704L).orElseThrow().getStatus());
    }

    @Test
    void characterChatKeepsAppendAndInstructionExtraction() {
        when(llm.chat(any())).thenAnswer(invocation -> chat(chats.incrementAndGet() == 1 ? EPISODE_AND_INSTRUCTION : MERGE_ACTIONS));
        when(instruction.searchMergeCandidates(anyList(), any(MemoryScope.class))).thenReturn(new MergeCandidates(
                Map.of("禁止私下返现", List.of(Map.of("id", "0", "text", "旧口径"))),
                Map.of("禁止私下返现", Map.of("0", "rule-1"))));

        service.add(MemoryAddParam.builder()
                .characterId(9L)
                .modelPlatform("openai")
                .modelName("fast")
                .userMessage("记住，不要私下返现")
                .assistantMessage("好的")
                .sourceMsgId(800L)
                .build());

        verify(episodic, times(1)).batchAdd(any(MemoryScope.class), anyLong(), org.mockito.ArgumentMatchers.eq(800L), anyList(), anyBoolean());
        verify(episodic, never()).replaceBySourceMsgId(any(), anyLong(), anyLong(), anyList(), anyBoolean());
        verify(instruction, times(1)).applyActions(any(), any(MemoryScope.class), anyLong(), anyLong(), any());
        assertTrue(jobs.findBySourceMsgId(800L).isEmpty());
    }

    @Test
    void nonPositiveSourceMessageDoesNotEnterTheJob() {
        when(llm.chat(any())).thenReturn(chat(EPISODE_AND_INSTRUCTION));

        service.add(buyerParam(0L));

        verify(episodic, times(1)).batchAdd(any(MemoryScope.class), anyLong(), org.mockito.ArgumentMatchers.eq(0L), anyList(), anyBoolean());
        verify(episodic, never()).replaceBySourceMsgId(any(), anyLong(), anyLong(), anyList(), anyBoolean());
        assertTrue(jobs.findBySourceMsgId(0L).isEmpty());
    }

    private MemoryAddParam buyerParam(long sourceMsgId) {
        MemoryScope customer = MemoryScope.ofCustomer(88L);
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

    private ChatResponse chat(String text) {
        return ChatResponse.builder().aiMessage(AiMessage.from(text)).build();
    }
}
