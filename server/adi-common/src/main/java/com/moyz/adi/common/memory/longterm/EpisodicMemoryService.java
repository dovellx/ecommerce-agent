package com.moyz.adi.common.memory.longterm;

import com.moyz.adi.common.cosntant.AdiConstant;
import com.moyz.adi.common.entity.CharacterMemoryEpisodic;
import com.moyz.adi.common.enums.EventType;
import com.moyz.adi.common.memory.vo.ExtractedEpisodicEvent;
import com.moyz.adi.common.memory.vo.MemoryScope;
import com.moyz.adi.common.service.CharacterMemoryEpisodicService;
import com.moyz.adi.common.util.LocalDateTimeUtil;
import com.moyz.adi.common.util.UuidUtil;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.store.embedding.EmbeddingMatch;
import dev.langchain4j.store.embedding.EmbeddingSearchRequest;
import dev.langchain4j.store.embedding.EmbeddingSearchResult;
import dev.langchain4j.store.embedding.EmbeddingStore;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.moyz.adi.common.cosntant.AdiConstant.MetadataKey.CHARACTER_ID;
import static com.moyz.adi.common.cosntant.AdiConstant.MetadataKey.CREATE_TIME;
import static com.moyz.adi.common.cosntant.AdiConstant.MetadataKey.SCOPE_ID;
import static com.moyz.adi.common.cosntant.AdiConstant.MetadataKey.SCOPE_TYPE;

/**
 * 情景记忆 append-only 写入与按作用域检索服务：支持 CHARACTER 与电商客服 CUSTOMER（买家历史事件）解耦。
 */
@Slf4j
@Service
public class EpisodicMemoryService {

    @Resource
    @Qualifier("episodicEmbeddingStore")
    private EmbeddingStore<TextSegment> episodicEmbeddingStore;

    @Resource
    private EmbeddingModel embeddingModel;

    @Resource
    private CharacterMemoryEpisodicService characterMemoryEpisodicService;

    public void batchAdd(Long characterId, Long userId, Long characterMsgId,
                         List<ExtractedEpisodicEvent> events, boolean isFreeToken) {
        batchAdd(MemoryScope.ofCharacter(characterId), userId, characterMsgId, events, isFreeToken);
    }

    public void batchAdd(MemoryScope scope, Long userId, Long sourceMsgId,
                         List<ExtractedEpisodicEvent> events, boolean isFreeToken) {
        if (scope == null || CollectionUtils.isEmpty(events)) {
            return;
        }

        List<CharacterMemoryEpisodic> rows = new ArrayList<>();
        for (ExtractedEpisodicEvent event : events) {
            if (event == null || StringUtils.isBlank(event.getSummary())) {
                continue;
            }
            CharacterMemoryEpisodic row = new CharacterMemoryEpisodic();
            row.setUuid(UuidUtil.createShort());
            row.setCharacterId(scope.legacyCharacterId());
            row.setScopeType(scope.getScopeType().getValue());
            row.setScopeId(scope.getScopeId());
            row.setContent(event.getSummary());
            row.setEventType(EventType.fromString(event.getEventType()).getCode());
            row.setImportance(event.getImportance() != null
                    ? Math.max(1, Math.min(5, event.getImportance()))
                    : AdiConstant.EPISODIC_IMPORTANCE_DEFAULT);
            row.setSourceMsgId(sourceMsgId != null ? sourceMsgId : -1L);
            row.setUserId(userId != null ? userId : -1L);
            rows.add(row);
        }

        if (rows.isEmpty()) {
            log.warn("No valid episodic events to persist");
            return;
        }

        characterMemoryEpisodicService.saveBatch(rows);

        if (embeddingModel != null && episodicEmbeddingStore != null) {
            List<String> embeddingIds = new ArrayList<>(rows.size());
            List<Embedding> embeddings = new ArrayList<>(rows.size());
            List<TextSegment> segments = new ArrayList<>(rows.size());
            String createTimeSnapshot = LocalDateTimeUtil.format(LocalDateTime.now(), LocalDateTimeUtil.PATTERN_DEFAULT);
            for (CharacterMemoryEpisodic row : rows) {
                String canonicalId = UuidUtil.toCanonical(row.getUuid());
                embeddingIds.add(canonicalId);
                embeddings.add(embeddingModel.embed(row.getContent()).content());
                Metadata metadata = scope.isCharacter()
                        ? new Metadata(Map.of(CHARACTER_ID, scope.getScopeId(), CREATE_TIME, createTimeSnapshot))
                        : new Metadata(Map.of(
                                SCOPE_TYPE, scope.getScopeType().getValue(),
                                SCOPE_ID, scope.getScopeId(),
                                CREATE_TIME, createTimeSnapshot));
                segments.add(TextSegment.from(canonicalId, metadata));
            }
            episodicEmbeddingStore.addAll(embeddingIds, embeddings, segments);
        }
        log.info("Episodic memory batch added: scope={}, count={}", scope, rows.size());
    }

    /**
     * Replace the alive episodic rows of one source message: drop their vectors, soft-delete the rows,
     * then insert and embed the new set. Safe to run again for the same {@code sourceMsgId}.
     */
    public void replaceBySourceMsgId(MemoryScope scope, Long userId, Long sourceMsgId,
                                     List<ExtractedEpisodicEvent> events, boolean isFreeToken) {
        if (scope == null || sourceMsgId == null || sourceMsgId <= 0) {
            return;
        }
        List<CharacterMemoryEpisodic> existing = characterMemoryEpisodicService.listAliveBySourceMsgId(sourceMsgId);
        if (episodicEmbeddingStore != null && CollectionUtils.isNotEmpty(existing)) {
            List<String> embeddingIds = new ArrayList<>(existing.size());
            for (CharacterMemoryEpisodic row : existing) {
                if (StringUtils.isNotBlank(row.getUuid())) {
                    embeddingIds.add(UuidUtil.toCanonical(row.getUuid()));
                }
            }
            if (!embeddingIds.isEmpty()) {
                episodicEmbeddingStore.removeAll(embeddingIds);
            }
        }
        characterMemoryEpisodicService.softDeleteBySourceMsgId(sourceMsgId);
        if (CollectionUtils.isNotEmpty(events)) {
            batchAdd(scope, userId, sourceMsgId, events, isFreeToken);
        }
        log.info("Episodic memory replaced: scope={}, sourceMsgId={}, previous={}, next={}",
                scope, sourceMsgId, existing.size(), events == null ? 0 : events.size());
    }

    /**
     * 按作用域向量检索情景记忆（供买家历史交互事件召回使用）。
     */
    public List<CharacterMemoryEpisodic> searchRelevantEvents(MemoryScope scope, String queryText, int maxResults, double minScore) {
        if (scope == null || StringUtils.isBlank(queryText) || embeddingModel == null || episodicEmbeddingStore == null) {
            return List.of();
        }
        Embedding embedding = embeddingModel.embed(queryText).content();
        EmbeddingSearchRequest searchRequest = EmbeddingSearchRequest.builder()
                .queryEmbedding(embedding)
                .maxResults(Math.max(1, maxResults))
                .minScore(minScore > 0 ? minScore : AdiConstant.RAG_RETRIEVE_MIN_SCORE_DEFAULT)
                .filter(SemanticMemoryService.buildScopeFilter(scope))
                .build();
        EmbeddingSearchResult<TextSegment> searchResult = episodicEmbeddingStore.search(searchRequest);
        List<EmbeddingMatch<TextSegment>> matches = searchResult.matches();
        if (matches == null || matches.isEmpty()) {
            return List.of();
        }
        Map<String, CharacterMemoryEpisodic> rowByUuid = characterMemoryEpisodicService.mapByUuids(
                matches.stream().map(match -> UuidUtil.toShort(match.embeddingId())).toList());
        List<CharacterMemoryEpisodic> events = new ArrayList<>();
        for (EmbeddingMatch<TextSegment> match : matches) {
            CharacterMemoryEpisodic row = rowByUuid.get(UuidUtil.toShort(match.embeddingId()));
            if (row != null) {
                events.add(row);
            }
        }
        return events;
    }
}
