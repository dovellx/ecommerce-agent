package com.moyz.adi.common.memory.longterm;

import com.moyz.adi.common.config.AdiProperties;
import com.moyz.adi.common.cosntant.AdiConstant;
import com.moyz.adi.common.entity.CharacterMemorySemantic;
import com.moyz.adi.common.memory.vo.BatchActionMemories;
import com.moyz.adi.common.memory.vo.MemoryScope;
import com.moyz.adi.common.service.CharacterMemorySemanticService;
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
import dev.langchain4j.store.embedding.filter.Filter;
import dev.langchain4j.store.embedding.filter.comparison.IsEqualTo;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.moyz.adi.common.cosntant.AdiConstant.MetadataKey.CHARACTER_ID;
import static com.moyz.adi.common.cosntant.AdiConstant.MetadataKey.CREATE_TIME;
import static com.moyz.adi.common.cosntant.AdiConstant.MetadataKey.SCOPE_ID;
import static com.moyz.adi.common.cosntant.AdiConstant.MetadataKey.SCOPE_TYPE;

/**
 * 语义记忆服务：支持按 {@link MemoryScope} 解耦检索与写入（兼容旧 CHARACTER 与电商客服 CUSTOMER 买家画像记忆）。
 */
@Slf4j
@Service
public class SemanticMemoryService {

    @Resource
    @Qualifier("semanticEmbeddingStore")
    private EmbeddingStore<TextSegment> semanticEmbeddingStore;

    @Resource
    private EmbeddingModel embeddingModel;

    @Resource
    private AdiProperties adiProperties;

    @Resource
    private CharacterMemorySemanticService characterMemorySemanticService;

    public MergeCandidates searchMergeCandidates(List<String> facts, Long characterId) {
        return searchMergeCandidates(facts, MemoryScope.ofCharacter(characterId));
    }

    public MergeCandidates searchMergeCandidates(List<String> facts, MemoryScope scope) {
        Map<String, List<Map<String, String>>> factToOldMemoriesForPrompt = new LinkedHashMap<>();
        Map<String, Map<String, String>> factToTmpIdToEmbeddingId = new HashMap<>();
        double minScore = adiProperties.getMemory() != null
                ? adiProperties.getMemory().getMinScore()
                : AdiConstant.LONG_TERM_MEMORY_MIN_SCORE_DEFAULT;

        Filter scopeFilter = buildScopeFilter(scope);
        for (String fact : facts) {
            if (StringUtils.isBlank(fact)) {
                continue;
            }
            Embedding embedding = embeddingModel.embed(fact).content();
            EmbeddingSearchRequest searchRequest = EmbeddingSearchRequest.builder()
                    .queryEmbedding(embedding)
                    .maxResults(5)
                    .minScore(minScore)
                    .filter(scopeFilter)
                    .build();
            EmbeddingSearchResult<TextSegment> searchResult = semanticEmbeddingStore.search(searchRequest);

            List<EmbeddingMatch<TextSegment>> matches = searchResult.matches();
            Map<String, CharacterMemorySemantic> rowByUuid = characterMemorySemanticService.mapByUuids(
                    matches.stream().map(match -> UuidUtil.toShort(match.embeddingId())).toList());

            List<Map<String, String>> oldMemoryForPrompt = new ArrayList<>();
            Map<String, String> tmpIdToEmbeddingId = new HashMap<>();
            int i = 0;
            for (EmbeddingMatch<TextSegment> match : matches) {
                CharacterMemorySemantic row = rowByUuid.get(UuidUtil.toShort(match.embeddingId()));
                if (row == null) {
                    continue;
                }
                String tmpId = String.valueOf(i);
                oldMemoryForPrompt.add(Map.of("id", tmpId, "text", row.getContent()));
                tmpIdToEmbeddingId.put(tmpId, match.embeddingId());
                i++;
            }

            factToOldMemoriesForPrompt.put(fact, oldMemoryForPrompt);
            factToTmpIdToEmbeddingId.put(fact, tmpIdToEmbeddingId);
        }
        return new MergeCandidates(factToOldMemoriesForPrompt, factToTmpIdToEmbeddingId);
    }

    public void applyActions(BatchActionMemories batchActions, Long characterId, Long userId, MergeCandidates candidates) {
        applyActions(batchActions, MemoryScope.ofCharacter(characterId), userId, candidates);
    }

    public void applyActions(BatchActionMemories batchActions, MemoryScope scope, Long userId, MergeCandidates candidates) {
        if (batchActions == null || batchActions.getActions() == null) {
            return;
        }
        for (BatchActionMemories.BatchActionMemory action : batchActions.getActions()) {
            try {
                applyAction(action, scope, userId, candidates);
            } catch (Exception ex) {
                log.warn("Apply memory action failed, scope={}, action={}, error={}", scope, action, ex.getMessage());
            }
        }
    }

    /**
     * 直接新增一条按作用域隔离的语义事实（例如买家画像标签落库 + 向量化）。
     */
    public CharacterMemorySemantic addFact(MemoryScope scope, Long userId, String text) {
        if (scope == null || StringUtils.isBlank(text)) {
            return null;
        }
        return addMemory(scope, userId != null ? userId : -1L, text.trim());
    }

    /**
     * 按作用域检索语义记忆文本（供电商买家画像召回使用）。
     */
    public List<String> searchRelevantTexts(MemoryScope scope, String queryText, int maxResults, double minScore) {
        if (scope == null || StringUtils.isBlank(queryText)) {
            return List.of();
        }
        Embedding embedding = embeddingModel.embed(queryText).content();
        EmbeddingSearchRequest searchRequest = EmbeddingSearchRequest.builder()
                .queryEmbedding(embedding)
                .maxResults(Math.max(1, maxResults))
                .minScore(minScore > 0 ? minScore : AdiConstant.RAG_RETRIEVE_MIN_SCORE_DEFAULT)
                .filter(buildScopeFilter(scope))
                .build();
        EmbeddingSearchResult<TextSegment> searchResult = semanticEmbeddingStore.search(searchRequest);
        List<EmbeddingMatch<TextSegment>> matches = searchResult.matches();
        if (matches == null || matches.isEmpty()) {
            return List.of();
        }
        Map<String, CharacterMemorySemantic> rowByUuid = characterMemorySemanticService.mapByUuids(
                matches.stream().map(match -> UuidUtil.toShort(match.embeddingId())).toList());
        List<String> texts = new ArrayList<>();
        for (EmbeddingMatch<TextSegment> match : matches) {
            CharacterMemorySemantic row = rowByUuid.get(UuidUtil.toShort(match.embeddingId()));
            if (row != null && StringUtils.isNotBlank(row.getContent())) {
                texts.add(row.getContent());
            }
        }
        return texts;
    }

    private void applyAction(BatchActionMemories.BatchActionMemory action,
                             MemoryScope scope,
                             Long userId,
                             MergeCandidates candidates) {
        if (action == null || StringUtils.isBlank(action.getEvent())) {
            return;
        }
        String event = action.getEvent().trim().toUpperCase();
        if (AdiConstant.MemoryEvent.NONE.equalsIgnoreCase(event)) {
            log.info("No changes required for memory id: {}", action.getId());
            return;
        }

        if (AdiConstant.MemoryEvent.ADD.equalsIgnoreCase(event)) {
            if (StringUtils.isBlank(action.getText())) {
                log.warn("ADD action missing text, skip");
                return;
            }
            addMemory(scope, userId, action.getText());
            return;
        }

        Map<String, String> tmpIdToEmbeddingId = candidates.factToTmpIdToEmbeddingId.get(action.getFact());
        if (tmpIdToEmbeddingId == null) {
            log.warn("LLM hallucinated fact field, no matching context, fact={}, skip", action.getFact());
            return;
        }
        String tmpId = action.getId();
        if (StringUtils.isBlank(tmpId)) {
            log.warn("UPDATE/DELETE action missing id, action={}, skip", action);
            return;
        }
        String embeddingId = tmpIdToEmbeddingId.get(tmpId);
        if (embeddingId == null) {
            log.warn("LLM hallucinated id, tmpId={} not in mapping, fact={}, skip", tmpId, action.getFact());
            return;
        }

        if (AdiConstant.MemoryEvent.DELETE.equalsIgnoreCase(event)) {
            deleteMemory(embeddingId);
            return;
        }

        if (AdiConstant.MemoryEvent.UPDATE.equalsIgnoreCase(event)) {
            if (StringUtils.isBlank(action.getText())) {
                log.warn("UPDATE action missing text, action={}, skip", action);
                return;
            }
            updateMemory(embeddingId, scope, userId, action.getText());
            return;
        }

        log.warn("Unknown memory event: {}, action={}", event, action);
    }

    private CharacterMemorySemantic addMemory(MemoryScope scope, Long userId, String text) {
        CharacterMemorySemantic row = new CharacterMemorySemantic();
        row.setUuid(UuidUtil.createShort());
        row.setCharacterId(scope.legacyCharacterId());
        row.setScopeType(scope.getScopeType().getValue());
        row.setScopeId(scope.getScopeId());
        row.setContent(text);
        row.setUserId(userId != null ? userId : -1L);
        characterMemorySemanticService.save(row);
        if (embeddingModel != null && semanticEmbeddingStore != null) {
            addToVector(row.getUuid(), scope, embeddingModel.embed(text).content());
        }
        return row;
    }

    private void updateMemory(String embeddingId, MemoryScope scope, Long userId, String text) {
        String uuid = UuidUtil.toShort(embeddingId);
        Embedding newEmbedding = embeddingModel.embed(text).content();
        if (scope.isCharacter()) {
            characterMemorySemanticService.upsertContent(uuid, scope.getScopeId(), text, userId);
        } else {
            characterMemorySemanticService.upsertContent(uuid, scope, text, userId);
        }
        semanticEmbeddingStore.remove(embeddingId);
        addToVector(uuid, scope, newEmbedding);
    }

    private void deleteMemory(String embeddingId) {
        semanticEmbeddingStore.remove(embeddingId);
        characterMemorySemanticService.softDeleteByUuid(UuidUtil.toShort(embeddingId));
    }

    private void addToVector(String uuid, MemoryScope scope, Embedding embedding) {
        String canonicalId = UuidUtil.toCanonical(uuid);
        String createTime = LocalDateTimeUtil.format(LocalDateTime.now(), LocalDateTimeUtil.PATTERN_DEFAULT);
        Metadata metadata = scope.isCharacter()
                ? new Metadata(Map.of(CHARACTER_ID, scope.getScopeId(), CREATE_TIME, createTime))
                : new Metadata(Map.of(
                        SCOPE_TYPE, scope.getScopeType().getValue(),
                        SCOPE_ID, scope.getScopeId(),
                        CREATE_TIME, createTime));
        semanticEmbeddingStore.addAll(List.of(canonicalId), List.of(embedding),
                List.of(TextSegment.from(canonicalId, metadata)));
    }

    public static Filter buildScopeFilter(MemoryScope scope) {
        if (scope.isCharacter()) {
            return new IsEqualTo(CHARACTER_ID, scope.getScopeId());
        }
        return Filter.and(
                new IsEqualTo(SCOPE_TYPE, scope.getScopeType().getValue()),
                new IsEqualTo(SCOPE_ID, scope.getScopeId())
        );
    }
}
