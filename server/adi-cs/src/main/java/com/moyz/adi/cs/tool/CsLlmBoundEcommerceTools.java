package com.moyz.adi.cs.tool;

import com.moyz.adi.common.util.JsonUtil;
import com.moyz.adi.cs.action.CsPendingActionDraft;
import com.moyz.adi.cs.engine.CsSessionContext;
import com.moyz.adi.ecommerce.dto.AfterSaleEligibilityResult;
import com.moyz.adi.ecommerce.dto.EcLogisticsDto;
import com.moyz.adi.ecommerce.dto.EcOrderDto;
import com.moyz.adi.ecommerce.dto.EcProductDto;
import com.moyz.adi.ecommerce.enums.EcAfterSaleTypeEnum;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;

import java.math.BigDecimal;
import java.util.List;

/**
 * 面向 LangChain4j LLM Function Calling 的会话绑定电商工具集。
 * <p>
 * <strong>安全强制</strong>：所有 {@link Tool} 方法签名中<strong>绝对禁止</strong>声明 {@code buyerId} 或 {@code customerId} 参数；
 * 买家身份全部由构造时传入的服务端 {@link CsSessionContext} 强绑定并下传 {@link CsEcommerceToolExecutor}。
 * </p>
 */
public class CsLlmBoundEcommerceTools {

    private final CsEcommerceToolExecutor executor;
    private final CsSessionContext sessionContext;
    private final List<CsToolCallRecord> auditLog;

    public CsLlmBoundEcommerceTools(CsEcommerceToolExecutor executor,
                                    CsSessionContext sessionContext,
                                    List<CsToolCallRecord> auditLog) {
        this.executor = executor;
        this.sessionContext = sessionContext;
        this.auditLog = auditLog;
    }

    @Tool(name = CsToolRegistry.SEARCH_PRODUCTS, value = "按关键词和可选商品类目（DIGITAL/APPAREL/HOME/FRESH/BEAUTY）搜索在售商品")
    public String searchProducts(
            @P("搜索关键词，如降噪耳机、羽绒服、咖啡机") String keyword,
            @P(value = "商品类目代码，可选：DIGITAL/APPAREL/HOME/FRESH/BEAUTY", required = false) String category) {
        List<EcProductDto> products = executor.searchProducts(sessionContext, keyword, category, 5, auditLog);
        return JsonUtil.toJson(products);
    }

    @Tool(name = CsToolRegistry.GET_PRODUCT_DETAIL, value = "按商品UUID或SPU编码查询商品详情、SKU规格与售后政策")
    public String getProductDetail(
            @P(value = "商品UUID", required = false) String productUuid,
            @P(value = "商品SPU编码，如 SPU-DIG-001", required = false) String spuCode) {
        EcProductDto dto = executor.getProductDetail(sessionContext, productUuid, spuCode, auditLog);
        return JsonUtil.toJson(dto);
    }

    @Tool(name = CsToolRegistry.LIST_ORDERS, value = "查询当前买家的近期订单列表")
    public String listOrders(
            @P(value = "订单状态过滤，可选：PENDING_PAY/PAID_UNSHIPPED/SHIPPED/DELIVERED/AFTER_SALE/COMPLETED/CANCELLED", required = false) String status) {
        List<EcOrderDto> orders = executor.listBuyerOrders(sessionContext, status, 5, auditLog);
        return JsonUtil.toJson(orders);
    }

    @Tool(name = CsToolRegistry.GET_ORDER_DETAIL, value = "按订单号查询当前买家的订单详情")
    public String getOrderDetail(@P("订单号，如 ORD202612030002") String orderNo) {
        EcOrderDto order = executor.getBuyerOrderDetail(sessionContext, orderNo, auditLog);
        return JsonUtil.toJson(order);
    }

    @Tool(name = CsToolRegistry.GET_LOGISTICS, value = "按订单号查询当前买家订单的物流轨迹与异常滞留原因")
    public String getLogistics(@P("订单号，如 ORD202612030002") String orderNo) {
        EcLogisticsDto logistics = executor.getBuyerLogistics(sessionContext, orderNo, auditLog);
        return JsonUtil.toJson(logistics);
    }

    @Tool(name = CsToolRegistry.CHECK_AFTER_SALE_ELIGIBILITY, value = "校验当前买家订单是否符合售后资格及高风险审核规则")
    public String checkAfterSaleEligibility(
            @P("订单号") String orderNo,
            @P(value = "售后类型：REFUND_ONLY/RETURN_REFUND/EXCHANGE", required = false) String afterSaleType,
            @P(value = "申请退款金额", required = false) BigDecimal refundAmount) {
        EcAfterSaleTypeEnum parsedType = EcAfterSaleTypeEnum.fromValue(afterSaleType);
        AfterSaleEligibilityResult result = executor.checkAfterSaleEligibility(
                sessionContext, orderNo, parsedType != null ? parsedType : EcAfterSaleTypeEnum.RETURN_REFUND, refundAmount, auditLog);
        return JsonUtil.toJson(result);
    }

    @Tool(name = CsToolRegistry.PREPARE_AFTER_SALE, value = "为当前买家生成待确认的售后申请草稿，返回 actionToken 等待买家点击确认，不直接落库")
    public String prepareAfterSale(
            @P("订单号") String orderNo,
            @P("售后类型：REFUND_ONLY/RETURN_REFUND/EXCHANGE") String afterSaleType,
            @P("售后原因说明") String reason,
            @P(value = "申请退款金额", required = false) BigDecimal refundAmount) {
        EcAfterSaleTypeEnum parsedType = EcAfterSaleTypeEnum.fromValue(afterSaleType);
        CsPendingActionDraft draft = executor.prepareAfterSale(
                sessionContext, orderNo, parsedType != null ? parsedType : EcAfterSaleTypeEnum.RETURN_REFUND,
                reason, refundAmount, sessionContext.getImageUrls(), null, auditLog);
        return JsonUtil.toJson(draft);
    }

    @Tool(name = CsToolRegistry.PREPARE_CANCEL_ORDER, value = "为当前买家生成待确认的取消订单草稿，返回 actionToken 等待买家点击确认，不直接落库")
    public String prepareCancelOrder(
            @P("订单号") String orderNo,
            @P("取消原因") String reason) {
        CsPendingActionDraft draft = executor.prepareCancelOrder(sessionContext, orderNo, reason, auditLog);
        return JsonUtil.toJson(draft);
    }

    @Tool(name = CsToolRegistry.PREPARE_ADDRESS_CHANGE, value = "为当前买家生成待确认的修改收货地址草稿，返回 actionToken 等待买家点击确认，不直接落库")
    public String prepareAddressChange(
            @P("订单号") String orderNo,
            @P(value = "新收件人姓名", required = false) String receiverName,
            @P(value = "新收件人电话", required = false) String receiverPhone,
            @P("新详细收货地址") String shippingAddress) {
        CsPendingActionDraft draft = executor.prepareAddressChange(
                sessionContext, orderNo, receiverName, receiverPhone, shippingAddress, auditLog);
        return JsonUtil.toJson(draft);
    }
}
