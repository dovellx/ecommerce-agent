package com.moyz.adi.ecommerce.port;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.moyz.adi.ecommerce.dto.AfterSaleEligibilityResult;
import com.moyz.adi.ecommerce.dto.EcAfterSaleDto;
import com.moyz.adi.ecommerce.dto.EcLogisticsDto;
import com.moyz.adi.ecommerce.dto.EcOrderDto;
import com.moyz.adi.ecommerce.dto.EcProductDto;
import com.moyz.adi.ecommerce.dto.EcProductSearchReq;
import com.moyz.adi.ecommerce.enums.EcAfterSaleTypeEnum;

import java.math.BigDecimal;
import java.util.List;

/**
 * 面向 AI 层与 C 端客服域的统一电商只读查询端口（Port）。
 * <p>
 * 默认实现 {@code LocalEcommercePortAdapter} 对接本地 {@code ec_*} 模拟表；
 * 未来对接真实 ERP/OMS 或远程 MCP Server 时，只需提供新的实现 Bean 替换即可，AI 工具层无需改动。
 * </p>
 * <p>
 * <strong>安全红线</strong>：涉及订单、物流、售后的所有查询必须显式传入服务端认证后的 {@code buyerId}
 * 并做归属校验，严禁由 LLM 参数透传。
 * </p>
 */
public interface EcommerceQueryPort {

    Page<EcProductDto> searchProducts(EcProductSearchReq req, int currentPage, int pageSize);

    EcProductDto getProductByUuid(String productUuid);

    EcProductDto getProductBySpuCode(String spuCode);

    Page<EcOrderDto> listBuyerOrders(String buyerId, String status, int currentPage, int pageSize);

    EcOrderDto getBuyerOrderDetail(String buyerId, String orderNo);

    EcLogisticsDto getBuyerLogistics(String buyerId, String orderNo);

    List<EcAfterSaleDto> listBuyerAfterSales(String buyerId, String orderNo);

    EcAfterSaleDto getBuyerAfterSaleDetail(String buyerId, String afterSaleNo);

    AfterSaleEligibilityResult checkAfterSaleEligibility(String buyerId,
                                                         String orderNo,
                                                         EcAfterSaleTypeEnum type,
                                                         BigDecimal requestedRefundAmount);
}
