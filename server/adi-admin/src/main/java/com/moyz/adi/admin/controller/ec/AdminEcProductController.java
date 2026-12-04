package com.moyz.adi.admin.controller.ec;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.moyz.adi.common.annotation.RequireRoles;
import com.moyz.adi.common.enums.UserRoleEnum;
import com.moyz.adi.ecommerce.dto.EcInventoryUpdateReq;
import com.moyz.adi.ecommerce.dto.EcProductDto;
import com.moyz.adi.ecommerce.dto.EcProductSaveReq;
import com.moyz.adi.ecommerce.dto.EcProductSearchReq;
import com.moyz.adi.ecommerce.service.EcProductService;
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

@Tag(name = "模拟电商-商品与库存管理 | Admin Simulated E-Commerce Products")
@RequireRoles({UserRoleEnum.ADMIN, UserRoleEnum.OPERATOR})
@Validated
@RestController
@RequestMapping("/admin/ec/products")
public class AdminEcProductController {

    @Resource
    private EcProductService ecProductService;

    @Operation(summary = "分页搜索商品列表 | Search simulated products")
    @PostMapping("/search")
    public Page<EcProductDto> search(
            @RequestBody(required = false) EcProductSearchReq req,
            @RequestParam(defaultValue = "1") @NotNull @Min(1) Integer currentPage,
            @RequestParam(defaultValue = "10") @NotNull @Min(1) Integer pageSize) {
        return ecProductService.search(req, currentPage, pageSize);
    }

    @Operation(summary = "查看商品与 SKU 详情 | Get product detail by uuid")
    @GetMapping("/{uuid}")
    public EcProductDto detail(@PathVariable String uuid) {
        return ecProductService.getByUuid(uuid);
    }

    @Operation(summary = "新增或编辑商品 | Create or update product")
    @PostMapping("/save")
    public EcProductDto save(@Valid @RequestBody EcProductSaveReq req) {
        return ecProductService.saveOrUpdateProduct(req);
    }

    @Operation(summary = "快捷更新商品及 SKU 库存/价格/状态 | Update product & SKU inventory")
    @PostMapping("/{uuid}/inventory")
    public EcProductDto updateInventory(@PathVariable String uuid,
                                        @Valid @RequestBody EcInventoryUpdateReq req) {
        return ecProductService.updateInventory(uuid, req);
    }

    @Operation(summary = "软删除商品 | Soft delete product by uuid")
    @PostMapping("/del/{uuid}")
    public boolean delete(@PathVariable String uuid) {
        return ecProductService.softDelete(uuid);
    }
}
