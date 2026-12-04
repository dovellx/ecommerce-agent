package com.moyz.adi.cs.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CsDemoBuyerResp {
    private String customerUuid;
    private String externalBuyerId;
    private String nickname;
    private String phoneMasked;
    private String vipLevel;
    @Builder.Default
    private List<String> tags = new ArrayList<>();
    private String scenarioHint;
}
