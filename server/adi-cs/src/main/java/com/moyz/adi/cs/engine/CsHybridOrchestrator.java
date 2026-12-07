package com.moyz.adi.cs.engine;

import com.moyz.adi.common.memory.shortterm.RedisChatMemoryStore;
import com.moyz.adi.common.util.JsonUtil;
import com.moyz.adi.common.util.UuidUtil;
import com.moyz.adi.cs.auth.CsVisitorContext;
import com.moyz.adi.cs.auth.CsVisitorPrincipal;
import com.moyz.adi.cs.card.CsCardPayloadBuilder;
import com.moyz.adi.cs.dto.CsChatTurnResp;
import com.moyz.adi.cs.dto.CsMessageResp;
import com.moyz.adi.cs.dto.CsMessageSendReq;
import com.moyz.adi.cs.engine.faq.CsFaqFastScreenService;
import com.moyz.adi.cs.engine.faq.FaqMatchResult;
import com.moyz.adi.cs.engine.guardrail.CsGuardrailService;
import com.moyz.adi.cs.engine.guardrail.GuardrailResult;
import com.moyz.adi.cs.engine.pipeline.AfterSalePipeline;
import com.moyz.adi.cs.engine.pipeline.InSalePipeline;
import com.moyz.adi.cs.engine.pipeline.PipelineResult;
import com.moyz.adi.cs.engine.pipeline.PolicyFaqPipeline;
import com.moyz.adi.cs.engine.pipeline.PreSalePipeline;
import com.moyz.adi.cs.engine.postcheck.CsPostCheckService;
import com.moyz.adi.cs.engine.postcheck.PostCheckResult;
import com.moyz.adi.cs.engine.router.CsIntentEnum;
import com.moyz.adi.cs.engine.router.CsIntentRouterService;
import com.moyz.adi.cs.engine.router.IntentRouteResult;
import com.moyz.adi.cs.entity.CsBot;
import com.moyz.adi.cs.entity.CsMessage;
import com.moyz.adi.cs.entity.CsSession;
import com.moyz.adi.cs.enums.CsMessageFeedbackEnum;
import com.moyz.adi.cs.enums.CsMessageTypeEnum;
import com.moyz.adi.cs.enums.CsSenderTypeEnum;
import com.moyz.adi.cs.enums.CsSessionStatusEnum;
import com.moyz.adi.cs.enums.CsSkillGroupEnum;
import com.moyz.adi.cs.mapper.CsMessageMapper;
import com.moyz.adi.cs.mapper.CsSessionMapper;
import com.moyz.adi.cs.memory.CsLongTermMemoryService;
import com.moyz.adi.cs.service.CsBotService;
import com.moyz.adi.cs.service.CsCopilotService;
import com.moyz.adi.cs.service.CsHandoffQueueService;
import com.moyz.adi.cs.service.CsMessageService;
import com.moyz.adi.cs.service.CsSessionService;
import com.moyz.adi.cs.tool.CsToolCallRecord;
import com.moyz.adi.cs.ws.CsWsEventType;
import com.moyz.adi.cs.ws.CsWsFrame;
import com.moyz.adi.cs.ws.CsWsRedisBroadcaster;
import dev.langchain4j.data.message.AiMessage;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 电商智能客服 4 层混合编排引擎（Hybrid Orchestrator）：
 * <ol>
 *   <li><strong>L1 前置护栏与信号探测</strong>：敏感词拦截、愤怒/投诉情绪识别、显式转人工识别、订单号/商品码抽取；</li>
 *   <li><strong>L2 高置信 FAQ 快筛</strong>：复用 {@code DocumentSegmentQuestion}，高阈值（&gt;=0.88）直出标准政策答复；</li>
 *   <li><strong>L3 轻量意图路由</strong>：优先使用 {@code cs_bot.fast_model_id} 分流四大电商专业子链路（售前导购 / 售中查单物流 / 售后维权 SOP / 规则政策 Hybrid RAG）；</li>
 *   <li><strong>L4 置信度与安全后置校验</strong>：违禁承诺过滤、低置信度、连续点踩或高风险规则时返回引导转人工信号。</li>
 * </ol>
 */
@Slf4j
@Service
public class CsHybridOrchestrator {

    @Resource
    private CsSessionService csSessionService;

    @Resource
    private CsBotService csBotService;

    @Resource
    private CsMessageService csMessageService;

    @Resource
    private CsMessageMapper csMessageMapper;

    @Resource
    private CsSessionMapper csSessionMapper;

    @Resource
    private RedisChatMemoryStore redisChatMemoryStore;

    @Resource
    private CsGuardrailService guardrailService;

    @Resource
    private CsFaqFastScreenService faqFastScreenService;

    @Resource
    private CsIntentRouterService intentRouterService;

    @Resource
    private PreSalePipeline preSalePipeline;

    @Resource
    private InSalePipeline inSalePipeline;

    @Resource
    private AfterSalePipeline afterSalePipeline;

    @Resource
    private PolicyFaqPipeline policyFaqPipeline;

    @Resource
    private CsPostCheckService postCheckService;

    @Resource
    private CsLongTermMemoryService csLongTermMemoryService;

    @Resource
    private CsModelResolver csModelResolver;

    @Resource
    private CsHandoffQueueService csHandoffQueueService;

    @Resource
    private CsCopilotService csCopilotService;

    @Resource
    private CsWsRedisBroadcaster wsBroadcaster;

    /**
     * 买家发送消息并执行完整 4 层 AI 客服编排。
     */
    public CsChatTurnResp handleCustomerTurn(String sessionUuid, CsMessageSendReq req) {
        long startMs = System.currentTimeMillis();
        CsVisitorPrincipal visitor = CsVisitorContext.requireCurrentVisitor();
        CsSession session = csSessionService.requireOwnedSession(sessionUuid);

        // 1. Persist customer message (also checks CLOSED state and appends to Redis short-term memory)
        CsMessageResp customerMsgResp = csMessageService.sendCustomerMessage(sessionUuid, req);

        // If session is not AI_SERVING (e.g., QUEUING / AGENT_SERVING) or triggerAi=false, stop after persisting
        if (!CsSessionStatusEnum.AI_SERVING.getValue().equals(session.getStatus())
                || Boolean.FALSE.equals(req.getTriggerAi())) {
            if (CsSessionStatusEnum.AGENT_SERVING.getValue().equals(session.getStatus())) {
                if (wsBroadcaster != null && StringUtils.isNotBlank(session.getAssignedAgentUuid())) {
                    wsBroadcaster.sendToAgent(session.getAssignedAgentUuid(),
                            CsWsFrame.of(CsWsEventType.MSG_NEW, session.getUuid(), Map.of("message", customerMsgResp)));
                }
                if (csCopilotService != null && StringUtils.isNotBlank(session.getAssignedAgentUuid())) {
                    csCopilotService.pushRealtimeSuggestionsAsync(
                            session.getUuid(), session.getAssignedAgentUuid(), req.getContent(), customerMsgResp.getUuid());
                }
            } else if (CsSessionStatusEnum.QUEUING.getValue().equals(session.getStatus()) && csHandoffQueueService != null) {
                try {
                    var qStatus = csHandoffQueueService.getQueueStatus(session);
                    if (wsBroadcaster != null) {
                        wsBroadcaster.sendToCustomer(session.getCustomerUuid(),
                                CsWsFrame.of(CsWsEventType.QUEUE_POSITION, session.getUuid(), qStatus));
                    }
                } catch (Exception e) {
                    log.debug("Skipped queue position refresh: {}", e.getMessage());
                }
            }
            return CsChatTurnResp.builder()
                    .customerMessage(customerMsgResp)
                    .replyMessages(List.of())
                    .sessionUuid(session.getUuid())
                    .sessionStatus(session.getStatus())
                    .intentCategory(session.getIntentCategory())
                    .elapsedMs(System.currentTimeMillis() - startMs)
                    .build();
        }

        CsBot bot = csBotService.findByUuid(session.getBotUuid());
        if (bot == null) {
            bot = csBotService.getDefaultEnabledBot();
        }

        List<String> imageUrls = extractImageUrls(req);
        String effectiveProductUuid = StringUtils.defaultIfBlank(req.getContextProductUuid(), session.getContextProductUuid());
        String effectiveOrderNo = StringUtils.defaultIfBlank(req.getContextOrderNo(), session.getContextOrderNo());

        CsSessionContext ctx = CsSessionContext.builder()
                .session(session)
                .bot(bot)
                .visitor(visitor)
                .userMessage(req.getContent().trim())
                .imageUrls(imageUrls)
                .contextProductUuid(effectiveProductUuid)
                .contextOrderNo(effectiveOrderNo)
                .customerMessageUuid(customerMsgResp.getUuid())
                .build();

        return orchestrateTurn(ctx, customerMsgResp, startMs);
    }

    /**
     * 核心编排执行逻辑（独立抽取，便于单测/集成测试直接驱动 4 层编排全流程）。
     */
    public CsChatTurnResp orchestrateTurn(CsSessionContext ctx, CsMessageResp customerMsgResp, long startMs) {
        CsSession session = ctx.getSession();
        CsBot bot = ctx.getBot();

        // ==================== L1: Guardrail & Signal Detection ====================
        GuardrailResult guardrail = guardrailService.inspect(ctx);
        if (StringUtils.isNotBlank(guardrail.getExtractedOrderNo())) {
            ctx.setContextOrderNo(guardrail.getExtractedOrderNo());
        }

        if (guardrail.isSensitiveBlocked()) {
            CsMessageResp blockMsg = persistAiOrSystemMessage(session, bot, CsSenderTypeEnum.AI,
                    CsMessageTypeEnum.TEXT, guardrail.getSensitiveReply(),
                    JsonUtil.createObjectNode(), List.of(), List.of(), false, 0.0);
            updateSessionAfterTurn(session, session.getStatus(), "GUARDRAIL_BLOCKED",
                    guardrail.getSentimentScore(), ctx.getContextProductUuid(), ctx.getContextOrderNo(),
                    null, null, startMs);
            return CsChatTurnResp.builder()
                    .customerMessage(customerMsgResp)
                    .replyMessages(List.of(blockMsg))
                    .sessionUuid(session.getUuid())
                    .sessionStatus(session.getStatus())
                    .intentCategory("GUARDRAIL_BLOCKED")
                    .confidenceScore(1.0)
                    .sentimentScore(guardrail.getSentimentScore())
                    .elapsedMs(System.currentTimeMillis() - startMs)
                    .build();
        }

        if (guardrail.isForceHandoff()) {
            String skillGroup = StringUtils.defaultIfBlank(guardrail.getRecommendedSkillGroup(), CsSkillGroupEnum.GENERAL.getValue());
            String handoffText = "COMPLAINT_ESCALATION".equals(guardrail.getHandoffReason())
                    || "NEGATIVE_SENTIMENT".equals(guardrail.getHandoffReason())
                    ? "非常抱歉给您带来了不好的购物体验，我已第一时间为您申请转接人工客服专员优先跟进处理，请您稍候。"
                    : "好的，已为您发起转接人工客服排队，稍后将由专属人工坐席为您服务。";

            ObjectNode eventPayload = CsCardPayloadBuilder.buildSystemEventCard(
                    "HANDOFF_TRIGGERED",
                    "已触发转人工排队",
                    guardrail.getHandoffReason(),
                    skillGroup,
                    true,
                    false,
                    null,
                    JsonUtil.createObjectNode()
            );
            CsMessageResp textMsg = persistAiOrSystemMessage(session, bot, CsSenderTypeEnum.AI,
                    CsMessageTypeEnum.TEXT, handoffText, JsonUtil.createObjectNode(),
                    List.of(), List.of(), false, 0.0);
            CsMessageResp eventMsg = persistAiOrSystemMessage(session, bot, CsSenderTypeEnum.SYSTEM,
                    CsMessageTypeEnum.SYSTEM_EVENT, "会话已转入人工排队队列（技能组：" + skillGroup + "）",
                    eventPayload, List.of(), List.of(), false, 0.0);

            updateSessionAfterTurn(session, CsSessionStatusEnum.QUEUING.getValue(), "HANDOFF",
                    guardrail.getSentimentScore(), ctx.getContextProductUuid(), ctx.getContextOrderNo(),
                    guardrail.getHandoffReason(), skillGroup, startMs);
            appendAiMemorySafely(session.getUuid(), handoffText);

            String finalStatus = CsSessionStatusEnum.QUEUING.getValue();
            if (csHandoffQueueService != null) {
                try {
                    var queueResp = csHandoffQueueService.requestHandoff(session, skillGroup, guardrail.getHandoffReason());
                    if (queueResp != null && StringUtils.isNotBlank(queueResp.getStatus())) {
                        finalStatus = queueResp.getStatus();
                    }
                } catch (Exception e) {
                    log.warn("Handoff queue routing hook failed for session {}: {}", session.getUuid(), e.getMessage());
                }
            }

            return CsChatTurnResp.builder()
                    .customerMessage(customerMsgResp)
                    .replyMessages(List.of(textMsg, eventMsg))
                    .sessionUuid(session.getUuid())
                    .sessionStatus(finalStatus)
                    .intentCategory("HANDOFF")
                    .handoffSuggested(true)
                    .handoffReason(guardrail.getHandoffReason())
                    .skillGroup(skillGroup)
                    .confidenceScore(1.0)
                    .sentimentScore(guardrail.getSentimentScore())
                    .elapsedMs(System.currentTimeMillis() - startMs)
                    .build();
        }

        List<String> botKbUuids = parseBotKbUuids(bot);

        // ==================== L2: High-Confidence FAQ Fast Screen ====================
        if (!guardrail.isHasDamageOrActionSignal() && !botKbUuids.isEmpty()) {
            FaqMatchResult faqHit = faqFastScreenService.tryFastScreen(ctx, botKbUuids);
            if (faqHit.isHit()) {
                ObjectNode faqPayload = JsonUtil.createObjectNode();
                faqPayload.put("faqFastHit", true);
                faqPayload.put("matchedQuestion", StringUtils.defaultString(faqHit.getMatchedQuestion()));
                faqPayload.put("matchSource", StringUtils.defaultString(faqHit.getMatchSource()));
                ArrayNode followUps = JsonUtil.createArrayNode();
                if (faqHit.getFollowUpQuestions() != null) {
                    faqHit.getFollowUpQuestions().forEach(followUps::add);
                }
                faqPayload.set("followUpQuestions", followUps);

                Map<String, Object> ref = new LinkedHashMap<>();
                ref.put("kbUuid", StringUtils.defaultString(faqHit.getKbUuid()));
                ref.put("docUuid", StringUtils.defaultString(faqHit.getDocUuid()));
                ref.put("segmentUuid", StringUtils.defaultString(faqHit.getSegmentUuid()));
                ref.put("matchedQuestion", StringUtils.defaultString(faqHit.getMatchedQuestion()));
                ref.put("source", StringUtils.defaultString(faqHit.getMatchSource()));
                ref.put("score", faqHit.getScore());

                CsMessageResp faqMsg = persistAiOrSystemMessage(session, bot, CsSenderTypeEnum.AI,
                        CsMessageTypeEnum.TEXT, faqHit.getAnswerContent(), faqPayload,
                        List.of(ref), List.of(), true, faqHit.getScore());

                updateSessionAfterTurn(session, session.getStatus(), CsIntentEnum.POLICY_FAQ.getValue(),
                        guardrail.getSentimentScore(), ctx.getContextProductUuid(), ctx.getContextOrderNo(),
                        null, null, startMs);
                appendAiMemorySafely(session.getUuid(), faqHit.getAnswerContent());

                return CsChatTurnResp.builder()
                        .customerMessage(customerMsgResp)
                        .replyMessages(List.of(faqMsg))
                        .sessionUuid(session.getUuid())
                        .sessionStatus(session.getStatus())
                        .intentCategory(CsIntentEnum.POLICY_FAQ.getValue())
                        .faqFastHit(true)
                        .handoffSuggested(false)
                        .confidenceScore(faqHit.getScore())
                        .sentimentScore(guardrail.getSentimentScore())
                        .elapsedMs(System.currentTimeMillis() - startMs)
                        .build();
            }
        }

        // ==================== Load Long-Term Memory (Buyer Profile + Bot Instructions) ====================
        CsLongTermMemoryService.CsMemorySnapshot memorySnapshot = csLongTermMemoryService.loadMemorySnapshot(
                ctx.getCustomerId(), ctx.getBotId(), ctx.getUserMessage());

        // ==================== L3: Intent Router (prefers cs_bot.fast_model_id) ====================
        IntentRouteResult route = intentRouterService.route(ctx, guardrail);
        CsIntentEnum intent = route.getIntent() != null ? route.getIntent() : CsIntentEnum.POLICY_FAQ;

        List<CsToolCallRecord> toolAuditLog = new ArrayList<>();
        PipelineResult pipelineResult = switch (intent) {
            case PRE_SALE -> preSalePipeline.execute(ctx, guardrail, botKbUuids, memorySnapshot.getPromptBlock(), toolAuditLog);
            case IN_SALE -> inSalePipeline.execute(ctx, guardrail, memorySnapshot.getPromptBlock(), toolAuditLog);
            case AFTER_SALE -> afterSalePipeline.execute(ctx, guardrail, toolAuditLog);
            case POLICY_FAQ -> policyFaqPipeline.execute(ctx, botKbUuids, memorySnapshot.getPromptBlock());
            case CHITCHAT_OTHER -> buildChitchatResult(ctx, memorySnapshot.getPromptBlock());
        };

        if (StringUtils.isNotBlank(pipelineResult.getResolvedOrderNo())) {
            ctx.setContextOrderNo(pipelineResult.getResolvedOrderNo());
        }

        // ==================== L4: Post-Check (Confidence / Dislikes / High-Risk / Safety) ====================
        PostCheckResult postCheck = postCheckService.evaluate(
                ctx,
                pipelineResult.getReplyText(),
                pipelineResult.getConfidenceScore(),
                pipelineResult.isSuggestHandoff(),
                pipelineResult.isSuggestTicket(),
                pipelineResult.getHandoffReason()
        );

        String skillGroup = StringUtils.defaultIfBlank(
                pipelineResult.getSkillGroup(),
                StringUtils.defaultIfBlank(guardrail.getRecommendedSkillGroup(), CsSkillGroupEnum.GENERAL.getValue())
        );

        // Persist primary AI reply message
        ObjectNode replyMetaPayload = JsonUtil.createObjectNode();
        replyMetaPayload.put("intentCategory", intent.getValue());
        replyMetaPayload.put("routerUsedFastModel", route.isUsedFastModel());
        replyMetaPayload.put("confidenceScore", pipelineResult.getConfidenceScore());
        replyMetaPayload.put("handoffSuggested", postCheck.isHandoffSuggested());
        replyMetaPayload.put("suggestTicket", postCheck.isSuggestTicket());
        if (StringUtils.isNotBlank(postCheck.getHandoffReason())) {
            replyMetaPayload.put("handoffReason", postCheck.getHandoffReason());
        }

        List<CsMessageResp> replyMessages = new ArrayList<>();
        CsMessageResp textReplyMsg = persistAiOrSystemMessage(
                session, bot, CsSenderTypeEnum.AI, CsMessageTypeEnum.TEXT,
                postCheck.getSanitizedReply(), replyMetaPayload,
                pipelineResult.getRefSources(), toolAuditLog,
                pipelineResult.isHitKb(), pipelineResult.getKbTopScore()
        );
        replyMessages.add(textReplyMsg);

        // Persist structured rich media cards (CARD_PRODUCT / CARD_ORDER / CARD_LOGISTICS / CARD_ACTION_CONFIRM)
        for (PipelineResult.CardAttachment card : pipelineResult.getCards()) {
            String cardSummary = resolveCardFallbackContent(card);
            CsMessageResp cardMsg = persistAiOrSystemMessage(
                    session, bot, CsSenderTypeEnum.AI, card.getMsgType(),
                    cardSummary, card.getPayload(), List.of(), List.of(), false, 0.0
            );
            replyMessages.add(cardMsg);
        }

        // If L4 recommends human handoff / ticket, append structured SYSTEM_EVENT signal card
        if (postCheck.isHandoffSuggested()) {
            ObjectNode data = JsonUtil.createObjectNode();
            ArrayNode rulesArr = JsonUtil.createArrayNode();
            postCheck.getTriggeredRules().forEach(rulesArr::add);
            data.set("triggeredRules", rulesArr);
            data.put("confidenceScore", pipelineResult.getConfidenceScore());
            data.put("consecutiveDislikes", postCheck.getConsecutiveDislikes());
            if (postCheck.isSuggestTicket()) {
                String suggestedCategory = "LOGISTICS_EXCEPTION".equals(postCheck.getHandoffReason()) ? "LOGISTICS"
                        : (intent == CsIntentEnum.AFTER_SALE ? "REFUND" : "OTHER");
                String suggestedPriority = "HIGH_RISK_AFTER_SALE".equals(postCheck.getHandoffReason())
                        || "LOGISTICS_EXCEPTION".equals(postCheck.getHandoffReason()) ? "P1" : "P2";
                data.put("suggestedTicketCategory", suggestedCategory);
                data.put("suggestedTicketPriority", suggestedPriority);
                data.put("suggestedTicketTitle", StringUtils.isNotBlank(ctx.getContextOrderNo())
                        ? "订单 " + ctx.getContextOrderNo() + " 复杂售后/异常跟进"
                        : "AI 复杂问题专席跟进工单");
                data.put("orderNo", StringUtils.defaultString(ctx.getContextOrderNo()));
                data.put("suggestedTicketDescription", StringUtils.abbreviate(ctx.getUserMessage(), 300));
            }

            ObjectNode handoffCard = CsCardPayloadBuilder.buildSystemEventCard(
                    "HANDOFF_SUGGESTED",
                    postCheck.isSuggestTicket() ? "建议转人工客服或提交售后工单" : "建议转接人工客服为您进一步核实",
                    postCheck.getHandoffReason(),
                    skillGroup,
                    true,
                    postCheck.isSuggestTicket(),
                    null,
                    data
            );
            CsMessageResp signalMsg = persistAiOrSystemMessage(
                    session, bot, CsSenderTypeEnum.SYSTEM, CsMessageTypeEnum.SYSTEM_EVENT,
                    handoffCard.path("title").asText("建议转人工客服"),
                    handoffCard, List.of(), List.of(), false, 0.0
            );
            replyMessages.add(signalMsg);
        }

        // Update session snapshot, append short-term Redis memory, trigger async long-term buyer profile extraction
        updateSessionAfterTurn(
                session,
                session.getStatus(),
                intent.getValue(),
                guardrail.getSentimentScore(),
                ctx.getContextProductUuid(),
                ctx.getContextOrderNo(),
                postCheck.isHandoffSuggested() ? postCheck.getHandoffReason() : null,
                skillGroup,
                startMs
        );
        appendAiMemorySafely(session.getUuid(), postCheck.getSanitizedReply());
        csModelResolver.resolveFastModel(bot).ifPresent(fastModel ->
                csLongTermMemoryService.extractBuyerMemoryAsync(ctx, postCheck.getSanitizedReply(), fastModel));

        return CsChatTurnResp.builder()
                .customerMessage(customerMsgResp)
                .replyMessages(replyMessages)
                .sessionUuid(session.getUuid())
                .sessionStatus(session.getStatus())
                .intentCategory(intent.getValue())
                .faqFastHit(false)
                .handoffSuggested(postCheck.isHandoffSuggested())
                .suggestTicket(postCheck.isSuggestTicket())
                .handoffReason(postCheck.getHandoffReason())
                .skillGroup(skillGroup)
                .confidenceScore(pipelineResult.getConfidenceScore())
                .sentimentScore(guardrail.getSentimentScore())
                .elapsedMs(System.currentTimeMillis() - startMs)
                .build();
    }

    private PipelineResult buildChitchatResult(CsSessionContext ctx, String memoryPromptBlock) {
        String fallback = "您好！我是智能电商客服「" + (ctx.getBot() != null ? ctx.getBot().getName() : "小智")
                + "」，我可以帮您推荐商品、查询订单与物流轨迹、办理退换货售后或解答商城服务政策，请问有什么可以帮您？";
        String reply = csModelResolver.generateGroundedReply(
                ctx.getBot(), memoryPromptBlock, ctx.getUserMessage(),
                "买家正在寒暄打招呼或致谢，请友好简短回应并引导其说明购物/订单/售后需求。", 0.5, fallback);
        return PipelineResult.builder()
                .replyText(reply)
                .confidenceScore(0.90)
                .skillGroup(CsSkillGroupEnum.GENERAL.getValue())
                .build();
    }

    private CsMessageResp persistAiOrSystemMessage(CsSession session,
                                                   CsBot bot,
                                                   CsSenderTypeEnum senderType,
                                                   CsMessageTypeEnum msgType,
                                                   String content,
                                                   ObjectNode payload,
                                                   List<Map<String, Object>> refSources,
                                                   List<CsToolCallRecord> toolCalls,
                                                   boolean isHitKb,
                                                   double kbTopScore) {
        CsMessage msg = new CsMessage();
        msg.setUuid(UuidUtil.createShort());
        msg.setSessionId(session.getId());
        msg.setSessionUuid(session.getUuid());
        msg.setSenderType(senderType.getValue());
        msg.setSenderId(0L);
        msg.setSenderUuid(senderType == CsSenderTypeEnum.AI && bot != null ? bot.getUuid() : "");
        msg.setMsgType(msgType.getValue());
        msg.setContent(StringUtils.defaultString(content));
        msg.setPayload(payload != null ? payload : JsonUtil.createObjectNode());
        msg.setRefSources(toArrayNode(refSources));
        msg.setToolCalls(toArrayNode(toolCalls));
        msg.setFeedback(CsMessageFeedbackEnum.NONE.getValue());
        msg.setIsHitKb(isHitKb);
        msg.setKbTopScore(BigDecimal.valueOf(Math.max(0.0, Math.min(1.0, kbTopScore))).setScale(4, RoundingMode.HALF_UP));
        csMessageMapper.insert(msg);
        return csMessageService.toResp(msg);
    }

    private void updateSessionAfterTurn(CsSession session,
                                        String newStatus,
                                        String intentCategory,
                                        double sentimentScore,
                                        String contextProductUuid,
                                        String contextOrderNo,
                                        String handoffReason,
                                        String skillGroup,
                                        long startMs) {
        if (session == null || session.getId() == null) {
            return;
        }
        CsSession patch = new CsSession();
        patch.setId(session.getId());
        patch.setLastMessageTime(LocalDateTime.now());
        if (StringUtils.isNotBlank(newStatus)) {
            patch.setStatus(newStatus);
            session.setStatus(newStatus);
        }
        if (StringUtils.isNotBlank(intentCategory)) {
            patch.setIntentCategory(intentCategory);
            session.setIntentCategory(intentCategory);
        }
        patch.setSentimentScore(BigDecimal.valueOf(sentimentScore).setScale(2, RoundingMode.HALF_UP));
        if (StringUtils.isNotBlank(contextProductUuid)) {
            patch.setContextProductUuid(contextProductUuid);
            session.setContextProductUuid(contextProductUuid);
        }
        if (StringUtils.isNotBlank(contextOrderNo)) {
            patch.setContextOrderNo(contextOrderNo);
            session.setContextOrderNo(contextOrderNo);
        }
        if (StringUtils.isNotBlank(handoffReason)) {
            patch.setHandoffReason(handoffReason);
            session.setHandoffReason(handoffReason);
        }
        if (StringUtils.isNotBlank(skillGroup)) {
            patch.setSkillGroup(skillGroup);
            session.setSkillGroup(skillGroup);
        }
        if (session.getFirstResponseMs() == null || session.getFirstResponseMs() <= 0) {
            int frt = (int) Math.max(1L, System.currentTimeMillis() - startMs);
            patch.setFirstResponseMs(frt);
            session.setFirstResponseMs(frt);
        }
        csSessionMapper.updateById(patch);
    }

    private void appendAiMemorySafely(String sessionUuid, String replyText) {
        if (redisChatMemoryStore == null || StringUtils.isBlank(sessionUuid) || StringUtils.isBlank(replyText)) {
            return;
        }
        try {
            redisChatMemoryStore.appendMessage(sessionUuid, AiMessage.from(replyText));
        } catch (Exception e) {
            log.warn("Failed to append AI reply to RedisChatMemoryStore, sessionUuid={}: {}", sessionUuid, e.getMessage());
        }
    }

    private List<String> parseBotKbUuids(CsBot bot) {
        List<String> list = new ArrayList<>();
        if (bot == null || bot.getKbUuids() == null || !bot.getKbUuids().isArray()) {
            return list;
        }
        for (JsonNode item : bot.getKbUuids()) {
            if (item != null && !item.isNull() && StringUtils.isNotBlank(item.asText())) {
                list.add(item.asText().trim());
            }
        }
        return list;
    }

    private List<String> extractImageUrls(CsMessageSendReq req) {
        Set<String> urls = new LinkedHashSet<>();
        if (req == null) {
            return List.of();
        }
        if (req.getImages() != null) {
            for (String img : req.getImages()) {
                if (StringUtils.isNotBlank(img)) {
                    urls.add(img.trim());
                }
            }
        }
        if (req.getPayload() != null) {
            JsonNode single = req.getPayload().get("imageUrl");
            if (single != null && !single.isNull() && StringUtils.isNotBlank(single.asText())) {
                urls.add(single.asText().trim());
            }
            JsonNode arr = req.getPayload().get("images");
            if (arr != null && arr.isArray()) {
                for (JsonNode item : arr) {
                    if (item != null && !item.isNull() && StringUtils.isNotBlank(item.asText())) {
                        urls.add(item.asText().trim());
                    }
                }
            }
        }
        return new ArrayList<>(urls);
    }

    private String resolveCardFallbackContent(PipelineResult.CardAttachment card) {
        if (card == null || card.getPayload() == null) {
            return "";
        }
        String title = card.getPayload().path("title").asText("");
        String summary = card.getPayload().path("summary").asText("");
        if (StringUtils.isNotBlank(summary)) {
            return summary;
        }
        if (StringUtils.isNotBlank(title)) {
            return title;
        }
        return card.getMsgType().getValue();
    }

    private JsonNode toArrayNode(List<?> list) {
        if (list == null || list.isEmpty()) {
            return JsonUtil.createArrayNode();
        }
        JsonNode node = JsonUtil.toJsonNode(JsonUtil.toJson(list));
        return node != null && node.isArray() ? node : JsonUtil.createArrayNode();
    }
}
