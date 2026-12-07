package com.moyz.adi.cs.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 客服运营大盘汇总指标与多维趋势数据（供 admin-web ECharts 看板消费）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CsAnalyticsOverviewResp {

    private int days;

    // 会话与解决率指标
    private long totalSessions;
    private long aiResolvedSessions;
    private double aiResolutionRate;
    private long handoffSessions;
    private double handoffRate;
    private long activeSessions;
    private long closedSessions;

    // 响应与处理效率指标
    private long avgFirstResponseMs;
    private long avgHandleTimeSeconds;

    // 满意度 CSAT 指标
    private double csatAvgScore;
    private long csatTotalCount;
    private double csatPositiveRate;
    private List<CsatBucket> csatDistribution;

    // 工单与 SLA 指标
    private long totalTickets;
    private long openTickets;
    private long resolvedTickets;
    private long slaBreachedTickets;
    private double ticketResolutionRate;
    private double ticketSlaComplianceRate;

    // LLM Token 消耗与单会话成本
    private long totalInputTokens;
    private long totalOutputTokens;
    private long totalTokens;
    private long avgTokensPerSession;
    private double estimatedTokenCostYuan;
    private double costPerSessionYuan;

    // ECharts 趋势与分布明细
    private List<DailyTrendItem> dailyTrends;
    private List<NameValueItem> intentDistribution;
    private List<NameValueItem> ticketCategoryDistribution;
    private List<NameValueItem> skillGroupDistribution;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CsatBucket {
        private int score;
        private long count;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DailyTrendItem {
        private String date;
        private long totalSessions;
        private long aiResolvedSessions;
        private long handoffSessions;
        private long ticketCreated;
        private long avgFrtMs;
        private long totalTokens;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class NameValueItem {
        private String name;
        private String label;
        private long value;
    }
}
