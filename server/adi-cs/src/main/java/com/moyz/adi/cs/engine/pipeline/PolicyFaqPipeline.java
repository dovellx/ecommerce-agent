package com.moyz.adi.cs.engine.pipeline;

import com.moyz.adi.common.enums.KbBizCategoryEnum;
import com.moyz.adi.common.rag.HybridSearchResult;
import com.moyz.adi.common.rag.HybridSearchService;
import com.moyz.adi.cs.engine.CsModelResolver;
import com.moyz.adi.cs.engine.CsSessionContext;
import com.moyz.adi.cs.enums.CsSkillGroupEnum;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 规则政策问答子链路：
 * <ol>
 *   <li>限定知识库业务分类标签为 {@code POLICY} / {@code FAQ}；</li>
 *   <li>执行 Hybrid RAG（pgvector 语义 + pg_trgm 全文 RRF 融合 + HttpContentReranker 精排）；</li>
 *   <li>采用强依据约束生成答复并附带溯源 {@code refSources}；未命中时返回低置信度触发 L4 引导转人工。</li>
 * </ol>
 */
@Slf4j
@Service
public class PolicyFaqPipeline {

    @Resource
    private HybridSearchService hybridSearchService;

    @Resource
    private CsModelResolver csModelResolver;

    public PipelineResult execute(CsSessionContext ctx,
                                  List<String> botKbUuids,
                                  String memoryPromptBlock) {
        String query = StringUtils.trimToEmpty(ctx.getUserMessage());
        List<HybridSearchResult> hits = hybridSearchService.search(
                query, botKbUuids, Set.of(KbBizCategoryEnum.POLICY, KbBizCategoryEnum.FAQ), 4, 0.55);

        if (hits.isEmpty()) {
            return PipelineResult.builder()
                    .replyText("抱歉，暂未在商城官方政策知识库中检索到与您问题直接相关的明确条款。为避免给您带来误导，建议您转接人工客服为您精准核实解答。")
                    .confidenceScore(0.32)
                    .hitKb(false)
                    .kbTopScore(0.0)
                    .suggestHandoff(true)
                    .handoffReason("KB_SEARCH_MISSED")
                    .skillGroup(CsSkillGroupEnum.GENERAL.getValue())
                    .build();
        }

        double topScore = hits.get(0).getConfidenceScore() != null ? hits.get(0).getConfidenceScore() : 0.65;
        List<Map<String, Object>> refSources = new ArrayList<>();
        StringBuilder factual = new StringBuilder("以下为商城官方政策知识库检索到的权威依据（严禁编造未提及条款）：\n");
        int idx = 1;
        for (HybridSearchResult h : hits) {
            factual.append("[").append(idx++).append("] ");
            if (StringUtils.isNotBlank(h.getMatchedQuestion())) {
                factual.append("相关问题：").append(h.getMatchedQuestion()).append(" | 条款：");
            }
            factual.append(h.getContent()).append("\n");

            Map<String, Object> ref = new LinkedHashMap<>();
            ref.put("kbUuid", StringUtils.defaultString(h.getKbUuid()));
            ref.put("docUuid", StringUtils.defaultString(h.getDocUuid()));
            ref.put("segmentUuid", StringUtils.defaultString(h.getSegmentUuid()));
            ref.put("matchedQuestion", StringUtils.defaultString(h.getMatchedQuestion()));
            ref.put("source", StringUtils.defaultString(h.getRetrievalSource()));
            ref.put("score", h.getConfidenceScore() != null ? h.getConfidenceScore() : 0.0);
            ref.put("snippet", StringUtils.abbreviate(StringUtils.defaultString(h.getContent()), 140));
            refSources.add(ref);
        }

        String fallbackReply = "根据商城官方政策：\n" + hits.get(0).getContent();
        String reply = csModelResolver.generateGroundedReply(
                ctx.getBot(), memoryPromptBlock, query, factual.toString(), 0.2, fallbackReply);

        return PipelineResult.builder()
                .replyText(reply)
                .confidenceScore(topScore)
                .hitKb(true)
                .kbTopScore(topScore)
                .refSources(refSources)
                .skillGroup(CsSkillGroupEnum.GENERAL.getValue())
                .build();
    }
}
