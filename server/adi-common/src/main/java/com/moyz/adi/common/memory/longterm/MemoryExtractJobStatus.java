package com.moyz.adi.common.memory.longterm;

/**
 * Lifecycle of one buyer-message extraction job.
 * Only {@link #DONE} is skipped on a duplicate delivery.
 */
public final class MemoryExtractJobStatus {

    public static final String RECEIVED = "RECEIVED";
    public static final String DONE = "DONE";
    public static final String FAILED = "FAILED";

    private MemoryExtractJobStatus() {
    }
}
