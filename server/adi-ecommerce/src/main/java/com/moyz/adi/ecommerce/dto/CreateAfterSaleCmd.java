package com.moyz.adi.ecommerce.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateAfterSaleCmd {
    private String orderNo;
    private String type;
    private String reason;
    private BigDecimal refundAmount;
    @Builder.Default
    private List<String> evidenceImages = new ArrayList<>();
}
