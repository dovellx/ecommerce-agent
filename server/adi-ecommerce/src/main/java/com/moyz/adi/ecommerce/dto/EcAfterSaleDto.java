package com.moyz.adi.ecommerce.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
public class EcAfterSaleDto {
    private String uuid;
    private String afterSaleNo;
    private String orderUuid;
    private String orderNo;
    private String buyerId;
    private String type;
    private String reason;
    private BigDecimal refundAmount;
    private List<String> evidenceImages = new ArrayList<>();
    private String status;
    private String returnTrackingNo;
    private String auditRemark;
    private String auditedBy;
    private LocalDateTime auditedAt;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
