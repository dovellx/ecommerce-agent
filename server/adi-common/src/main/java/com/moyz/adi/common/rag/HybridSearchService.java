package com.moyz.adi.common.rag;

import com.moyz.adi.common.config.AdiProperties;
import com.moyz.adi.common.cosntant.AdiConstant;
import com.moyz.adi.common.enums.KbBizCategoryEnum;
import com.moyz.adi.common.mapper.DocumentSegmentMapper;
import com.moyz.adi.common.mapper.DocumentSegmentQuestionMapper;
import com.moyz.adi.common.service.KnowledgeBaseService;
import com.moyz.adi.common.vo.RetrieverCreateParam;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.rag.content.Content;
import dev.langchain4j.rag.query.Query;
import dev.langchain4j.store.embedding.filter.comparison.IsIn;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 电商客服 Hybrid Search 统一服务：
 * <ol>
 *   <li>按意图映射的知识库业务分类标签（PRODUCT/POLICY/PROMOTION/FAQ）过滤候选知识库；</li>
 *   <li>并行/依次执行 pgvector 语义召回与 PostgreSQL {@code pg_trgm} 关键词召回（覆盖 text 分段与 qa 问题库）；</li>
 *   <li>通过 {@link RrfFusion} 执行 Reciprocal Rank Fusion 融合去重；</li>
 *   <li>通过 {@link ContentReranker}（{@link HttpContentReranker}，未配置时安全降级）进行精排并回填置信度。</li>
 * </ol>
 */
@Slf4j
@Service
public class HybridSearchService {

    private static final Pattern TERM_PATTERN = Pattern.compile("[\\p{IsHan}]{2,6}|[A-Za-z0-9_-]{2,24}");
    private static final Set<String> STOP_TERMS = Set.of(
            "请问", "什么", "怎么", "如何", "可以", "吗", "一下", "帮我", "我要", "我想", "你们", "我们", "是不是", "有没有", "能不能"
    );

    @Resource
    private KnowledgeBaseService knowledgeBaseService;

    @Resource
    private DocumentSegmentMapper documentSegmentMapper;

    @Resource
    private DocumentSegmentQuestionMapper documentSegmentQuestionMapper;

    @Resource
    private ContentReranker contentReranker;

    @Resource
    private AdiProperties adiProperties;

    /**
     * 按知识库范围与可选业务分类标签执行 Hybrid RRF + Rerank 检索。
     */
    public List<HybridSearchResult> search(String queryText,
                                           Collection<String> candidateKbUuids,
                                           Collection<KbBizCategoryEnum> categories,
                                           int topK,
                                           double vectorMinScore) {
        if (StringUtils.isBlank(queryText) || CollectionUtils.isEmpty(candidateKbUuids)) {
            return Collections.emptyList();
        }
        int safeTopK = Math.max(1, topK);
        List<String> targetKbUuids = knowledgeBaseService.filterKbUuidsByCategories(candidateKbUuids, categories, true);
        if (targetKbUuids.isEmpty()) {
            return Collections.emptyList();
        }

        AdiProperties.Hybrid hybridCfg = adiProperties != null && adiProperties.getRag() != null
                ? adiProperties.getRag().getHybrid()
                : new AdiProperties.Hybrid();
        int candidateLimit = Math.max(safeTopK * Math.max(2, hybridCfg.getCandidateMultiplier()), 6);

        List<HybridSearchResult> vectorHits = searchVectorChannel(queryText, targetKbUuids, candidateLimit, vectorMinScore);
        List<HybridSearchResult> keywordHits = hybridCfg.isEnabled()
                ? searchKeywordChannel(queryText, targetKbUuids, candidateLimit, hybridCfg.getMinTrgmSimilarity())
                : Collections.emptyList();

        List<HybridSearchResult> fused = RrfFusion.fuse(
                vectorHits,
                keywordHits,
                hybridCfg.getRrfK(),
                hybridCfg.getVectorWeight(),
                hybridCfg.getKeywordWeight(),
                candidateLimit
        );
        if (fused.isEmpty()) {
            return Collections.emptyList();
        }

        List<HybridSearchResult> reranked = applyRerank(queryText, fused);
        return reranked.size() > safeTopK ? new ArrayList<>(reranked.subList(0, safeTopK)) : reranked;
    }

    /**
     * 专门针对 QA 问题库（{@code adi_document_segment_question}）的高精度关键词检索（供 L2 FAQ 快筛及无向量兜底复用）。
     */
    public List<KeywordSearchHit> searchFaqQuestionsByTrgm(String queryText,
                                                           Collection<String> kbUuids,
                                                           int limit,
                                                           double minSimilarity) {
        if (StringUtils.isBlank(queryText) || CollectionUtils.isEmpty(kbUuids)) {
            return Collections.emptyList();
        }
        List<String> distinctKbs = kbUuids.stream().filter(StringUtils::isNotBlank).distinct().toList();
        if (distinctKbs.isEmpty()) {
            return Collections.emptyList();
        }
        try {
            List<String> terms = extractQueryTerms(queryText);
            List<KeywordSearchHit> hits = documentSegmentQuestionMapper.searchQuestionsByTrgm(
                    distinctKbs, queryText.trim(), terms, minSimilarity, Math.max(1, limit));
            return hits != null ? hits : Collections.emptyList();
        } catch (Exception e) {
            log.warn("pg_trgm FAQ question search failed, degrading gracefully: {}", e.getMessage());
            return Collections.emptyList();
        }
    }

    protected List<HybridSearchResult> searchVectorChannel(String queryText,
                                                           List<String> kbUuids,
                                                           int candidateLimit,
                                                           double minScore) {
        EmbeddingRag embeddingRag = EmbeddingRagContext.get(AdiConstant.RetrieveContentFrom.KNOWLEDGE_BASE);
        if (embeddingRag == null) {
            return Collections.emptyList();
        }
        try {
            RetrieverCreateParam param = RetrieverCreateParam.builder()
                    .filter(new IsIn(AdiConstant.MetadataKey.KB_UUID, kbUuids))
                    .maxResults(candidateLimit)
                    .minScore(minScore > 0 ? minScore : AdiConstant.RAG_MIN_SCORE)
                    .breakIfSearchMissed(false)
                    .build();
            AdiEmbeddingStoreContentRetriever retriever = embeddingRag.createRetriever(param);
            List<Content> contents = retriever.retrieve(Query.from(queryText));
            if (CollectionUtils.isEmpty(contents)) {
                return Collections.emptyList();
            }
            List<HybridSearchResult> results = new ArrayList<>(contents.size());
            for (Content content : contents) {
                if (content == null || content.textSegment() == null || StringUtils.isBlank(content.textSegment().text())) {
                    continue;
                }
                Metadata meta = content.textSegment().metadata();
                String segUuid = meta != null ? meta.getString(AdiConstant.MetadataKey.SEGMENT_UUID) : null;
                String kbUuid = meta != null ? meta.getString(AdiConstant.MetadataKey.KB_UUID) : null;
                String docUuid = meta != null ? meta.getString(AdiConstant.MetadataKey.KB_ITEM_UUID) : null;
                String matchedQ = meta != null ? meta.getString(AdiConstant.MetadataKey.MATCHED_QUESTION) : null;
                Double vecScore = extractDouble(meta, AdiConstant.MetadataKey.VECTOR_SCORE);
                Double rerankScore = extractDouble(meta, AdiConstant.MetadataKey.RERANK_SCORE);
                results.add(HybridSearchResult.builder()
                        .segmentUuid(segUuid)
                        .kbUuid(kbUuid)
                        .docUuid(docUuid)
                        .content(content.textSegment().text())
                        .matchedQuestion(matchedQ)
                        .segmentMode(StringUtils.isNotBlank(matchedQ) ? "qa" : "text")
                        .retrievalSource("VECTOR")
                        .vectorScore(vecScore)
                        .rerankScore(rerankScore)
                        .build());
            }
            return collapseBySegment(results, true);
        } catch (Exception e) {
            log.warn("Vector retrieval channel unavailable or failed, falling back to keyword channel: {}", e.getMessage());
            return Collections.emptyList();
        }
    }

    protected List<HybridSearchResult> searchKeywordChannel(String queryText,
                                                            List<String> kbUuids,
                                                            int candidateLimit,
                                                            double minSimilarity) {
        List<String> terms = extractQueryTerms(queryText);
        List<KeywordSearchHit> combined = new ArrayList<>();
        try {
            List<KeywordSearchHit> qHits = documentSegmentQuestionMapper.searchQuestionsByTrgm(
                    kbUuids, queryText.trim(), terms, minSimilarity, candidateLimit);
            if (qHits != null) {
                combined.addAll(qHits);
            }
        } catch (Exception e) {
            log.warn("pg_trgm question search failed: {}", e.getMessage());
        }
        try {
            List<KeywordSearchHit> segHits = documentSegmentMapper.searchSegmentsByTrgm(
                    kbUuids, queryText.trim(), terms, minSimilarity, candidateLimit);
            if (segHits != null) {
                combined.addAll(segHits);
            }
        } catch (Exception e) {
            log.warn("pg_trgm segment search failed: {}", e.getMessage());
        }
        if (combined.isEmpty()) {
            return Collections.emptyList();
        }
        combined.sort(Comparator.comparingDouble((KeywordSearchHit h) -> h.getScore() != null ? h.getScore() : 0.0D).reversed());

        // Same rule as the vector channel: one row per segment, highest score, score order.
        List<HybridSearchResult> expanded = new ArrayList<>();
        for (KeywordSearchHit hit : combined) {
            if (hit == null || StringUtils.isBlank(hit.getContent())) {
                continue;
            }
            String key = StringUtils.isNotBlank(hit.getSegmentUuid())
                    ? "seg:" + hit.getSegmentUuid()
                    : "txt:" + StringUtils.defaultString(hit.getKbUuid()) + ":" + hit.getContent().hashCode();
            double score = hit.getScore() != null ? hit.getScore() : 0.0D;
            expanded.add(HybridSearchResult.builder()
                    .key(key)
                    .segmentUuid(hit.getSegmentUuid())
                    .kbUuid(hit.getKbUuid())
                    .docUuid(hit.getDocUuid())
                    .content(hit.getContent())
                    .matchedQuestion(hit.getMatchedText())
                    .segmentMode(hit.getSegmentMode())
                    .retrievalSource("KEYWORD")
                    .keywordScore(score)
                    .build());
        }
        List<HybridSearchResult> list = collapseBySegment(expanded, false);
        return list.size() > candidateLimit ? list.subList(0, candidateLimit) : list;
    }

    /**
     * One row per segment. QA mode embeds every question, so one answer can occupy several
     * raw hits; RRF then sums those hits and a loosely related segment can outrank an exact
     * question. Keep the highest channel score and rank the collapsed list by that score.
     * {@code vectorChannel} selects which score is the sort key.
     */
    static List<HybridSearchResult> collapseBySegment(List<HybridSearchResult> hits, boolean vectorChannel) {
        if (hits == null || hits.isEmpty()) {
            return Collections.emptyList();
        }
        List<HybridSearchResult> ordered = new ArrayList<>();
        for (HybridSearchResult hit : hits) {
            if (hit != null && StringUtils.isNotBlank(hit.getContent())) {
                ordered.add(hit);
            }
        }
        ordered.sort(Comparator.comparingDouble((HybridSearchResult hit) -> channelScore(hit, vectorChannel)).reversed());
        Map<String, HybridSearchResult> dedup = new java.util.LinkedHashMap<>();
        for (HybridSearchResult hit : ordered) {
            String key = segmentKey(hit);
            HybridSearchResult existing = dedup.get(key);
            if (existing == null || channelScore(hit, vectorChannel) > channelScore(existing, vectorChannel)) {
                if (StringUtils.isBlank(hit.getKey())) {
                    hit.setKey(key);
                }
                dedup.put(key, hit);
            }
        }
        return new ArrayList<>(dedup.values());
    }

    private static double channelScore(HybridSearchResult hit, boolean vectorChannel) {
        Double score = vectorChannel ? hit.getVectorScore() : hit.getKeywordScore();
        return score != null ? score : 0.0D;
    }

    private static String segmentKey(HybridSearchResult hit) {
        if (StringUtils.isNotBlank(hit.getSegmentUuid())) {
            return "seg:" + hit.getSegmentUuid().trim();
        }
        if (StringUtils.isNotBlank(hit.getKey())) {
            return hit.getKey().trim();
        }
        return "txt:" + StringUtils.defaultString(hit.getKbUuid()) + ":" + hit.getContent().hashCode();
    }

    private List<HybridSearchResult> applyRerank(String queryText, List<HybridSearchResult> fused) {
        if (contentReranker == null || fused.size() <= 1) {
            return fused;
        }
        Map<String, HybridSearchResult> byKey = new HashMap<>();
        List<Content> inputContents = new ArrayList<>(fused.size());
        for (HybridSearchResult item : fused) {
            byKey.put(item.getKey(), item);
            Map<String, Object> meta = new HashMap<>();
            meta.put("hybrid_key", item.getKey());
            if (item.getSegmentUuid() != null) {
                meta.put(AdiConstant.MetadataKey.SEGMENT_UUID, item.getSegmentUuid());
            }
            if (item.getKbUuid() != null) {
                meta.put(AdiConstant.MetadataKey.KB_UUID, item.getKbUuid());
            }
            if (item.getDocUuid() != null) {
                meta.put(AdiConstant.MetadataKey.KB_ITEM_UUID, item.getDocUuid());
            }
            String rerankDocText = StringUtils.isNotBlank(item.getMatchedQuestion())
                    ? item.getMatchedQuestion() + "\n" + item.getContent()
                    : item.getContent();
            inputContents.add(Content.from(TextSegment.from(rerankDocText, new Metadata(meta))));
        }

        List<Content> rerankedContents = contentReranker.rerank(queryText, inputContents);
        if (CollectionUtils.isEmpty(rerankedContents)) {
            return fused;
        }
        List<HybridSearchResult> ordered = new ArrayList<>(rerankedContents.size());
        for (Content c : rerankedContents) {
            if (c == null || c.textSegment() == null || c.textSegment().metadata() == null) {
                continue;
            }
            String key = c.textSegment().metadata().getString("hybrid_key");
            HybridSearchResult matched = key != null ? byKey.get(key) : null;
            if (matched != null) {
                Double rerankScore = extractDouble(c.textSegment().metadata(), AdiConstant.MetadataKey.RERANK_SCORE);
                if (rerankScore != null) {
                    matched.setRerankScore(rerankScore);
                    matched.setConfidenceScore(RrfFusion.computeBaseConfidence(matched));
                }
                ordered.add(matched);
            }
        }
        return ordered.isEmpty() ? fused : ordered;
    }

    /**
     * 提取用于 PostgreSQL ILIKE / pg_trgm 辅助匹配的中文核心词段与英文/数字词元（自动过滤常见疑问停用词）。
     */
    public static List<String> extractQueryTerms(String queryText) {
        if (StringUtils.isBlank(queryText)) {
            return Collections.emptyList();
        }
        Set<String> terms = new LinkedHashSet<>();
        String cleaned = queryText.replaceAll("[\\p{Punct}？！。，、：；（）【】《》\"'\\s]+", " ").trim();
        Matcher matcher = TERM_PATTERN.matcher(cleaned);
        while (matcher.find() && terms.size() < 8) {
            String token = matcher.group().trim();
            if (token.length() < 2 || STOP_TERMS.contains(token)) {
                continue;
            }
            if (token.length() <= 4) {
                terms.add(token);
            } else {
                // Split long Chinese spans into overlapping 2-3 char sub-terms for higher keyword recall
                terms.add(token);
                for (int i = 0; i + 2 <= token.length() && terms.size() < 8; i += 2) {
                    String sub = token.substring(i, Math.min(i + 2, token.length()));
                    if (!STOP_TERMS.contains(sub)) {
                        terms.add(sub);
                    }
                }
            }
        }
        return new ArrayList<>(terms);
    }

    private Double extractDouble(Metadata metadata, String key) {
        if (metadata == null || !metadata.containsKey(key)) {
            return null;
        }
        Object raw = metadata.toMap().get(key);
        if (raw instanceof Number n) {
            return n.doubleValue();
        }
        if (raw instanceof String s) {
            try {
                return Double.parseDouble(s);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }
}
