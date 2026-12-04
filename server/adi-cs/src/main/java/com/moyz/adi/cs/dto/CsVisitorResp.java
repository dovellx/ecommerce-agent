package com.moyz.adi.cs.dto;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 访客/买家鉴权与个人信息响应（严格仅暴露 customerUuid，不暴露数据库自增 id）。
 */
@Data
public class CsVisitorResp {
    private String customerUuid;
    private String visitorToken;
    private String externalBuyerId;
    private String nickname;
    private String phoneMasked;
    private String vipLevel;
    private String channel;
    private List<String> tags = new ArrayList<>();
    private LocalDateTime lastActiveTime;
}
