package com.moyz.adi.admin.controller.ec;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.moyz.adi.common.annotation.RequireRoles;
import com.moyz.adi.common.base.ThreadContext;
import com.moyz.adi.common.entity.User;
import com.moyz.adi.common.enums.UserRoleEnum;
import com.moyz.adi.ecommerce.dto.EcAfterSaleAuditReq;
import com.moyz.adi.ecommerce.dto.EcAfterSaleDto;
import com.moyz.adi.ecommerce.dto.EcAfterSaleSearchReq;
import com.moyz.adi.ecommerce.service.EcAfterSaleService;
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

@Tag(name = "模拟电商-售后单审核管理 | Admin Simulated E-Commerce After-Sales")
@RequireRoles({UserRoleEnum.ADMIN, UserRoleEnum.OPERATOR})
@Validated
@RestController
@RequestMapping("/admin/ec/after-sales")
public class AdminEcAfterSaleController {

    @Resource
    private EcAfterSaleService ecAfterSaleService;

    @Operation(summary = "分页搜索售后单 | Search after-sale records")
    @PostMapping("/search")
    public Page<EcAfterSaleDto> search(
            @RequestBody(required = false) EcAfterSaleSearchReq req,
            @RequestParam(defaultValue = "1") @NotNull @Min(1) Integer currentPage,
            @RequestParam(defaultValue = "10") @NotNull @Min(1) Integer pageSize) {
        return ecAfterSaleService.search(req, currentPage, pageSize);
    }

    @Operation(summary = "查看售后单详情 | Get after-sale detail by uuid")
    @GetMapping("/{uuid}")
    public EcAfterSaleDto detail(@PathVariable String uuid) {
        return ecAfterSaleService.getByUuid(uuid);
    }

    @Operation(summary = "审核或流转售后单状态 | Audit after-sale application")
    @PostMapping("/{uuid}/audit")
    public EcAfterSaleDto audit(@PathVariable String uuid,
                                @Valid @RequestBody EcAfterSaleAuditReq req) {
        User currentUser = ThreadContext.getCurrentUser();
        String auditorName = currentUser != null ? currentUser.getName() : "admin";
        return ecAfterSaleService.audit(uuid, req, auditorName);
    }
}
