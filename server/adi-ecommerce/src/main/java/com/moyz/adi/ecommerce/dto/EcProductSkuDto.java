package com.moyz.adi.ecommerce.dto;

import lombok.Data;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;

/**
 * 商品 SKU 对外视图对象（仅暴露 uuid / productUuid / skuCode）。
 */
@Data
public class EcProductSkuDto {
    private String uuid;
    private String productUuid;
    private String skuCode;
    private String skuName;
    private JsonNode specValues;
    private BigDecimal price;
    private BigDecimal originalPrice;
    private Integer stock;
    private String imageUrl;
    private String status;
}
