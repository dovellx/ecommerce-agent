package com.moyz.adi.cs.memory.kafka;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

class CsMemoryExtractJobSqlTest {

    @Test
    void migrationDeclaresTheIdempotentJobAndEpisodicLookup() throws Exception {
        Path sql = Path.of("..", "db_migration", "026_cs_memory_extract_job.sql");
        if (!Files.exists(sql)) {
            sql = Path.of("server", "db_migration", "026_cs_memory_extract_job.sql");
        }
        String text = Files.readString(sql);
        assertTrue(text.contains("CREATE TABLE IF NOT EXISTS cs_memory_extract_job"));
        assertTrue(text.contains("CONSTRAINT uk_cs_memory_extract_job_source_msg UNIQUE (source_msg_id)"));
        assertTrue(text.contains("CHECK (status IN ('RECEIVED', 'DONE', 'FAILED'))"));
        assertTrue(text.contains("idx_memory_episodic_source_msg"));
        assertTrue(text.contains("ON CONFLICT (source_msg_id) DO NOTHING")
                || Files.readString(Path.of("src/main/java/com/moyz/adi/cs/mapper/CsMemoryExtractJobMapper.java"))
                .contains("ON CONFLICT (source_msg_id) DO NOTHING"));
    }
}
