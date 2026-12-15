package com.moyz.adi.common.memory.longterm;

import com.moyz.adi.common.entity.CharacterMemoryEpisodic;
import com.moyz.adi.common.memory.vo.ExtractedEpisodicEvent;
import com.moyz.adi.common.memory.vo.MemoryScope;
import com.moyz.adi.common.service.CharacterMemoryEpisodicService;
import com.moyz.adi.common.util.UuidUtil;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.output.Response;
import dev.langchain4j.store.embedding.EmbeddingStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EpisodicMemoryReplaceTest {

    private EmbeddingStore<TextSegment> store;
    private CharacterMemoryEpisodicService rows;
    private EpisodicMemoryService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        EmbeddingModel embeddingModel = mock(EmbeddingModel.class);
        when(embeddingModel.embed(anyString())).thenReturn(Response.from(new Embedding(new float[]{0.1f, 0.2f})));
        store = mock(EmbeddingStore.class);
        rows = mock(CharacterMemoryEpisodicService.class);
        service = new EpisodicMemoryService();
        ReflectionTestUtils.setField(service, "episodicEmbeddingStore", store);
        ReflectionTestUtils.setField(service, "embeddingModel", embeddingModel);
        ReflectionTestUtils.setField(service, "characterMemoryEpisodicService", rows);
    }

    @Test
    void replaceDeletesOldVectorsBeforeInsertingTheNewSet() {
        CharacterMemoryEpisodic previous = new CharacterMemoryEpisodic();
        previous.setUuid("0123456789abcdef0123456789abcdef");
        when(rows.listAliveBySourceMsgId(44L)).thenReturn(List.of(previous));

        ExtractedEpisodicEvent event = new ExtractedEpisodicEvent();
        event.setSummary("改约了配送时间");
        event.setEventType("GENERAL");
        event.setImportance(3);
        service.replaceBySourceMsgId(MemoryScope.ofCustomer(88L), -1L, 44L, List.of(event), true);

        InOrder order = inOrder(store, rows);
        order.verify(store).removeAll(List.of(UuidUtil.toCanonical(previous.getUuid())));
        order.verify(rows).softDeleteBySourceMsgId(44L);
        order.verify(rows).saveBatch(anyList());
        order.verify(store).addAll(anyList(), anyList(), anyList());
        verify(rows).listAliveBySourceMsgId(44L);
    }
}
