package com.moyz.adi.ecommerce.dto;

import lombok.Data;

import java.math.BigDecimal;

@Data
public class EcProductSearchReq {
    private String keyword;
    private String category;
    private String brand;
    private String status;
    private BigDecimal minPrice;
    private BigDecimal maxPrice;
}
