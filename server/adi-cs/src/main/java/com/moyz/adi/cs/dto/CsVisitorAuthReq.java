package com.moyz.adi.cs.dto;

import lombok.Data;

@Data
public class CsVisitorAuthReq {
    /**
     * 可选：客户端缓存的旧 visitorToken；若有效则续期并复用访客身份，否则签发新令牌。
     */
    private String visitorToken;

    /**
     * 接入渠道：WEB | WIDGET（默认 WEB）
     */
    private String channel;

    /**
     * 可选：访客昵称
     */
    private String nickname;

    /**
     * 可选：演示环境或外部浮窗初始化时直接绑定的电商买家 ID（如 BUYER_1001）
     */
    private String externalBuyerId;
}
