package com.moyz.adi.cs.rag;

import com.moyz.adi.common.enums.KbBizCategoryEnum;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 查询集、fact_id 对照表和 S0 原文。对不上的 fact_id 直接失败，不丢查询。
 */
public final class RagEvalDataset {

    public static final double MIN_SEGMENT_AGREEMENT = 0.90D;
    public static final String POLICY_KB_UUID = "019b8500020070008000000000000001";
    public static final String S0_DOC_UUID = "019b8500021070008000000000000001";
    public static final String QUERIES_PATH = "eval/rag/datasets/g1-queries.jsonl";
    public static final String FACT_MAP_PATH = "eval/rag/datasets/g1-fact-map.json";
    public static final String REVIEW_PATH = "eval/rag/datasets/g1-review.json";
    public static final String REVIEW_REPORT_PATH = "eval/rag/datasets/g1-review-report.md";
    public static final String S0_PATH = "eval/rag/datasets/s0-smoke.jsonl";

    public static final List<String> DEV_VECTOR_THRESHOLDS = List.of("0.45", "0.55", "0.60", "0.70");
    public static final List<String> DEV_FAQ_THRESHOLDS = List.of("0.80", "0.85", "0.88", "0.92", "0.95");
    public static final String TEST_VECTOR_THRESHOLD = "0.55";
    public static final String TEST_FAQ_THRESHOLD = "0.88";
    public static final String COPILOT_VECTOR_THRESHOLD = "0.45";

    private static final Pattern SEGMENT_UUID = Pattern.compile("^[0-9a-fA-F]{32}$");
    private static final Set<String> SLICES = Set.of(
            "paraphrase", "lexical", "hard_negative", "multi", "boundary", "unanswerable", "noise", "category_leak");
    private static final Set<String> PROFILES = Set.of("policy", "faq_fast", "presale", "copilot");
    private static final Set<String> SPLITS = Set.of("dev", "test");
    private static final ObjectMapper MAPPER = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    private RagEvalDataset() {
    }

    public static Path repoRoot() {
        Path dir = Path.of("").toAbsolutePath();
        for (int i = 0; i < 8 && dir != null; i++) {
            if (Files.isRegularFile(dir.resolve("plans/rag-evaluation/PLAN.md"))
                    && Files.isDirectory(dir.resolve(".git"))) {
                return dir;
            }
            dir = dir.getParent();
        }
        throw new Abort("找不到仓库根目录，从 " + Path.of("").toAbsolutePath() + " 向上没有 plans/rag-evaluation/PLAN.md");
    }

    public static String gitShort(Path root) {
        try {
            Process process = new ProcessBuilder("git", "-C", root.toString(), "rev-parse", "--short", "HEAD")
                    .redirectErrorStream(true)
                    .start();
            String out = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            int code = process.waitFor();
            if (code != 0 || !out.matches("[0-9a-fA-F]{7,40}")) {
                throw new Abort("无法读取 git 短哈希: " + out);
            }
            return out;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Abort("无法读取 git 短哈希: " + e.getMessage());
        } catch (IOException e) {
            throw new Abort("无法读取 git 短哈希: " + e.getMessage());
        }
    }

    public static String sha256(Path file) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file));
            return HexFormat.of().formatHex(digest);
        } catch (IOException | NoSuchAlgorithmException e) {
            throw new Abort("无法计算对照表哈希: " + e.getMessage());
        }
    }

    public static Loaded load(Path queriesFile, Path factMapFile, Path reviewFile) {
        if (!Files.isRegularFile(queriesFile)) {
            throw new Abort("缺少 " + queriesFile + "，不编造查询，G1 不跑分。");
        }
        if (!Files.isRegularFile(factMapFile)) {
            throw new Abort("缺少 " + factMapFile + "，fact_id 无法回填，G1 不跑分。");
        }
        double agreement = readAgreement(reviewFile);
        FactMap facts = readFactMap(factMapFile);
        List<RagQuery> queries = readQueries(queriesFile, facts);
        if (queries.isEmpty()) {
            throw new Abort(queriesFile + " 没有任何查询，G1 不跑分。");
        }
        return new Loaded(facts.kbUuid(), facts.factToUuid(), queries, agreement, sha256(factMapFile));
    }

    public static List<S0Item> loadS0(Path file) {
        if (file == null || !Files.isRegularFile(file)) {
            return builtinS0();
        }
        List<String> lines;
        try {
            lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new Abort("无法读取 " + file + ": " + e.getMessage());
        }
        Map<String, String> facts = builtinFactUuids();
        List<S0Item> items = new ArrayList<>();
        Set<String> ids = new LinkedHashSet<>();
        int lineNo = 0;
        for (String line : lines) {
            lineNo++;
            if (line.isBlank()) {
                continue;
            }
            JsonNode node = readTree(line, file + " 第 " + lineNo + " 行");
            String id = text(node, "id", file + " 第 " + lineNo + " 行");
            if (!ids.add(id)) {
                throw new Abort("S0 id 重复: " + id);
            }
            String query = text(node, "query", id);
            String factId = node.hasNonNull("fact_id") && node.get("fact_id").isTextual()
                    ? node.get("fact_id").asText() : null;
            String gold = firstGold(node);
            if (factId != null) {
                String mapped = facts.get(factId);
                if (mapped == null) {
                    throw new Abort(id + " 的 fact_id 对不上 S0 固定 uuid: " + factId);
                }
                if (gold != null && !gold.equals(mapped)) {
                    throw new Abort(id + " 的 gold uuid 与 fact_id 不一致");
                }
                gold = mapped;
            }
            if (gold == null || !isSegmentUuid(gold)) {
                throw new Abort(id + " 缺少答案段 uuid");
            }
            items.add(new S0Item(id, query, factId == null ? factOf(gold) : factId, gold));
        }
        if (items.size() != 20) {
            throw new Abort("S0 必须是 20 条原文，实际 " + items.size() + " 条，不改用内置列表顶上。");
        }
        return items;
    }

    public static List<S0Item> builtinS0() {
        List<S0Item> items = new ArrayList<>();
        int n = 1;
        for (Map.Entry<String, String> fact : builtinFactUuids().entrySet()) {
            String[] questions = builtinQuestions(fact.getKey());
            for (String question : questions) {
                items.add(new S0Item(String.format("s0-%02d", n), question, fact.getKey(), fact.getValue()));
                n++;
            }
        }
        if (items.size() != 20) {
            throw new Abort("内置 S0 不是 20 条");
        }
        return List.copyOf(items);
    }

    public static ProfileParams testProfile(String profile) {
        return resolve(profile, null, null);
    }

    /**
     * 测试集不接收扫描值：vectorOverride / faqOverride 传 null。
     * 开发集扫描才传入 DEV_VECTOR_THRESHOLDS 或 DEV_FAQ_THRESHOLDS 里的字面量。
     * copilot 的 minScore 固定 0.45，不参与向量阈值扫描。
     */
    public static ProfileParams resolve(String profile, String vectorOverride, String faqOverride) {
        return switch (profile) {
            case "policy" -> new ProfileParams(profile,
                    Set.of(KbBizCategoryEnum.POLICY, KbBizCategoryEnum.FAQ),
                    4, parseThreshold(vectorOverride, TEST_VECTOR_THRESHOLD));
            case "faq_fast" -> new ProfileParams(profile, null, 3,
                    parseThreshold(faqOverride, TEST_FAQ_THRESHOLD));
            case "presale" -> new ProfileParams(profile,
                    Set.of(KbBizCategoryEnum.PRODUCT, KbBizCategoryEnum.PROMOTION),
                    2, parseThreshold(vectorOverride, TEST_VECTOR_THRESHOLD));
            case "copilot" -> new ProfileParams(profile, null, 3, Double.parseDouble(COPILOT_VECTOR_THRESHOLD));
            default -> throw new Abort("未知 profile: " + profile);
        };
    }

    public static void requireSplit(List<RagQuery> queries, String split) {
        if (!SPLITS.contains(split)) {
            throw new Abort("未知 split: " + split);
        }
        for (RagQuery query : queries) {
            if (!split.equals(query.split())) {
                throw new Abort("拒绝把 split=" + query.split() + " 的 " + query.id() + " 放进 " + split + " 运行");
            }
        }
    }

    public static boolean isSegmentUuid(String value) {
        return value != null && SEGMENT_UUID.matcher(value).matches();
    }

    private static double readAgreement(Path reviewFile) {
        Path report = reviewFile.resolveSibling("g1-review-report.md");
        Double fromJson = Files.isRegularFile(reviewFile) ? readAgreementJson(reviewFile) : null;
        Double fromReport = Files.isRegularFile(report) ? readAgreementReport(report) : null;
        if (fromJson == null && fromReport == null) {
            throw new Abort("缺少段级一致率，不跑分。需要 " + report
                    + " 里的 n/24 或一致率，或 " + reviewFile + " 的 segment_agreement（0 到 1）。");
        }
        if (fromJson != null && fromReport != null && Math.abs(fromJson - fromReport) > 1e-3D) {
            throw new Abort("g1-review.json 与 g1-review-report.md 的段级一致率不一致，不跑分。");
        }
        double value = fromJson != null ? fromJson : fromReport;
        if (value + 1e-9D < MIN_SEGMENT_AGREEMENT) {
            throw new Abort("段级一致率 " + value + " 低于 0.90，不跑分。");
        }
        return value;
    }

    private static double readAgreementJson(Path reviewFile) {
        JsonNode root = readTree(readString(reviewFile), reviewFile.toString());
        JsonNode node = root.get("segment_agreement");
        if (node == null || !node.isNumber()) {
            throw new Abort(reviewFile + " 缺少数字字段 segment_agreement");
        }
        double value = node.asDouble();
        if (value < 0D || value > 1D) {
            throw new Abort("segment_agreement 必须是 0 到 1 的小数，0.90 才表示 90%，实际 " + value);
        }
        return value;
    }

    private static double readAgreementReport(Path report) {
        String text = readString(report);
        java.util.regex.Matcher fraction = java.util.regex.Pattern.compile("(\\d+)\\s*/\\s*24").matcher(text);
        Double fromFraction = null;
        while (fraction.find()) {
            fromFraction = Integer.parseInt(fraction.group(1)) / 24D;
        }
        java.util.regex.Matcher labeled = java.util.regex.Pattern.compile(
                "(?:一致率|agreement|segment_agreement)[^0-9]{0,16}([0-9]+(?:\\.[0-9]+)?)(\\s*%)?(?!\\s*/)",
                java.util.regex.Pattern.CASE_INSENSITIVE).matcher(text);
        Double fromLabel = null;
        while (labeled.find()) {
            double value = Double.parseDouble(labeled.group(1));
            if (labeled.group(2) != null || value > 1D) {
                value = value / 100D;
            }
            fromLabel = value;
        }
        if (fromFraction == null && fromLabel == null) {
            throw new Abort(report + " 里没有段级一致率，需要 n/24 或一致率");
        }
        // n/24 是段级一致率的定义。同一句里的「一致率 22/24」不再把 22 当成百分数。
        double value = fromFraction != null ? fromFraction : fromLabel;
        if (value < 0D || value > 1D) {
            throw new Abort(report + " 的段级一致率不在 0 到 1: " + value);
        }
        return value;
    }

    private static FactMap readFactMap(Path file) {
        JsonNode root = readTree(readString(file), file.toString());
        if (!root.isObject()) {
            throw new Abort(file + " 必须是 JSON 对象");
        }
        String kbUuid = POLICY_KB_UUID;
        JsonNode facts = root.get("facts");
        if (facts != null && facts.isObject()) {
            if (root.hasNonNull("kb_uuid")) {
                kbUuid = root.get("kb_uuid").asText();
                if (!isSegmentUuid(kbUuid)) {
                    throw new Abort("kb_uuid 不是 32 位十六进制: " + kbUuid);
                }
            }
            root = facts;
        }
        Map<String, String> map = new LinkedHashMap<>();
        Set<String> uuids = new LinkedHashSet<>();
        for (Map.Entry<String, JsonNode> entry : root.properties()) {
            if (!entry.getValue().isTextual()) {
                throw new Abort("对照表 " + entry.getKey() + " 的值不是字符串");
            }
            String uuid = entry.getValue().asText();
            if (!isSegmentUuid(uuid)) {
                throw new Abort("对照表 " + entry.getKey() + " 的 uuid 无法识别: " + uuid);
            }
            if (!uuids.add(uuid)) {
                throw new Abort("对照表 uuid 重复: " + uuid);
            }
            map.put(entry.getKey(), uuid);
        }
        if (map.isEmpty()) {
            throw new Abort(file + " 没有任何 fact_id");
        }
        return new FactMap(kbUuid, map);
    }

    private static List<RagQuery> readQueries(Path file, FactMap facts) {
        List<String> lines;
        try {
            lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new Abort("无法读取 " + file + ": " + e.getMessage());
        }
        List<RagQuery> queries = new ArrayList<>();
        Set<String> ids = new LinkedHashSet<>();
        int lineNo = 0;
        for (String line : lines) {
            lineNo++;
            if (line.isBlank()) {
                continue;
            }
            queries.add(parseQuery(readTree(line, file + " 第 " + lineNo + " 行"), facts, ids));
        }
        return queries;
    }

    private static RagQuery parseQuery(JsonNode node, FactMap facts, Set<String> ids) {
        String id = text(node, "id", "查询");
        if (!ids.add(id)) {
            throw new Abort("查询 id 重复: " + id);
        }
        String split = text(node, "split", id);
        String slice = text(node, "slice", id);
        String profile = text(node, "profile", id);
        String query = text(node, "query", id);
        if (!SPLITS.contains(split)) {
            throw new Abort(id + " 的 split 只能是 dev 或 test，实际 " + split);
        }
        if (!SLICES.contains(slice)) {
            throw new Abort(id + " 的 slice 不在计划第 3.3 节: " + slice);
        }
        if (!PROFILES.contains(profile)) {
            throw new Abort(id + " 的 profile 不在计划第 1 节: " + profile);
        }
        List<String> factIds = readFactIds(node, id);
        List<String> goldRaw = readStringList(node.get("gold_segment_uuids"), id + " gold_segment_uuids");
        boolean expectEmpty = bool(node, "expect_empty");
        boolean expectFaq = bool(node, "expect_faq_fast_hit");
        if (expectEmpty && expectFaq) {
            throw new Abort(id + " 不能同时 expect_empty 和 expect_faq_fast_hit");
        }
        if ("category_leak".equals(slice) && (!"presale".equals(profile) || !expectEmpty)) {
            throw new Abort(id + " category_leak 必须是 presale 且 expect_empty=true");
        }
        if ("presale".equals(profile) && !"category_leak".equals(slice)) {
            throw new Abort(id + " presale 只允许 category_leak，不报商品 Recall");
        }
        if ("unanswerable".equals(slice) && !expectEmpty) {
            throw new Abort(id + " unanswerable 必须 expect_empty=true");
        }
        List<String> fromFacts = new ArrayList<>();
        for (String factId : factIds) {
            String uuid = facts.factToUuid().get(factId);
            if (uuid == null) {
                throw new Abort(id + " 的 fact_id 对不上对照表: " + factId);
            }
            fromFacts.add(uuid);
        }
        List<String> gold;
        if (expectEmpty) {
            if (!factIds.isEmpty() || !goldRaw.isEmpty()) {
                throw new Abort(id + " expect_empty=true 时 fact_id 和 gold_segment_uuids 必须为空");
            }
            gold = List.of();
        } else if (factIds.isEmpty()) {
            throw new Abort(id + " 缺少 fact_id，不静默丢掉");
        } else if (!goldRaw.isEmpty() && !new LinkedHashSet<>(goldRaw).equals(new LinkedHashSet<>(fromFacts))) {
            throw new Abort(id + " 的 gold_segment_uuids 与 fact_id 不一致");
        } else {
            gold = List.copyOf(fromFacts);
        }
        Map<String, Integer> relevance = readRelevance(node.get("relevance"), facts, id);
        if (expectEmpty) {
            if (!relevance.isEmpty()) {
                throw new Abort(id + " expect_empty=true 时不能写 relevance");
            }
        } else if (relevance.isEmpty()) {
            relevance = new LinkedHashMap<>();
            for (String uuid : gold) {
                relevance.put(uuid, 2);
            }
        } else {
            for (String uuid : gold) {
                if (!relevance.containsKey(uuid)) {
                    throw new Abort(id + " 的金标段缺少 relevance: " + uuid);
                }
            }
        }
        if (!expectEmpty && RagEvalMetrics.grade2(relevance).isEmpty()) {
            throw new Abort(id + " 没有 relevance=2 的段，Recall 没有分母");
        }
        return new RagQuery(id, split, slice, profile, query, List.copyOf(factIds), gold,
                Map.copyOf(relevance), expectFaq, expectEmpty);
    }

    private static Map<String, Integer> readRelevance(JsonNode node, FactMap facts, String id) {
        Map<String, Integer> grades = new LinkedHashMap<>();
        if (node == null || node.isNull()) {
            return grades;
        }
        if (!node.isObject()) {
            throw new Abort(id + " 的 relevance 必须是对象");
        }
        for (Map.Entry<String, JsonNode> entry : node.properties()) {
            JsonNode value = entry.getValue();
            if (!value.isNumber() || value.asDouble() != value.asInt()) {
                throw new Abort(id + " 的 relevance 不是整数: " + entry.getKey());
            }
            int grade = value.asInt();
            if (grade != 1 && grade != 2) {
                throw new Abort(id + " 的 relevance 只能是 1 或 2: " + entry.getKey());
            }
            String key = entry.getKey();
            String uuid = facts.factToUuid().get(key);
            if (uuid == null) {
                if (!isSegmentUuid(key)) {
                    throw new Abort(id + " 的 relevance 键对不上 fact_id 或 uuid: " + key);
                }
                uuid = key;
            }
            grades.put(uuid, grade);
        }
        return grades;
    }

    private static List<String> readFactIds(JsonNode node, String id) {
        JsonNode fact = node.get("fact_id");
        if (fact == null || fact.isNull()) {
            return List.of();
        }
        if (fact.isTextual()) {
            String value = fact.asText().trim();
            return value.isEmpty() ? List.of() : List.of(value);
        }
        if (fact.isArray()) {
            return readStringList(fact, id + " fact_id");
        }
        throw new Abort(id + " 的 fact_id 必须是字符串或数组");
    }

    private static List<String> readStringList(JsonNode node, String label) {
        if (node == null || node.isNull()) {
            return List.of();
        }
        if (!node.isArray()) {
            throw new Abort(label + " 必须是数组");
        }
        List<String> values = new ArrayList<>();
        for (JsonNode item : node) {
            if (item == null || !item.isTextual() || item.asText().isBlank()) {
                throw new Abort(label + " 含有空元素");
            }
            values.add(item.asText());
        }
        return values;
    }

    private static String firstGold(JsonNode node) {
        if (node.hasNonNull("gold_segment_uuid") && node.get("gold_segment_uuid").isTextual()) {
            return node.get("gold_segment_uuid").asText();
        }
        JsonNode many = node.get("gold_segment_uuids");
        if (many != null && many.isArray() && !many.isEmpty() && many.get(0).isTextual()) {
            return many.get(0).asText();
        }
        return null;
    }

    private static boolean bool(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return false;
        }
        if (!value.isBoolean()) {
            throw new Abort(field + " 必须是布尔值");
        }
        return value.asBoolean();
    }

    private static String text(JsonNode node, String field, String owner) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual() || value.asText().isBlank()) {
            throw new Abort(owner + " 缺少 " + field);
        }
        return value.asText().trim();
    }

    private static JsonNode readTree(String json, String label) {
        try {
            return MAPPER.readTree(json);
        } catch (RuntimeException e) {
            throw new Abort(label + " 无法解析: " + e.getMessage());
        }
    }

    private static String readString(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new Abort("无法读取 " + file + ": " + e.getMessage());
        }
    }

    private static double parseThreshold(String override, String fallback) {
        String token = override == null ? fallback : override;
        if (override != null
                && !DEV_VECTOR_THRESHOLDS.contains(token)
                && !DEV_FAQ_THRESHOLDS.contains(token)) {
            throw new Abort("阈值 " + token + " 不在开发集扫描表里");
        }
        return Double.parseDouble(token);
    }

    private static String factOf(String uuid) {
        for (Map.Entry<String, String> entry : builtinFactUuids().entrySet()) {
            if (entry.getValue().equals(uuid)) {
                return entry.getKey();
            }
        }
        return null;
    }

    private static Map<String, String> builtinFactUuids() {
        Map<String, String> facts = new LinkedHashMap<>();
        facts.put("return.7day", "019b8500022070008000000000000001");
        facts.put("ship.window", "019b8500022070008000000000000002");
        facts.put("address.cancel", "019b8500022070008000000000000003");
        facts.put("damage.48h", "019b8500022070008000000000000004");
        facts.put("fresh.damage", "019b8500022070008000000000000005");
        facts.put("refund.sla", "019b8500022070008000000000000006");
        facts.put("invoice", "019b8500022070008000000000000007");
        facts.put("warranty.months", "019b8500022070008000000000000008");
        facts.put("vip.benefits", "019b8500022070008000000000000009");
        facts.put("logistics.stall", "019b8500022070008000000000000010");
        return facts;
    }

    private static String[] builtinQuestions(String factId) {
        return switch (factId) {
            case "return.7day" -> new String[]{"支持7天无理由退货吗？哪些商品不能退？", "退换货政策和条件是什么？"};
            case "ship.window" -> new String[]{"下单后多久发货？默认发什么快递？", "运费怎么算？满多少包邮？"};
            case "address.cancel" -> new String[]{"下单后可以修改收货地址或者取消订单吗？", "已经发货的订单还能改地址或拦截吗？"};
            case "damage.48h" -> new String[]{"收到的商品破损、少件或发错货怎么办？", "质量问题退货运费谁承担？"};
            case "fresh.damage" -> new String[]{"生鲜水果/牛排可以退货吗？坏果怎么赔？", "车厘子或牛奶收到坏了怎么理赔？"};
            case "refund.sla" -> new String[]{"退款多久到账？退到哪里？", "大额退款需要人工审核吗？"};
            case "invoice" -> new String[]{"怎么开发票？支持企业增值税专票吗？", "电子发票多久能收到？开错了能重开吗？"};
            case "warranty.months" -> new String[]{"数码和家电商品保修多久？怎么保修？", "耳机、手机和咖啡机的质保政策是什么？"};
            case "vip.benefits" -> new String[]{"VIP会员有什么专属权益和福利？", "黑卡VIP有运费险和价保吗？"};
            case "logistics.stall" -> new String[]{"快递很久不更新或者异常滞留怎么办？", "快递疑似丢件怎么申请催件和补发？"};
            default -> throw new Abort("未知 S0 fact_id: " + factId);
        };
    }

    public record ProfileParams(String profile, Set<KbBizCategoryEnum> categories, int topK, double vectorMinScore) {
    }

    public record RagQuery(String id, String split, String slice, String profile, String query,
                           List<String> factIds, List<String> goldSegmentUuids, Map<String, Integer> relevance,
                           boolean expectFaqFastHit, boolean expectEmpty) {
    }

    public record S0Item(String id, String query, String factId, String goldUuid) {
    }

    public record Loaded(String kbUuid, Map<String, String> factToUuid, List<RagQuery> queries,
                         double segmentAgreement, String factMapSha256) {
        public Map<String, String> uuidToFact() {
            Map<String, String> reverse = new LinkedHashMap<>();
            factToUuid.forEach((fact, uuid) -> reverse.put(uuid, fact));
            return reverse;
        }

        public List<RagQuery> split(String name) {
            return queries.stream().filter(query -> name.equals(query.split())).toList();
        }
    }

    private record FactMap(String kbUuid, Map<String, String> factToUuid) {
    }

    public static final class Abort extends RuntimeException {
        public Abort(String message) {
            super(message);
        }
    }
}
