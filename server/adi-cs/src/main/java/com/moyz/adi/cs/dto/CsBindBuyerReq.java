package com.moyz.adi.cs.dto;

import lombok.Data;

@Data
public class CsBindBuyerReq {
    /**
     * 目标电商买家 ID（如 BUYER_1001）；传空字符串或 null 表示解绑回归匿名访客。
     */
    private String externalBuyerId;

    private String nickname;
    private String phoneMasked;
    private String vipLevel;
}
