package com.moyz.adi.cs.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Buyer-memory extraction transport. The default stays {@code async} until a deployment
 * explicitly switches to {@code kafka}.
 */
@Data
@Configuration
@ConfigurationProperties("adi.cs.memory.extract")
public class CsMemoryExtractProperties {

    /**
     * {@code async} keeps the in-process {@code @Async} handoff.
     * {@code kafka} publishes {@code cs.memory.buyer-extract} and consumes it in this process.
     */
    private String transport = "async";

    /**
     * Listener threads. A partition is still owned by one thread, so one customer stays serial.
     */
    private int concurrency = 2;

    /**
     * Delay before a failed model call is retried. Deserialization failures are not retried.
     */
    private long retryIntervalMs = 1000L;

    /**
     * Extra attempts after the first failure. The record then goes to the dead-letter topic.
     */
    private long retryMaxAttempts = 3L;
}
