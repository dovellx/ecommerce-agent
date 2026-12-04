package com.moyz.adi.ecommerce.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import lombok.Data;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;

@Data
public class EcProductSkuSaveReq {
    private String uuid;
    private String skuCode;
    private String skuName;
    private JsonNode specValues;
    @DecimalMin(value = "0.00", message = "SKU 价格不能小于 0")
    private BigDecimal price;
    @DecimalMin(value = "0.00", message = "SKU 原价不能小于 0")
    private BigDecimal originalPrice;
    @Min(value = 0, message = "SKU 库存不能小于 0")
    private Integer stock;
    private String imageUrl;
    private String status;
}
