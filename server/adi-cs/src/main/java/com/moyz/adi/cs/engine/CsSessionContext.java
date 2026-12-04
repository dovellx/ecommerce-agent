package com.moyz.adi.cs.engine;

import com.moyz.adi.cs.auth.CsVisitorPrincipal;
import com.moyz.adi.cs.entity.CsBot;
import com.moyz.adi.cs.entity.CsSession;
import lombok.Builder;
import lombok.Data;
import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * 服务端单轮对话会话上下文：承载经 {@code CsVisitorAuthFilter} 认证的买家身份（{@code customerId}/{@code buyerId}）、
 * 会话状态、机器人配置、商品/订单上下文与多模态图片附件。
 * <p>
 * <strong>安全强制</strong>：全部电商业务工具仅允许从此上下文读取 {@code buyerId}/{@code customerId}，
 * 严禁由 LLM 入参覆盖或透传。
 * </p>
 */
@Data
@Builder
public class CsSessionContext {
    private CsSession session;
    private CsBot bot;
    private CsVisitorPrincipal visitor;
    private String userMessage;
    @Builder.Default
    private List<String> imageUrls = new ArrayList<>();
    private String contextProductUuid;
    private String contextOrderNo;
    private Long customerMessageId;
    private String customerMessageUuid;

    public Long getCustomerId() {
        return visitor != null ? visitor.getCustomerId() : (session != null ? session.getCustomerId() : null);
    }

    public String getCustomerUuid() {
        return visitor != null ? visitor.getCustomerUuid() : (session != null ? session.getCustomerUuid() : null);
    }

    public String getBuyerId() {
        return visitor != null && StringUtils.isNotBlank(visitor.getExternalBuyerId())
                ? visitor.getExternalBuyerId().trim()
                : null;
    }

    public String getVipLevel() {
        return visitor != null && StringUtils.isNotBlank(visitor.getVipLevel())
                ? visitor.getVipLevel().trim()
                : "NORMAL";
    }

    public boolean hasBoundBuyer() {
        return StringUtils.isNotBlank(getBuyerId());
    }

    public String getSessionUuid() {
        return session != null ? session.getUuid() : null;
    }

    public Long getBotId() {
        return bot != null ? bot.getId() : (session != null ? session.getBotId() : null);
    }

    public String getBotUuid() {
        return bot != null ? bot.getUuid() : (session != null ? session.getBotUuid() : null);
    }
}
