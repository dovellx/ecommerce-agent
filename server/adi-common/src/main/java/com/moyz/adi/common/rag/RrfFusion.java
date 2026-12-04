package com.moyz.adi.common.rag;

import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reciprocal Rank Fusion (RRF) 混合检索融合算法：
 * {@code RRF(d) = sum_r (weight_r / (k + rank_r(d)))}，其中 rank 从 1 开始计数，k 默认 60。
 * <p>
 * 负责将 pgvector 语义召回列表与 pg_trgm 关键词召回列表去重合并，保留各自原始分与召回来源（VECTOR/KEYWORD/HYBRID）。
 * </p>
 */
public final class RrfFusion {

    public static final int DEFAULT_K = 60;

    private RrfFusion() {
    }

    public static List<HybridSearchResult> fuse(List<HybridSearchResult> vectorResults,
                                                List<HybridSearchResult> keywordResults,
                                                int k,
                                                double vectorWeight,
                                                double keywordWeight,
                                                int limit) {
        int safeK = k > 0 ? k : DEFAULT_K;
        double safeVecWeight = vectorWeight > 0 ? vectorWeight : 1.0D;
        double safeKwWeight = keywordWeight > 0 ? keywordWeight : 1.0D;

        Map<String, HybridSearchResult> merged = new LinkedHashMap<>();

        if (vectorResults != null) {
            int rank = 1;
            for (HybridSearchResult item : vectorResults) {
                if (item == null || StringUtils.isBlank(item.getContent())) {
                    continue;
                }
                String dedupKey = resolveDedupKey(item);
                double contrib = safeVecWeight / (safeK + rank);
                HybridSearchResult existing = merged.get(dedupKey);
                if (existing == null) {
                    HybridSearchResult copy = HybridSearchResult.builder()
                            .key(dedupKey)
                            .segmentUuid(item.getSegmentUuid())
                            .kbUuid(item.getKbUuid())
                            .docUuid(item.getDocUuid())
                            .content(item.getContent())
                            .matchedQuestion(item.getMatchedQuestion())
                            .segmentMode(item.getSegmentMode())
                            .retrievalSource("VECTOR")
                            .vectorScore(item.getVectorScore())
                            .keywordScore(item.getKeywordScore())
                            .rrfScore(contrib)
                            .rerankScore(item.getRerankScore())
                            .build();
                    merged.put(dedupKey, copy);
                } else {
                    existing.setRrfScore(existing.getRrfScore() + contrib);
                    existing.setVectorScore(maxNullable(existing.getVectorScore(), item.getVectorScore()));
                }
                rank++;
            }
        }

        if (keywordResults != null) {
            int rank = 1;
            for (HybridSearchResult item : keywordResults) {
                if (item == null || StringUtils.isBlank(item.getContent())) {
                    continue;
                }
                String dedupKey = resolveDedupKey(item);
                double contrib = safeKwWeight / (safeK + rank);
                HybridSearchResult existing = merged.get(dedupKey);
                if (existing == null) {
                    HybridSearchResult copy = HybridSearchResult.builder()
                            .key(dedupKey)
                            .segmentUuid(item.getSegmentUuid())
                            .kbUuid(item.getKbUuid())
                            .docUuid(item.getDocUuid())
                            .content(item.getContent())
                            .matchedQuestion(item.getMatchedQuestion())
                            .segmentMode(item.getSegmentMode())
                            .retrievalSource("KEYWORD")
                            .vectorScore(item.getVectorScore())
                            .keywordScore(item.getKeywordScore())
                            .rrfScore(contrib)
                            .rerankScore(item.getRerankScore())
                            .build();
                    merged.put(dedupKey, copy);
                } else {
                    existing.setRrfScore(existing.getRrfScore() + contrib);
                    existing.setKeywordScore(maxNullable(existing.getKeywordScore(), item.getKeywordScore()));
                    if ("VECTOR".equals(existing.getRetrievalSource())) {
                        existing.setRetrievalSource("HYBRID");
                    }
                    if (StringUtils.isBlank(existing.getSegmentUuid()) && StringUtils.isNotBlank(item.getSegmentUuid())) {
                        existing.setSegmentUuid(item.getSegmentUuid());
                    }
                    if (StringUtils.isBlank(existing.getMatchedQuestion()) && StringUtils.isNotBlank(item.getMatchedQuestion())) {
                        existing.setMatchedQuestion(item.getMatchedQuestion());
                    }
                }
                rank++;
            }
        }

        List<HybridSearchResult> sorted = new ArrayList<>(merged.values());
        for (HybridSearchResult item : sorted) {
            item.setConfidenceScore(computeBaseConfidence(item));
        }
        sorted.sort(Comparator.comparingDouble((HybridSearchResult r) -> r.getRrfScore() != null ? r.getRrfScore() : 0.0D)
                .reversed()
                .thenComparing(Comparator.comparingDouble((HybridSearchResult r) -> r.getConfidenceScore() != null ? r.getConfidenceScore() : 0.0D).reversed()));

        if (limit > 0 && sorted.size() > limit) {
            return new ArrayList<>(sorted.subList(0, limit));
        }
        return sorted;
    }

    static String resolveDedupKey(HybridSearchResult item) {
        if (StringUtils.isNotBlank(item.getSegmentUuid())) {
            return "seg:" + item.getSegmentUuid().trim();
        }
        if (StringUtils.isNotBlank(item.getKey())) {
            return item.getKey().trim();
        }
        return "txt:" + StringUtils.defaultString(item.getKbUuid()) + ":" + item.getContent().trim().hashCode();
    }

    private static Double maxNullable(Double a, Double b) {
        if (a == null) {
            return b;
        }
        if (b == null) {
            return a;
        }
        return Math.max(a, b);
    }

    static double computeBaseConfidence(HybridSearchResult item) {
        if (item.getRerankScore() != null) {
            return clamp01(item.getRerankScore());
        }
        double vec = item.getVectorScore() != null ? clamp01(item.getVectorScore()) : 0.0D;
        double kw = item.getKeywordScore() != null ? clamp01(item.getKeywordScore()) : 0.0D;
        double base = Math.max(vec, kw);
        if ("HYBRID".equals(item.getRetrievalSource()) && base > 0) {
            // Dual-channel agreement provides a modest bounded confidence boost
            return clamp01(base + 0.05D);
        }
        return base;
    }

    private static double clamp01(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) {
            return 0.0D;
        }
        return Math.max(0.0D, Math.min(1.0D, v));
    }
}
