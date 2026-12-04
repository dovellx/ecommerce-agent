package com.moyz.adi.cs.engine.sop;

import com.moyz.adi.common.entity.User;
import com.moyz.adi.common.entity.Workflow;
import com.moyz.adi.common.service.WorkflowService;
import com.moyz.adi.common.util.JsonUtil;
import com.moyz.adi.common.workflow.WorkflowStarter;
import com.moyz.adi.cs.action.CsPendingActionDraft;
import com.moyz.adi.cs.card.CsCardPayloadBuilder;
import com.moyz.adi.cs.engine.CsSessionContext;
import com.moyz.adi.cs.engine.guardrail.GuardrailResult;
import com.moyz.adi.cs.enums.CsMessageTypeEnum;
import com.moyz.adi.cs.tool.CsEcommerceToolExecutor;
import com.moyz.adi.cs.tool.CsToolCallRecord;
import com.moyz.adi.ecommerce.dto.AfterSaleEligibilityResult;
import com.moyz.adi.ecommerce.dto.EcOrderDto;
import com.moyz.adi.ecommerce.enums.EcAfterSaleTypeEnum;
import jakarta.annotation.Resource;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.bsc.langgraph4j.CompiledGraph;
import org.bsc.langgraph4j.StateGraph;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.moyz.adi.cs.engine.sop.AfterSaleSopState.*;
import static org.bsc.langgraph4j.StateGraph.END;
import static org.bsc.langgraph4j.StateGraph.START;
import static org.bsc.langgraph4j.action.AsyncEdgeAction.edge_async;
import static org.bsc.langgraph4j.action.AsyncNodeAction.node_async;

/**
 * 售后标准 SOP 工作流引擎（基于 LangGraph4j {@link StateGraph}）：
 * <pre>
 * START -> extract_context
 *            |--(hasImages=true)--> vision_inspect --\
 *            |--(hasImages=false)--------------------> check_eligibility
 *                                                        |-- NEED_ORDER  --> prompt_order --> END
 *                                                        |-- INELIGIBLE  --> reject_ineligible --> render_wf_copy --> END
 *                                                        |-- HIGH_RISK   --> escalate_high_risk --> render_wf_copy --> END
 *                                                        |-- ELIGIBLE    --> prepare_draft --> render_wf_copy --> END
 * </pre>
 * 当 {@code cs_bot.after_sale_workflow_uuid} 关联了数据库中的可视化工作流定义时，
 * 终端节点 {@code render_wf_copy} 还会打通调用 {@link WorkflowStarter#blocking} 获取运营配置的话术模板，
 * 确保与 Phase 3 管理端工作流画布无缝衔接。
 */
@Slf4j
@Service
public class CsAfterSaleSopEngine {

    private static final Pattern AMOUNT_PATTERN = Pattern.compile("(?:退款|金额|退|赔|¥|￥)\\s*(\\d+(?:\\.\\d{1,2})?)");

    @Resource
    private CsEcommerceToolExecutor toolExecutor;

    @Resource
    private CsVisionDamageAnalyzer visionDamageAnalyzer;

    @Autowired(required = false)
    private WorkflowStarter workflowStarter;

    @Autowired(required = false)
    private WorkflowService workflowService;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SopCard {
        private CsMessageTypeEnum msgType;
        private ObjectNode payload;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SopExecutionResult {
        private String orderNo;
        private String eligibilityStatus;
        private String replyText;
        private double confidenceScore;
        private boolean requiresHumanReview;
        private boolean suggestHandoff;
        private boolean suggestTicket;
        private String handoffReason;
        private boolean langGraphExecuted;
        private boolean dbWorkflowInvoked;
        private VisionDamageResult visionResult;
        private CsPendingActionDraft pendingDraft;
        @Builder.Default
        private List<SopCard> cards = new ArrayList<>();
    }

    public SopExecutionResult execute(CsSessionContext ctx,
                                      GuardrailResult guardrail,
                                      List<CsToolCallRecord> auditLog) {
        AtomicReference<EcOrderDto> orderRef = new AtomicReference<>();
        AtomicReference<List<EcOrderDto>> recentOrdersRef = new AtomicReference<>(List.of());
        AtomicReference<AfterSaleEligibilityResult> eligibilityRef = new AtomicReference<>();
        AtomicReference<VisionDamageResult> visionRef = new AtomicReference<>();
        AtomicReference<CsPendingActionDraft> draftRef = new AtomicReference<>();
        List<SopCard> cards = new ArrayList<>();

        try {
            StateGraph<AfterSaleSopState> graph = new StateGraph<>(AfterSaleSopState::new);

            // Node 1: Extract orderNo, after-sale type, reason, and image evidence flag
            graph.addNode("extract_context", node_async(state -> {
                String msg = StringUtils.trimToEmpty(ctx.getUserMessage());
                String orderNo = resolveTargetOrderNo(ctx, guardrail, recentOrdersRef, auditLog);
                EcAfterSaleTypeEnum type = inferAfterSaleType(msg);
                String reason = inferReason(msg, type);
                boolean hasImages = ctx.getImageUrls() != null && !ctx.getImageUrls().isEmpty();

                Map<String, Object> updates = new HashMap<>();
                updates.put(KEY_ORDER_NO, StringUtils.defaultString(orderNo));
                updates.put(KEY_AFTER_SALE_TYPE, type.getValue());
                updates.put(KEY_REASON, reason);
                updates.put(KEY_HAS_IMAGES, hasImages);
                updates.put(KEY_VISION_SUMMARY, "");
                updates.put(KEY_RISK_SUMMARY, "");
                return updates;
            }));

            // Node 2: Optional multimodal Vision damage inspection
            graph.addNode("vision_inspect", node_async(state -> {
                VisionDamageResult vr = visionDamageAnalyzer.analyze(ctx.getUserMessage(), ctx.getImageUrls());
                visionRef.set(vr);
                Map<String, Object> updates = new HashMap<>();
                updates.put(KEY_VISION_SUMMARY, vr != null ? StringUtils.defaultString(vr.getSummary()) : "");
                updates.put(KEY_VISION_ISSUE_TYPE, vr != null ? StringUtils.defaultString(vr.getIssueType()) : "");
                updates.put(KEY_VISION_MODEL_USED, vr != null && vr.isVisionModelUsed());
                return updates;
            }));

            // Node 3: Check eligibility via server-side buyerId bound EcommerceQueryPort
            graph.addNode("check_eligibility", node_async(state -> {
                String orderNo = state.getString(KEY_ORDER_NO);
                if (StringUtils.isBlank(orderNo)) {
                    return Map.of(KEY_ELIGIBILITY_STATUS, "NEED_ORDER");
                }
                EcAfterSaleTypeEnum type = EcAfterSaleTypeEnum.fromValue(state.getString(KEY_AFTER_SALE_TYPE));
                BigDecimal requestedAmount = extractRequestedAmount(ctx.getUserMessage());
                try {
                    EcOrderDto order = toolExecutor.getBuyerOrderDetail(ctx, orderNo, auditLog);
                    orderRef.set(order);
                    AfterSaleEligibilityResult eligibility = toolExecutor.checkAfterSaleEligibility(
                            ctx, orderNo, type != null ? type : EcAfterSaleTypeEnum.RETURN_REFUND, requestedAmount, auditLog);
                    eligibilityRef.set(eligibility);

                    String status;
                    if (!eligibility.isEligible()) {
                        status = "INELIGIBLE";
                    } else if (eligibility.isRequiresHumanReview() || eligibility.isHighValueOrder() || !eligibility.isWithin7Days()) {
                        status = "HIGH_RISK";
                    } else {
                        status = "ELIGIBLE";
                    }
                    String riskSummary = eligibility.getReasons().isEmpty()
                            ? ""
                            : String.join("；", eligibility.getReasons());
                    return Map.of(
                            KEY_ELIGIBILITY_STATUS, status,
                            KEY_RISK_SUMMARY, riskSummary
                    );
                } catch (Exception e) {
                    return Map.of(
                            KEY_ELIGIBILITY_STATUS, "INELIGIBLE",
                            KEY_RISK_SUMMARY, StringUtils.defaultIfBlank(e.getMessage(), "未找到归属当前买家的有效订单")
                    );
                }
            }));

            // Node 4A: Ask buyer to select an order
            graph.addNode("prompt_order", node_async(state -> {
                List<EcOrderDto> recent = recentOrdersRef.get();
                if (!recent.isEmpty()) {
                    cards.add(new SopCard(CsMessageTypeEnum.CARD_ORDER,
                            CsCardPayloadBuilder.buildOrderCard("LIST", "请选择需要办理售后的订单", recent)));
                }
                String reply = recent.isEmpty()
                        ? "暂未查询到您的历史订单，请确认已绑定正确的买家身份或提供订单号（如 ORD...）以便为您核查售后资格。"
                        : "请告诉我您需要办理售后的订单号（例如点击下方订单卡片中的订单），我会立即为您核验售后资格并生成确认申请。";
                return Map.of(
                        KEY_REPLY_TEXT, reply,
                        KEY_REQUIRES_HUMAN_REVIEW, false,
                        KEY_SUGGEST_HANDOFF, false,
                        KEY_SUGGEST_TICKET, false
                );
            }));

            // Node 4B: Reject ineligible order
            graph.addNode("reject_ineligible", node_async(state -> {
                if (orderRef.get() != null) {
                    cards.add(new SopCard(CsMessageTypeEnum.CARD_ORDER,
                            CsCardPayloadBuilder.buildOrderCard("DETAIL", "关联订单信息", List.of(orderRef.get()))));
                }
                String orderNo = state.getString(KEY_ORDER_NO);
                String riskSummary = state.getString(KEY_RISK_SUMMARY);
                String reply = String.format("抱歉，订单 %s 暂不满足自助售后条件：%s。如仍有疑问，您可以转接人工客服进一步核实。",
                        orderNo, StringUtils.defaultIfBlank(riskSummary, "当前订单状态不支持售后"));
                return Map.of(
                        KEY_REPLY_TEXT, reply,
                        KEY_REQUIRES_HUMAN_REVIEW, false,
                        KEY_SUGGEST_HANDOFF, false,
                        KEY_SUGGEST_TICKET, false
                );
            }));

            // Node 4C: High-risk escalation (>500 CNY refund, >7 days dispute, non-7day return fresh/personal care)
            graph.addNode("escalate_high_risk", node_async(state -> {
                String orderNo = state.getString(KEY_ORDER_NO);
                EcAfterSaleTypeEnum type = EcAfterSaleTypeEnum.fromValue(state.getString(KEY_AFTER_SALE_TYPE));
                BigDecimal requestedAmount = extractRequestedAmount(ctx.getUserMessage());
                String visionSummary = state.getString(KEY_VISION_SUMMARY);

                CsPendingActionDraft draft = toolExecutor.prepareAfterSale(
                        ctx,
                        orderNo,
                        type != null ? type : EcAfterSaleTypeEnum.RETURN_REFUND,
                        state.getString(KEY_REASON),
                        requestedAmount,
                        ctx.getImageUrls(),
                        visionSummary,
                        auditLog
                );
                draftRef.set(draft);
                cards.add(new SopCard(CsMessageTypeEnum.CARD_ACTION_CONFIRM, CsCardPayloadBuilder.buildActionConfirmCard(draft)));

                String riskSummary = state.getString(KEY_RISK_SUMMARY);
                String visionNote = StringUtils.isNotBlank(visionSummary) ? "（多模态看图核验：" + visionSummary + "）" : "";
                String reply = String.format(
                        "订单 %s 触发高风险售后复核规则（%s），系统已自动标记需转人工专员/建立售后工单复核。%s"
                                + "我已为您预生成待审核售后确认草稿，请核对下方确认卡片后点击「确认提交人工审核」，或直接转接人工客服优先处理。",
                        orderNo,
                        StringUtils.defaultIfBlank(riskSummary, "触发大额或超期风控"),
                        visionNote
                );
                return Map.of(
                        KEY_ACTION_TOKEN, draft.getActionToken(),
                        KEY_REPLY_TEXT, reply,
                        KEY_REQUIRES_HUMAN_REVIEW, true,
                        KEY_SUGGEST_HANDOFF, true,
                        KEY_SUGGEST_TICKET, true
                );
            }));

            // Node 4D: Eligible self-service draft
            graph.addNode("prepare_draft", node_async(state -> {
                String orderNo = state.getString(KEY_ORDER_NO);
                EcAfterSaleTypeEnum type = EcAfterSaleTypeEnum.fromValue(state.getString(KEY_AFTER_SALE_TYPE));
                BigDecimal requestedAmount = extractRequestedAmount(ctx.getUserMessage());
                String visionSummary = state.getString(KEY_VISION_SUMMARY);

                CsPendingActionDraft draft = toolExecutor.prepareAfterSale(
                        ctx,
                        orderNo,
                        type != null ? type : EcAfterSaleTypeEnum.RETURN_REFUND,
                        state.getString(KEY_REASON),
                        requestedAmount,
                        ctx.getImageUrls(),
                        visionSummary,
                        auditLog
                );
                draftRef.set(draft);
                cards.add(new SopCard(CsMessageTypeEnum.CARD_ACTION_CONFIRM, CsCardPayloadBuilder.buildActionConfirmCard(draft)));

                String visionNote = StringUtils.isNotBlank(visionSummary) ? "（多模态看图核验：" + visionSummary + "）" : "";
                String reply = String.format(
                        "订单 %s 已通过售后资格校验%s。为保障您的资金与订单安全，写操作需经您本人二次确认，请核对下方确认卡片信息后点击「确认提交」。",
                        orderNo, visionNote
                );
                return Map.of(
                        KEY_ACTION_TOKEN, draft.getActionToken(),
                        KEY_REPLY_TEXT, reply,
                        KEY_REQUIRES_HUMAN_REVIEW, draft.isRequiresHumanReview(),
                        KEY_SUGGEST_HANDOFF, draft.isSuggestHandoff(),
                        KEY_SUGGEST_TICKET, draft.isSuggestTicket()
                );
            }));

            // Node 5: Optional DB LangGraph4j workflow template enrichment (links to cs_bot.after_sale_workflow_uuid)
            graph.addNode("render_wf_copy", node_async(state -> {
                String wfReply = tryInvokeConfiguredWorkflow(ctx, state);
                if (StringUtils.isNotBlank(wfReply)) {
                    return Map.of(KEY_REPLY_TEXT, wfReply, KEY_WORKFLOW_EXECUTED, true);
                }
                return Map.of(KEY_WORKFLOW_EXECUTED, false);
            }));

            // Graph Edges
            graph.addEdge(START, "extract_context");
            graph.addConditionalEdges(
                    "extract_context",
                    edge_async(state -> state.getBoolean(KEY_HAS_IMAGES) ? "vision" : "direct"),
                    Map.of("vision", "vision_inspect", "direct", "check_eligibility")
            );
            graph.addEdge("vision_inspect", "check_eligibility");
            graph.addConditionalEdges(
                    "check_eligibility",
                    edge_async(state -> {
                        String s = state.getString(KEY_ELIGIBILITY_STATUS);
                        return StringUtils.isBlank(s) ? "NEED_ORDER" : s;
                    }),
                    Map.of(
                            "NEED_ORDER", "prompt_order",
                            "INELIGIBLE", "reject_ineligible",
                            "HIGH_RISK", "escalate_high_risk",
                            "ELIGIBLE", "prepare_draft"
                    )
            );
            graph.addEdge("prompt_order", END);
            graph.addEdge("reject_ineligible", "render_wf_copy");
            graph.addEdge("escalate_high_risk", "render_wf_copy");
            graph.addEdge("prepare_draft", "render_wf_copy");
            graph.addEdge("render_wf_copy", END);

            CompiledGraph<AfterSaleSopState> compiled = graph.compile();
            Optional<AfterSaleSopState> finalStateOpt = compiled.invoke(Map.of());
            AfterSaleSopState finalState = finalStateOpt.orElseThrow();

            boolean highRisk = finalState.getBoolean(KEY_REQUIRES_HUMAN_REVIEW);
            return SopExecutionResult.builder()
                    .orderNo(finalState.getString(KEY_ORDER_NO))
                    .eligibilityStatus(finalState.getString(KEY_ELIGIBILITY_STATUS))
                    .replyText(finalState.getString(KEY_REPLY_TEXT))
                    .confidenceScore(0.92)
                    .requiresHumanReview(highRisk)
                    .suggestHandoff(finalState.getBoolean(KEY_SUGGEST_HANDOFF))
                    .suggestTicket(finalState.getBoolean(KEY_SUGGEST_TICKET))
                    .handoffReason(highRisk ? "HIGH_RISK_AFTER_SALE" : "")
                    .langGraphExecuted(true)
                    .dbWorkflowInvoked(finalState.getBoolean(KEY_WORKFLOW_EXECUTED))
                    .visionResult(visionRef.get())
                    .pendingDraft(draftRef.get())
                    .cards(cards)
                    .build();
        } catch (Exception e) {
            log.error("LangGraph4j After-Sale SOP execution error", e);
            return SopExecutionResult.builder()
                    .eligibilityStatus("ERROR")
                    .replyText("售后流程校验时遇到异常（" + e.getMessage() + "），建议转人工客服为您快速处理。")
                    .confidenceScore(0.40)
                    .requiresHumanReview(true)
                    .suggestHandoff(true)
                    .suggestTicket(true)
                    .handoffReason("AFTER_SALE_SOP_ERROR")
                    .langGraphExecuted(false)
                    .cards(cards)
                    .build();
        }
    }

    private String tryInvokeConfiguredWorkflow(CsSessionContext ctx, AfterSaleSopState state) {
        if (workflowStarter == null || workflowService == null || ctx.getBot() == null) {
            return null;
        }
        String wfUuid = StringUtils.trimToEmpty(ctx.getBot().getAfterSaleWorkflowUuid());
        if (StringUtils.isBlank(wfUuid)) {
            return null;
        }
        try {
            Workflow wf = workflowService.getByUuid(wfUuid);
            if (wf == null || !Boolean.TRUE.equals(wf.getIsEnable())) {
                return null;
            }
            User systemRunner = new User();
            systemRunner.setId(wf.getUserId() != null && wf.getUserId() > 0 ? wf.getUserId() : 1L);
            systemRunner.setUuid(StringUtils.defaultString(ctx.getBotUuid()));
            systemRunner.setName("cs_sop_engine");

            List<ObjectNode> inputs = List.of(
                    wfTextInput("order_no", state.getString(KEY_ORDER_NO)),
                    wfTextInput("eligibility_status", state.getString(KEY_ELIGIBILITY_STATUS)),
                    wfTextInput("risk_summary", state.getString(KEY_RISK_SUMMARY)),
                    wfTextInput("vision_summary", StringUtils.isNotBlank(state.getString(KEY_VISION_SUMMARY))
                            ? "（AI看图核验：" + state.getString(KEY_VISION_SUMMARY) + "）"
                            : "")
            );
            Map<String, Object> result = workflowStarter.blocking(systemRunner, wfUuid, inputs);
            if (result != null && "completed".equals(result.get("status")) && result.get("outputs") instanceof JsonNode outNode) {
                String outputText = outNode.path("output").path("value").asText("").trim();
                if (StringUtils.isNotBlank(outputText)) {
                    return outputText;
                }
            }
        } catch (Exception e) {
            log.debug("DB after-sale workflow {} skipped, using built-in LangGraph4j SOP copy: {}", wfUuid, e.getMessage());
        }
        return null;
    }

    private ObjectNode wfTextInput(String name, String value) {
        ObjectNode content = JsonUtil.createObjectNode();
        content.put("type", 1);
        content.put("title", name);
        content.put("value", StringUtils.defaultString(value));
        ObjectNode item = JsonUtil.createObjectNode();
        item.put("name", name);
        item.set("content", content);
        return item;
    }

    private String resolveTargetOrderNo(CsSessionContext ctx,
                                        GuardrailResult guardrail,
                                        AtomicReference<List<EcOrderDto>> recentOrdersRef,
                                        List<CsToolCallRecord> auditLog) {
        if (guardrail != null && StringUtils.isNotBlank(guardrail.getExtractedOrderNo())) {
            return guardrail.getExtractedOrderNo();
        }
        if (StringUtils.isNotBlank(ctx.getContextOrderNo())) {
            return ctx.getContextOrderNo().trim();
        }
        try {
            List<EcOrderDto> orders = toolExecutor.listBuyerOrders(ctx, null, 5, auditLog);
            recentOrdersRef.set(orders);
            // Only auto-pick when buyer has a single eligible delivered/shipped order
            List<EcOrderDto> candidateOrders = orders.stream()
                    .filter(o -> !"CANCELLED".equals(o.getStatus()) && !"PENDING_PAY".equals(o.getStatus()))
                    .toList();
            if (candidateOrders.size() == 1) {
                return candidateOrders.get(0).getOrderNo();
            }
        } catch (Exception e) {
            log.debug("Auto order lookup skipped during after-sale SOP: {}", e.getMessage());
        }
        return "";
    }

    static EcAfterSaleTypeEnum inferAfterSaleType(String msg) {
        if (StringUtils.isBlank(msg)) {
            return EcAfterSaleTypeEnum.RETURN_REFUND;
        }
        if (msg.contains("换货") || msg.contains("换一个") || msg.contains("换新") || msg.contains("补发")) {
            return EcAfterSaleTypeEnum.EXCHANGE;
        }
        if (msg.contains("仅退款") || msg.contains("坏果") || msg.contains("理赔") || msg.contains("补偿") || msg.contains("差价") || msg.contains("价保")) {
            return EcAfterSaleTypeEnum.REFUND_ONLY;
        }
        return EcAfterSaleTypeEnum.RETURN_REFUND;
    }

    private String inferReason(String msg, EcAfterSaleTypeEnum type) {
        if (StringUtils.isBlank(msg)) {
            return "买家申请售后";
        }
        if (msg.contains("破损") || msg.contains("摔坏") || msg.contains("碎了")) {
            return "商品/外包装破损";
        }
        if (msg.contains("发错") || msg.contains("错发")) {
            return "商家发错货";
        }
        if (msg.contains("少件") || msg.contains("漏发")) {
            return "包裹少件/漏发";
        }
        if (msg.contains("坏果") || msg.contains("变质") || msg.contains("化冻")) {
            return "生鲜变质/坏果理赔";
        }
        if (msg.contains("不想要") || msg.contains("尺码") || msg.contains("不合适") || msg.contains("7天无理由")) {
            return "7天无理由退换货";
        }
        return StringUtils.abbreviate(msg, 80);
    }

    private BigDecimal extractRequestedAmount(String msg) {
        if (StringUtils.isBlank(msg)) {
            return null;
        }
        Matcher m = AMOUNT_PATTERN.matcher(msg);
        if (m.find()) {
            try {
                BigDecimal val = new BigDecimal(m.group(1));
                if (val.compareTo(BigDecimal.ZERO) > 0) {
                    return val;
                }
            } catch (NumberFormatException ignored) {
            }
        }
        return null;
    }
}
