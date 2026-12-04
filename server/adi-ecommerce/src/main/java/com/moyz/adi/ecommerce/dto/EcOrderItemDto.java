package com.moyz.adi.ecommerce.dto;

import lombok.Data;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;

@Data
public class EcOrderItemDto {
    private String uuid;
    private String orderUuid;
    private String orderNo;
    private String productUuid;
    private String skuUuid;
    private String productTitle;
    private String skuName;
    private JsonNode skuSpecs;
    private String imageUrl;
    private BigDecimal unitPrice;
    private Integer quantity;
    private BigDecimal subtotalAmount;
    private Boolean support7dayReturn;
}
