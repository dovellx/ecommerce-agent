package com.moyz.adi.cs.action;

import com.moyz.adi.common.cosntant.RedisKeyConstant;
import com.moyz.adi.common.enums.ErrorEnum;
import com.moyz.adi.common.exception.BaseException;
import com.moyz.adi.common.memory.shortterm.RedisChatMemoryStore;
import com.moyz.adi.common.util.JsonUtil;
import com.moyz.adi.common.util.UuidUtil;
import com.moyz.adi.cs.auth.CsVisitorContext;
import com.moyz.adi.cs.auth.CsVisitorPrincipal;
import com.moyz.adi.cs.card.CsCardPayloadBuilder;
import com.moyz.adi.cs.dto.CsMessageResp;
import com.moyz.adi.cs.dto.CsTicketResp;
import com.moyz.adi.cs.engine.CsSessionContext;
import com.moyz.adi.cs.entity.CsMessage;
import com.moyz.adi.cs.entity.CsSession;
import com.moyz.adi.cs.enums.CsMessageFeedbackEnum;
import com.moyz.adi.cs.enums.CsMessageTypeEnum;
import com.moyz.adi.cs.enums.CsSenderTypeEnum;
import com.moyz.adi.cs.mapper.CsMessageMapper;
import com.moyz.adi.cs.mapper.CsSessionMapper;
import com.moyz.adi.cs.service.CsMessageService;
import com.moyz.adi.cs.service.CsTicketService;
import com.moyz.adi.ecommerce.dto.AfterSaleEligibilityResult;
import com.moyz.adi.ecommerce.dto.CancelOrderCmd;
import com.moyz.adi.ecommerce.dto.CreateAfterSaleCmd;
import com.moyz.adi.ecommerce.dto.EcAfterSaleDto;
import com.moyz.adi.ecommerce.dto.EcOrderDto;
import com.moyz.adi.ecommerce.dto.UpdateOrderAddressCmd;
import com.moyz.adi.ecommerce.enums.EcAfterSaleTypeEnum;
import com.moyz.adi.ecommerce.enums.EcOrderStatusEnum;
import com.moyz.adi.ecommerce.port.EcommerceActionPort;
import com.moyz.adi.ecommerce.port.EcommerceQueryPort;
import dev.langchain4j.data.message.AiMessage;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.text.MessageFormat;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 电商写操作二次确认与确定性幂等执行服务：
 * <ul>
 *   <li>AI 编排阶段仅调用 {@code prepare*} 生成带 {@code action_token} 的待确认草稿存入 Redis（{@code cs:action:confirm:{actionToken}}），绝不直接修改业务库；</li>
 *   <li>买家点击卡片确认后调用 {@code POST /cs/api/actions/confirm}，服务端强校验 {@code customerId + buyerId} 归属、加锁防并发重复提交，并保证二次重放幂等返回缓存结果；</li>
 *   <li>大额退款（如 > 500 元）或超 7 天争议单自动标记 {@code requiresHumanReview / suggestHandoff / suggestTicket}。</li>
 * </ul>
 */
@Slf4j
@Service
public class CsActionConfirmService {

    public static final Duration PENDING_DRAFT_TTL = Duration.ofMinutes(15);
    public static final Duration COMPLETED_RECORD_TTL = Duration.ofHours(24);
    public static final Duration CONFIRM_LOCK_TTL = Duration.ofSeconds(30);
    public static final BigDecimal DEFAULT_HIGH_VALUE_THRESHOLD = new BigDecimal("500.00");

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Resource
    private EcommerceQueryPort ecommerceQueryPort;

    @Resource
    private EcommerceActionPort ecommerceActionPort;

    @Resource
    private CsMessageMapper csMessageMapper;

    @Resource
    private CsSessionMapper csSessionMapper;

    @Resource
    private CsMessageService csMessageService;

    @Resource
    private RedisChatMemoryStore redisChatMemoryStore;

    @Resource
    private CsTicketService csTicketService;

    public static String buildRedisKey(String actionToken) {
        return MessageFormat.format(RedisKeyConstant.CS_ACTION_CONFIRM, actionToken);
    }

    public static String buildLockKey(String actionToken) {
        return MessageFormat.format(RedisKeyConstant.CS_ACTION_CONFIRM_LOCK, actionToken);
    }

    /**
     * 预生成售后申请待确认草稿（强制从 {@link CsSessionContext} 注入 buyerId）。
     */
    public CsPendingActionDraft prepareAfterSaleDraft(CsSessionContext ctx,
                                                      String orderNo,
                                                      EcAfterSaleTypeEnum type,
                                                      String reason,
                                                      BigDecimal requestedRefundAmount,
                                                      List<String> evidenceImages,
                                                      String visionAssessment,
                                                      BigDecimal highValueThreshold) {
        String buyerId = requireContextBuyerId(ctx);
        EcAfterSaleTypeEnum safeType = type != null ? type : EcAfterSaleTypeEnum.RETURN_REFUND;
        AfterSaleEligibilityResult eligibility = ecommerceQueryPort.checkAfterSaleEligibility(
                buyerId, orderNo, safeType, requestedRefundAmount);
        if (!eligibility.isEligible()) {
            String reasonMsg = eligibility.getReasons().isEmpty()
                    ? "订单不满足售后申请条件"
                    : String.join("；", eligibility.getReasons());
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), reasonMsg);
        }

        BigDecimal effectiveRefund = safeType == EcAfterSaleTypeEnum.EXCHANGE
                ? BigDecimal.ZERO
                : (requestedRefundAmount != null ? requestedRefundAmount : eligibility.getMaxRefundAmount());
        BigDecimal threshold = highValueThreshold != null && highValueThreshold.compareTo(BigDecimal.ZERO) > 0
                ? highValueThreshold
                : DEFAULT_HIGH_VALUE_THRESHOLD;

        List<String> riskReasons = new ArrayList<>(eligibility.getReasons());
        boolean highValue = effectiveRefund != null && effectiveRefund.compareTo(threshold) > 0;
        if (highValue && riskReasons.stream().noneMatch(r -> r.contains("高额退款"))) {
            riskReasons.add("涉及大额退款（>" + threshold.stripTrailingZeros().toPlainString() + "元），自动标记需转人工/建工单复核");
        }
        boolean requiresHuman = eligibility.isRequiresHumanReview() || highValue || !eligibility.isWithin7Days();

        String token = UuidUtil.createShort();
        LocalDateTime now = LocalDateTime.now();
        String typeLabel = switch (safeType) {
            case REFUND_ONLY -> "仅退款";
            case RETURN_REFUND -> "退货退款";
            case EXCHANGE -> "换货";
        };
        String effectiveReason = StringUtils.defaultIfBlank(reason, "买家申请" + typeLabel).trim();
        if (StringUtils.isNotBlank(visionAssessment) && !effectiveReason.contains(visionAssessment)) {
            effectiveReason = effectiveReason + "（AI看图核验：" + StringUtils.abbreviate(visionAssessment, 160) + "）";
        }
        String summary = safeType == EcAfterSaleTypeEnum.EXCHANGE
                ? String.format("订单 %s 申请%s，原因：%s", eligibility.getOrderNo(), typeLabel, effectiveReason)
                : String.format("订单 %s 申请%s，预计退款 ¥%s，原因：%s",
                eligibility.getOrderNo(), typeLabel, effectiveRefund.toPlainString(), effectiveReason);

        CsPendingActionDraft draft = CsPendingActionDraft.builder()
                .actionToken(token)
                .actionType(CsActionTypeEnum.CREATE_AFTER_SALE.getValue())
                .status(CsPendingActionDraft.STATUS_PENDING)
                .sessionId(ctx.getSession() != null ? ctx.getSession().getId() : 0L)
                .sessionUuid(ctx.getSessionUuid())
                .customerId(ctx.getCustomerId())
                .customerUuid(ctx.getCustomerUuid())
                .buyerId(buyerId)
                .title(requiresHuman ? "请确认高风险售后申请（需人工复核）" : "请确认" + typeLabel + "申请")
                .summary(summary)
                .orderNo(eligibility.getOrderNo())
                .riskLevel(requiresHuman ? "HIGH" : "LOW")
                .requiresHumanReview(requiresHuman)
                .suggestHandoff(requiresHuman)
                .suggestTicket(requiresHuman)
                .riskReasons(riskReasons)
                .afterSaleType(safeType.getValue())
                .reason(effectiveReason)
                .refundAmount(effectiveRefund)
                .evidenceImages(evidenceImages != null ? new ArrayList<>(evidenceImages) : new ArrayList<>())
                .visionAssessment(visionAssessment)
                .createdAt(now)
                .expiresAt(now.plus(PENDING_DRAFT_TTL))
                .build();

        saveDraft(draft, PENDING_DRAFT_TTL);
        return draft;
    }

    /**
     * 预生成取消订单待确认草稿（仅允许 PENDING_PAY / PAID_UNSHIPPED）。
     */
    public CsPendingActionDraft prepareCancelOrderDraft(CsSessionContext ctx, String orderNo, String reason) {
        String buyerId = requireContextBuyerId(ctx);
        EcOrderDto order = ecommerceQueryPort.getBuyerOrderDetail(buyerId, orderNo);
        EcOrderStatusEnum status = EcOrderStatusEnum.fromValue(order.getStatus());
        if (status != EcOrderStatusEnum.PENDING_PAY && status != EcOrderStatusEnum.PAID_UNSHIPPED) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(),
                    "订单 " + order.getOrderNo() + " 当前状态为「" + CsCardPayloadBuilder.resolveOrderStatusLabel(status)
                            + "」，已无法直接取消，请联系人工发起快递拦件或申请退货退款");
        }
        String token = UuidUtil.createShort();
        LocalDateTime now = LocalDateTime.now();
        String safeReason = StringUtils.defaultIfBlank(reason, "买家主动取消订单").trim();
        CsPendingActionDraft draft = CsPendingActionDraft.builder()
                .actionToken(token)
                .actionType(CsActionTypeEnum.CANCEL_ORDER.getValue())
                .status(CsPendingActionDraft.STATUS_PENDING)
                .sessionId(ctx.getSession() != null ? ctx.getSession().getId() : 0L)
                .sessionUuid(ctx.getSessionUuid())
                .customerId(ctx.getCustomerId())
                .customerUuid(ctx.getCustomerUuid())
                .buyerId(buyerId)
                .title("请确认取消订单")
                .summary(String.format("确认取消订单 %s（实付 ¥%s），取消原因：%s",
                        order.getOrderNo(),
                        order.getPayAmount() != null ? order.getPayAmount().toPlainString() : "0.00",
                        safeReason))
                .orderNo(order.getOrderNo())
                .riskLevel("LOW")
                .requiresHumanReview(false)
                .suggestHandoff(false)
                .suggestTicket(false)
                .reason(safeReason)
                .refundAmount(order.getPayAmount())
                .createdAt(now)
                .expiresAt(now.plus(PENDING_DRAFT_TTL))
                .build();

        saveDraft(draft, PENDING_DRAFT_TTL);
        return draft;
    }

    /**
     * 预生成修改收货地址待确认草稿（仅允许 PENDING_PAY / PAID_UNSHIPPED）。
     */
    public CsPendingActionDraft prepareAddressChangeDraft(CsSessionContext ctx,
                                                          String orderNo,
                                                          String receiverName,
                                                          String receiverPhone,
                                                          String newShippingAddress) {
        String buyerId = requireContextBuyerId(ctx);
        if (StringUtils.isBlank(newShippingAddress)) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "请提供新的详细收货地址后再确认修改");
        }
        EcOrderDto order = ecommerceQueryPort.getBuyerOrderDetail(buyerId, orderNo);
        EcOrderStatusEnum status = EcOrderStatusEnum.fromValue(order.getStatus());
        if (status != EcOrderStatusEnum.PENDING_PAY && status != EcOrderStatusEnum.PAID_UNSHIPPED) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(),
                    "订单 " + order.getOrderNo() + " 已发货或已完成，无法直接修改收货地址，如需改派请转人工联系快递拦件");
        }

        String token = UuidUtil.createShort();
        LocalDateTime now = LocalDateTime.now();
        String finalReceiver = StringUtils.defaultIfBlank(receiverName, order.getReceiverName());
        String finalPhone = StringUtils.defaultIfBlank(receiverPhone, order.getReceiverPhone());
        CsPendingActionDraft draft = CsPendingActionDraft.builder()
                .actionToken(token)
                .actionType(CsActionTypeEnum.UPDATE_ADDRESS.getValue())
                .status(CsPendingActionDraft.STATUS_PENDING)
                .sessionId(ctx.getSession() != null ? ctx.getSession().getId() : 0L)
                .sessionUuid(ctx.getSessionUuid())
                .customerId(ctx.getCustomerId())
                .customerUuid(ctx.getCustomerUuid())
                .buyerId(buyerId)
                .title("请确认修改收货地址")
                .summary(String.format("将订单 %s 收货地址修改为：%s（收件人：%s %s）",
                        order.getOrderNo(), newShippingAddress.trim(), finalReceiver, finalPhone))
                .orderNo(order.getOrderNo())
                .riskLevel("LOW")
                .requiresHumanReview(false)
                .suggestHandoff(false)
                .suggestTicket(false)
                .receiverName(finalReceiver)
                .receiverPhone(finalPhone)
                .shippingAddress(newShippingAddress.trim())
                .oldShippingAddress(order.getShippingAddress())
                .createdAt(now)
                .expiresAt(now.plus(PENDING_DRAFT_TTL))
                .build();

        saveDraft(draft, PENDING_DRAFT_TTL);
        return draft;
    }

    /**
     * 确定性确认执行接口：供 {@code POST /cs/api/actions/confirm} 调用。
     * <p>
     * 强制校验当前线程 {@link CsVisitorContext} 中的 {@code customerId} 与 {@code buyerId} 归属，
     * 并使用 Redis 互斥锁 + 状态机保证严格幂等：重复确认同一 token 不会重复创建售后单/重复取消订单。
     * </p>
     */
    public CsActionConfirmResp confirmAction(CsActionConfirmReq req) {
        if (req == null || StringUtils.isBlank(req.getActionToken())) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "actionToken 不能为空");
        }
        CsVisitorPrincipal visitor = CsVisitorContext.requireCurrentVisitor();
        String currentBuyerId = CsVisitorContext.requireBoundBuyerId();
        String actionToken = req.getActionToken().trim();
        boolean isCancelDecision = "CANCEL".equalsIgnoreCase(StringUtils.trimToEmpty(req.getDecision()));

        String lockKey = buildLockKey(actionToken);
        Boolean locked = stringRedisTemplate.opsForValue().setIfAbsent(lockKey, visitor.getCustomerUuid(), CONFIRM_LOCK_TTL);
        if (Boolean.FALSE.equals(locked)) {
            // Concurrent duplicate click: check if already finalized; otherwise ask caller to wait
            CsPendingActionDraft concurrent = loadDraft(actionToken);
            if (concurrent != null && !CsPendingActionDraft.STATUS_PENDING.equals(concurrent.getStatus())) {
                verifyOwnership(concurrent, visitor, currentBuyerId);
                return buildReplayResp(concurrent);
            }
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "该确认操作正在处理中，请勿重复提交");
        }

        try {
            CsPendingActionDraft draft = loadDraft(actionToken);
            if (draft == null) {
                throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "确认令牌不存在或已过期，请重新发起操作");
            }
            verifyOwnership(draft, visitor, currentBuyerId);

            // Idempotent replay when already executed or cancelled
            if (!CsPendingActionDraft.STATUS_PENDING.equals(draft.getStatus())) {
                return buildReplayResp(draft);
            }

            if (isCancelDecision) {
                draft.setStatus(CsPendingActionDraft.STATUS_CANCELLED);
                draft.setExecutedAt(LocalDateTime.now());
                draft.setExecutionMessage("您已取消本次「" + draft.getTitle() + "」操作，订单状态未做任何变更。");
                saveDraft(draft, COMPLETED_RECORD_TTL);
                CsMessageResp sysMsg = persistSystemReceipt(draft, "ACTION_CANCELLED", draft.getExecutionMessage(), null);
                return CsActionConfirmResp.builder()
                        .actionToken(draft.getActionToken())
                        .actionType(draft.getActionType())
                        .status(CsPendingActionDraft.STATUS_CANCELLED)
                        .idempotentReplay(false)
                        .sessionUuid(draft.getSessionUuid())
                        .orderNo(draft.getOrderNo())
                        .message(draft.getExecutionMessage())
                        .requiresHumanReview(draft.isRequiresHumanReview())
                        .suggestHandoff(draft.isSuggestHandoff())
                        .suggestTicket(draft.isSuggestTicket())
                        .riskReasons(draft.getRiskReasons())
                        .systemMessage(sysMsg)
                        .executedAt(draft.getExecutedAt())
                        .build();
            }

            // Deterministic business execution using verified server-side buyerId
            CsActionTypeEnum actionType = CsActionTypeEnum.fromValue(draft.getActionType());
            if (actionType == null) {
                throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "不支持的操作类型: " + draft.getActionType());
            }

            JsonNode resultData;
            String execMessage;
            switch (actionType) {
                case CREATE_AFTER_SALE -> {
                    CreateAfterSaleCmd cmd = CreateAfterSaleCmd.builder()
                            .orderNo(draft.getOrderNo())
                            .type(draft.getAfterSaleType())
                            .reason(draft.getReason())
                            .refundAmount(draft.getRefundAmount())
                            .evidenceImages(draft.getEvidenceImages())
                            .build();
                    EcAfterSaleDto created = ecommerceActionPort.createAfterSale(currentBuyerId, cmd);
                    ObjectNode asResultNode = (ObjectNode) JsonUtil.toJsonNode(JsonUtil.toJson(created));
                    String ticketNotice = "";
                    if ((draft.isRequiresHumanReview() || draft.isSuggestTicket()) && csTicketService != null) {
                        try {
                            CsSession linkedSession = draft.getSessionId() != null && draft.getSessionId() > 0 && csSessionMapper != null
                                    ? csSessionMapper.selectById(draft.getSessionId())
                                    : null;
                            String riskDesc = (draft.getRiskReasons() != null && !draft.getRiskReasons().isEmpty())
                                    ? String.join("；", draft.getRiskReasons())
                                    : "复杂/高风险售后单需专席人工复核";
                            String ticketCategory = "EXCHANGE".equalsIgnoreCase(draft.getAfterSaleType()) ? "EXCHANGE" : "REFUND";
                            CsTicketResp escalated = csTicketService.createTicketFromAiEscalation(
                                    linkedSession,
                                    draft.getCustomerId(),
                                    draft.getCustomerUuid(),
                                    currentBuyerId,
                                    draft.getOrderNo(),
                                    created.getAfterSaleNo(),
                                    ticketCategory,
                                    "P2",
                                    "复杂售后复核：" + draft.getOrderNo() + " (" + created.getAfterSaleNo() + ")",
                                    String.format("售后单号：%s；申请原因：%s；退款金额：¥%s；触发复核原因：%s",
                                            created.getAfterSaleNo(), draft.getReason(),
                                            draft.getRefundAmount() != null ? draft.getRefundAmount().toPlainString() : "0.00",
                                            riskDesc),
                                    draft.getEvidenceImages()
                            );
                            if (escalated != null) {
                                asResultNode.put("ticketUuid", escalated.getUuid());
                                asResultNode.put("ticketNo", escalated.getTicketNo());
                                ticketNotice = "，已自动生成专席跟进工单 " + escalated.getTicketNo();
                            }
                        } catch (Exception e) {
                            log.warn("Auto-create AI escalation ticket failed for afterSale {}: {}", created.getAfterSaleNo(), e.getMessage());
                        }
                    }
                    resultData = asResultNode;
                    execMessage = draft.isRequiresHumanReview()
                            ? String.format("售后申请 %s 已提交（待人工专员复核）%s，预计尽快联系您。", created.getAfterSaleNo(), ticketNotice)
                            : String.format("售后申请 %s 已成功提交，当前状态：待审核，我们将尽快为您处理。", created.getAfterSaleNo());
                }
                case CANCEL_ORDER -> {
                    CancelOrderCmd cmd = CancelOrderCmd.builder()
                            .orderNo(draft.getOrderNo())
                            .reason(draft.getReason())
                            .build();
                    EcOrderDto cancelled = ecommerceActionPort.cancelOrder(currentBuyerId, cmd);
                    resultData = JsonUtil.toJsonNode(JsonUtil.toJson(cancelled));
                    execMessage = String.format("订单 %s 已成功取消，库存已释放，如有实付款将原路退回。", cancelled.getOrderNo());
                }
                case UPDATE_ADDRESS -> {
                    UpdateOrderAddressCmd cmd = UpdateOrderAddressCmd.builder()
                            .orderNo(draft.getOrderNo())
                            .receiverName(draft.getReceiverName())
                            .receiverPhone(draft.getReceiverPhone())
                            .shippingAddress(draft.getShippingAddress())
                            .build();
                    EcOrderDto updated = ecommerceActionPort.updateOrderShippingAddress(currentBuyerId, cmd);
                    resultData = JsonUtil.toJsonNode(JsonUtil.toJson(updated));
                    execMessage = String.format("订单 %s 收货地址已更新为：%s（%s %s）。",
                            updated.getOrderNo(), updated.getShippingAddress(), updated.getReceiverName(), updated.getReceiverPhone());
                }
                default -> throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "不支持的操作类型: " + actionType);
            }

            draft.setStatus(CsPendingActionDraft.STATUS_EXECUTED);
            draft.setExecutedAt(LocalDateTime.now());
            draft.setResultData(resultData);
            draft.setExecutionMessage(execMessage);
            saveDraft(draft, COMPLETED_RECORD_TTL);

            CsMessageResp sysMsg = persistSystemReceipt(draft, "ACTION_CONFIRMED", execMessage, resultData);
            return CsActionConfirmResp.builder()
                    .actionToken(draft.getActionToken())
                    .actionType(draft.getActionType())
                    .status(CsPendingActionDraft.STATUS_EXECUTED)
                    .idempotentReplay(false)
                    .sessionUuid(draft.getSessionUuid())
                    .orderNo(draft.getOrderNo())
                    .message(execMessage)
                    .requiresHumanReview(draft.isRequiresHumanReview())
                    .suggestHandoff(draft.isSuggestHandoff())
                    .suggestTicket(draft.isSuggestTicket())
                    .riskReasons(draft.getRiskReasons())
                    .resultData(resultData)
                    .systemMessage(sysMsg)
                    .executedAt(draft.getExecutedAt())
                    .build();
        } finally {
            try {
                stringRedisTemplate.delete(lockKey);
            } catch (Exception e) {
                log.debug("Failed to release confirm lock {}: {}", lockKey, e.getMessage());
            }
        }
    }

    private CsActionConfirmResp buildReplayResp(CsPendingActionDraft draft) {
        return CsActionConfirmResp.builder()
                .actionToken(draft.getActionToken())
                .actionType(draft.getActionType())
                .status(draft.getStatus())
                .idempotentReplay(true)
                .sessionUuid(draft.getSessionUuid())
                .orderNo(draft.getOrderNo())
                .message(StringUtils.defaultIfBlank(draft.getExecutionMessage(), "该操作已处理，本次为幂等返回"))
                .requiresHumanReview(draft.isRequiresHumanReview())
                .suggestHandoff(draft.isSuggestHandoff())
                .suggestTicket(draft.isSuggestTicket())
                .riskReasons(draft.getRiskReasons())
                .resultData(draft.getResultData())
                .executedAt(draft.getExecutedAt())
                .build();
    }

    private void verifyOwnership(CsPendingActionDraft draft, CsVisitorPrincipal visitor, String currentBuyerId) {
        if (draft.getCustomerId() == null || !draft.getCustomerId().equals(visitor.getCustomerId())
                || StringUtils.isBlank(draft.getBuyerId()) || !draft.getBuyerId().equals(currentBuyerId)) {
            throw new BaseException(ErrorEnum.A_USER_NOT_AUTH.getCode(), "越权拒绝：该操作确认令牌不属于当前买家或当前访客身份");
        }
    }

    private String requireContextBuyerId(CsSessionContext ctx) {
        if (ctx == null || !ctx.hasBoundBuyer()) {
            throw new BaseException(ErrorEnum.A_USER_NOT_AUTH.getCode(), "当前为匿名访客，请先绑定测试买家身份后再办理订单或售后业务");
        }
        return ctx.getBuyerId();
    }

    private void saveDraft(CsPendingActionDraft draft, Duration ttl) {
        stringRedisTemplate.opsForValue().set(buildRedisKey(draft.getActionToken()), JsonUtil.toJson(draft), ttl);
    }

    private CsPendingActionDraft loadDraft(String actionToken) {
        String raw = stringRedisTemplate.opsForValue().get(buildRedisKey(actionToken));
        if (StringUtils.isBlank(raw)) {
            return null;
        }
        return JsonUtil.fromJson(raw, CsPendingActionDraft.class);
    }

    private CsMessageResp persistSystemReceipt(CsPendingActionDraft draft, String eventType, String content, JsonNode resultData) {
        if (draft.getSessionId() == null || draft.getSessionId() <= 0 || StringUtils.isBlank(draft.getSessionUuid())) {
            return null;
        }
        try {
            ObjectNode payload = CsCardPayloadBuilder.buildSystemEventCard(
                    eventType,
                    draft.getTitle(),
                    draft.isRequiresHumanReview() ? "HIGH_RISK_AFTER_SALE" : eventType,
                    draft.isRequiresHumanReview() ? "AFTER_SALE" : "",
                    draft.isSuggestHandoff(),
                    draft.isSuggestTicket(),
                    draft.getActionToken(),
                    resultData
            );
            CsMessage msg = new CsMessage();
            msg.setUuid(UuidUtil.createShort());
            msg.setSessionId(draft.getSessionId());
            msg.setSessionUuid(draft.getSessionUuid());
            msg.setSenderType(CsSenderTypeEnum.SYSTEM.getValue());
            msg.setSenderId(0L);
            msg.setSenderUuid("");
            msg.setMsgType(CsMessageTypeEnum.SYSTEM_EVENT.getValue());
            msg.setContent(content);
            msg.setPayload(payload);
            msg.setRefSources(JsonUtil.createArrayNode());
            msg.setToolCalls(JsonUtil.createArrayNode());
            msg.setFeedback(CsMessageFeedbackEnum.NONE.getValue());
            msg.setIsHitKb(false);
            msg.setKbTopScore(BigDecimal.ZERO);
            csMessageMapper.insert(msg);

            CsSession patch = new CsSession();
            patch.setId(draft.getSessionId());
            patch.setLastMessageTime(LocalDateTime.now());
            csSessionMapper.updateById(patch);

            if (redisChatMemoryStore != null) {
                redisChatMemoryStore.appendMessage(draft.getSessionUuid(), AiMessage.from("[系统回执] " + content));
            }
            return csMessageService != null ? csMessageService.toResp(msg) : null;
        } catch (Exception e) {
            log.warn("Failed to persist action confirm receipt message for token={}: {}", draft.getActionToken(), e.getMessage());
            return null;
        }
    }
}
