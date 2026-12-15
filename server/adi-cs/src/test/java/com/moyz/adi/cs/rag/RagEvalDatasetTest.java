package com.moyz.adi.cs.rag;

import com.moyz.adi.common.enums.KbBizCategoryEnum;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RagEvalDatasetTest {

    private static final String GOLD = "019b8500022070008000000000000001";

    @TempDir
    Path dir;

    @Test
    void missingQueryFileFailsInsteadOfInventingQueries() {
        RagEvalDataset.Abort error = assertThrows(RagEvalDataset.Abort.class, () -> RagEvalDataset.load(
                dir.resolve("g1-queries.jsonl"), dir.resolve("g1-fact-map.json"), dir.resolve("g1-review.json")));
        assertTrue(error.getMessage().contains("不编造查询"));
    }

    @Test
    void unknownFactIdFailsTheWholeLoad() throws Exception {
        writeValidReview(1.0D);
        Files.writeString(dir.resolve("g1-fact-map.json"), "{\"" + "return.7day\":\"" + GOLD + "\"}");
        Files.writeString(dir.resolve("g1-queries.jsonl"), String.join("\n",
                query("g1-ok", "return.7day", false),
                query("g1-bad", "missing.fact", false)) + "\n");
        RagEvalDataset.Abort error = assertThrows(RagEvalDataset.Abort.class, () -> load());
        assertTrue(error.getMessage().contains("g1-bad"));
        assertTrue(error.getMessage().contains("missing.fact"));
        assertTrue(error.getMessage().contains("对不上"));
    }

    @Test
    void factIdBackfillsGoldAndDefaultsRelevanceTo2() throws Exception {
        writeValidReview(0.90D);
        Files.writeString(dir.resolve("g1-fact-map.json"), "{\"" + "return.7day\":\"" + GOLD + "\"}");
        Files.writeString(dir.resolve("g1-queries.jsonl"), query("g1-ok", "return.7day", false) + "\n");
        RagEvalDataset.Loaded loaded = load();
        assertEquals(1, loaded.queries().size());
        assertEquals(List.of(GOLD), loaded.queries().get(0).goldSegmentUuids());
        assertEquals(2, loaded.queries().get(0).relevance().get(GOLD));
        assertEquals(0.90D, loaded.segmentAgreement());
    }

    @Test
    void reviewReportAgreementGatesScoring() throws Exception {
        Files.writeString(dir.resolve("g1-fact-map.json"), "{\"" + "return.7day\":\"" + GOLD + "\"}");
        Files.writeString(dir.resolve("g1-queries.jsonl"), query("g1-ok", "return.7day", false) + "\n");
        Files.writeString(dir.resolve("g1-review-report.md"), "段级一致率 22/24。可以跑 G1。\n");
        assertEquals(22D / 24D, load().segmentAgreement(), 1e-9);
        Files.writeString(dir.resolve("g1-review-report.md"), "段级一致率 20/24。不跑分。\n");
        RagEvalDataset.Abort low = assertThrows(RagEvalDataset.Abort.class, () -> load());
        assertTrue(low.getMessage().contains("低于 0.90"));
    }

    @Test
    void agreementBelow90StopsScoring() throws Exception {
        writeValidReview(0.80D);
        Files.writeString(dir.resolve("g1-fact-map.json"), "{\"" + "return.7day\":\"" + GOLD + "\"}");
        Files.writeString(dir.resolve("g1-queries.jsonl"), query("g1-ok", "return.7day", false) + "\n");
        RagEvalDataset.Abort error = assertThrows(RagEvalDataset.Abort.class, () -> load());
        assertTrue(error.getMessage().contains("低于 0.90"));
    }

    @Test
    void profilesMatchTheOnlineTableAndSweepsStayOnDev() {
        RagEvalDataset.ProfileParams policy = RagEvalDataset.testProfile("policy");
        assertEquals(4, policy.topK());
        assertEquals(0.55D, policy.vectorMinScore());
        assertTrue(policy.categories().contains(KbBizCategoryEnum.POLICY));
        assertTrue(policy.categories().contains(KbBizCategoryEnum.FAQ));

        RagEvalDataset.ProfileParams faq = RagEvalDataset.testProfile("faq_fast");
        assertNull(faq.categories());
        assertEquals(3, faq.topK());
        assertEquals(0.88D, faq.vectorMinScore());

        RagEvalDataset.ProfileParams copilot = RagEvalDataset.testProfile("copilot");
        assertNull(copilot.categories());
        assertEquals(3, copilot.topK());
        assertEquals(0.45D, copilot.vectorMinScore());
        assertEquals(0.45D, RagEvalDataset.resolve("copilot", "0.70", "0.95").vectorMinScore());

        RagEvalDataset.ProfileParams presale = RagEvalDataset.testProfile("presale");
        assertEquals(2, presale.topK());
        assertEquals(0.55D, presale.vectorMinScore());
        assertTrue(presale.categories().contains(KbBizCategoryEnum.PRODUCT));
        assertTrue(presale.categories().contains(KbBizCategoryEnum.PROMOTION));
        assertEquals(0.70D, RagEvalDataset.resolve("policy", "0.70", null).vectorMinScore());

        RagEvalDataset.RagQuery testQuery = new RagEvalDataset.RagQuery(
                "g1-t", "test", "paraphrase", "policy", "q", List.of("return.7day"), List.of(GOLD),
                java.util.Map.of(GOLD, 2), false, false);
        RagEvalDataset.Abort error = assertThrows(RagEvalDataset.Abort.class,
                () -> RagEvalDataset.requireSplit(List.of(testQuery), "dev"));
        assertTrue(error.getMessage().contains("g1-t"));
    }

    @Test
    void builtinS0IsTheTwentySeedQuestions() {
        List<RagEvalDataset.S0Item> items = RagEvalDataset.builtinS0();
        assertEquals(20, items.size());
        assertEquals("s0-01", items.get(0).id());
        assertEquals("支持7天无理由退货吗？哪些商品不能退？", items.get(0).query());
        assertEquals("019b8500022070008000000000000001", items.get(0).goldUuid());
        assertEquals("快递疑似丢件怎么申请催件和补发？", items.get(19).query());
        assertEquals("019b8500022070008000000000000010", items.get(19).goldUuid());
        assertEquals(10, items.stream().map(RagEvalDataset.S0Item::goldUuid).distinct().count());
        assertEquals(20, RagEvalDataset.loadS0(dir.resolve("missing-s0.jsonl")).size());
    }

    @Test
    void shortS0FileIsNotReplacedWithTheBuiltinList() throws Exception {
        Files.writeString(dir.resolve("s0-smoke.jsonl"),
                "{\"id\":\"s0-01\",\"query\":\"支持7天无理由退货吗？哪些商品不能退？\",\"fact_id\":\"return.7day\"}\n",
                StandardCharsets.UTF_8);
        RagEvalDataset.Abort error = assertThrows(RagEvalDataset.Abort.class,
                () -> RagEvalDataset.loadS0(dir.resolve("s0-smoke.jsonl")));
        assertTrue(error.getMessage().contains("20"));
    }

    @Test
    void repoRootSeesThePlan() {
        assertTrue(Files.isRegularFile(RagEvalDataset.repoRoot().resolve("plans/rag-evaluation/PLAN.md")));
    }

    private RagEvalDataset.Loaded load() {
        return RagEvalDataset.load(
                dir.resolve("g1-queries.jsonl"),
                dir.resolve("g1-fact-map.json"),
                dir.resolve("g1-review.json"));
    }

    private void writeValidReview(double agreement) throws Exception {
        Files.writeString(dir.resolve("g1-review.json"), "{\"segment_agreement\":" + agreement + "}");
    }

    private static String query(String id, String factId, boolean expectEmpty) {
        return "{\"id\":\"" + id + "\",\"split\":\"test\",\"slice\":\"paraphrase\",\"profile\":\"policy\","
                + "\"query\":\"耳机拆开了还能退吗\",\"fact_id\":[\"" + factId + "\"],"
                + "\"gold_segment_uuids\":[],\"expect_faq_fast_hit\":false,\"expect_empty\":" + expectEmpty + "}";
    }
}
