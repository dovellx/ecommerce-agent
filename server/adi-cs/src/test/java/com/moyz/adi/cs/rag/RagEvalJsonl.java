package com.moyz.adi.cs.rag;

import com.fasterxml.jackson.annotation.JsonInclude;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;

/** 每条检索结果一行。分数字段即使是 null 也要留下键。 */
public final class RagEvalJsonl {

    public static final List<String> REQUIRED_FIELDS = List.of(
            "segmentUuid", "retrievalSource", "vectorScore", "keywordScore",
            "rrfScore", "rerankScore", "confidenceScore", "latencyMs");

    private static final ObjectMapper JSON = JsonMapper.builder()
            .changeDefaultPropertyInclusion(value -> value.withValueInclusion(JsonInclude.Include.ALWAYS))
            .build();

    private RagEvalJsonl() {
    }

    public static String line(Map<String, Object> fields) {
        for (String key : REQUIRED_FIELDS) {
            if (!fields.containsKey(key)) {
                throw new IllegalArgumentException("jsonl 缺少字段 " + key);
            }
        }
        try {
            return JSON.writeValueAsString(fields);
        } catch (JacksonException e) {
            throw new IllegalArgumentException("jsonl 写不出: " + e.getMessage(), e);
        }
    }
}
