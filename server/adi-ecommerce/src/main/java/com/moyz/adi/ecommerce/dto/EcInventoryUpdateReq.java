package com.moyz.adi.ecommerce.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

@Data
public class EcInventoryUpdateReq {
    /**
     * 商品级状态与库存（无 SKU 更新时可直接调整商品库存/价格/状态）
     */
    @DecimalMin(value = "0.00", message = "价格不能小于 0")
    private BigDecimal price;

    @Min(value = 0, message = "库存不能小于 0")
    private Integer stock;

    private String status;

    private List<SkuItem> skus;

    @Data
    public static class SkuItem {
        private String skuUuid;
        @DecimalMin(value = "0.00", message = "SKU 价格不能小于 0")
        private BigDecimal price;
        @Min(value = 0, message = "SKU 库存不能小于 0")
        private Integer stock;
        private String status;
    }
}
