package com.moyz.adi.ecommerce.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.List;

@Data
public class EcProductSaveReq {
    /**
     * 为空表示新建，非空表示按 uuid 更新。
     */
    private String uuid;

    private String spuCode;

    @NotBlank(message = "商品标题不能为空")
    private String title;

    @NotBlank(message = "商品类目不能为空")
    private String category;

    private String brand;

    @DecimalMin(value = "0.00", message = "价格不能小于 0")
    private BigDecimal price;

    @DecimalMin(value = "0.00", message = "原价不能小于 0")
    private BigDecimal originalPrice;

    @Min(value = 0, message = "库存不能小于 0")
    private Integer stock;

    private JsonNode specs;

    private String highlights;

    private JsonNode afterSalePolicy;

    private String imageUrl;

    private String status;

    private List<EcProductSkuSaveReq> skus;
}
