package com.moyz.adi.cs.rag;

import java.util.List;
import java.util.Locale;

/**
 * 计划第 7 节的报告。测试集和开发集分两节，开发集数字不写进测试集表。
 */
public final class RagEvalReport {

    private RagEvalReport() {
    }

    public static String render(Model model) {
        StringBuilder out = new StringBuilder();
        out.append("# RAG 检索报告 ").append(model.date()).append("\n\n");
        if (model.voided()) {
            out.append("> 本次作废：").append(model.voidReason()).append("\n\n");
        }
        bullet(out, "git", model.git());
        bullet(out, "embedding", model.embedding());
        bullet(out, "vector table", model.vectorTable());
        bullet(out, "hybrid config", model.hybridConfig());
        bullet(out, "rerank", model.rerank());
        bullet(out, "dataset", model.datasetLine());
        bullet(out, "fact map", model.factMapSha());
        bullet(out, "L0", model.l0Line());
        bullet(out, "S0 Hit@1", model.s0Line());
        if (model.extraBullets() != null) {
            for (String extra : model.extraBullets()) {
                out.append("- ").append(extra).append("\n");
            }
        }
        out.append("\n");
        if (model.stoppedNote() != null && !model.stoppedNote().isBlank()) {
            out.append(model.stoppedNote().strip()).append("\n\n");
            out.append("## L3\n\n");
            out.append(l3()).append("\n");
            return out.toString();
        }
        out.append("## 测试集\n\n");
        out.append(metricTable(model.testRows(), false));
        out.append("\n");
        if (model.faqHit3Line() != null) {
            out.append(model.faqHit3Line()).append("\n\n");
        }
        out.append("## 坐席辅助\n\n");
        out.append("不并入上面的政策分。categories 为空，topK 3，minScore 0.45。\n\n");
        if (model.copilotRows() == null || model.copilotRows().isEmpty()) {
            out.append("测试集没有 profile=copilot 的查询。\n\n");
        } else {
            out.append(metricTable(model.copilotRows(), true));
            out.append("\n");
        }
        out.append("## 开发集\n\n");
        out.append("开发集阈值扫描不写入上面的测试集表。测试集向量阈值固定 ")
                .append(RagEvalDataset.TEST_VECTOR_THRESHOLD)
                .append("，FAQ 阈值固定 ")
                .append(RagEvalDataset.TEST_FAQ_THRESHOLD)
                .append("，copilot 固定 ")
                .append(RagEvalDataset.COPILOT_VECTOR_THRESHOLD)
                .append("。\n\n");
        out.append(model.devSection() == null ? "开发集为空，未扫描。\n" : model.devSection().strip()).append("\n\n");
        out.append("## 按切片的 B0 Recall@4\n\n");
        out.append(model.sliceLine() == null ? "" : model.sliceLine()).append("\n\n");
        out.append("## 失败查询\n\n");
        out.append("id、slice、金标 fact_id、实际 top4 的 fact_id、retrievalSource、keywordScore 档位。");
        out.append("Hit@1 失败和误放行全部列出。\n\n");
        out.append(failureTable(model.failures()));
        out.append("\n## L3\n\n");
        out.append(l3()).append("\n");
        return out.toString();
    }

    public static String rate(Double value) {
        return value == null ? "无" : String.format(Locale.ROOT, "%.4f", value);
    }

    public static String ms(Double value) {
        return value == null || value.isNaN() ? "无" : String.format(Locale.ROOT, "%.1f", value);
    }

    public static String count(Integer value) {
        return value == null ? "无" : Integer.toString(value);
    }

    public static String displayConfig(String config) {
        return switch (config) {
            case "A1" -> "A1 仅向量";
            case "A2" -> "A2 仅关键词";
            case "A6" -> "A6 不回退";
            default -> config;
        };
    }

    private static String l3() {
        return "未跑。本运行器不调用生成模型，也不调用 CsHybridOrchestrator。样本数 0，事实覆盖与无越界无结果，裁判无。";
    }

    private static void bullet(StringBuilder out, String key, String value) {
        out.append("- ").append(key).append(": ").append(value == null ? "" : value).append("\n");
    }

    private static String metricTable(List<MetricRow> rows, boolean copilot) {
        String recallHeader = copilot ? "Recall@3" : "Recall@4";
        String ndcgHeader = copilot ? "nDCG@3" : "nDCG@4";
        StringBuilder table = new StringBuilder();
        if (copilot) {
            table.append("| 配置 | ").append(recallHeader).append(" | Hit@1 | MRR | ").append(ndcgHeader).append(" | p95 ms |\n");
            table.append("| --- | --- | --- | --- | --- | --- |\n");
            for (MetricRow row : rows) {
                table.append("| ").append(cell(displayConfig(row.config())))
                        .append(" | ").append(cell(row.recall()))
                        .append(" | ").append(cell(row.hit()))
                        .append(" | ").append(cell(row.mrr()))
                        .append(" | ").append(cell(row.ndcg()))
                        .append(" | ").append(cell(row.p95()))
                        .append(" |\n");
            }
            return table.toString();
        }
        table.append("| 配置 | ").append(recallHeader).append(" | Hit@1 | MRR | ").append(ndcgHeader)
                .append(" | 误召回 | 快筛误放行 | p95 ms |\n");
        table.append("| --- | --- | --- | --- | --- | --- | --- | --- |\n");
        for (MetricRow row : rows) {
            table.append("| ").append(cell(displayConfig(row.config())))
                    .append(" | ").append(cell(row.recall()))
                    .append(" | ").append(cell(row.hit()))
                    .append(" | ").append(cell(row.mrr()))
                    .append(" | ").append(cell(row.ndcg()))
                    .append(" | ").append(cell(row.falseRecall()))
                    .append(" | ").append(cell(row.faqFalseAccept()))
                    .append(" | ").append(cell(row.p95()))
                    .append(" |\n");
        }
        return table.toString();
    }

    private static String failureTable(List<FailureRow> failures) {
        if (failures == null || failures.isEmpty()) {
            return "无\n";
        }
        StringBuilder table = new StringBuilder();
        table.append("| 类型 | 配置 | id | slice | 金标 fact_id | 实际 top4 fact_id | retrievalSource | keywordScore 档位 |\n");
        table.append("| --- | --- | --- | --- | --- | --- | --- | --- |\n");
        for (FailureRow row : failures) {
            table.append("| ").append(cell(row.kind()))
                    .append(" | ").append(cell(row.config()))
                    .append(" | ").append(cell(row.id()))
                    .append(" | ").append(cell(row.slice()))
                    .append(" | ").append(cell(row.goldFacts()))
                    .append(" | ").append(cell(row.actualFacts()))
                    .append(" | ").append(cell(row.retrievalSource()))
                    .append(" | ").append(cell(row.keywordTier()))
                    .append(" |\n");
        }
        return table.toString();
    }

    private static String cell(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        return value.replace("|", "/").replace("\n", " ");
    }

    public record MetricRow(String config, String recall, String hit, String mrr, String ndcg,
                            String falseRecall, String faqFalseAccept, String p95) {
    }

    public record FailureRow(String kind, String config, String id, String slice, String goldFacts,
                             String actualFacts, String retrievalSource, String keywordTier) {
    }

    public record Model(String date, String git, String embedding, String vectorTable, String hybridConfig,
                        String rerank, String datasetLine, String factMapSha, String l0Line, String s0Line,
                        boolean voided, String voidReason, List<String> extraBullets, List<MetricRow> testRows,
                        List<MetricRow> copilotRows, String faqHit3Line, String devSection, String sliceLine,
                        List<FailureRow> failures, String stoppedNote) {
    }
}
