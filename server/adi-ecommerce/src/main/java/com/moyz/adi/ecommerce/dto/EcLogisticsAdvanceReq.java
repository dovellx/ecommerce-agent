package com.moyz.adi.ecommerce.dto;

import lombok.Data;

@Data
public class EcLogisticsAdvanceReq {
    /**
     * 可选目标状态：IN_TRANSIT | OUT_FOR_DELIVERY | DELIVERED | EXCEPTION。
     * 为空时按当前物流状态自动推进到下一标准节点。
     */
    private String status;

    private String location;

    private String description;

    private String exceptionReason;
}
