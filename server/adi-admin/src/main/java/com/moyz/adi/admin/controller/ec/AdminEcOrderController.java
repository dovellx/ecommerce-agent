package com.moyz.adi.admin.controller.ec;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.moyz.adi.common.annotation.RequireRoles;
import com.moyz.adi.common.enums.UserRoleEnum;
import com.moyz.adi.ecommerce.dto.EcLogisticsAdvanceReq;
import com.moyz.adi.ecommerce.dto.EcLogisticsDto;
import com.moyz.adi.ecommerce.dto.EcOrderDto;
import com.moyz.adi.ecommerce.dto.EcOrderSearchReq;
import com.moyz.adi.ecommerce.dto.EcOrderStatusUpdateReq;
import com.moyz.adi.ecommerce.service.EcLogisticsService;
import com.moyz.adi.ecommerce.service.EcOrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "模拟电商-订单与物流管理 | Admin Simulated E-Commerce Orders & Logistics")
@RequireRoles({UserRoleEnum.ADMIN, UserRoleEnum.OPERATOR})
@Validated
@RestController
@RequestMapping("/admin/ec/orders")
public class AdminEcOrderController {

    @Resource
    private EcOrderService ecOrderService;

    @Resource
    private EcLogisticsService ecLogisticsService;

    @Operation(summary = "分页搜索订单 | Search simulated orders")
    @PostMapping("/search")
    public Page<EcOrderDto> search(
            @RequestBody(required = false) EcOrderSearchReq req,
            @RequestParam(defaultValue = "1") @NotNull @Min(1) Integer currentPage,
            @RequestParam(defaultValue = "10") @NotNull @Min(1) Integer pageSize) {
        return ecOrderService.search(req, currentPage, pageSize);
    }

    @Operation(summary = "查询订单详情（含商品明细、物流与售后） | Get order detail by uuid")
    @GetMapping("/{uuid}")
    public EcOrderDto detail(@PathVariable String uuid) {
        return ecOrderService.getDetailByUuid(uuid);
    }

    @Operation(summary = "快捷切换订单状态 | Quick switch order status")
    @PostMapping("/{uuid}/status")
    public EcOrderDto updateStatus(@PathVariable String uuid,
                                   @Valid @RequestBody EcOrderStatusUpdateReq req) {
        return ecOrderService.adminUpdateStatus(uuid, req);
    }

    @Operation(summary = "查看订单物流轨迹 | Get order logistics by orderUuid")
    @GetMapping("/{uuid}/logistics")
    public EcLogisticsDto getLogistics(@PathVariable String uuid) {
        return ecLogisticsService.getDtoByOrderUuid(uuid);
    }

    @Operation(summary = "模拟推进物流轨迹或制造异常件 | Simulate advancing logistics trajectory")
    @PostMapping("/{uuid}/logistics/advance")
    public EcLogisticsDto advanceLogistics(@PathVariable String uuid,
                                           @RequestBody(required = false) EcLogisticsAdvanceReq req) {
        return ecLogisticsService.advanceLogisticsByOrderUuid(uuid, req);
    }
}
