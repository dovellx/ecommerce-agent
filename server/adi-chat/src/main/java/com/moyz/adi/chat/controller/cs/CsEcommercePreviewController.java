package com.moyz.adi.chat.controller.cs;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.moyz.adi.cs.auth.CsVisitorContext;
import com.moyz.adi.ecommerce.dto.EcAfterSaleDto;
import com.moyz.adi.ecommerce.dto.EcLogisticsDto;
import com.moyz.adi.ecommerce.dto.EcOrderDto;
import com.moyz.adi.ecommerce.dto.EcProductDto;
import com.moyz.adi.ecommerce.dto.EcProductSearchReq;
import com.moyz.adi.ecommerce.port.EcommerceQueryPort;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.constraints.Min;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * C 端模拟商城体验只读接口（直接经由 {@link EcommerceQueryPort} 查询，订单/物流/售后强制取服务端绑定的 buyerId 防越权）。
 */
@Tag(name = "C端模拟商城体验数据 | CS Simulated Storefront Preview")
@Validated
@RestController
@RequestMapping("/cs/api/ec")
public class CsEcommercePreviewController {

    @Resource
    private EcommerceQueryPort ecommerceQueryPort;

    @Operation(summary = "浏览模拟商城商品列表 | Browse simulated products")
    @GetMapping("/products")
    public Page<EcProductDto> listProducts(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String category,
            @RequestParam(defaultValue = "1") @Min(1) Integer currentPage,
            @RequestParam(defaultValue = "20") @Min(1) Integer pageSize) {
        EcProductSearchReq req = new EcProductSearchReq();
        req.setKeyword(keyword);
        req.setCategory(category);
        req.setStatus("ON_SALE");
        return ecommerceQueryPort.searchProducts(req, currentPage, pageSize);
    }

    @Operation(summary = "查询商品详情 | Get product detail by productUuid")
    @GetMapping("/products/{productUuid}")
    public EcProductDto getProduct(@PathVariable String productUuid) {
        return ecommerceQueryPort.getProductByUuid(productUuid);
    }

    @Operation(summary = "查询当前绑定买家的订单列表 | List bound buyer orders")
    @GetMapping("/orders")
    public Page<EcOrderDto> listMyOrders(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") @Min(1) Integer currentPage,
            @RequestParam(defaultValue = "20") @Min(1) Integer pageSize) {
        String buyerId = CsVisitorContext.requireBoundBuyerId();
        return ecommerceQueryPort.listBuyerOrders(buyerId, status, currentPage, pageSize);
    }

    @Operation(summary = "查询当前绑定买家的订单详情 | Get bound buyer order detail")
    @GetMapping("/orders/{orderNo}")
    public EcOrderDto getMyOrder(@PathVariable String orderNo) {
        String buyerId = CsVisitorContext.requireBoundBuyerId();
        return ecommerceQueryPort.getBuyerOrderDetail(buyerId, orderNo);
    }

    @Operation(summary = "查询当前绑定买家的物流轨迹 | Get bound buyer order logistics")
    @GetMapping("/orders/{orderNo}/logistics")
    public EcLogisticsDto getMyLogistics(@PathVariable String orderNo) {
        String buyerId = CsVisitorContext.requireBoundBuyerId();
        return ecommerceQueryPort.getBuyerLogistics(buyerId, orderNo);
    }

    @Operation(summary = "查询当前绑定买家的售后单列表 | List bound buyer after-sales")
    @GetMapping("/after-sales")
    public List<EcAfterSaleDto> listMyAfterSales(@RequestParam(required = false) String orderNo) {
        String buyerId = CsVisitorContext.requireBoundBuyerId();
        return ecommerceQueryPort.listBuyerAfterSales(buyerId, orderNo);
    }
}
