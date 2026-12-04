package com.moyz.adi.ecommerce.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.moyz.adi.common.enums.ErrorEnum;
import com.moyz.adi.common.exception.BaseException;
import com.moyz.adi.ecommerce.dto.AfterSaleEligibilityResult;
import com.moyz.adi.ecommerce.dto.CancelOrderCmd;
import com.moyz.adi.ecommerce.dto.CreateAfterSaleCmd;
import com.moyz.adi.ecommerce.dto.EcAfterSaleDto;
import com.moyz.adi.ecommerce.dto.EcLogisticsDto;
import com.moyz.adi.ecommerce.dto.EcOrderDto;
import com.moyz.adi.ecommerce.dto.EcOrderSearchReq;
import com.moyz.adi.ecommerce.dto.EcProductDto;
import com.moyz.adi.ecommerce.dto.EcProductSearchReq;
import com.moyz.adi.ecommerce.dto.UpdateOrderAddressCmd;
import com.moyz.adi.ecommerce.enums.EcAfterSaleTypeEnum;
import com.moyz.adi.ecommerce.port.EcommerceActionPort;
import com.moyz.adi.ecommerce.port.EcommerceQueryPort;
import jakarta.annotation.Resource;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;

/**
 * 默认本地模拟电商端口适配实现（对接本地 {@code ec_*} 表）。
 * <p>
 * 未来切换真实 ERP/OMS 或远程 MCP 时，可按条件替换 {@link EcommerceQueryPort}/{@link EcommerceActionPort} Bean。
 * </p>
 */
@Service
public class LocalEcommercePortAdapter implements EcommerceQueryPort, EcommerceActionPort {

    @Resource
    private EcProductService ecProductService;

    @Resource
    private EcOrderService ecOrderService;

    @Resource
    private EcAfterSaleService ecAfterSaleService;

    @Override
    public Page<EcProductDto> searchProducts(EcProductSearchReq req, int currentPage, int pageSize) {
        return ecProductService.search(req, currentPage, pageSize);
    }

    @Override
    public EcProductDto getProductByUuid(String productUuid) {
        return ecProductService.getByUuid(productUuid);
    }

    @Override
    public EcProductDto getProductBySpuCode(String spuCode) {
        return ecProductService.getBySpuCode(spuCode);
    }

    @Override
    public Page<EcOrderDto> listBuyerOrders(String buyerId, String status, int currentPage, int pageSize) {
        if (StringUtils.isBlank(buyerId)) {
            throw new BaseException(ErrorEnum.A_USER_NOT_AUTH.getCode(), "请先绑定买家身份后再查询订单");
        }
        EcOrderSearchReq req = new EcOrderSearchReq();
        req.setBuyerId(buyerId.trim());
        req.setStatus(status);
        return ecOrderService.search(req, currentPage, pageSize);
    }

    @Override
    public EcOrderDto getBuyerOrderDetail(String buyerId, String orderNo) {
        return ecOrderService.getBuyerOrderDetail(buyerId, orderNo);
    }

    @Override
    public EcLogisticsDto getBuyerLogistics(String buyerId, String orderNo) {
        return ecOrderService.getBuyerLogistics(buyerId, orderNo);
    }

    @Override
    public List<EcAfterSaleDto> listBuyerAfterSales(String buyerId, String orderNo) {
        if (StringUtils.isBlank(buyerId)) {
            throw new BaseException(ErrorEnum.A_USER_NOT_AUTH.getCode(), "请先绑定买家身份后再查询售后单");
        }
        return ecAfterSaleService.listByBuyer(buyerId.trim(), orderNo);
    }

    @Override
    public EcAfterSaleDto getBuyerAfterSaleDetail(String buyerId, String afterSaleNo) {
        return ecAfterSaleService.getBuyerAfterSaleByNo(buyerId, afterSaleNo);
    }

    @Override
    public AfterSaleEligibilityResult checkAfterSaleEligibility(String buyerId,
                                                                String orderNo,
                                                                EcAfterSaleTypeEnum type,
                                                                BigDecimal requestedRefundAmount) {
        return ecOrderService.checkAfterSaleEligibility(buyerId, orderNo, type, requestedRefundAmount);
    }

    @Override
    public EcAfterSaleDto createAfterSale(String buyerId, CreateAfterSaleCmd cmd) {
        return ecAfterSaleService.createForBuyer(buyerId, cmd);
    }

    @Override
    public EcOrderDto cancelOrder(String buyerId, CancelOrderCmd cmd) {
        return ecOrderService.cancelOrderForBuyer(buyerId, cmd);
    }

    @Override
    public EcOrderDto updateOrderShippingAddress(String buyerId, UpdateOrderAddressCmd cmd) {
        return ecOrderService.updateShippingAddressForBuyer(buyerId, cmd);
    }
}
