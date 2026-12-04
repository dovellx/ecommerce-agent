package com.moyz.adi.ecommerce.dto;

import lombok.Data;

@Data
public class EcAfterSaleSearchReq {
    private String afterSaleNo;
    private String orderNo;
    private String buyerId;
    private String type;
    private String status;
}
