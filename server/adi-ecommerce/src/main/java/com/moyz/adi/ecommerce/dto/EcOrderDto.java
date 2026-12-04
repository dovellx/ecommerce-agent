package com.moyz.adi.ecommerce.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 订单对外视图对象（严格仅暴露 uuid / orderNo，不暴露数据库自增 id）。
 */
@Data
public class EcOrderDto {
    private String uuid;
    private String orderNo;
    private String buyerId;
    private String status;
    private BigDecimal totalAmount;
    private BigDecimal payAmount;
    private String receiverName;
    private String receiverPhone;
    private String shippingAddress;
    private String buyerRemark;
    private String cancelReason;
    private LocalDateTime paidAt;
    private LocalDateTime shippedAt;
    private LocalDateTime deliveredAt;
    private LocalDateTime completedAt;
    private LocalDateTime cancelledAt;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private List<EcOrderItemDto> items = new ArrayList<>();
    private EcLogisticsDto logistics;
    private List<EcAfterSaleDto> afterSales = new ArrayList<>();
}
