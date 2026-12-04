package com.moyz.adi.cs.auth;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 服务端线程内认证后的 C 端访客/买家主体（仅内部上下文与 Redis 缓存使用，不直接对外序列化暴露 customerId）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CsVisitorPrincipal {
    private Long customerId;
    private String customerUuid;
    private String visitorToken;
    private String externalBuyerId;
    private String nickname;
    private String phoneMasked;
    private String vipLevel;
    private String channel;
}
