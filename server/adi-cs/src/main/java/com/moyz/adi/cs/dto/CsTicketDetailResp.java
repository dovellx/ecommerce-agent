package com.moyz.adi.cs.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CsTicketDetailResp {

    private CsTicketResp ticket;

    private List<CsTicketLogResp> logs;

    private List<String> allowedNextStatuses;
}
