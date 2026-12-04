package com.moyz.adi.cs.tool;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.moyz.adi.common.enums.ErrorEnum;
import com.moyz.adi.common.exception.BaseException;
import com.moyz.adi.cs.action.CsActionConfirmService;
import com.moyz.adi.cs.action.CsPendingActionDraft;
import com.moyz.adi.cs.engine.CsSessionContext;
import com.moyz.adi.ecommerce.dto.AfterSaleEligibilityResult;
import com.moyz.adi.ecommerce.dto.EcLogisticsDto;
import com.moyz.adi.ecommerce.dto.EcOrderDto;
import com.moyz.adi.ecommerce.dto.EcProductDto;
import com.moyz.adi.ecommerce.dto.EcProductSearchReq;
import com.moyz.adi.ecommerce.enums.EcAfterSaleTypeEnum;
import com.moyz.adi.ecommerce.port.EcommerceQueryPort;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 电商客服系统级业务工具执行器。
 * <p>
 * <strong>安全红线</strong>：
 * <ol>
 *   <li>所有涉及订单/物流/售后的工具一律强制从服务端 {@link CsSessionContext} 注入 {@code buyerId}，禁止由任何 LLM 参数传入；</li>
 *   <li>每次调用先校验 {@code cs_bot.tool_codes} 白名单；</li>
 *   <li>写操作仅调用 {@link CsActionConfirmService} 生成待确认草稿，严禁在工具执行期直接调用 {@code EcommerceActionPort} 落库。</li>
 * </ol>
 * </p>
 */
@Slf4j
@Service
public class CsEcommerceToolExecutor {

    @Resource
    private EcommerceQueryPort ecommerceQueryPort;

    @Resource
    private CsActionConfirmService csActionConfirmService;

    @Resource
    private CsToolRegistry csToolRegistry;

    public List<EcProductDto> searchProducts(CsSessionContext ctx,
                                             String keyword,
                                             String category,
                                             int limit,
                                             List<CsToolCallRecord> auditLog) {
        assertToolAllowed(ctx, CsToolRegistry.SEARCH_PRODUCTS);
        long start = System.currentTimeMillis();
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("keyword", StringUtils.defaultString(keyword));
        args.put("category", StringUtils.defaultString(category));
        args.put("limit", limit);
        try {
            EcProductSearchReq req = new EcProductSearchReq();
            req.setKeyword(StringUtils.trimToNull(keyword));
            req.setCategory(StringUtils.trimToNull(category));
            req.setStatus("ON_SALE");
            Page<EcProductDto> page = ecommerceQueryPort.searchProducts(req, 1, Math.min(10, Math.max(1, limit)));
            List<EcProductDto> records = page != null && page.getRecords() != null
                    ? page.getRecords()
                    : Collections.emptyList();
            record(auditLog, CsToolRegistry.SEARCH_PRODUCTS, true, start, args, "命中在售商品 " + records.size() + " 件", null);
            return records;
        } catch (Exception e) {
            record(auditLog, CsToolRegistry.SEARCH_PRODUCTS, false, start, args, null, e.getMessage());
            throw e;
        }
    }

    public EcProductDto getProductDetail(CsSessionContext ctx,
                                         String productUuid,
                                         String spuCode,
                                         List<CsToolCallRecord> auditLog) {
        assertToolAllowed(ctx, CsToolRegistry.GET_PRODUCT_DETAIL);
        long start = System.currentTimeMillis();
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("productUuid", StringUtils.defaultString(productUuid));
        args.put("spuCode", StringUtils.defaultString(spuCode));
        try {
            EcProductDto dto = StringUtils.isNotBlank(productUuid)
                    ? ecommerceQueryPort.getProductByUuid(productUuid.trim())
                    : ecommerceQueryPort.getProductBySpuCode(StringUtils.trimToEmpty(spuCode));
            record(auditLog, CsToolRegistry.GET_PRODUCT_DETAIL, true, start, args,
                    dto != null ? "已获取商品: " + dto.getTitle() : "未找到商品", null);
            return dto;
        } catch (Exception e) {
            record(auditLog, CsToolRegistry.GET_PRODUCT_DETAIL, false, start, args, null, e.getMessage());
            throw e;
        }
    }

    public List<EcOrderDto> listBuyerOrders(CsSessionContext ctx,
                                            String status,
                                            int limit,
                                            List<CsToolCallRecord> auditLog) {
        assertToolAllowed(ctx, CsToolRegistry.LIST_ORDERS);
        String buyerId = requireServerBuyerId(ctx);
        long start = System.currentTimeMillis();
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("status", StringUtils.defaultString(status));
        args.put("limit", limit);
        try {
            Page<EcOrderDto> page = ecommerceQueryPort.listBuyerOrders(buyerId, StringUtils.trimToNull(status), 1, Math.min(10, Math.max(1, limit)));
            List<EcOrderDto> orders = page != null && page.getRecords() != null
                    ? page.getRecords()
                    : Collections.emptyList();
            record(auditLog, CsToolRegistry.LIST_ORDERS, true, start, args, "查询到本人订单 " + orders.size() + " 笔", null);
            return orders;
        } catch (Exception e) {
            record(auditLog, CsToolRegistry.LIST_ORDERS, false, start, args, null, e.getMessage());
            throw e;
        }
    }

    public EcOrderDto getBuyerOrderDetail(CsSessionContext ctx,
                                          String orderNo,
                                          List<CsToolCallRecord> auditLog) {
        assertToolAllowed(ctx, CsToolRegistry.GET_ORDER_DETAIL);
        String buyerId = requireServerBuyerId(ctx);
        long start = System.currentTimeMillis();
        Map<String, Object> args = Map.of("orderNo", StringUtils.defaultString(orderNo));
        try {
            EcOrderDto order = ecommerceQueryPort.getBuyerOrderDetail(buyerId, orderNo);
            record(auditLog, CsToolRegistry.GET_ORDER_DETAIL, true, start, args,
                    "订单 " + order.getOrderNo() + " 状态=" + order.getStatus(), null);
            return order;
        } catch (Exception e) {
            record(auditLog, CsToolRegistry.GET_ORDER_DETAIL, false, start, args, null, e.getMessage());
            throw e;
        }
    }

    public EcLogisticsDto getBuyerLogistics(CsSessionContext ctx,
                                            String orderNo,
                                            List<CsToolCallRecord> auditLog) {
        assertToolAllowed(ctx, CsToolRegistry.GET_LOGISTICS);
        String buyerId = requireServerBuyerId(ctx);
        long start = System.currentTimeMillis();
        Map<String, Object> args = Map.of("orderNo", StringUtils.defaultString(orderNo));
        try {
            EcLogisticsDto logistics = ecommerceQueryPort.getBuyerLogistics(buyerId, orderNo);
            record(auditLog, CsToolRegistry.GET_LOGISTICS, true, start, args,
                    logistics.getCarrierName() + " " + logistics.getTrackingNo() + " 状态=" + logistics.getStatus(), null);
            return logistics;
        } catch (Exception e) {
            record(auditLog, CsToolRegistry.GET_LOGISTICS, false, start, args, null, e.getMessage());
            throw e;
        }
    }

    public AfterSaleEligibilityResult checkAfterSaleEligibility(CsSessionContext ctx,
                                                                String orderNo,
                                                                EcAfterSaleTypeEnum type,
                                                                BigDecimal refundAmount,
                                                                List<CsToolCallRecord> auditLog) {
        assertToolAllowed(ctx, CsToolRegistry.CHECK_AFTER_SALE_ELIGIBILITY);
        String buyerId = requireServerBuyerId(ctx);
        long start = System.currentTimeMillis();
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("orderNo", StringUtils.defaultString(orderNo));
        args.put("afterSaleType", type != null ? type.getValue() : EcAfterSaleTypeEnum.RETURN_REFUND.getValue());
        if (refundAmount != null) {
            args.put("refundAmount", refundAmount);
        }
        try {
            AfterSaleEligibilityResult res = ecommerceQueryPort.checkAfterSaleEligibility(buyerId, orderNo, type, refundAmount);
            record(auditLog, CsToolRegistry.CHECK_AFTER_SALE_ELIGIBILITY, true, start, args,
                    "eligible=" + res.isEligible() + ", requiresHumanReview=" + res.isRequiresHumanReview(), null);
            return res;
        } catch (Exception e) {
            record(auditLog, CsToolRegistry.CHECK_AFTER_SALE_ELIGIBILITY, false, start, args, null, e.getMessage());
            throw e;
        }
    }

    public CsPendingActionDraft prepareAfterSale(CsSessionContext ctx,
                                                 String orderNo,
                                                 EcAfterSaleTypeEnum type,
                                                 String reason,
                                                 BigDecimal refundAmount,
                                                 List<String> evidenceImages,
                                                 String visionAssessment,
                                                 List<CsToolCallRecord> auditLog) {
        assertToolAllowed(ctx, CsToolRegistry.PREPARE_AFTER_SALE);
        requireServerBuyerId(ctx);
        long start = System.currentTimeMillis();
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("orderNo", StringUtils.defaultString(orderNo));
        args.put("afterSaleType", type != null ? type.getValue() : EcAfterSaleTypeEnum.RETURN_REFUND.getValue());
        args.put("reason", StringUtils.defaultString(reason));
        if (refundAmount != null) {
            args.put("refundAmount", refundAmount);
        }
        try {
            BigDecimal threshold = resolveHighValueThreshold(ctx);
            CsPendingActionDraft draft = csActionConfirmService.prepareAfterSaleDraft(
                    ctx, orderNo, type, reason, refundAmount, evidenceImages, visionAssessment, threshold);
            record(auditLog, CsToolRegistry.PREPARE_AFTER_SALE, true, start, args,
                    "已生成售后确认草稿 actionToken=" + draft.getActionToken() + ", riskLevel=" + draft.getRiskLevel(), null);
            return draft;
        } catch (Exception e) {
            record(auditLog, CsToolRegistry.PREPARE_AFTER_SALE, false, start, args, null, e.getMessage());
            throw e;
        }
    }

    public CsPendingActionDraft prepareCancelOrder(CsSessionContext ctx,
                                                   String orderNo,
                                                   String reason,
                                                   List<CsToolCallRecord> auditLog) {
        assertToolAllowed(ctx, CsToolRegistry.PREPARE_CANCEL_ORDER);
        requireServerBuyerId(ctx);
        long start = System.currentTimeMillis();
        Map<String, Object> args = Map.of(
                "orderNo", StringUtils.defaultString(orderNo),
                "reason", StringUtils.defaultString(reason));
        try {
            CsPendingActionDraft draft = csActionConfirmService.prepareCancelOrderDraft(ctx, orderNo, reason);
            record(auditLog, CsToolRegistry.PREPARE_CANCEL_ORDER, true, start, args,
                    "已生成取消订单确认草稿 actionToken=" + draft.getActionToken(), null);
            return draft;
        } catch (Exception e) {
            record(auditLog, CsToolRegistry.PREPARE_CANCEL_ORDER, false, start, args, null, e.getMessage());
            throw e;
        }
    }

    public CsPendingActionDraft prepareAddressChange(CsSessionContext ctx,
                                                     String orderNo,
                                                     String receiverName,
                                                     String receiverPhone,
                                                     String shippingAddress,
                                                     List<CsToolCallRecord> auditLog) {
        assertToolAllowed(ctx, CsToolRegistry.PREPARE_ADDRESS_CHANGE);
        requireServerBuyerId(ctx);
        long start = System.currentTimeMillis();
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("orderNo", StringUtils.defaultString(orderNo));
        args.put("receiverName", StringUtils.defaultString(receiverName));
        args.put("shippingAddress", StringUtils.defaultString(shippingAddress));
        try {
            CsPendingActionDraft draft = csActionConfirmService.prepareAddressChangeDraft(
                    ctx, orderNo, receiverName, receiverPhone, shippingAddress);
            record(auditLog, CsToolRegistry.PREPARE_ADDRESS_CHANGE, true, start, args,
                    "已生成改址确认草稿 actionToken=" + draft.getActionToken(), null);
            return draft;
        } catch (Exception e) {
            record(auditLog, CsToolRegistry.PREPARE_ADDRESS_CHANGE, false, start, args, null, e.getMessage());
            throw e;
        }
    }

    /**
     * 构造与当前会话上下文强绑定的 LangChain4j {@code @Tool} 安全代理实例（供需要 LLM 自主 Function Calling 的子链路使用）。
     */
    public CsLlmBoundEcommerceTools bindForSession(CsSessionContext ctx, List<CsToolCallRecord> auditLog) {
        return new CsLlmBoundEcommerceTools(this, ctx, auditLog);
    }

    private void assertToolAllowed(CsSessionContext ctx, String toolCode) {
        if (ctx != null && ctx.getBot() != null && !csToolRegistry.isToolEnabled(ctx.getBot(), toolCode)) {
            throw new BaseException(ErrorEnum.A_USER_NOT_AUTH.getCode(), "当前客服机器人未启用工具: " + toolCode);
        }
    }

    private String requireServerBuyerId(CsSessionContext ctx) {
        if (ctx == null || !ctx.hasBoundBuyer()) {
            throw new BaseException(ErrorEnum.A_USER_NOT_AUTH.getCode(), "当前为匿名访客，请先绑定买家身份后再查询或操作订单");
        }
        return ctx.getBuyerId();
    }

    private BigDecimal resolveHighValueThreshold(CsSessionContext ctx) {
        if (ctx != null && ctx.getBot() != null && ctx.getBot().getHandoffPolicy() != null) {
            JsonNode node = ctx.getBot().getHandoffPolicy().get("high_value_refund_threshold");
            if (node != null && node.isNumber() && node.decimalValue().compareTo(BigDecimal.ZERO) > 0) {
                return node.decimalValue();
            }
        }
        return CsActionConfirmService.DEFAULT_HIGH_VALUE_THRESHOLD;
    }

    private void record(List<CsToolCallRecord> auditLog,
                        String toolCode,
                        boolean success,
                        long startMs,
                        Map<String, Object> args,
                        String summary,
                        String errorMsg) {
        if (auditLog == null) {
            return;
        }
        auditLog.add(CsToolCallRecord.builder()
                .toolCode(toolCode)
                .success(success)
                .durationMs(Math.max(0L, System.currentTimeMillis() - startMs))
                .arguments(args)
                .summary(summary)
                .errorMessage(errorMsg)
                .build());
    }
}
