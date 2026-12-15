package com.moyz.adi.cs.rag;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 手算固定排序。这个类没有 rag-eval 标签，默认 mvn test 会跑到，也不连数据库。
 */
class RagEvalMetricsTest {

    @Test
    void handCalculatedRecallMrrNdcgOnAFixedRanking() {
        // 去重前：X, C, X, A, D。X 出现两次，只保留第一次，所以第 4 位仍然是 D，而不是被重复的 X 挤掉。
        List<String> ranked = List.of("X", "C", "X", "A", "D");
        assertEquals(List.of("X", "C", "A", "D"), RagEvalMetrics.dedupeSegmentUuids(ranked));

        // X 未标注 = 0，C = 1，A/D/E = 2。E 没有被检索到。G = {A, D, E}。
        Map<String, Integer> relevance = Map.of("C", 1, "A", 2, "D", 2, "E", 2);
        Set<String> grade2 = RagEvalMetrics.grade2(relevance);
        assertEquals(Set.of("A", "D", "E"), grade2);

        assertEquals(0D, RagEvalMetrics.recallAtK(ranked, grade2, 1));
        assertEquals(2D / 3D, RagEvalMetrics.recallAtK(ranked, grade2, 4));
        assertEquals(0D, RagEvalMetrics.hitAtK(ranked, grade2, 1));
        assertEquals(1D, RagEvalMetrics.hitAtK(ranked, grade2, 4));
        // 第一条 relevance=2 在去重后的第 3 位。
        assertEquals(1D / 3D, RagEvalMetrics.mrr(ranked, grade2));

        // DCG@4 = 0/log2(2) + 1/log2(3) + 3/log2(4) + 3/log2(5)
        // IDCG 按 2,2,2,1：3/log2(2) + 3/log2(3) + 3/log2(4) + 1/log2(5)
        double log2Of3 = Math.log(3D) / Math.log(2D);
        double log2Of5 = Math.log(5D) / Math.log(2D);
        double dcg = 1D / log2Of3 + 3D / 2D + 3D / log2Of5;
        double idcg = 3D + 3D / log2Of3 + 3D / 2D + 1D / log2Of5;
        assertEquals(dcg / idcg, RagEvalMetrics.ndcgAtK(ranked, relevance, 4), 1e-12);

        // 理想序的 nDCG 是 1，用来卡住折扣是否从位次 1 开始。
        assertEquals(1D, RagEvalMetrics.ndcgAtK(List.of("A", "D", "E", "C"), relevance, 4), 1e-12);
        assertEquals(1D, RagEvalMetrics.ndcgAtK(List.of("A"), relevance, 1), 1e-12);

        // relevance=1 的 C 排在第 2，不增加 Recall。若把它算进 G，Recall@4 会变成 3/4 或 3/3。
        assertTrue(RagEvalMetrics.recallAtK(ranked, grade2, 4) < 1D);
    }

    @Test
    void expectEmptySkipsRecallAndCountsAnyHitAsFalseRecall() {
        assertNull(RagEvalMetrics.recallAtK(List.of("A"), Set.of(), 4));
        assertTrue(RagEvalMetrics.falseRecall(List.of("A", "A")));
        assertFalse(RagEvalMetrics.falseRecall(List.of()));
        assertFalse(RagEvalMetrics.falseRecall(List.of("  ")));
        assertEquals(0D, RagEvalMetrics.mrr(List.of("C"), Set.of("A")));
    }

    @Test
    void faqFalseAcceptIsSeparateFromShouldAcceptRecall() {
        List<RagEvalMetrics.FaqDecision> decisions = List.of(
                new RagEvalMetrics.FaqDecision(false, true, false),
                new RagEvalMetrics.FaqDecision(true, true, false),
                new RagEvalMetrics.FaqDecision(true, true, true),
                new RagEvalMetrics.FaqDecision(false, false, false));
        assertEquals(2, RagEvalMetrics.falseAcceptCount(decisions));
        assertEquals(0.5D, RagEvalMetrics.shouldAcceptRecall(decisions));
    }

    @Test
    void percentileUsesNearestRankAndKeywordTiersStayOnTheFloors() {
        List<Double> values = new java.util.ArrayList<>();
        for (int i = 1; i <= 100; i++) {
            values.add((double) i);
        }
        assertEquals(50D, RagEvalMetrics.percentile(values, 50));
        assertEquals(95D, RagEvalMetrics.percentile(values, 95));
        assertEquals("1.0", RagEvalMetrics.keywordTier(1.0D));
        assertEquals("0.90", RagEvalMetrics.keywordTier(0.90D));
        assertEquals("0.62", RagEvalMetrics.keywordTier(0.62D));
        assertEquals("0.55", RagEvalMetrics.keywordTier(0.55D));
        assertEquals("trgm", RagEvalMetrics.keywordTier(0.40D));
        assertEquals("none", RagEvalMetrics.keywordTier(null));
        assertTrue(RagEvalMetrics.vectorChannelVoid(0.949D));
        assertFalse(RagEvalMetrics.vectorChannelVoid(0.95D));
    }
}
