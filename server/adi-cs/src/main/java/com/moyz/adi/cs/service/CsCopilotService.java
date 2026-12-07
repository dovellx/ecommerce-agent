package com.moyz.adi.cs.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.moyz.adi.common.languagemodel.AbstractLLMService;
import com.moyz.adi.common.rag.HybridSearchResult;
import com.moyz.adi.common.rag.HybridSearchService;
import com.moyz.adi.common.util.JsonUtil;
import com.moyz.adi.common.vo.ChatModelBuilderProperties;
import com.moyz.adi.cs.dto.CsCopilotSuggestionResp;
import com.moyz.adi.cs.engine.CsModelResolver;
import com.moyz.adi.cs.entity.CsBot;
import com.moyz.adi.cs.entity.CsCustomer;
import com.moyz.adi.cs.entity.CsMessage;
import com.moyz.adi.cs.entity.CsSession;
import com.moyz.adi.cs.enums.CsSenderTypeEnum;
import com.moyz.adi.cs.mapper.CsMessageMapper;
import com.moyz.adi.cs.mapper.CsSessionMapper;
import com.moyz.adi.cs.ws.CsWsEventType;
import com.moyz.adi.cs.ws.CsWsFrame;
import com.moyz.adi.cs.ws.CsWsRedisBroadcaster;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.response.ChatResponse;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * 人工坐席 AI Copilot 服务：
 * <ol>
 *   <li>接管瞬间调用 {@code fast_model} 生成结构化会话摘要并持久化至 {@code cs_session.ai_summary}；</li>
 *   <li>买家发新消息时异步检索知识库 + 调用 {@code fast_model} 推送 1~3 条候选回复与引用知识出处；</li>
 *   <li>离线或未配置模型时自动降级为确定性规则摘要与候选回复，保障演示与单测零阻塞。</li>
 * </ol>
 */
@Slf4j
@Service
public class CsCopilotService {

    @Resource
    private CsSessionMapper csSessionMapper;

    @Resource
    private CsMessageMapper csMessageMapper;

    @Resource
    private CsCustomerService csCustomerService;

    @Resource
    private CsBotService csBotService;

    @Resource
    private CsModelResolver csModelResolver;

    @Resource
    private HybridSearchService hybridSearchService;

    @Resource
    private CsWsRedisBroadcaster wsBroadcaster;

    /**
     * 异步生成会话接管摘要并实时推送至已分配坐席。
     */
    public void generateAndPushSummaryAsync(String sessionUuid, String agentUserUuid) {
        if (StringUtils.isBlank(sessionUuid)) {
            return;
        }
        CompletableFuture.runAsync(() -> {
            try {
                CsSession session = csSessionMapper.selectOne(new LambdaQueryWrapper<CsSession>()
                        .eq(CsSession::getUuid, sessionUuid)
                        .eq(CsSession::getIsDeleted, false));
                if (session == null) {
                    return;
                }
                CsCopilotSuggestionResp result = generateSummaryAndInitialSuggestions(session);
                if (StringUtils.isNotBlank(agentUserUuid) && wsBroadcaster != null) {
                    wsBroadcaster.sendToAgent(agentUserUuid,
                            CsWsFrame.of(CsWsEventType.COPILOT_SUGGESTION, sessionUuid, result));
                }
            } catch (Exception e) {
                log.warn("Async copilot summary generation failed for session {}: {}", sessionUuid, e.getMessage());
            }
        });
    }

    /**
     * 买家在人工接待期间发送新消息时，异步生成 1~3 条候选回复与引用知识并推送坐席。
     */
    public void pushRealtimeSuggestionsAsync(String sessionUuid,
                                             String agentUserUuid,
                                             String latestBuyerMessage,
                                             String triggerMessageUuid) {
        if (StringUtils.isBlank(sessionUuid) || StringUtils.isBlank(agentUserUuid)) {
            return;
        }
        CompletableFuture.runAsync(() -> {
            try {
                CsSession session = csSessionMapper.selectOne(new LambdaQueryWrapper<CsSession>()
                        .eq(CsSession::getUuid, sessionUuid)
                        .eq(CsSession::getIsDeleted, false));
                if (session == null) {
                    return;
                }
                CsCopilotSuggestionResp resp = generateRealtimeSuggestions(session, latestBuyerMessage, triggerMessageUuid);
                if (wsBroadcaster != null) {
                    wsBroadcaster.sendToAgent(agentUserUuid,
                            CsWsFrame.of(CsWsEventType.COPILOT_SUGGESTION, sessionUuid, resp));
                }
            } catch (Exception e) {
                log.warn("Async copilot suggestion push failed for session {}: {}", sessionUuid, e.getMessage());
            }
        });
    }

    /**
     * 同步生成/刷新会话接管摘要（同时产出首轮推荐回复），持久化 {@code cs_session.ai_summary}。
     */
    public CsCopilotSuggestionResp generateSummaryAndInitialSuggestions(CsSession session) {
        List<CsMessage> recentMessages = loadRecentMessages(session.getId(), 16);
        CsCustomer customer = csCustomerService != null && StringUtils.isNotBlank(session.getCustomerUuid())
                ? csCustomerService.findActiveByUuid(session.getCustomerUuid())
                : null;
        CsBot bot = resolveBot(session);

        String transcript = formatTranscript(recentMessages);
        boolean usedFastModel = false;
        String summary = null;

        Optional<AbstractLLMService> fastOpt = csModelResolver != null ? csModelResolver.resolveFastModel(bot) : Optional.empty();
        if (fastOpt.isPresent()) {
            try {
                ChatModel model = fastOpt.get().buildChatLLM(ChatModelBuilderProperties.builder().temperature(0.2).build());
                String sysPrompt = "你是电商客服坐席 AI 副驾驶。请将对话压缩为给人工坐席快速阅读的 4 行结构化摘要（不超过180字）：\n"
                        + "1. 核心诉求：\n2. 买家情绪与等级：\n3. 关联订单/商品：\n4. AI已核查与建议跟进：";
                String userPrompt = buildContextBlock(session, customer, transcript);
                ChatResponse response = model.chat(List.of(SystemMessage.from(sysPrompt), UserMessage.from(userPrompt)));
                if (response != null && response.aiMessage() != null && StringUtils.isNotBlank(response.aiMessage().text())) {
                    summary = response.aiMessage().text().trim();
                    usedFastModel = true;
                }
            } catch (Exception e) {
                log.debug("Fast model summary generation failed, falling back to deterministic summary: {}", e.getMessage());
            }
        }

        if (StringUtils.isBlank(summary)) {
            summary = buildDeterministicSummary(session, customer, recentMessages);
        }

        // Persist summary onto cs_session
        if (session.getId() != null && csSessionMapper != null) {
            CsSession patch = new CsSession();
            patch.setId(session.getId());
            patch.setAiSummary(summary);
            csSessionMapper.updateById(patch);
            session.setAiSummary(summary);
        }

        String latestCustomerMsg = findLastCustomerMessage(recentMessages);
        CsCopilotSuggestionResp suggestionResp = generateRealtimeSuggestions(session, latestCustomerMsg, null);
        suggestionResp.setSummary(summary);
        suggestionResp.setUsedFastModel(usedFastModel || suggestionResp.isUsedFastModel());
        return suggestionResp;
    }

    /**
     * 针对买家最新消息生成 1~3 条候选回复与引用知识出处。
     */
    public CsCopilotSuggestionResp generateRealtimeSuggestions(CsSession session,
                                                               String latestBuyerMessage,
                                                               String triggerMessageUuid) {
        CsBot bot = resolveBot(session);
        List<CsMessage> recentMessages = loadRecentMessages(session.getId(), 10);
        String query = StringUtils.isNotBlank(latestBuyerMessage)
                ? latestBuyerMessage.trim()
                : findLastCustomerMessage(recentMessages);

        List<Map<String, Object>> refSources = new ArrayList<>();
        StringBuilder kbContext = new StringBuilder();
        List<String> kbUuids = extractKbUuids(bot);
        if (hybridSearchService != null && StringUtils.isNotBlank(query) && !kbUuids.isEmpty()) {
            try {
                List<HybridSearchResult> hits = hybridSearchService.search(query, kbUuids, null, 3, 0.45);
                for (HybridSearchResult hit : hits) {
                    if (hit == null || StringUtils.isBlank(hit.getContent())) {
                        continue;
                    }
                    Map<String, Object> ref = new LinkedHashMap<>();
                    ref.put("kbUuid", StringUtils.defaultString(hit.getKbUuid()));
                    ref.put("docUuid", StringUtils.defaultString(hit.getDocUuid()));
                    ref.put("segmentUuid", StringUtils.defaultString(hit.getSegmentUuid()));
                    ref.put("snippet", StringUtils.abbreviate(hit.getContent().trim(), 120));
                    ref.put("score", hit.getRerankScore() > 0 ? hit.getRerankScore() : hit.getRrfScore());
                    refSources.add(ref);
                    kbContext.append("- ").append(StringUtils.abbreviate(hit.getContent().trim(), 220)).append("\n");
                }
            } catch (Exception e) {
                log.debug("Copilot KB search skipped: {}", e.getMessage());
            }
        }

        boolean usedFastModel = false;
        List<CsCopilotSuggestionResp.SuggestionItem> suggestions = new ArrayList<>();
        Optional<AbstractLLMService> fastOpt = csModelResolver != null ? csModelResolver.resolveFastModel(bot) : Optional.empty();
        if (fastOpt.isPresent() && StringUtils.isNotBlank(query)) {
            try {
                ChatModel model = fastOpt.get().buildChatLLM(ChatModelBuilderProperties.builder().temperature(0.4).build());
                String sysPrompt = "你是电商人工坐席 AI Copilot。请基于对话与知识库依据，生成 3 条可直接发送给买家的中文候选回复，"
                        + "仅输出 JSON 数组：[{\"tag\":\"安抚/政策/方案\",\"reply\":\"具体回复（不超过120字）\",\"confidence\":0.9}]，不要输出其他文字。";
                StringBuilder userPrompt = new StringBuilder();
                userPrompt.append("【买家最新消息】\n").append(query).append("\n\n");
                if (StringUtils.isNotBlank(session.getContextOrderNo())) {
                    userPrompt.append("【关联订单号】").append(session.getContextOrderNo()).append("\n");
                }
                if (!kbContext.isEmpty()) {
                    userPrompt.append("【知识库依据】\n").append(kbContext).append("\n");
                }
                userPrompt.append("【近期对话】\n").append(formatTranscript(recentMessages));

                ChatResponse response = model.chat(List.of(SystemMessage.from(sysPrompt), UserMessage.from(userPrompt.toString())));
                if (response != null && response.aiMessage() != null && StringUtils.isNotBlank(response.aiMessage().text())) {
                    suggestions = parseModelSuggestions(response.aiMessage().text(), refSources);
                    if (!suggestions.isEmpty()) {
                        usedFastModel = true;
                    }
                }
            } catch (Exception e) {
                log.debug("Fast model copilot suggestion generation failed, using deterministic fallback: {}", e.getMessage());
            }
        }

        if (suggestions.isEmpty()) {
            suggestions = buildDeterministicSuggestions(session, query, refSources);
        }

        return CsCopilotSuggestionResp.builder()
                .sessionUuid(session.getUuid())
                .triggerMessageUuid(triggerMessageUuid)
                .summary(StringUtils.defaultString(session.getAiSummary()))
                .suggestions(suggestions)
                .usedFastModel(usedFastModel)
                .generatedAt(LocalDateTime.now())
                .build();
    }

    private List<CsCopilotSuggestionResp.SuggestionItem> parseModelSuggestions(String raw, List<Map<String, Object>> refSources) {
        List<CsCopilotSuggestionResp.SuggestionItem> result = new ArrayList<>();
        try {
            String trimmed = raw.trim();
            int start = trimmed.indexOf('[');
            int end = trimmed.lastIndexOf(']');
            if (start >= 0 && end > start) {
                trimmed = trimmed.substring(start, end + 1);
            }
            JsonNode arr = JsonUtil.toJsonNode(trimmed);
            if (arr != null && arr.isArray()) {
                for (JsonNode item : arr) {
                    String reply = item.path("reply").asText("").trim();
                    if (StringUtils.isBlank(reply)) {
                        continue;
                    }
                    String tag = StringUtils.defaultIfBlank(item.path("tag").asText(""), "推荐回复");
                    double conf = item.path("confidence").asDouble(0.85);
                    result.add(CsCopilotSuggestionResp.SuggestionItem.builder()
                            .reply(reply)
                            .tag(tag)
                            .confidence(Math.max(0.1, Math.min(1.0, conf)))
                            .refSources(refSources)
                            .build());
                    if (result.size() >= 3) {
                        break;
                    }
                }
            }
        } catch (Exception e) {
            log.debug("Failed to parse copilot suggestion JSON: {}", e.getMessage());
        }
        return result;
    }

    private List<CsCopilotSuggestionResp.SuggestionItem> buildDeterministicSuggestions(
            CsSession session, String query, List<Map<String, Object>> refSources) {
        List<CsCopilotSuggestionResp.SuggestionItem> list = new ArrayList<>();
        String q = StringUtils.defaultString(query);
        String orderHint = StringUtils.isNotBlank(session.getContextOrderNo())
                ? "关于您的订单 " + session.getContextOrderNo() + "，"
                : "";

        if (!refSources.isEmpty()) {
            Object snippetObj = refSources.get(0).get("snippet");
            String snippet = snippetObj != null ? snippetObj.toString() : "";
            if (StringUtils.isNotBlank(snippet)) {
                list.add(CsCopilotSuggestionResp.SuggestionItem.builder()
                        .tag("政策依据")
                        .reply("您好，根据商城服务政策：" + snippet + " 如需我帮您进一步登记处理，请随时告知。")
                        .confidence(0.90)
                        .refSources(refSources)
                        .build());
            }
        }

        if (StringUtils.containsAny(q, "退货", "退款", "破损", "坏", "理赔", "投诉", "差评")) {
            list.add(CsCopilotSuggestionResp.SuggestionItem.builder()
                    .tag("安抚与售后")
                    .reply("非常抱歉给您带来不便！" + orderHint + "我已为您优先加急核实售后情况，请确认是否方便补充清晰实拍照片，我将为您加速跟进退款/补发方案。")
                    .confidence(0.88)
                    .refSources(refSources)
                    .build());
            list.add(CsCopilotSuggestionResp.SuggestionItem.builder()
                    .tag("工单跟进")
                    .reply("您好，" + orderHint + "我可以立即为您建立专属售后跟进工单，专员会在 2 小时内反馈核实进展并同步推送给您，请问是否需要为您登记？")
                    .confidence(0.84)
                    .refSources(List.of())
                    .build());
        } else if (StringUtils.containsAny(q, "物流", "快递", "发货", "滞留", "催")) {
            list.add(CsCopilotSuggestionResp.SuggestionItem.builder()
                    .tag("物流催件")
                    .reply("您好，" + orderHint + "我已关注到您的物流进度，马上帮您联系合作快递网点核实并催促派送，有最新动态会第一时间通知您。")
                    .confidence(0.88)
                    .refSources(refSources)
                    .build());
            list.add(CsCopilotSuggestionResp.SuggestionItem.builder()
                    .tag("异常处理")
                    .reply("如果包裹超过 48 小时未更新轨迹，我们可以为您发起丢件核实或优先安排补发/退款，请您放心。")
                    .confidence(0.82)
                    .refSources(List.of())
                    .build());
        } else {
            list.add(CsCopilotSuggestionResp.SuggestionItem.builder()
                    .tag("礼貌承接")
                    .reply("您好，我是专属人工客服，已了解您之前咨询的内容。" + orderHint + "请问目前还有哪些细节需要我为您进一步确认或协助办理？")
                    .confidence(0.86)
                    .refSources(refSources)
                    .build());
            list.add(CsCopilotSuggestionResp.SuggestionItem.builder()
                    .tag("高效核查")
                    .reply("收到您的反馈，我正在为您核查订单与商品详情，请稍等片刻，马上为您给出明确答复。")
                    .confidence(0.80)
                    .refSources(List.of())
                    .build());
        }

        return list.size() > 3 ? list.subList(0, 3) : list;
    }

    private String buildDeterministicSummary(CsSession session, CsCustomer customer, List<CsMessage> messages) {
        String buyerDesc = customer != null
                ? String.format("%s（%s%s）",
                StringUtils.defaultIfBlank(customer.getNickname(), "匿名访客"),
                StringUtils.defaultIfBlank(customer.getVipLevel(), "NORMAL"),
                StringUtils.isNotBlank(customer.getExternalBuyerId()) ? " / " + customer.getExternalBuyerId() : "")
                : "访客";
        String lastCustomerMsg = StringUtils.defaultIfBlank(findLastCustomerMessage(messages), "暂未发言");
        String orderPart = StringUtils.isNotBlank(session.getContextOrderNo()) ? "订单 " + session.getContextOrderNo() : "暂无绑定订单";
        String productPart = StringUtils.isNotBlank(session.getContextProductUuid()) ? "商品 " + session.getContextProductUuid() : "无特定商品";
        String reason = StringUtils.defaultIfBlank(session.getHandoffReason(), "买家请求人工协助");
        String intent = StringUtils.defaultIfBlank(session.getIntentCategory(), "综合咨询");

        return String.format(
                "1. 核心诉求：%s（最近提问：%s）\n"
                        + "2. 买家信息与原因：%s，转人工原因：%s\n"
                        + "3. 关联上下文：%s | %s\n"
                        + "4. 建议跟进：请核实右栏订单/画像信息，可直接使用 Copilot 候选回复或一键建工单跟进。",
                intent,
                StringUtils.abbreviate(lastCustomerMsg, 60),
                buyerDesc,
                reason,
                orderPart,
                productPart
        );
    }

    private String buildContextBlock(CsSession session, CsCustomer customer, String transcript) {
        StringBuilder sb = new StringBuilder();
        if (customer != null) {
            sb.append("买家：").append(customer.getNickname())
                    .append(" | 等级：").append(customer.getVipLevel())
                    .append(" | 外部ID：").append(StringUtils.defaultIfBlank(customer.getExternalBuyerId(), "未绑定"))
                    .append("\n");
        }
        sb.append("意图：").append(StringUtils.defaultIfBlank(session.getIntentCategory(), "未知"))
                .append(" | 技能组：").append(StringUtils.defaultIfBlank(session.getSkillGroup(), "GENERAL"))
                .append(" | 转人工原因：").append(StringUtils.defaultIfBlank(session.getHandoffReason(), "主动申请"))
                .append("\n");
        if (StringUtils.isNotBlank(session.getContextOrderNo())) {
            sb.append("关联订单：").append(session.getContextOrderNo()).append("\n");
        }
        if (StringUtils.isNotBlank(session.getContextProductUuid())) {
            sb.append("关联商品UUID：").append(session.getContextProductUuid()).append("\n");
        }
        sb.append("\n【对话记录】\n").append(transcript);
        return sb.toString();
    }

    private List<CsMessage> loadRecentMessages(Long sessionId, int limit) {
        if (sessionId == null || csMessageMapper == null) {
            return List.of();
        }
        List<CsMessage> desc = csMessageMapper.selectList(new LambdaQueryWrapper<CsMessage>()
                .eq(CsMessage::getSessionId, sessionId)
                .eq(CsMessage::getIsDeleted, false)
                .orderByDesc(CsMessage::getId)
                .last("limit " + limit));
        if (desc == null || desc.isEmpty()) {
            return List.of();
        }
        List<CsMessage> asc = new ArrayList<>(desc);
        Collections.reverse(asc);
        return asc;
    }

    private String formatTranscript(List<CsMessage> messages) {
        if (messages == null || messages.isEmpty()) {
            return "（暂无历史消息）";
        }
        StringBuilder sb = new StringBuilder();
        for (CsMessage m : messages) {
            if (StringUtils.isBlank(m.getContent())) {
                continue;
            }
            sb.append("[").append(m.getSenderType()).append("] ")
                    .append(StringUtils.abbreviate(m.getContent().trim(), 180))
                    .append("\n");
        }
        return sb.toString();
    }

    private String findLastCustomerMessage(List<CsMessage> messages) {
        if (messages == null) {
            return "";
        }
        for (int i = messages.size() - 1; i >= 0; i--) {
            CsMessage m = messages.get(i);
            if (CsSenderTypeEnum.CUSTOMER.getValue().equals(m.getSenderType()) && StringUtils.isNotBlank(m.getContent())) {
                return m.getContent().trim();
            }
        }
        return "";
    }

    private CsBot resolveBot(CsSession session) {
        if (csBotService == null) {
            return null;
        }
        if (session != null && StringUtils.isNotBlank(session.getBotUuid())) {
            CsBot b = csBotService.findByUuid(session.getBotUuid());
            if (b != null) {
                return b;
            }
        }
        try {
            return csBotService.getDefaultEnabledBot();
        } catch (Exception e) {
            return null;
        }
    }

    private List<String> extractKbUuids(CsBot bot) {
        List<String> list = new ArrayList<>();
        if (bot == null || bot.getKbUuids() == null || !bot.getKbUuids().isArray()) {
            return list;
        }
        for (JsonNode n : bot.getKbUuids()) {
            if (n != null && !n.isNull() && StringUtils.isNotBlank(n.asText())) {
                list.add(n.asText().trim());
            }
        }
        return list;
    }
}
