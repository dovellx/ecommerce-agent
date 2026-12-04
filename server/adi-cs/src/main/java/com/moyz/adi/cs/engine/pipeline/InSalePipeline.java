package com.moyz.adi.cs.engine.pipeline;

import com.moyz.adi.common.exception.BaseException;
import com.moyz.adi.cs.action.CsPendingActionDraft;
import com.moyz.adi.cs.card.CsCardPayloadBuilder;
import com.moyz.adi.cs.engine.CsModelResolver;
import com.moyz.adi.cs.engine.CsSessionContext;
import com.moyz.adi.cs.engine.guardrail.GuardrailResult;
import com.moyz.adi.cs.enums.CsMessageTypeEnum;
import com.moyz.adi.cs.enums.CsSkillGroupEnum;
import com.moyz.adi.cs.tool.CsEcommerceToolExecutor;
import com.moyz.adi.cs.tool.CsToolCallRecord;
import com.moyz.adi.ecommerce.dto.EcLogisticsDto;
import com.moyz.adi.ecommerce.dto.EcLogisticsTrackItem;
import com.moyz.adi.ecommerce.dto.EcOrderDto;
import com.moyz.adi.ecommerce.enums.EcLogisticsStatusEnum;
import com.moyz.adi.ecommerce.enums.EcOrderStatusEnum;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 售中查单/物流/改址/取消子链路：
 * <ul>
 *   <li>严格绑定服务端 {@link CsSessionContext#getBuyerId()}，跨买家查单自动越权拒绝；</li>
 *   <li>查单返回 {@code CARD_ORDER}，查物流返回 {@code CARD_LOGISTICS}（滞留异常自动提示转人工/建工单）；</li>
 *   <li>取消订单 / 修改地址仅生成待确认草稿并返回 {@code CARD_ACTION_CONFIRM}，绝不直接落库。</li>
 * </ul>
 */
@Slf4j
@Service
public class InSalePipeline {

    private static final Pattern ADDRESS_EXTRACT_PATTERN = Pattern.compile("(?:改(?:为|成|到)|地址(?:改为|改成|是|：|:))\\s*([^，。！？\\n]{4,120})");
    private static final Pattern PHONE_PATTERN = Pattern.compile("(1[3-9]\\d{9})");

    @Resource
    private CsEcommerceToolExecutor toolExecutor;

    @Resource
    private CsModelResolver csModelResolver;

    public PipelineResult execute(CsSessionContext ctx,
                                  GuardrailResult guardrail,
                                  String memoryPromptBlock,
                                  List<CsToolCallRecord> auditLog) {
        if (!ctx.hasBoundBuyer()) {
            return PipelineResult.builder()
                    .replyText("您当前为匿名访客身份。为了保护订单隐私安全，请先在页面右上角绑定/切换测试买家身份后再查询订单、物流或办理改址/取消业务。")
                    .confidenceScore(0.90)
                    .skillGroup(CsSkillGroupEnum.GENERAL.getValue())
                    .build();
        }

        String msg = StringUtils.trimToEmpty(ctx.getUserMessage());
        String orderNo = resolveOrderNo(ctx, guardrail);

        // 1. Cancel order write draft
        if (containsAny(msg, "取消订单", "帮我取消", "不要了取消")) {
            return handlePrepareCancelOrder(ctx, orderNo, msg, auditLog);
        }

        // 2. Address change write draft
        if (containsAny(msg, "改地址", "修改地址", "修改收货地址", "换地址", "改收货", "地址改", "新地址")) {
            return handlePrepareAddressChange(ctx, orderNo, msg, auditLog);
        }

        // 3. Logistics query
        boolean wantsLogistics = containsAny(msg, "物流", "快递", "发货", "到哪", "滞留", "催件", "丢件", "轨迹", "派送");
        if (wantsLogistics) {
            return handleLogisticsQuery(ctx, orderNo, memoryPromptBlock, auditLog);
        }

        // 4. Order detail or list query
        return handleOrderQuery(ctx, orderNo, memoryPromptBlock, auditLog);
    }

    private PipelineResult handlePrepareCancelOrder(CsSessionContext ctx,
                                                    String orderNo,
                                                    String msg,
                                                    List<CsToolCallRecord> auditLog) {
        List<PipelineResult.CardAttachment> cards = new ArrayList<>();
        String targetOrderNo = orderNo;
        if (StringUtils.isBlank(targetOrderNo)) {
            List<EcOrderDto> orders = toolExecutor.listBuyerOrders(ctx, null, 5, auditLog);
            List<EcOrderDto> cancellable = orders.stream()
                    .filter(o -> EcOrderStatusEnum.PENDING_PAY.getValue().equals(o.getStatus())
                            || EcOrderStatusEnum.PAID_UNSHIPPED.getValue().equals(o.getStatus()))
                    .toList();
            if (cancellable.size() == 1) {
                targetOrderNo = cancellable.get(0).getOrderNo();
            } else {
                if (!orders.isEmpty()) {
                    cards.add(new PipelineResult.CardAttachment(CsMessageTypeEnum.CARD_ORDER,
                            CsCardPayloadBuilder.buildOrderCard("LIST", "请选择需要取消的订单", orders)));
                }
                return PipelineResult.builder()
                        .replyText(cancellable.isEmpty()
                                ? "您名下当前没有处于「待付款」或「已付款未发货」状态的可直接取消订单；已发货订单请提供订单号由人工发起拦件。"
                                : "请提供需要取消的具体订单号（如 ORD...），我将为您生成取消订单二次确认卡片。")
                        .cards(cards)
                        .confidenceScore(0.88)
                        .skillGroup(CsSkillGroupEnum.GENERAL.getValue())
                        .build();
            }
        }
        try {
            CsPendingActionDraft draft = toolExecutor.prepareCancelOrder(ctx, targetOrderNo, "买家在客服会话中申请取消订单", auditLog);
            cards.add(new PipelineResult.CardAttachment(CsMessageTypeEnum.CARD_ACTION_CONFIRM,
                    CsCardPayloadBuilder.buildActionConfirmCard(draft)));
            return PipelineResult.builder()
                    .replyText(String.format("已为订单 %s 生成取消订单待确认草稿，请核对下方确认卡片信息并点击「确认提交」后生效。", targetOrderNo))
                    .cards(cards)
                    .confidenceScore(0.95)
                    .resolvedOrderNo(targetOrderNo)
                    .skillGroup(CsSkillGroupEnum.GENERAL.getValue())
                    .build();
        } catch (BaseException e) {
            return PipelineResult.builder()
                    .replyText(e.getMessage())
                    .confidenceScore(0.85)
                    .resolvedOrderNo(targetOrderNo)
                    .skillGroup(CsSkillGroupEnum.GENERAL.getValue())
                    .build();
        }
    }

    private PipelineResult handlePrepareAddressChange(CsSessionContext ctx,
                                                      String orderNo,
                                                      String msg,
                                                      List<CsToolCallRecord> auditLog) {
        List<PipelineResult.CardAttachment> cards = new ArrayList<>();
        String targetOrderNo = orderNo;
        if (StringUtils.isBlank(targetOrderNo)) {
            List<EcOrderDto> orders = toolExecutor.listBuyerOrders(ctx, null, 5, auditLog);
            List<EcOrderDto> editable = orders.stream()
                    .filter(o -> EcOrderStatusEnum.PENDING_PAY.getValue().equals(o.getStatus())
                            || EcOrderStatusEnum.PAID_UNSHIPPED.getValue().equals(o.getStatus()))
                    .toList();
            if (editable.size() == 1) {
                targetOrderNo = editable.get(0).getOrderNo();
            } else {
                if (!orders.isEmpty()) {
                    cards.add(new PipelineResult.CardAttachment(CsMessageTypeEnum.CARD_ORDER,
                            CsCardPayloadBuilder.buildOrderCard("LIST", "请选择需要修改地址的订单", orders)));
                }
                return PipelineResult.builder()
                        .replyText("请提供需要修改收货地址的订单号以及新的详细收货地址，我核验订单状态后将为您生成二次确认卡片。")
                        .cards(cards)
                        .confidenceScore(0.86)
                        .skillGroup(CsSkillGroupEnum.GENERAL.getValue())
                        .build();
            }
        }

        String newAddress = extractNewAddress(msg);
        String newPhone = extractPhone(msg);
        if (StringUtils.isBlank(newAddress)) {
            try {
                EcOrderDto order = toolExecutor.getBuyerOrderDetail(ctx, targetOrderNo, auditLog);
                cards.add(new PipelineResult.CardAttachment(CsMessageTypeEnum.CARD_ORDER,
                        CsCardPayloadBuilder.buildOrderCard("DETAIL", "当前订单收货信息", List.of(order))));
                return PipelineResult.builder()
                        .replyText(String.format("订单 %s 当前收货地址为「%s」。请直接回复新的详细收货地址（如：改为上海市徐汇区漕河泾开发区88号），我将为您生成改址确认卡片。",
                                order.getOrderNo(), order.getShippingAddress()))
                        .cards(cards)
                        .confidenceScore(0.88)
                        .resolvedOrderNo(targetOrderNo)
                        .skillGroup(CsSkillGroupEnum.GENERAL.getValue())
                        .build();
            } catch (BaseException e) {
                return PipelineResult.builder()
                        .replyText(e.getMessage())
                        .confidenceScore(0.85)
                        .skillGroup(CsSkillGroupEnum.GENERAL.getValue())
                        .build();
            }
        }

        try {
            CsPendingActionDraft draft = toolExecutor.prepareAddressChange(
                    ctx, targetOrderNo, null, newPhone, newAddress, auditLog);
            cards.add(new PipelineResult.CardAttachment(CsMessageTypeEnum.CARD_ACTION_CONFIRM,
                    CsCardPayloadBuilder.buildActionConfirmCard(draft)));
            return PipelineResult.builder()
                    .replyText(String.format("已为订单 %s 生成修改收货地址待确认草稿，请核对下方确认卡片中的新地址并点击「确认提交」生效。", targetOrderNo))
                    .cards(cards)
                    .confidenceScore(0.95)
                    .resolvedOrderNo(targetOrderNo)
                    .skillGroup(CsSkillGroupEnum.GENERAL.getValue())
                    .build();
        } catch (BaseException e) {
            return PipelineResult.builder()
                    .replyText(e.getMessage())
                    .confidenceScore(0.85)
                    .resolvedOrderNo(targetOrderNo)
                    .skillGroup(CsSkillGroupEnum.GENERAL.getValue())
                    .build();
        }
    }

    private PipelineResult handleLogisticsQuery(CsSessionContext ctx,
                                                String orderNo,
                                                String memoryPromptBlock,
                                                List<CsToolCallRecord> auditLog) {
        List<PipelineResult.CardAttachment> cards = new ArrayList<>();
        String targetOrderNo = orderNo;
        if (StringUtils.isBlank(targetOrderNo)) {
            List<EcOrderDto> orders = toolExecutor.listBuyerOrders(ctx, null, 5, auditLog);
            EcOrderDto shipped = orders.stream()
                    .filter(o -> EcOrderStatusEnum.SHIPPED.getValue().equals(o.getStatus())
                            || (o.getLogistics() != null && StringUtils.isNotBlank(o.getLogistics().getTrackingNo())))
                    .findFirst()
                    .orElse(null);
            if (shipped != null) {
                targetOrderNo = shipped.getOrderNo();
            } else {
                if (!orders.isEmpty()) {
                    cards.add(new PipelineResult.CardAttachment(CsMessageTypeEnum.CARD_ORDER,
                            CsCardPayloadBuilder.buildOrderCard("LIST", "您的近期订单", orders)));
                }
                return PipelineResult.builder()
                        .replyText(orders.isEmpty()
                                ? "暂未查询到您的订单记录。"
                                : "您近期的订单尚未生成发货物流单号，可在下方订单卡片中查看具体发货状态。")
                        .cards(cards)
                        .confidenceScore(0.88)
                        .skillGroup(CsSkillGroupEnum.GENERAL.getValue())
                        .build();
            }
        }

        try {
            EcLogisticsDto logistics = toolExecutor.getBuyerLogistics(ctx, targetOrderNo, auditLog);
            cards.add(new PipelineResult.CardAttachment(CsMessageTypeEnum.CARD_LOGISTICS,
                    CsCardPayloadBuilder.buildLogisticsCard(logistics)));

            boolean isException = EcLogisticsStatusEnum.EXCEPTION.getValue().equals(logistics.getStatus());
            EcLogisticsTrackItem latest = logistics.getTracks() != null && !logistics.getTracks().isEmpty()
                    ? logistics.getTracks().get(0)
                    : null;
            String latestDesc = latest != null ? latest.getTime() + " " + latest.getDescription() : "暂无轨迹明细";

            String factual = String.format("订单号：%s，承运商：%s，运单号：%s，物流状态：%s，异常说明：%s，最新轨迹：%s",
                    logistics.getOrderNo(), logistics.getCarrierName(), logistics.getTrackingNo(),
                    logistics.getStatus(), StringUtils.defaultString(logistics.getExceptionReason()), latestDesc);
            String fallback = isException
                    ? String.format("您的订单 %s（%s %s）当前物流状态为「异常滞留」：%s。最新轨迹：%s。已建议为您转人工或建立物流催件核实工单跟进。",
                    logistics.getOrderNo(), logistics.getCarrierName(), logistics.getTrackingNo(),
                    StringUtils.defaultIfBlank(logistics.getExceptionReason(), "超48小时未更新"), latestDesc)
                    : String.format("您的订单 %s 由 %s（运单号 %s）承运，当前状态：%s。最新进展：%s。完整轨迹请见下方物流卡片。",
                    logistics.getOrderNo(), logistics.getCarrierName(), logistics.getTrackingNo(),
                    CsCardPayloadBuilder.resolveLogisticsStatusLabel(EcLogisticsStatusEnum.fromValue(logistics.getStatus())),
                    latestDesc);
            String reply = csModelResolver.generateGroundedReply(ctx.getBot(), memoryPromptBlock, ctx.getUserMessage(), factual, 0.3, fallback);

            return PipelineResult.builder()
                    .replyText(reply)
                    .cards(cards)
                    .confidenceScore(0.94)
                    .resolvedOrderNo(targetOrderNo)
                    .requiresHumanReview(isException)
                    .suggestHandoff(isException)
                    .suggestTicket(isException)
                    .handoffReason(isException ? "LOGISTICS_EXCEPTION" : "")
                    .skillGroup(isException ? CsSkillGroupEnum.AFTER_SALE.getValue() : CsSkillGroupEnum.GENERAL.getValue())
                    .build();
        } catch (BaseException e) {
            return PipelineResult.builder()
                    .replyText(e.getMessage())
                    .confidenceScore(0.82)
                    .resolvedOrderNo(targetOrderNo)
                    .skillGroup(CsSkillGroupEnum.GENERAL.getValue())
                    .build();
        }
    }

    private PipelineResult handleOrderQuery(CsSessionContext ctx,
                                            String orderNo,
                                            String memoryPromptBlock,
                                            List<CsToolCallRecord> auditLog) {
        List<PipelineResult.CardAttachment> cards = new ArrayList<>();
        if (StringUtils.isNotBlank(orderNo)) {
            try {
                EcOrderDto order = toolExecutor.getBuyerOrderDetail(ctx, orderNo, auditLog);
                cards.add(new PipelineResult.CardAttachment(CsMessageTypeEnum.CARD_ORDER,
                        CsCardPayloadBuilder.buildOrderCard("DETAIL", "订单详情", List.of(order))));
                if (order.getLogistics() != null && StringUtils.isNotBlank(order.getLogistics().getTrackingNo())) {
                    cards.add(new PipelineResult.CardAttachment(CsMessageTypeEnum.CARD_LOGISTICS,
                            CsCardPayloadBuilder.buildLogisticsCard(order.getLogistics())));
                }
                EcOrderStatusEnum st = EcOrderStatusEnum.fromValue(order.getStatus());
                String factual = String.format("订单 %s 状态：%s，实付：¥%s，收货人：%s，收货地址：%s",
                        order.getOrderNo(), CsCardPayloadBuilder.resolveOrderStatusLabel(st),
                        order.getPayAmount() != null ? order.getPayAmount().toPlainString() : "0",
                        order.getReceiverName(), order.getShippingAddress());
                String fallback = String.format("已为您查到订单 %s，当前状态为「%s」，实付金额 ¥%s。订单明细与操作入口请查看下方订单卡片。",
                        order.getOrderNo(), CsCardPayloadBuilder.resolveOrderStatusLabel(st),
                        order.getPayAmount() != null ? order.getPayAmount().toPlainString() : "0");
                String reply = csModelResolver.generateGroundedReply(ctx.getBot(), memoryPromptBlock, ctx.getUserMessage(), factual, 0.3, fallback);
                return PipelineResult.builder()
                        .replyText(reply)
                        .cards(cards)
                        .confidenceScore(0.94)
                        .resolvedOrderNo(order.getOrderNo())
                        .skillGroup(CsSkillGroupEnum.GENERAL.getValue())
                        .build();
            } catch (BaseException e) {
                return PipelineResult.builder()
                        .replyText(e.getMessage())
                        .confidenceScore(0.85)
                        .skillGroup(CsSkillGroupEnum.GENERAL.getValue())
                        .build();
            }
        }

        List<EcOrderDto> orders = toolExecutor.listBuyerOrders(ctx, null, 5, auditLog);
        if (!orders.isEmpty()) {
            cards.add(new PipelineResult.CardAttachment(CsMessageTypeEnum.CARD_ORDER,
                    CsCardPayloadBuilder.buildOrderCard("LIST", "您的近期订单", orders)));
        }
        String reply = orders.isEmpty()
                ? "暂未查询到您的近期订单记录。"
                : String.format("为您查询到近期 %d 笔订单，已在下方为您展示订单卡片。如需查询某笔订单的物流轨迹、修改地址或申请售后，请直接告诉我订单号。", orders.size());
        return PipelineResult.builder()
                .replyText(reply)
                .cards(cards)
                .confidenceScore(0.92)
                .skillGroup(CsSkillGroupEnum.GENERAL.getValue())
                .build();
    }

    private String resolveOrderNo(CsSessionContext ctx, GuardrailResult guardrail) {
        if (guardrail != null && StringUtils.isNotBlank(guardrail.getExtractedOrderNo())) {
            return guardrail.getExtractedOrderNo();
        }
        return StringUtils.trimToNull(ctx.getContextOrderNo());
    }

    static String extractNewAddress(String msg) {
        if (StringUtils.isBlank(msg)) {
            return null;
        }
        Matcher m = ADDRESS_EXTRACT_PATTERN.matcher(msg);
        if (m.find()) {
            return m.group(1).trim();
        }
        return null;
    }

    private String extractPhone(String msg) {
        if (StringUtils.isBlank(msg)) {
            return null;
        }
        Matcher m = PHONE_PATTERN.matcher(msg);
        return m.find() ? m.group(1) : null;
    }

    private boolean containsAny(String text, String... keywords) {
        for (String kw : keywords) {
            if (text.contains(kw)) {
                return true;
            }
        }
        return false;
    }
}
