package com.moyz.adi.cs.engine.faq;

import com.moyz.adi.common.cosntant.AdiConstant;
import com.moyz.adi.common.entity.DocumentSegment;
import com.moyz.adi.common.entity.DocumentSegmentQuestion;
import com.moyz.adi.common.rag.AdiEmbeddingStoreContentRetriever;
import com.moyz.adi.common.rag.EmbeddingRag;
import com.moyz.adi.common.rag.EmbeddingRagContext;
import com.moyz.adi.common.rag.HybridSearchService;
import com.moyz.adi.common.rag.KeywordSearchHit;
import com.moyz.adi.common.service.DocumentSegmentQuestionService;
import com.moyz.adi.common.service.DocumentSegmentService;
import com.moyz.adi.common.vo.RetrieverCreateParam;
import com.moyz.adi.cs.engine.CsSessionContext;
import com.moyz.adi.cs.entity.CsBot;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.rag.content.Content;
import dev.langchain4j.rag.query.Query;
import dev.langchain4j.store.embedding.filter.comparison.IsIn;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * L2 高置信 FAQ 快筛服务：复用 {@code adi_document_segment_question}（QA 模式问题表），
 * 当向量相似度或 {@code pg_trgm} 问题匹配度达到高阈值（默认 {@code >= 0.88}）时直接输出官方标准答复，
 * 跳过后续意图模型与生成模型调用，实现毫秒级零幻觉响应。
 */
@Slf4j
@Service
public class CsFaqFastScreenService {

    public static final double DEFAULT_FAQ_FAST_THRESHOLD = 0.88D;

    @Resource
    private HybridSearchService hybridSearchService;

    @Resource
    private DocumentSegmentQuestionService documentSegmentQuestionService;

    @Resource
    private DocumentSegmentService documentSegmentService;

    public FaqMatchResult tryFastScreen(CsSessionContext ctx, List<String> botKbUuids) {
        if (ctx == null || StringUtils.isBlank(ctx.getUserMessage()) || CollectionUtils.isEmpty(botKbUuids)) {
            return FaqMatchResult.miss();
        }
        String queryText = ctx.getUserMessage().trim();
        double threshold = resolveThreshold(ctx.getBot());

        // 1) Vector QA question fast screen (highest semantic fidelity when indexed)
        FaqMatchResult vectorHit = tryVectorFaqScreen(queryText, botKbUuids, threshold);
        if (vectorHit.isHit()) {
            attachFollowUps(vectorHit, ctx.getBot());
            return vectorHit;
        }

        // 2) PostgreSQL pg_trgm QA question fast screen (also covers freshly seeded unembedded QA pairs)
        FaqMatchResult trgmHit = tryTrgmFaqScreen(queryText, botKbUuids, threshold);
        if (trgmHit.isHit()) {
            attachFollowUps(trgmHit, ctx.getBot());
            return trgmHit;
        }
        return FaqMatchResult.miss();
    }

    private FaqMatchResult tryVectorFaqScreen(String queryText, List<String> kbUuids, double threshold) {
        EmbeddingRag embeddingRag = EmbeddingRagContext.get(AdiConstant.RetrieveContentFrom.KNOWLEDGE_BASE);
        if (embeddingRag == null) {
            return FaqMatchResult.miss();
        }
        try {
            RetrieverCreateParam param = RetrieverCreateParam.builder()
                    .filter(new IsIn(AdiConstant.MetadataKey.KB_UUID, kbUuids))
                    .maxResults(3)
                    .minScore(threshold)
                    .breakIfSearchMissed(false)
                    .build();
            AdiEmbeddingStoreContentRetriever retriever = embeddingRag.createRetriever(param);
            List<Content> contents = retriever.retrieve(Query.from(queryText));
            if (CollectionUtils.isEmpty(contents)) {
                return FaqMatchResult.miss();
            }

            // Verify the top hit belongs to DocumentSegmentQuestion
            Map<String, Double> embScores = retriever.getRetrievedEmbeddingToScore();
            List<String> embIds = new ArrayList<>(embScores.keySet());
            List<DocumentSegmentQuestion> qHits = documentSegmentQuestionService.listByEmbeddingIds(embIds);
            if (!qHits.isEmpty()) {
                DocumentSegmentQuestion bestQ = null;
                double bestScore = -1.0;
                for (DocumentSegmentQuestion q : qHits) {
                    double s = embScores.getOrDefault(q.getEmbeddingId(), 0.0);
                    if (s > bestScore) {
                        bestScore = s;
                        bestQ = q;
                    }
                }
                if (bestQ != null && bestScore >= threshold) {
                    DocumentSegment answer = documentSegmentService.getById(bestQ.getAnswerSegmentId());
                    if (answer != null && !Boolean.TRUE.equals(answer.getIsDeleted()) && StringUtils.isNotBlank(answer.getContent())) {
                        return FaqMatchResult.builder()
                                .hit(true)
                                .score(bestScore)
                                .matchedQuestion(bestQ.getContent())
                                .answerContent(answer.getContent())
                                .segmentUuid(answer.getUuid())
                                .kbUuid(bestQ.getKbUuid())
                                .docUuid(bestQ.getDocUuid())
                                .matchSource("VECTOR_QA")
                                .build();
                    }
                }
            }

            // Secondary check: SegmentExpandProcessor stamps matched_question + vector_score on expanded QA contents
            for (Content content : contents) {
                if (content == null || content.textSegment() == null || content.textSegment().metadata() == null) {
                    continue;
                }
                Metadata meta = content.textSegment().metadata();
                String matchedQ = meta.getString(AdiConstant.MetadataKey.MATCHED_QUESTION);
                if (StringUtils.isBlank(matchedQ)) {
                    continue;
                }
                Double score = readDouble(meta, AdiConstant.MetadataKey.VECTOR_SCORE);
                if (score != null && score >= threshold) {
                    return FaqMatchResult.builder()
                            .hit(true)
                            .score(score)
                            .matchedQuestion(matchedQ)
                            .answerContent(content.textSegment().text())
                            .segmentUuid(meta.getString(AdiConstant.MetadataKey.SEGMENT_UUID))
                            .kbUuid(meta.getString(AdiConstant.MetadataKey.KB_UUID))
                            .docUuid(meta.getString(AdiConstant.MetadataKey.KB_ITEM_UUID))
                            .matchSource("VECTOR_QA")
                            .build();
                }
            }
        } catch (Exception e) {
            log.debug("Vector FAQ fast screen skipped: {}", e.getMessage());
        }
        return FaqMatchResult.miss();
    }

    private FaqMatchResult tryTrgmFaqScreen(String queryText, List<String> kbUuids, double threshold) {
        List<KeywordSearchHit> hits = hybridSearchService.searchFaqQuestionsByTrgm(queryText, kbUuids, 3, 0.35);
        if (CollectionUtils.isEmpty(hits)) {
            return FaqMatchResult.miss();
        }
        KeywordSearchHit top = hits.get(0);
        if (top == null || StringUtils.isBlank(top.getContent()) || StringUtils.isBlank(top.getMatchedText())) {
            return FaqMatchResult.miss();
        }
        double rawScore = top.getScore() != null ? top.getScore() : 0.0;
        double normalizedScore = Math.max(rawScore, computeNormalizedCharOverlap(queryText, top.getMatchedText()));
        if (normalizedScore >= threshold) {
            return FaqMatchResult.builder()
                    .hit(true)
                    .score(Math.min(1.0, Math.round(normalizedScore * 1000.0) / 1000.0))
                    .matchedQuestion(top.getMatchedText())
                    .answerContent(top.getContent())
                    .segmentUuid(top.getSegmentUuid())
                    .kbUuid(top.getKbUuid())
                    .docUuid(top.getDocUuid())
                    .matchSource("TRGM_QA")
                    .build();
        }
        return FaqMatchResult.miss();
    }

    static double computeNormalizedCharOverlap(String a, String b) {
        String na = normalizeForFaq(a);
        String nb = normalizeForFaq(b);
        if (na.isEmpty() || nb.isEmpty()) {
            return 0.0;
        }
        if (na.equals(nb)) {
            return 1.0;
        }
        if (nb.contains(na) && na.length() >= 6) {
            return 0.92;
        }
        if (na.contains(nb) && nb.length() >= 6) {
            return 0.90;
        }
        // Character bigram Dice similarity
        java.util.Set<String> bigramsA = toBigrams(na);
        java.util.Set<String> bigramsB = toBigrams(nb);
        if (bigramsA.isEmpty() || bigramsB.isEmpty()) {
            return 0.0;
        }
        long overlap = bigramsA.stream().filter(bigramsB::contains).count();
        return (2.0 * overlap) / (bigramsA.size() + bigramsB.size());
    }

    private static String normalizeForFaq(String s) {
        return StringUtils.defaultString(s)
                .toLowerCase()
                .replaceAll("[\\p{Punct}\\s？！。，、：；（）【】《》\"'请问一下]", "");
    }

    private static java.util.Set<String> toBigrams(String s) {
        java.util.Set<String> set = new java.util.HashSet<>();
        for (int i = 0; i < s.length() - 1; i++) {
            set.add(s.substring(i, i + 2));
        }
        return set;
    }

    private void attachFollowUps(FaqMatchResult result, CsBot bot) {
        List<String> followUps = new ArrayList<>();
        if (bot != null && bot.getQuickQuestions() != null && bot.getQuickQuestions().isArray()) {
            for (JsonNode q : bot.getQuickQuestions()) {
                if (q != null && !q.isNull() && StringUtils.isNotBlank(q.asText())
                        && !q.asText().equals(result.getMatchedQuestion())) {
                    followUps.add(q.asText().trim());
                    if (followUps.size() >= 3) {
                        break;
                    }
                }
            }
        }
        result.setFollowUpQuestions(followUps);
    }

    private double resolveThreshold(CsBot bot) {
        if (bot != null && bot.getHandoffPolicy() != null) {
            JsonNode node = bot.getHandoffPolicy().get("faq_fast_threshold");
            if (node != null && node.isNumber() && node.asDouble() > 0 && node.asDouble() <= 1.0) {
                return node.asDouble();
            }
        }
        return DEFAULT_FAQ_FAST_THRESHOLD;
    }

    private Double readDouble(Metadata meta, String key) {
        if (meta == null || !meta.containsKey(key)) {
            return null;
        }
        Object raw = meta.toMap().get(key);
        if (raw instanceof Number n) {
            return n.doubleValue();
        }
        return null;
    }
}
