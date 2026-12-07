package com.moyz.adi.cs.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CsTicketAssigneeResp {

    private String userUuid;

    private String displayName;

    private String role;

    private String workStatus;
}
