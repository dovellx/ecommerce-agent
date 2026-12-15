package com.moyz.adi.cs.rag;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RagEvalReportTest {

    @Test
    void devSweepDoesNotOverwriteTheTestTable() {
        RagEvalReport.Model model = new RagEvalReport.Model(
                "2026-12-11", "abc1234", "local:bge-small-zh-v1.5",
                "adi_knowledge_base_embedding_bge_512", "enabled=true", "enabled=false",
                "G1 测试集 1 / 开发集不写入本表", "sha", "questions embedded 1/1，vector nonempty rate 1.0000",
                "20/20", false, null, List.of(),
                List.of(new RagEvalReport.MetricRow("B0", "0.5000", "0.2500", "0.3000", "0.4000", "0.1000", "0", "12.0")),
                List.of(), "faq_fast 排序 Hit@3：B0 0.2000",
                "### A3 向量阈值\n\n| minScore | Recall@4 |\n| --- | --- |\n| 0.45 | 0.9000 |\n",
                "paraphrase 0.5000\n\nunanswerable 误召回 0.1000 / category_leak 误召回 0.0000\n",
                List.of(), null);
        String markdown = RagEvalReport.render(model);
        int testAt = markdown.indexOf("## 测试集");
        int devAt = markdown.indexOf("## 开发集");
        assertTrue(testAt > 0 && devAt > testAt);
        String testSection = markdown.substring(testAt, devAt);
        assertTrue(testSection.contains("| B0 | 0.5000 | 0.2500 | 0.3000 | 0.4000 | 0.1000 | 0 | 12.0 |"));
        assertFalse(testSection.contains("0.9000"));
        assertTrue(markdown.substring(devAt).contains("0.9000"));
        assertTrue(markdown.contains("不调用生成模型"));
        assertTrue(markdown.contains("不并入上面的政策分"));
    }

    @Test
    void jsonlKeepsNullScoreFields() {
        Map<String, Object> fields = new java.util.LinkedHashMap<>();
        fields.put("segmentUuid", null);
        fields.put("retrievalSource", null);
        fields.put("vectorScore", null);
        fields.put("keywordScore", null);
        fields.put("rrfScore", null);
        fields.put("rerankScore", null);
        fields.put("confidenceScore", null);
        fields.put("latencyMs", 1.5D);
        String line = RagEvalJsonl.line(fields);
        assertTrue(line.contains("\"rerankScore\":null"));
        assertTrue(line.contains("\"latencyMs\":1.5"));
        fields.remove("latencyMs");
        assertThrows(IllegalArgumentException.class, () -> RagEvalJsonl.line(fields));
    }
}
