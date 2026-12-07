package com.moyz.adi.cs.dto;

import com.moyz.adi.ecommerce.dto.EcAfterSaleDto;
import com.moyz.adi.ecommerce.dto.EcOrderDto;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * 坐席工作台右栏会话聚合详情（买家画像/长期记忆 + 订单与售后列表 + 转接轨迹 + AI 摘要）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CsAgentSessionDetailResp {
    private CsSessionResp session;
    private CsVisitorResp customer;
    @Builder.Default
    private List<String> buyerSemanticFacts = new ArrayList<>();
    @Builder.Default
    private List<String> buyerEpisodicEvents = new ArrayList<>();
    @Builder.Default
    private List<EcOrderDto> orders = new ArrayList<>();
    @Builder.Default
    private List<EcAfterSaleDto> afterSales = new ArrayList<>();
    @Builder.Default
    private List<CsTransferLogResp> transferLogs = new ArrayList<>();
    private String aiSummary;
}
