package com.moyz.adi.cs.memory;

import com.moyz.adi.common.config.AdiProperties;
import com.moyz.adi.common.cosntant.AdiConstant;
import com.moyz.adi.common.entity.CharacterMemoryEpisodic;
import com.moyz.adi.common.entity.CharacterMemoryInstruction;
import com.moyz.adi.common.entity.CharacterMemorySemantic;
import com.moyz.adi.common.memory.longterm.EpisodicMemoryService;
import com.moyz.adi.common.memory.longterm.InstructionMemoryService;
import com.moyz.adi.common.memory.longterm.SemanticMemoryService;
import com.moyz.adi.common.memory.vo.MemoryScope;
import com.moyz.adi.common.service.CharacterMemoryEpisodicService;
import com.moyz.adi.common.service.CharacterMemoryInstructionService;
import com.moyz.adi.common.service.CharacterMemorySemanticService;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.output.Response;
import dev.langchain4j.store.embedding.EmbeddingStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 长期记忆解耦验证：确认买家画像按 {@code CUSTOMER:customerId}、客服口径指令按 {@code BOT:botId} 独立隔离，
 * 彻底解耦对 {@code characterId} 的依赖。
 */
class CsLongTermMemoryDecouplingTest {

    private EmbeddingModel embeddingModel;
    private EmbeddingStore<TextSegment> semanticStore;
    private EmbeddingStore<TextSegment> episodicStore;
    private CharacterMemorySemanticService semanticRelService;
    private CharacterMemoryEpisodicService episodicRelService;
    private CharacterMemoryInstructionService instructionRelService;

    private SemanticMemoryService semanticMemoryService;
    private EpisodicMemoryService episodicMemoryService;
    private InstructionMemoryService instructionMemoryService;
    private CsLongTermMemoryService csLongTermMemoryService;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        embeddingModel = mock(EmbeddingModel.class);
        when(embeddingModel.embed(anyString())).thenReturn(Response.from(new Embedding(new float[]{0.2f, 0.3f})));
        semanticStore = mock(EmbeddingStore.class);
        episodicStore = mock(EmbeddingStore.class);
        semanticRelService = mock(CharacterMemorySemanticService.class);
        episodicRelService = mock(CharacterMemoryEpisodicService.class);
        instructionRelService = mock(CharacterMemoryInstructionService.class);

        semanticMemoryService = new SemanticMemoryService();
        ReflectionTestUtils.setField(semanticMemoryService, "semanticEmbeddingStore", semanticStore);
        ReflectionTestUtils.setField(semanticMemoryService, "embeddingModel", embeddingModel);
        ReflectionTestUtils.setField(semanticMemoryService, "adiProperties", new AdiProperties());
        ReflectionTestUtils.setField(semanticMemoryService, "characterMemorySemanticService", semanticRelService);

        episodicMemoryService = new EpisodicMemoryService();
        ReflectionTestUtils.setField(episodicMemoryService, "episodicEmbeddingStore", episodicStore);
        ReflectionTestUtils.setField(episodicMemoryService, "embeddingModel", embeddingModel);
        ReflectionTestUtils.setField(episodicMemoryService, "characterMemoryEpisodicService", episodicRelService);

        instructionMemoryService = new InstructionMemoryService();
        ReflectionTestUtils.setField(instructionMemoryService, "characterMemoryInstructionService", instructionRelService);

        csLongTermMemoryService = new CsLongTermMemoryService();
        ReflectionTestUtils.setField(csLongTermMemoryService, "semanticMemoryService", semanticMemoryService);
        ReflectionTestUtils.setField(csLongTermMemoryService, "episodicMemoryService", episodicMemoryService);
        ReflectionTestUtils.setField(csLongTermMemoryService, "instructionMemoryService", instructionMemoryService);
        ReflectionTestUtils.setField(csLongTermMemoryService, "characterMemorySemanticService", semanticRelService);
        ReflectionTestUtils.setField(csLongTermMemoryService, "characterMemoryEpisodicService", episodicRelService);
        ReflectionTestUtils.setField(csLongTermMemoryService, "characterMemoryInstructionService", instructionRelService);
    }

    @Test
    @SuppressWarnings("unchecked")
    void buyerProfileSemanticAndEpisodicWriteUnderCustomerScopeWithoutCharacterId() {
        csLongTermMemoryService.saveBuyerProfileFact(88L, "偏好顺丰速运，工作日下午签收");

        ArgumentCaptor<CharacterMemorySemantic> relCaptor = ArgumentCaptor.forClass(CharacterMemorySemantic.class);
        verify(semanticRelService).save(relCaptor.capture());
        assertEquals(0L, relCaptor.getValue().getCharacterId());
        assertEquals("CUSTOMER", relCaptor.getValue().getScopeType());
        assertEquals(88L, relCaptor.getValue().getScopeId());

        ArgumentCaptor<List<TextSegment>> segCaptor = ArgumentCaptor.forClass(List.class);
        verify(semanticStore).addAll(anyList(), anyList(), segCaptor.capture());
        Metadata meta = segCaptor.getValue().get(0).metadata();
        assertEquals("CUSTOMER", meta.getString(AdiConstant.MetadataKey.SCOPE_TYPE));
        assertEquals(88L, meta.getLong(AdiConstant.MetadataKey.SCOPE_ID));
        assertFalse(meta.containsKey(AdiConstant.MetadataKey.CHARACTER_ID));

        csLongTermMemoryService.recordBuyerEpisodicEvent(88L, 901L, "订单 ORD202612020011 耳机破损申请售后", "GENERAL", 4);
        ArgumentCaptor<Collection<CharacterMemoryEpisodic>> epCaptor = ArgumentCaptor.forClass(Collection.class);
        verify(episodicRelService).saveBatch(epCaptor.capture());
        CharacterMemoryEpisodic epRow = epCaptor.getValue().iterator().next();
        assertEquals(0L, epRow.getCharacterId());
        assertEquals("CUSTOMER", epRow.getScopeType());
        assertEquals(88L, epRow.getScopeId());
    }

    @Test
    void botInstructionsWriteUnderBotScopeWithoutCharacterId() {
        csLongTermMemoryService.saveBotInstruction(12L, 1L, "禁止对买家承诺私下微信返现");

        ArgumentCaptor<CharacterMemoryInstruction> captor = ArgumentCaptor.forClass(CharacterMemoryInstruction.class);
        verify(instructionRelService).save(captor.capture());
        assertEquals(0L, captor.getValue().getCharacterId());
        assertEquals("BOT", captor.getValue().getScopeType());
        assertEquals(12L, captor.getValue().getScopeId());
        assertEquals("禁止对买家承诺私下微信返现", captor.getValue().getContent());
    }

    @Test
    void loadMemorySnapshotCombinesCustomerProfileAndBotInstructionsIndependently() {
        CharacterMemorySemantic fact = new CharacterMemorySemantic();
        fact.setContent("黑卡VIP，偏好顺丰快递");
        when(semanticRelService.listAliveByScope(eq(MemoryScope.ofCustomer(88L)), anyInt()))
                .thenReturn(List.of(fact));

        CharacterMemoryEpisodic event = new CharacterMemoryEpisodic();
        event.setContent("上周咨询过咖啡机滞留物流");
        event.setCreateTime(LocalDateTime.of(2026, 12, 1, 10, 0));
        when(episodicRelService.listRecentByScope(eq(MemoryScope.ofCustomer(88L)), anyInt()))
                .thenReturn(List.of(event));

        CharacterMemoryInstruction rule = new CharacterMemoryInstruction();
        rule.setContent("黑卡VIP优先提示顺丰包邮与绿色通道");
        when(instructionRelService.listForInjection(eq(MemoryScope.ofBot(12L))))
                .thenReturn(List.of(rule));

        CsLongTermMemoryService.CsMemorySnapshot snapshot =
                csLongTermMemoryService.loadMemorySnapshot(88L, 12L, "物流怎么样了");

        assertEquals(1, snapshot.getBuyerSemanticFacts().size());
        assertEquals(1, snapshot.getBuyerEpisodicEvents().size());
        assertEquals(1, snapshot.getBotInstructions().size());
        assertTrue(snapshot.getPromptBlock().contains("[买家画像记忆]"));
        assertTrue(snapshot.getPromptBlock().contains("黑卡VIP，偏好顺丰快递"));
        assertTrue(snapshot.getPromptBlock().contains("[客服口径指令（必须严格遵守）]"));
        assertTrue(snapshot.getPromptBlock().contains("黑卡VIP优先提示顺丰包邮与绿色通道"));
    }
}
