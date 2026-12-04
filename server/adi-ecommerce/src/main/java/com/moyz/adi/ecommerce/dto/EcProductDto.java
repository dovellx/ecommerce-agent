package com.moyz.adi.ecommerce.dto;

import lombok.Data;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 商品对外视图对象（严格仅暴露 uuid / spuCode，不暴露数据库自增 id）。
 */
@Data
public class EcProductDto {
    private String uuid;
    private String spuCode;
    private String title;
    private String category;
    private String brand;
    private BigDecimal price;
    private BigDecimal originalPrice;
    private Integer stock;
    private JsonNode specs;
    private String highlights;
    private JsonNode afterSalePolicy;
    private Boolean support7dayReturn;
    private Integer warrantyMonths;
    private String imageUrl;
    private String status;
    private List<EcProductSkuDto> skus = new ArrayList<>();
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
