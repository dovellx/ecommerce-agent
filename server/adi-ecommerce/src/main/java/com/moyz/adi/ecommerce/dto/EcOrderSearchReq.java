package com.moyz.adi.ecommerce.dto;

import lombok.Data;

@Data
public class EcOrderSearchReq {
    private String orderNo;
    private String buyerId;
    private String status;
    private String receiverPhone;
}
