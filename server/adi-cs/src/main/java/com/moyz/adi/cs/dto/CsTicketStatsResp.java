package com.moyz.adi.cs.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CsTicketStatsResp {

    private long totalCount;

    private long openCount;

    private long assignedCount;

    private long inProgressCount;

    private long pendingCustomerCount;

    private long resolvedCount;

    private long closedCount;

    private long slaBreachedCount;

    private long slaWarningCount;

    private long todayCreatedCount;

    private long todayResolvedCount;
}
