package com.moyz.adi.cs.memory.kafka;

public final class CsBuyerMemoryTopics {

    public static final String EXTRACT = "cs.memory.buyer-extract";
    public static final String DLT = "cs.memory.buyer-extract.dlt";
    public static final String GROUP = "cs-memory-extract";
    public static final int PARTITIONS = 6;

    private CsBuyerMemoryTopics() {
    }
}
