package com.moyz.adi.cs.tool;

import com.moyz.adi.cs.entity.CsBot;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 电商客服系统级工具注册表（脱离原 {@code adi_user_mcp} 个人绑定，直接基于 {@code EcommerceQueryPort}/{@code EcommerceActionPort} 封装）。
 */
@Component
public class CsToolRegistry {

    public static final String SEARCH_PRODUCTS = "search_products";
    public static final String GET_PRODUCT_DETAIL = "get_product_detail";
    public static final String LIST_ORDERS = "list_orders";
    public static final String GET_ORDER_DETAIL = "get_order_detail";
    public static final String GET_LOGISTICS = "get_logistics";
    public static final String CHECK_AFTER_SALE_ELIGIBILITY = "check_after_sale_eligibility";
    public static final String PREPARE_AFTER_SALE = "prepare_after_sale";
    public static final String PREPARE_CANCEL_ORDER = "prepare_cancel_order";
    public static final String PREPARE_ADDRESS_CHANGE = "prepare_address_change";

    private final Map<String, CsToolDescriptor> descriptors;

    public CsToolRegistry() {
        Map<String, CsToolDescriptor> map = new LinkedHashMap<>();
        register(map, CsToolDescriptor.builder()
                .toolCode(SEARCH_PRODUCTS)
                .name("商品搜索")
                .description("按关键词、类目检索在售商品与价格库存，用于售前导购并生成 CARD_PRODUCT")
                .readOnly(true)
                .requiresBuyerBinding(false)
                .requiresConfirmation(false)
                .portMethod("EcommerceQueryPort#searchProducts")
                .llmParameters(List.of("keyword", "category", "limit"))
                .build());
        register(map, CsToolDescriptor.builder()
                .toolCode(GET_PRODUCT_DETAIL)
                .name("商品详情查询")
                .description("按商品 UUID 或 SPU 编码查询商品完整规格、SKU 与售后政策")
                .readOnly(true)
                .requiresBuyerBinding(false)
                .requiresConfirmation(false)
                .portMethod("EcommerceQueryPort#getProductByUuid/getProductBySpuCode")
                .llmParameters(List.of("productUuid", "spuCode"))
                .build());
        register(map, CsToolDescriptor.builder()
                .toolCode(LIST_ORDERS)
                .name("买家订单列表查询")
                .description("查询当前认证买家的近期订单（buyerId 由服务端强制注入，严禁 LLM 传入）")
                .readOnly(true)
                .requiresBuyerBinding(true)
                .requiresConfirmation(false)
                .portMethod("EcommerceQueryPort#listBuyerOrders")
                .llmParameters(List.of("status", "limit"))
                .build());
        register(map, CsToolDescriptor.builder()
                .toolCode(GET_ORDER_DETAIL)
                .name("买家订单详情查询")
                .description("查询当前认证买家的指定订单明细（buyerId 服务端强制注入并校验订单归属）")
                .readOnly(true)
                .requiresBuyerBinding(true)
                .requiresConfirmation(false)
                .portMethod("EcommerceQueryPort#getBuyerOrderDetail")
                .llmParameters(List.of("orderNo"))
                .build());
        register(map, CsToolDescriptor.builder()
                .toolCode(GET_LOGISTICS)
                .name("订单物流轨迹查询")
                .description("查询当前认证买家指定订单的物流节点与异常滞留说明（buyerId 服务端强制注入）")
                .readOnly(true)
                .requiresBuyerBinding(true)
                .requiresConfirmation(false)
                .portMethod("EcommerceQueryPort#getBuyerLogistics")
                .llmParameters(List.of("orderNo"))
                .build());
        register(map, CsToolDescriptor.builder()
                .toolCode(CHECK_AFTER_SALE_ELIGIBILITY)
                .name("售后资格校验")
                .description("校验订单是否满足售后条件及是否触发高风险规则（>500元/超7天/不支持7天无理由）")
                .readOnly(true)
                .requiresBuyerBinding(true)
                .requiresConfirmation(false)
                .portMethod("EcommerceQueryPort#checkAfterSaleEligibility")
                .llmParameters(List.of("orderNo", "afterSaleType", "refundAmount"))
                .build());
        register(map, CsToolDescriptor.builder()
                .toolCode(PREPARE_AFTER_SALE)
                .name("预生成售后确认草稿")
                .description("仅生成带幂等 action_token 的待确认售后草稿与 CARD_ACTION_CONFIRM，不直接落库")
                .readOnly(false)
                .requiresBuyerBinding(true)
                .requiresConfirmation(true)
                .portMethod("CsActionConfirmService#prepareAfterSaleDraft -> EcommerceActionPort#createAfterSale")
                .llmParameters(List.of("orderNo", "afterSaleType", "reason", "refundAmount"))
                .build());
        register(map, CsToolDescriptor.builder()
                .toolCode(PREPARE_CANCEL_ORDER)
                .name("预生成取消订单确认草稿")
                .description("仅生成带幂等 action_token 的取消订单草稿与 CARD_ACTION_CONFIRM，不直接落库")
                .readOnly(false)
                .requiresBuyerBinding(true)
                .requiresConfirmation(true)
                .portMethod("CsActionConfirmService#prepareCancelOrderDraft -> EcommerceActionPort#cancelOrder")
                .llmParameters(List.of("orderNo", "reason"))
                .build());
        register(map, CsToolDescriptor.builder()
                .toolCode(PREPARE_ADDRESS_CHANGE)
                .name("预生成修改地址确认草稿")
                .description("仅生成带幂等 action_token 的修改收货地址草稿与 CARD_ACTION_CONFIRM，不直接落库")
                .readOnly(false)
                .requiresBuyerBinding(true)
                .requiresConfirmation(true)
                .portMethod("CsActionConfirmService#prepareAddressChangeDraft -> EcommerceActionPort#updateOrderShippingAddress")
                .llmParameters(List.of("orderNo", "receiverName", "receiverPhone", "shippingAddress"))
                .build());
        this.descriptors = Collections.unmodifiableMap(map);
    }

    private void register(Map<String, CsToolDescriptor> map, CsToolDescriptor descriptor) {
        map.put(descriptor.getToolCode(), descriptor);
    }

    public List<CsToolDescriptor> listAll() {
        return new ArrayList<>(descriptors.values());
    }

    public CsToolDescriptor get(String toolCode) {
        return toolCode == null ? null : descriptors.get(toolCode.trim());
    }

    /**
     * 解析机器人允许调用的系统级工具集合；若 bot.toolCodes 未配置，则默认开放全部内置工具。
     */
    public Set<String> resolveEnabledToolCodes(CsBot bot) {
        if (bot == null || bot.getToolCodes() == null || !bot.getToolCodes().isArray() || bot.getToolCodes().isEmpty()) {
            return new LinkedHashSet<>(descriptors.keySet());
        }
        Set<String> enabled = new LinkedHashSet<>();
        for (JsonNode item : bot.getToolCodes()) {
            if (item != null && !item.isNull() && StringUtils.isNotBlank(item.asText())) {
                String code = item.asText().trim();
                if (descriptors.containsKey(code)) {
                    enabled.add(code);
                }
            }
        }
        return enabled;
    }

    public boolean isToolEnabled(CsBot bot, String toolCode) {
        return resolveEnabledToolCodes(bot).contains(toolCode);
    }
}
