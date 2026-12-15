package com.moyz.adi.cs.rag;

import com.moyz.adi.common.enums.KbBizCategoryEnum;
import com.moyz.adi.common.rag.HybridSearchResult;
import com.moyz.adi.cs.engine.faq.FaqMatchResult;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * S0 冒烟和 G1 矩阵。G1 在查询集、对照表、段级一致率都齐了之后才检索；缺文件直接失败。
 */
final class RagEvalRun {

    private static final List<String> CONFIGS = List.of("B0", "A1", "A2", "A6");
    private static final List<String> RECALL_SLICES = List.of(
            "paraphrase", "lexical", "hard_negative", "multi", "boundary", "noise");

    private RagEvalRun() {
    }

    static String s0() {
        Path root = RagEvalDataset.repoRoot();
        try (RagEvalHarness harness = RagEvalHarness.open(RagEvalEnvironment.model());
             RunFiles files = RunFiles.open(root)) {
            S0Result s0 = runS0(harness, files.writer());
            RagEvalReport.Model model = s0Model(root, harness, s0, "S0 冒烟；G1 未在本方法跑分 / 开发集不写入本表");
            files.writeReport(RagEvalReport.render(model));
            return s0.problem();
        } catch (IOException e) {
            throw new RagEvalDataset.Abort("写出 S0 报告失败: " + e.getMessage());
        }
    }

    static String g1() {
        Path root = RagEvalDataset.repoRoot();
        RagEvalDataset.Loaded loaded;
        try {
            loaded = RagEvalDataset.load(
                    root.resolve(RagEvalDataset.QUERIES_PATH),
                    root.resolve(RagEvalDataset.FACT_MAP_PATH),
                    root.resolve(RagEvalDataset.REVIEW_PATH));
        } catch (RagEvalDataset.Abort e) {
            return e.getMessage();
        }
        if (!RagEvalEnvironment.postgresAvailable() || !RagEvalEnvironment.bgeAvailable()) {
            return "G1 语料已就绪，但 Postgres 或 bge-small-zh-v1.5 不可用，停止。"
                    + RagEvalEnvironment.postgresSkipReason() + "；" + RagEvalEnvironment.bgeSkipReason();
        }
        try (RagEvalHarness harness = RagEvalHarness.open(RagEvalEnvironment.model());
             RunFiles files = RunFiles.open(root)) {
            S0Result s0 = runS0(harness, files.writer());
            RagEvalHarness.IndexHealth health = harness.inspect(loaded.factToUuid().values());
            if (s0.problem() != null || !health.ok()) {
                String note = "未给出检索分数。S0 或 L0 未通过，不跑 G1 矩阵。";
                if (s0.problem() != null) {
                    note = note + " " + s0.problem();
                }
                if (!health.ok()) {
                    note = note + " " + health.line();
                }
                RagEvalReport.Model model = stoppedModel(root, harness, s0, health, loaded, note);
                files.writeReport(RagEvalReport.render(model));
                return note + " 不调整 RrfFusion、线上阈值或 extractQueryTerms。";
            }
            List<RagEvalDataset.RagQuery> test = loaded.split("test");
            List<RagEvalDataset.RagQuery> dev = loaded.split("dev");
            RagEvalDataset.requireSplit(test, "test");
            RagEvalDataset.requireSplit(dev, "dev");
            Map<String, FaqMatchResult> testFaq = fastScreenAll(harness, test, loaded.kbUuid(),
                    Double.parseDouble(RagEvalDataset.TEST_FAQ_THRESHOLD));
            List<Observation> testRuns = runAblation(harness, test, loaded.kbUuid(), testFaq);
            List<Observation> devRuns = runDevSweeps(harness, dev, loaded.kbUuid(), files.writer());
            for (Observation observation : testRuns) {
                writeObservation(files.writer(), observation);
            }
            List<String> problems = new ArrayList<>();
            double vectorRate = vectorRate(testRuns, "B0");
            boolean voided = searched(testRuns, "B0") > 0 && RagEvalMetrics.vectorChannelVoid(vectorRate);
            if (voided) {
                problems.add("B0 向量通道非空率 " + percent(vectorRate) + " 低于 95%，本次作废");
            }
            List<RagEvalMetrics.FaqDecision> decisions = faqDecisions(test, testFaq);
            int falseAccepts = RagEvalMetrics.falseAcceptCount(decisions);
            if (falseAccepts > 0) {
                problems.add("快筛误放行 " + falseAccepts + "：" + falseAcceptIds(test, testFaq));
            }
            String devSection = devSection(devRuns, dev);
            RagEvalReport.Model model = fullModel(root, harness, s0, health, loaded, testRuns, decisions,
                    vectorRate, voided, devSection);
            files.writeReport(RagEvalReport.render(model));
            if (problems.isEmpty()) {
                return null;
            }
            return String.join("。", problems) + "。停止。不调整 RrfFusion、线上阈值或 extractQueryTerms。";
        } catch (IOException e) {
            throw new RagEvalDataset.Abort("写出 G1 报告失败: " + e.getMessage());
        }
    }

    private static S0Result runS0(RagEvalHarness harness, BufferedWriter writer) throws IOException {
        List<RagEvalDataset.S0Item> items = RagEvalDataset.loadS0(
                RagEvalDataset.repoRoot().resolve(RagEvalDataset.S0_PATH));
        RagEvalHarness.IndexHealth health = harness.inspect(items.stream().map(RagEvalDataset.S0Item::goldUuid).toList());
        List<String> misses = new ArrayList<>();
        int nonEmpty = 0;
        for (RagEvalDataset.S0Item item : items) {
            long started = System.nanoTime();
            List<HybridSearchResult> hits = harness.probing().search(
                    item.query(),
                    List.of("019b8500020070008000000000000001"),
                    Set.of(KbBizCategoryEnum.POLICY, KbBizCategoryEnum.FAQ),
                    4,
                    0.55D);
            double latency = (System.nanoTime() - started) / 1_000_000D;
            boolean vector = harness.probing().vectorChannelNonEmpty();
            if (vector) {
                nonEmpty++;
            }
            List<String> uuids = uuids(hits);
            if (RagEvalMetrics.hitAtK(uuids, Set.of(item.goldUuid()), 1) < 1D) {
                misses.add(item.id());
            }
            boolean fallback = harness.strictKbUuids(RagEvalDataset.POLICY_KB_UUID,
                    Set.of(KbBizCategoryEnum.POLICY, KbBizCategoryEnum.FAQ)).isEmpty();
            Observation observation = new Observation("S0", "s0", item.id(), "s0", "policy",
                    item.factId() == null ? List.of() : List.of(item.factId()),
                    List.of(item.goldUuid()), Map.of(item.goldUuid(), 2),
                    false, false, hits, true, vector, fallback, latency,
                    categoryOk(harness, hits, Set.of(KbBizCategoryEnum.POLICY, KbBizCategoryEnum.FAQ), fallback),
                    null);
            writeObservation(writer, observation);
        }
        double rate = RagEvalMetrics.vectorNonEmptyRate(nonEmpty, items.size());
        return new S0Result(items.size(), misses, rate, health);
    }

    private static List<Observation> runAblation(RagEvalHarness harness, List<RagEvalDataset.RagQuery> queries,
                                                String kbUuid, Map<String, FaqMatchResult> faq) {
        List<Observation> all = new ArrayList<>();
        for (String config : CONFIGS) {
            Mode mode = switch (config) {
                case "A1" -> Mode.VECTOR_ONLY;
                case "A2" -> Mode.KEYWORD_ONLY;
                case "A6" -> Mode.NO_FALLBACK;
                default -> Mode.DEFAULT;
            };
            all.addAll(runMode(harness, queries, config, kbUuid, faq, mode, null));
        }
        return all;
    }

    private static List<Observation> runDevSweeps(RagEvalHarness harness, List<RagEvalDataset.RagQuery> dev,
                                                 String kbUuid, BufferedWriter writer) throws IOException {
        List<Observation> all = new ArrayList<>();
        if (dev.isEmpty()) {
            return all;
        }
        for (String threshold : RagEvalDataset.DEV_VECTOR_THRESHOLDS) {
            List<RagEvalDataset.RagQuery> vectorQueries = dev.stream()
                    .filter(query -> "policy".equals(query.profile()) || "presale".equals(query.profile()))
                    .toList();
            List<Observation> rows = runMode(harness, vectorQueries, "A3@" + threshold, kbUuid, Map.of(),
                    Mode.DEFAULT, threshold);
            all.addAll(rows);
            for (Observation observation : rows) {
                writeObservation(writer, observation);
            }
        }
        for (String threshold : RagEvalDataset.DEV_FAQ_THRESHOLDS) {
            Map<String, FaqMatchResult> faq = fastScreenAll(harness, dev, kbUuid, Double.parseDouble(threshold));
            for (RagEvalDataset.RagQuery query : dev) {
                Observation observation = new Observation("A4@" + threshold, query.split(), query.id(), query.slice(),
                        query.profile(), query.factIds(), query.goldSegmentUuids(), query.relevance(),
                        query.expectEmpty(), query.expectFaqFastHit(), List.of(), false, false, false, null,
                        true, faq.get(query.id()));
                all.add(observation);
                writeObservation(writer, observation);
            }
        }
        return all;
    }

    private static List<Observation> runMode(RagEvalHarness harness, List<RagEvalDataset.RagQuery> queries,
                                            String config, String kbUuid, Map<String, FaqMatchResult> faq,
                                            Mode mode, String vectorOverride) {
        boolean previous = harness.properties().getRag().getHybrid().isEnabled();
        if (mode == Mode.VECTOR_ONLY) {
            harness.properties().getRag().getHybrid().setEnabled(false);
        }
        try {
            RagEvalHarness.ObservedHybridSearch service = mode == Mode.KEYWORD_ONLY
                    ? harness.keywordOnly() : harness.probing();
            List<Observation> rows = new ArrayList<>();
            for (RagEvalDataset.RagQuery query : queries) {
                RagEvalDataset.ProfileParams params = vectorOverride == null
                        ? RagEvalDataset.testProfile(query.profile())
                        : RagEvalDataset.resolve(query.profile(), vectorOverride, null);
                rows.add(searchOne(harness, service, query, config, kbUuid, faq.get(query.id()), mode, params));
            }
            return rows;
        } finally {
            harness.properties().getRag().getHybrid().setEnabled(previous);
        }
    }

    private static Observation searchOne(RagEvalHarness harness, RagEvalHarness.ObservedHybridSearch service,
                                        RagEvalDataset.RagQuery query, String config, String kbUuid,
                                        FaqMatchResult faq, Mode mode, RagEvalDataset.ProfileParams params) {
        Collection<KbBizCategoryEnum> categories = params.categories();
        boolean requested = categories != null && !categories.isEmpty();
        boolean fallback = requested && harness.strictKbUuids(kbUuid, categories).isEmpty();
        if (mode == Mode.NO_FALLBACK && fallback) {
            return new Observation(config, query.split(), query.id(), query.slice(), query.profile(),
                    query.factIds(), query.goldSegmentUuids(), query.relevance(), query.expectEmpty(),
                    query.expectFaqFastHit(), List.of(), false, false, true, null, false, faq);
        }
        long started = System.nanoTime();
        List<HybridSearchResult> hits = service.search(query.query(), List.of(kbUuid), categories,
                params.topK(), params.vectorMinScore());
        double latency = (System.nanoTime() - started) / 1_000_000D;
        if (hits == null) {
            hits = List.of();
        }
        return new Observation(config, query.split(), query.id(), query.slice(), query.profile(),
                query.factIds(), query.goldSegmentUuids(), query.relevance(), query.expectEmpty(),
                query.expectFaqFastHit(), hits, true, service.vectorChannelNonEmpty(), fallback, latency,
                categoryOk(harness, hits, categories, fallback), faq);
    }

    private static boolean categoryOk(RagEvalHarness harness, List<HybridSearchResult> hits,
                                     Collection<KbBizCategoryEnum> categories, boolean fallback) {
        if (fallback) {
            return false;
        }
        if (categories == null || categories.isEmpty()) {
            return true;
        }
        Set<String> allowed = categories.stream().map(KbBizCategoryEnum::getValue).collect(Collectors.toSet());
        for (HybridSearchResult hit : hits) {
            String actual = harness.categoryOf(hit.getKbUuid());
            if (actual == null || !allowed.contains(actual)) {
                return false;
            }
        }
        return true;
    }

    private static Map<String, FaqMatchResult> fastScreenAll(RagEvalHarness harness,
                                                            List<RagEvalDataset.RagQuery> queries,
                                                            String kbUuid, double threshold) {
        Map<String, FaqMatchResult> results = new LinkedHashMap<>();
        for (RagEvalDataset.RagQuery query : queries) {
            results.put(query.id(), harness.fastScreen(query.query(), kbUuid, threshold));
        }
        return results;
    }

    private static void writeObservation(BufferedWriter writer, Observation observation) throws IOException {
        if (observation.hits().isEmpty()) {
            writer.write(RagEvalJsonl.line(fields(observation, null, null)));
            writer.newLine();
            return;
        }
        int rank = 1;
        for (HybridSearchResult hit : observation.hits()) {
            writer.write(RagEvalJsonl.line(fields(observation, hit, rank)));
            writer.newLine();
            rank++;
        }
    }

    private static Map<String, Object> fields(Observation observation, HybridSearchResult hit, Integer rank) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("config", observation.config());
        fields.put("split", observation.split());
        fields.put("id", observation.id());
        fields.put("profile", observation.profile());
        fields.put("slice", observation.slice());
        fields.put("rank", rank);
        fields.put("segmentUuid", hit == null ? null : hit.getSegmentUuid());
        fields.put("retrievalSource", hit == null ? null : hit.getRetrievalSource());
        fields.put("vectorScore", hit == null ? null : hit.getVectorScore());
        fields.put("keywordScore", hit == null ? null : hit.getKeywordScore());
        fields.put("rrfScore", hit == null ? null : hit.getRrfScore());
        fields.put("rerankScore", hit == null ? null : hit.getRerankScore());
        fields.put("confidenceScore", hit == null ? null : hit.getConfidenceScore());
        fields.put("latencyMs", observation.latencyMs());
        fields.put("vectorChannelNonEmpty", observation.vectorNonEmpty());
        fields.put("fallbackWouldHappen", observation.fallback());
        fields.put("faqFastHit", observation.faq() != null && observation.faq().isHit());
        fields.put("faqFastSegmentUuid", observation.faq() == null ? null : observation.faq().getSegmentUuid());
        return fields;
    }

    private static RagEvalReport.Model s0Model(Path root, RagEvalHarness harness, S0Result s0, String datasetLine) {
        List<RagEvalReport.MetricRow> rows = new ArrayList<>();
        for (String config : CONFIGS) {
            rows.add(new RagEvalReport.MetricRow(config, "未跑", "未跑", "未跑", "未跑", "未跑", "未跑", "未跑"));
        }
        boolean voided = RagEvalMetrics.vectorChannelVoid(s0.vectorRate());
        String reason = voided ? "S0 向量通道非空率 " + percent(s0.vectorRate()) + " 低于 95%" : null;
        return new RagEvalReport.Model(LocalDate.now().toString(), RagEvalDataset.gitShort(root),
                "local:bge-small-zh-v1.5", harness.vectorTable(), harness.hybridConfig(), harness.rerankConfig(),
                datasetLine, "未跑 G1", l0WithRate(s0.health(), s0.vectorRate()), s0.line(),
                voided, reason, List.of(), rows, List.of(), null,
                "开发集为空，未扫描。", "S0 不上报 Recall。", List.of(), null);
    }

    private static RagEvalReport.Model stoppedModel(Path root, RagEvalHarness harness, S0Result s0,
                                                   RagEvalHarness.IndexHealth health, RagEvalDataset.Loaded loaded,
                                                   String note) {
        return new RagEvalReport.Model(LocalDate.now().toString(), RagEvalDataset.gitShort(root),
                "local:bge-small-zh-v1.5", harness.vectorTable(), harness.hybridConfig(), harness.rerankConfig(),
                "G1 测试集 " + loaded.split("test").size() + " / 开发集不写入本表", loaded.factMapSha256(),
                l0WithRate(health, s0.vectorRate()), s0.line(), RagEvalMetrics.vectorChannelVoid(s0.vectorRate()),
                "S0 或 L0 未通过", List.of("segment agreement " + loaded.segmentAgreement()),
                List.of(), List.of(), null, null, null, List.of(), note);
    }

    private static RagEvalReport.Model fullModel(Path root, RagEvalHarness harness, S0Result s0,
                                                RagEvalHarness.IndexHealth health, RagEvalDataset.Loaded loaded,
                                                List<Observation> testRuns, List<RagEvalMetrics.FaqDecision> decisions,
                                                double vectorRate, boolean voided, String devSection) {
        int falseAccepts = RagEvalMetrics.falseAcceptCount(decisions);
        List<RagEvalReport.MetricRow> rows = new ArrayList<>();
        List<RagEvalReport.MetricRow> copilot = new ArrayList<>();
        for (String config : CONFIGS) {
            rows.add(policyRow(testRuns, config, falseAccepts));
            if (testRuns.stream().anyMatch(row -> config.equals(row.config()) && "copilot".equals(row.profile()))) {
                copilot.add(copilotRow(testRuns, config));
            }
        }
        List<String> bullets = new ArrayList<>();
        bullets.add("segment agreement " + loaded.segmentAgreement());
        bullets.add(channelBullet(testRuns));
        bullets.add("B0 p50 ms: " + RagEvalReport.ms(RagEvalMetrics.percentile(latencies(testRuns, "B0"), 50)));
        bullets.add(fallbackBullet(testRuns));
        bullets.add("presale 只统计 category_leak 误召回，不报商品 Recall");
        Double leak = leakRate(testRuns, "B0");
        if (leak != null && leak > 0.5D) {
            bullets.add("B0 误召回高于 50%，优先查 ILIKE 保底分和分类回退");
        }
        String reason = voided ? "B0 向量通道非空率 " + percent(vectorRate) + " 低于 95%" : null;
        return new RagEvalReport.Model(LocalDate.now().toString(), RagEvalDataset.gitShort(root),
                "local:bge-small-zh-v1.5", harness.vectorTable(), harness.hybridConfig(), harness.rerankConfig(),
                "G1 测试集 " + loaded.split("test").size() + " / 开发集不写入本表", loaded.factMapSha256(),
                l0WithRate(health, vectorRate), s0.line(), voided, reason, bullets, rows, copilot,
                faqHit3(testRuns), devSection, sliceLine(testRuns),
                failures(testRuns, loaded.uuidToFact()), null);
    }

    private static RagEvalReport.MetricRow policyRow(List<Observation> all, String config, int falseAccepts) {
        List<Double> recall = new ArrayList<>();
        List<Double> hit = new ArrayList<>();
        List<Double> mrr = new ArrayList<>();
        List<Double> ndcg = new ArrayList<>();
        for (Observation observation : policyRecall(all, config)) {
            List<String> uuids = uuids(observation.hits());
            Set<String> grade2 = RagEvalMetrics.grade2(observation.relevance());
            recall.add(RagEvalMetrics.recallAtK(uuids, grade2, 4));
            hit.add(RagEvalMetrics.hitAtK(uuids, grade2, 1));
            mrr.add(RagEvalMetrics.mrr(uuids, grade2));
            ndcg.add(RagEvalMetrics.ndcgAtK(uuids, observation.relevance(), 4));
        }
        return new RagEvalReport.MetricRow(config, RagEvalReport.rate(RagEvalMetrics.mean(recall)),
                RagEvalReport.rate(RagEvalMetrics.mean(hit)), RagEvalReport.rate(RagEvalMetrics.mean(mrr)),
                RagEvalReport.rate(RagEvalMetrics.mean(ndcg)), RagEvalReport.rate(leakRate(all, config)),
                RagEvalReport.count(falseAccepts), RagEvalReport.ms(RagEvalMetrics.percentile(latencies(all, config), 95)));
    }

    private static RagEvalReport.MetricRow copilotRow(List<Observation> all, String config) {
        List<Double> recall = new ArrayList<>();
        List<Double> hit = new ArrayList<>();
        List<Double> mrr = new ArrayList<>();
        List<Double> ndcg = new ArrayList<>();
        for (Observation observation : profileRows(all, config, "copilot")) {
            List<String> uuids = uuids(observation.hits());
            Set<String> grade2 = RagEvalMetrics.grade2(observation.relevance());
            recall.add(RagEvalMetrics.recallAtK(uuids, grade2, 3));
            hit.add(RagEvalMetrics.hitAtK(uuids, grade2, 1));
            mrr.add(RagEvalMetrics.mrr(uuids, grade2));
            ndcg.add(RagEvalMetrics.ndcgAtK(uuids, observation.relevance(), 3));
        }
        List<Double> latency = all.stream()
                .filter(row -> config.equals(row.config()) && "test".equals(row.split())
                        && "copilot".equals(row.profile()) && row.searched())
                .map(Observation::latencyMs).toList();
        return new RagEvalReport.MetricRow(config, RagEvalReport.rate(RagEvalMetrics.mean(recall)),
                RagEvalReport.rate(RagEvalMetrics.mean(hit)), RagEvalReport.rate(RagEvalMetrics.mean(mrr)),
                RagEvalReport.rate(RagEvalMetrics.mean(ndcg)), "", "",
                RagEvalReport.ms(RagEvalMetrics.percentile(latency, 95)));
    }

    private static String faqHit3(List<Observation> all) {
        StringBuilder line = new StringBuilder("faq_fast 排序 Hit@3（进入阈值判断前的 top3）：");
        for (String config : CONFIGS) {
            List<Double> hits = new ArrayList<>();
            for (Observation observation : profileRows(all, config, "faq_fast")) {
                hits.add(RagEvalMetrics.hitAtK(uuids(observation.hits()),
                        RagEvalMetrics.grade2(observation.relevance()), 3));
            }
            line.append(" ").append(RagEvalReport.displayConfig(config)).append(" ")
                    .append(RagEvalReport.rate(RagEvalMetrics.mean(hits))).append(";");
        }
        return line.toString();
    }

    private static String sliceLine(List<Observation> all) {
        List<String> parts = new ArrayList<>();
        for (String slice : RECALL_SLICES) {
            List<Double> recall = new ArrayList<>();
            for (Observation observation : policyRecall(all, "B0")) {
                if (slice.equals(observation.slice())) {
                    recall.add(RagEvalMetrics.recallAtK(uuids(observation.hits()),
                            RagEvalMetrics.grade2(observation.relevance()), 4));
                }
            }
            parts.add(slice + " " + RagEvalReport.rate(RagEvalMetrics.mean(recall)));
        }
        return String.join(" / ", parts) + "\n\nunanswerable 误召回 "
                + RagEvalReport.rate(sliceLeak(all, "unanswerable"))
                + " / category_leak 误召回 " + RagEvalReport.rate(sliceLeak(all, "category_leak"));
    }

    private static String devSection(List<Observation> devRuns, List<RagEvalDataset.RagQuery> dev) {
        if (dev.isEmpty()) {
            return "开发集为空，未扫描。";
        }
        StringBuilder out = new StringBuilder();
        out.append("开发集 ").append(dev.size()).append(" 条。copilot 不参与向量阈值扫描，minScore 保持 0.45。\n\n");
        out.append("### A3 向量阈值\n\n");
        out.append("| minScore | Recall@4 | Hit@1 | MRR | nDCG@4 | 误召回 |\n");
        out.append("| --- | --- | --- | --- | --- | --- |\n");
        for (String threshold : RagEvalDataset.DEV_VECTOR_THRESHOLDS) {
            String config = "A3@" + threshold;
            List<Double> recall = new ArrayList<>();
            List<Double> hit = new ArrayList<>();
            List<Double> mrr = new ArrayList<>();
            List<Double> ndcg = new ArrayList<>();
            for (Observation observation : devRuns) {
                if (!config.equals(observation.config()) || !"policy".equals(observation.profile())
                        || observation.expectEmpty()) {
                    continue;
                }
                List<String> uuids = uuids(observation.hits());
                Set<String> grade2 = RagEvalMetrics.grade2(observation.relevance());
                recall.add(RagEvalMetrics.recallAtK(uuids, grade2, 4));
                hit.add(RagEvalMetrics.hitAtK(uuids, grade2, 1));
                mrr.add(RagEvalMetrics.mrr(uuids, grade2));
                ndcg.add(RagEvalMetrics.ndcgAtK(uuids, observation.relevance(), 4));
            }
            out.append("| ").append(threshold)
                    .append(" | ").append(RagEvalReport.rate(RagEvalMetrics.mean(recall)))
                    .append(" | ").append(RagEvalReport.rate(RagEvalMetrics.mean(hit)))
                    .append(" | ").append(RagEvalReport.rate(RagEvalMetrics.mean(mrr)))
                    .append(" | ").append(RagEvalReport.rate(RagEvalMetrics.mean(ndcg)))
                    .append(" | ").append(RagEvalReport.rate(devLeak(devRuns, config)))
                    .append(" |\n");
        }
        out.append("\n### A4 FAQ 阈值\n\n");
        out.append("| threshold | 误放行 | 应放行召回 |\n");
        out.append("| --- | --- | --- |\n");
        for (String threshold : RagEvalDataset.DEV_FAQ_THRESHOLDS) {
            List<RagEvalMetrics.FaqDecision> decisions = new ArrayList<>();
            for (Observation observation : devRuns) {
                if (!("A4@" + threshold).equals(observation.config()) || observation.faq() == null) {
                    continue;
                }
                boolean hit = observation.faq().isHit();
                boolean gold = hit && observation.faq().getSegmentUuid() != null
                        && observation.goldUuids().contains(observation.faq().getSegmentUuid());
                decisions.add(new RagEvalMetrics.FaqDecision(observation.expectFaq(), hit, gold));
            }
            out.append("| ").append(threshold)
                    .append(" | ").append(RagEvalMetrics.falseAcceptCount(decisions))
                    .append(" | ").append(RagEvalReport.rate(RagEvalMetrics.shouldAcceptRecall(decisions)))
                    .append(" |\n");
        }
        return out.toString();
    }

    private static List<RagEvalReport.FailureRow> failures(List<Observation> testRuns, Map<String, String> uuidToFact) {
        List<RagEvalReport.FailureRow> rows = new ArrayList<>();
        for (String config : CONFIGS) {
            for (Observation observation : testRuns) {
                if (!config.equals(observation.config()) || !"test".equals(observation.split())) {
                    continue;
                }
                List<String> uuids = uuids(observation.hits());
                if (!observation.expectEmpty()
                        && RagEvalMetrics.hitAtK(uuids, RagEvalMetrics.grade2(observation.relevance()), 1) < 1D) {
                    rows.add(failure("Hit@1", observation, uuidToFact));
                }
                if (observation.expectEmpty() && RagEvalMetrics.falseRecall(uuids)) {
                    rows.add(failure("误召回", observation, uuidToFact));
                }
                if ("B0".equals(config) && observation.faq() != null) {
                    boolean hit = observation.faq().isHit();
                    boolean gold = hit && observation.faq().getSegmentUuid() != null
                            && observation.goldUuids().contains(observation.faq().getSegmentUuid());
                    if (RagEvalMetrics.falseAccept(observation.expectFaq(), hit, gold)) {
                        String actual = observation.faq().getSegmentUuid() == null
                                ? "" : uuidToFact.getOrDefault(observation.faq().getSegmentUuid(),
                                observation.faq().getSegmentUuid());
                        rows.add(new RagEvalReport.FailureRow("误放行", "B0", observation.id(),
                                observation.slice() + " · " + observation.profile(),
                                String.join(",", observation.factIds()), actual,
                                observation.faq().getMatchSource(), "none"));
                    }
                }
            }
        }
        return rows;
    }

    private static RagEvalReport.FailureRow failure(String kind, Observation observation, Map<String, String> uuidToFact) {
        List<String> top = RagEvalMetrics.dedupeSegmentUuids(uuids(observation.hits()));
        if (top.size() > 4) {
            top = top.subList(0, 4);
        }
        String actual = top.stream().map(uuid -> uuidToFact.getOrDefault(uuid, uuid)).collect(Collectors.joining(","));
        String sources = observation.hits().stream().limit(4)
                .map(hit -> String.valueOf(hit.getRetrievalSource())).collect(Collectors.joining(","));
        String tiers = observation.hits().stream().limit(4)
                .map(hit -> RagEvalMetrics.keywordTier(hit.getKeywordScore())).collect(Collectors.joining(","));
        return new RagEvalReport.FailureRow(kind, observation.config(), observation.id(),
                observation.slice() + " · " + observation.profile(),
                String.join(",", observation.factIds()), actual, sources, tiers);
    }

    private static List<RagEvalMetrics.FaqDecision> faqDecisions(List<RagEvalDataset.RagQuery> queries,
                                                               Map<String, FaqMatchResult> faq) {
        List<RagEvalMetrics.FaqDecision> decisions = new ArrayList<>();
        for (RagEvalDataset.RagQuery query : queries) {
            FaqMatchResult result = faq.get(query.id());
            boolean hit = result != null && result.isHit();
            boolean gold = hit && result.getSegmentUuid() != null
                    && query.goldSegmentUuids().contains(result.getSegmentUuid());
            decisions.add(new RagEvalMetrics.FaqDecision(query.expectFaqFastHit(), hit, gold));
        }
        return decisions;
    }

    private static String falseAcceptIds(List<RagEvalDataset.RagQuery> queries, Map<String, FaqMatchResult> faq) {
        List<String> ids = new ArrayList<>();
        for (RagEvalDataset.RagQuery query : queries) {
            FaqMatchResult result = faq.get(query.id());
            boolean hit = result != null && result.isHit();
            boolean gold = hit && result.getSegmentUuid() != null
                    && query.goldSegmentUuids().contains(result.getSegmentUuid());
            if (RagEvalMetrics.falseAccept(query.expectFaqFastHit(), hit, gold)) {
                ids.add(query.id());
            }
        }
        return String.join(", ", ids);
    }

    private static List<Observation> policyRecall(List<Observation> all, String config) {
        return all.stream().filter(row -> config.equals(row.config()) && "test".equals(row.split())
                && "policy".equals(row.profile()) && !row.expectEmpty()).toList();
    }

    private static List<Observation> profileRows(List<Observation> all, String config, String profile) {
        return all.stream().filter(row -> config.equals(row.config()) && "test".equals(row.split())
                && profile.equals(row.profile()) && !row.expectEmpty()).toList();
    }

    private static Double leakRate(List<Observation> all, String config) {
        List<Observation> leaks = all.stream().filter(row -> config.equals(row.config()) && "test".equals(row.split())
                && ("unanswerable".equals(row.slice()) || "category_leak".equals(row.slice()))).toList();
        if (leaks.isEmpty()) {
            return null;
        }
        long bad = leaks.stream().filter(row -> RagEvalMetrics.falseRecall(uuids(row.hits()))).count();
        return bad / (double) leaks.size();
    }

    private static Double sliceLeak(List<Observation> all, String slice) {
        List<Observation> leaks = all.stream().filter(row -> "B0".equals(row.config()) && "test".equals(row.split())
                && slice.equals(row.slice())).toList();
        if (leaks.isEmpty()) {
            return null;
        }
        long bad = leaks.stream().filter(row -> RagEvalMetrics.falseRecall(uuids(row.hits()))).count();
        return bad / (double) leaks.size();
    }

    private static Double devLeak(List<Observation> devRuns, String config) {
        List<Observation> leaks = devRuns.stream().filter(row -> config.equals(row.config())
                && ("unanswerable".equals(row.slice()) || "category_leak".equals(row.slice()))).toList();
        if (leaks.isEmpty()) {
            return null;
        }
        long bad = leaks.stream().filter(row -> RagEvalMetrics.falseRecall(uuids(row.hits()))).count();
        return bad / (double) leaks.size();
    }

    private static List<Double> latencies(List<Observation> all, String config) {
        return all.stream().filter(row -> config.equals(row.config()) && "test".equals(row.split()) && row.searched())
                .map(Observation::latencyMs).toList();
    }

    private static int searched(List<Observation> all, String config) {
        return (int) all.stream().filter(row -> config.equals(row.config()) && "test".equals(row.split()) && row.searched()).count();
    }

    private static double vectorRate(List<Observation> all, String config) {
        List<Observation> rows = all.stream().filter(row -> config.equals(row.config())
                && "test".equals(row.split()) && row.searched()).toList();
        int nonEmpty = (int) rows.stream().filter(Observation::vectorNonEmpty).count();
        return RagEvalMetrics.vectorNonEmptyRate(nonEmpty, rows.size());
    }

    private static String channelBullet(List<Observation> testRuns) {
        int keyword = 0;
        int hybrid = 0;
        int vector = 0;
        int withHits = 0;
        for (Observation observation : testRuns) {
            if (!"B0".equals(observation.config()) || !"test".equals(observation.split())
                    || observation.hits().isEmpty()) {
                continue;
            }
            withHits++;
            String source = observation.hits().get(0).getRetrievalSource();
            if ("KEYWORD".equals(source)) {
                keyword++;
            } else if ("HYBRID".equals(source)) {
                hybrid++;
            } else if ("VECTOR".equals(source)) {
                vector++;
            }
        }
        if (withHits == 0) {
            return "B0 第一名来源：仅关键词 无，双通道 无，仅向量 无";
        }
        return "B0 第一名来源：仅关键词 " + RagEvalReport.rate(keyword / (double) withHits)
                + "，双通道 " + RagEvalReport.rate(hybrid / (double) withHits)
                + "，仅向量 " + RagEvalReport.rate(vector / (double) withHits);
    }

    private static String fallbackBullet(List<Observation> testRuns) {
        long fallback = testRuns.stream().filter(row -> "B0".equals(row.config()) && row.fallback()).count();
        long inconsistent = testRuns.stream().filter(row -> "B0".equals(row.config()) && !row.categoryOk()).count();
        return "B0 fallback " + fallback + "，分类一致性失败 " + inconsistent;
    }

    private static String l0WithRate(RagEvalHarness.IndexHealth health, double rate) {
        return health.line() + "，vector nonempty rate " + RagEvalReport.rate(rate);
    }

    private static String percent(double rate) {
        return String.format(Locale.ROOT, "%.2f%%", rate * 100D);
    }

    private static List<String> uuids(List<HybridSearchResult> hits) {
        if (hits == null || hits.isEmpty()) {
            return List.of();
        }
        return hits.stream().map(HybridSearchResult::getSegmentUuid).toList();
    }

    private enum Mode {
        DEFAULT, VECTOR_ONLY, KEYWORD_ONLY, NO_FALLBACK
    }

    private record Observation(String config, String split, String id, String slice, String profile,
                               List<String> factIds, List<String> goldUuids, Map<String, Integer> relevance,
                               boolean expectEmpty, boolean expectFaq, List<HybridSearchResult> hits,
                               boolean searched, boolean vectorNonEmpty, boolean fallback, Double latencyMs,
                               boolean categoryOk, FaqMatchResult faq) {
    }

    private record S0Result(int total, List<String> misses, double vectorRate, RagEvalHarness.IndexHealth health) {
        String line() {
            if (misses.isEmpty()) {
                return total + "/" + total;
            }
            return (total - misses.size()) + "/" + total + " 失败: " + String.join(", ", misses);
        }

        String problem() {
            List<String> problems = new ArrayList<>();
            if (!misses.isEmpty()) {
                problems.add("S0 Hit@1 " + line());
            }
            if (RagEvalMetrics.vectorChannelVoid(vectorRate)) {
                problems.add("向量通道非空率 " + percent(vectorRate) + " 低于 95%，本次作废");
            }
            if (!health.ok()) {
                problems.add(health.line());
            }
            if (problems.isEmpty()) {
                return null;
            }
            return String.join("。", problems) + "。停止。不调整 RrfFusion、线上阈值或 extractQueryTerms。";
        }
    }

    private static final class RunFiles implements AutoCloseable {
        private final Path report;
        private final BufferedWriter writer;

        private RunFiles(Path report, BufferedWriter writer) {
            this.report = report;
            this.writer = writer;
        }

        static RunFiles open(Path root) throws IOException {
            String stamp = LocalDate.now() + "-" + RagEvalDataset.gitShort(root);
            Path runs = root.resolve("eval/rag/runs");
            Path reports = root.resolve("eval/rag/reports");
            Files.createDirectories(runs);
            Files.createDirectories(reports);
            BufferedWriter writer = Files.newBufferedWriter(runs.resolve(stamp + ".jsonl"), StandardCharsets.UTF_8);
            return new RunFiles(reports.resolve(stamp + ".md"), writer);
        }

        BufferedWriter writer() {
            return writer;
        }

        void writeReport(String markdown) throws IOException {
            writer.flush();
            Files.writeString(report, markdown, StandardCharsets.UTF_8);
        }

        @Override
        public void close() throws IOException {
            writer.close();
        }
    }
}
