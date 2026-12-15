package com.moyz.adi.cs.rag;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 检索测评的纯函数。命中单位是段 uuid，同一段只保留第一次出现。
 * relevance=2 才进入 Recall / Hit / MRR；relevance=1 只进入 nDCG；未标注的返回段按 0。
 */
public final class RagEvalMetrics {

    public static final double MIN_VECTOR_NONEMPTY_RATE = 0.95D;

    private static final double[] KEYWORD_FLOORS = {1.0D, 0.90D, 0.85D, 0.62D, 0.55D};

    private RagEvalMetrics() {
    }

    public static List<String> dedupeSegmentUuids(List<String> ranked) {
        List<String> unique = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        if (ranked == null) {
            return unique;
        }
        for (String uuid : ranked) {
            if (uuid == null || uuid.isBlank()) {
                continue;
            }
            if (seen.add(uuid)) {
                unique.add(uuid);
            }
        }
        return unique;
    }

    public static Set<String> grade2(Map<String, Integer> relevance) {
        Set<String> gold = new LinkedHashSet<>();
        if (relevance == null) {
            return gold;
        }
        relevance.forEach((uuid, grade) -> {
            if (uuid != null && !uuid.isBlank() && grade != null && grade == 2) {
                gold.add(uuid);
            }
        });
        return gold;
    }

    /**
     * @return {@code |G ∩ 前 k 个| / |G|}；G 为空时返回 null，避免把缺金标当成 0
     */
    public static Double recallAtK(List<String> ranked, Set<String> grade2, int k) {
        if (grade2 == null || grade2.isEmpty()) {
            return null;
        }
        int limit = limit(k);
        List<String> top = dedupeSegmentUuids(ranked);
        int hit = 0;
        int n = Math.min(limit, top.size());
        for (int i = 0; i < n; i++) {
            if (grade2.contains(top.get(i))) {
                hit++;
            }
        }
        return hit / (double) grade2.size();
    }

    public static double hitAtK(List<String> ranked, Set<String> grade2, int k) {
        if (grade2 == null || grade2.isEmpty()) {
            return 0D;
        }
        int limit = limit(k);
        List<String> top = dedupeSegmentUuids(ranked);
        int n = Math.min(limit, top.size());
        for (int i = 0; i < n; i++) {
            if (grade2.contains(top.get(i))) {
                return 1D;
            }
        }
        return 0D;
    }

    /** 第一条 relevance=2 的倒数位次；一个都没有则 0。位次从 1 开始，按去重后的全列表，不截断到 k。 */
    public static double mrr(List<String> ranked, Set<String> grade2) {
        if (grade2 == null || grade2.isEmpty()) {
            return 0D;
        }
        List<String> unique = dedupeSegmentUuids(ranked);
        for (int i = 0; i < unique.size(); i++) {
            if (grade2.contains(unique.get(i))) {
                return 1D / (i + 1);
            }
        }
        return 0D;
    }

    /**
     * gain = 2^rel - 1，折扣 = log2(位次 + 1)，位次从 1 开始。
     * IDCG 把金标里 relevance &gt; 0 的段按 2 再按 1 排，再取前 k。
     */
    public static double ndcgAtK(List<String> ranked, Map<String, Integer> relevance, int k) {
        int limit = limit(k);
        double ideal = idealDcg(relevance, limit);
        if (ideal == 0D) {
            return 0D;
        }
        List<String> unique = dedupeSegmentUuids(ranked);
        int n = Math.min(limit, unique.size());
        double dcg = 0D;
        for (int i = 0; i < n; i++) {
            int rel = relevance == null ? 0 : relevance.getOrDefault(unique.get(i), 0);
            dcg += gain(rel) / discount(i + 1);
        }
        return dcg / ideal;
    }

    /** expect_empty 的查询不计算 Recall。返回列表在去重后仍非空，记一次误召回。 */
    public static boolean falseRecall(List<String> ranked) {
        return !dedupeSegmentUuids(ranked).isEmpty();
    }

    public static boolean falseAccept(boolean expectHit, boolean hit, boolean segmentInGold) {
        if (!hit) {
            return false;
        }
        return !expectHit || !segmentInGold;
    }

    public static int falseAcceptCount(List<FaqDecision> decisions) {
        int count = 0;
        if (decisions == null) {
            return 0;
        }
        for (FaqDecision decision : decisions) {
            if (decision != null && falseAccept(decision.expectHit(), decision.hit(), decision.segmentInGold())) {
                count++;
            }
        }
        return count;
    }

    /** 标了应放行、实际直出、且段 uuid 属于金标的比例。分母为 0 时返回 null。直出错段不计入。 */
    public static Double shouldAcceptRecall(List<FaqDecision> decisions) {
        if (decisions == null || decisions.isEmpty()) {
            return null;
        }
        int expect = 0;
        int ok = 0;
        for (FaqDecision decision : decisions) {
            if (decision == null || !decision.expectHit()) {
                continue;
            }
            expect++;
            if (decision.hit() && decision.segmentInGold()) {
                ok++;
            }
        }
        if (expect == 0) {
            return null;
        }
        return ok / (double) expect;
    }

    public static Double mean(Collection<Double> values) {
        if (values == null || values.isEmpty()) {
            return null;
        }
        double sum = 0D;
        int n = 0;
        for (Double value : values) {
            if (value == null || value.isNaN()) {
                continue;
            }
            sum += value;
            n++;
        }
        return n == 0 ? null : sum / n;
    }

    /** 最近秩：名次 = ceil(percent/100 * n)，percent 取 50 或 95。 */
    public static Double percentile(Collection<Double> values, double percent) {
        if (values == null || values.isEmpty()) {
            return null;
        }
        List<Double> sorted = new ArrayList<>();
        for (Double value : values) {
            if (value != null && !value.isNaN()) {
                sorted.add(value);
            }
        }
        if (sorted.isEmpty()) {
            return null;
        }
        sorted.sort(Double::compareTo);
        int rank = (int) Math.ceil(percent / 100D * sorted.size());
        rank = Math.min(sorted.size(), Math.max(1, rank));
        return sorted.get(rank - 1);
    }

    /** 关键词分的固定档位。对不上 1.0 / 0.90 / 0.85 / 0.62 / 0.55 的记为 trgm。 */
    public static String keywordTier(Double score) {
        if (score == null || score.isNaN()) {
            return "none";
        }
        for (double floor : KEYWORD_FLOORS) {
            if (Math.abs(score - floor) < 1e-4D) {
                return formatFloor(floor);
            }
        }
        return "trgm";
    }

    public static double vectorNonEmptyRate(int nonEmpty, int searched) {
        if (searched <= 0) {
            return 0D;
        }
        return nonEmpty / (double) searched;
    }

    public static boolean vectorChannelVoid(double rate) {
        return rate < MIN_VECTOR_NONEMPTY_RATE;
    }

    private static int limit(int k) {
        if (k < 1) {
            throw new IllegalArgumentException("k 必须从 1 开始");
        }
        return k;
    }

    private static double gain(int relevance) {
        if (relevance <= 0) {
            return 0D;
        }
        return Math.scalb(1D, relevance) - 1D;
    }

    private static double discount(int rank) {
        return Math.log(rank + 1D) / Math.log(2D);
    }

    private static double idealDcg(Map<String, Integer> relevance, int k) {
        if (relevance == null || relevance.isEmpty()) {
            return 0D;
        }
        List<Integer> grades = new ArrayList<>();
        for (Integer grade : relevance.values()) {
            if (grade != null && grade > 0) {
                grades.add(grade);
            }
        }
        grades.sort(Comparator.reverseOrder());
        double idcg = 0D;
        int n = Math.min(k, grades.size());
        for (int i = 0; i < n; i++) {
            idcg += gain(grades.get(i)) / discount(i + 1);
        }
        return idcg;
    }

    private static String formatFloor(double floor) {
        if (floor == 1.0D) {
            return "1.0";
        }
        if (floor == 0.90D) {
            return "0.90";
        }
        if (floor == 0.85D) {
            return "0.85";
        }
        if (floor == 0.62D) {
            return "0.62";
        }
        return "0.55";
    }

    public record FaqDecision(boolean expectHit, boolean hit, boolean segmentInGold) {
    }
}
