package com.moyz.adi.ecommerce.dto;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
public class EcLogisticsDto {
    private String uuid;
    private String orderUuid;
    private String orderNo;
    private String carrierCode;
    private String carrierName;
    private String trackingNo;
    private String status;
    private List<EcLogisticsTrackItem> tracks = new ArrayList<>();
    private LocalDateTime estimatedDelivery;
    private String exceptionReason;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
