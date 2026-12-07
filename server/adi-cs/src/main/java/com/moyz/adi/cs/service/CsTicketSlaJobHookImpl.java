package com.moyz.adi.cs.service;

import com.moyz.adi.common.spi.CsTicketSlaJobHook;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;

/**
 * {@link CsTicketSlaJobHook} SPI 实现，使 {@code adi-common} 中的 {@code Jobs.java}
 * 可复用统一分布式锁定时巡检 {@code cs_ticket} SLA 超时与预警。
 */
@Component
public class CsTicketSlaJobHookImpl implements CsTicketSlaJobHook {

    @Resource
    private CsTicketService csTicketService;

    @Override
    public int inspectSlaTimeouts() {
        return csTicketService.inspectSlaTimeouts();
    }
}
