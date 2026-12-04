package com.moyz.adi.ecommerce.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class EcAfterSaleAuditReq {
    @NotBlank(message = "审核目标状态不能为空")
    private String status;

    private String auditRemark;

    private String returnTrackingNo;
}
