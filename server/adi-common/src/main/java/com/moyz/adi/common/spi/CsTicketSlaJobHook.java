package com.moyz.adi.common.spi;

/**
 * SPI hook invoked by {@link com.moyz.adi.common.base.Jobs} to inspect customer-service
 * ticket SLA deadlines and emit overdue/near-deadline alerts without introducing a circular
 * dependency from {@code adi-common} to {@code adi-cs}.
 */
public interface CsTicketSlaJobHook {

    /**
     * Scan active tickets and process SLA warnings/breaches.
     *
     * @return number of tickets newly marked as warned or breached
     */
    int inspectSlaTimeouts();
}
