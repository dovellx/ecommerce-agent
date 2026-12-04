package com.moyz.adi.ecommerce.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class EcOrderStatusUpdateReq {
    @NotBlank(message = "目标订单状态不能为空")
    private String status;

    private String remark;

    /**
     * 切换为 SHIPPED 时可选指定承运商和单号，不传则自动生成演示运单。
     */
    private String carrierCode;
    private String carrierName;
    private String trackingNo;
}
