package com.moyz.adi.ecommerce.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * 售后资格校验结果（供 Phase 2 售后 SOP 工作流与二次确认卡判断是否可自助办理或需转人工/建工单）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AfterSaleEligibilityResult {
    private String orderNo;
    private String orderStatus;
    private boolean eligible;
    private boolean within7Days;
    private boolean support7DayReturn;
    private boolean highValueOrder;
    private boolean requiresHumanReview;
    private BigDecimal maxRefundAmount;
    @Builder.Default
    private List<String> reasons = new ArrayList<>();
}
