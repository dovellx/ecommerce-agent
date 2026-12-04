package com.moyz.adi.ecommerce.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UpdateOrderAddressCmd {
    private String orderNo;
    private String receiverName;
    private String receiverPhone;
    private String shippingAddress;
}
