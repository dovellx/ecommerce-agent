-- ============================================================
-- Buyer long-term memory extraction job (cs_memory_extract_job)
-- 买家长期记忆提取任务：按买家消息幂等，Kafka 与 @Async 共用
-- Idempotent. Safe to re-run.
-- ============================================================

CREATE TABLE IF NOT EXISTS cs_memory_extract_job
(
    id                bigserial primary key,
    uuid              varchar(32)  default ''                not null,
    source_msg_id     bigint                                 not null,
    customer_id       bigint       default 0                 not null,
    bot_id            bigint       default 0                 not null,
    status            varchar(16)  default 'RECEIVED'        not null,
    extract_json      text         default ''                not null,
    actions_json      text         default ''                not null,
    semantic_applied  boolean      default false             not null,
    error_msg         varchar(1000) default ''               not null,
    create_time       timestamp    default CURRENT_TIMESTAMP not null,
    update_time       timestamp    default CURRENT_TIMESTAMP not null,
    is_deleted        boolean      default false             not null,
    CONSTRAINT uk_cs_memory_extract_job_source_msg UNIQUE (source_msg_id),
    CONSTRAINT chk_cs_memory_extract_job_status CHECK (status IN ('RECEIVED', 'DONE', 'FAILED'))
);

COMMENT ON TABLE cs_memory_extract_job IS 'Idempotent buyer-memory extraction job shared by the in-process async path and the Kafka consumer';
COMMENT ON COLUMN cs_memory_extract_job.source_msg_id IS 'Buyer message id. Unique. Messages with id <= 0 are not enqueued';
COMMENT ON COLUMN cs_memory_extract_job.customer_id IS 'Buyer customer id. Also the Kafka partition key';
COMMENT ON COLUMN cs_memory_extract_job.bot_id IS 'Owning bot id; 0 when the turn has no bot';
COMMENT ON COLUMN cs_memory_extract_job.status IS 'RECEIVED | DONE | FAILED';
COMMENT ON COLUMN cs_memory_extract_job.extract_json IS 'First-model extraction. Non-blank skips that model on retry';
COMMENT ON COLUMN cs_memory_extract_job.actions_json IS 'Second-model merge actions plus candidate id map. Non-blank skips that model on retry';
COMMENT ON COLUMN cs_memory_extract_job.semantic_applied IS 'Whether the saved merge actions have been committed';
COMMENT ON COLUMN cs_memory_extract_job.error_msg IS 'Last failure reason';

CREATE UNIQUE INDEX IF NOT EXISTS uk_cs_memory_extract_job_uuid ON cs_memory_extract_job (uuid);
CREATE INDEX IF NOT EXISTS idx_cs_memory_extract_job_customer ON cs_memory_extract_job (customer_id, create_time DESC);

DROP TRIGGER IF EXISTS trigger_cs_memory_extract_job_update_time ON cs_memory_extract_job;
CREATE TRIGGER trigger_cs_memory_extract_job_update_time
    BEFORE UPDATE
    ON cs_memory_extract_job
    FOR EACH ROW
EXECUTE PROCEDURE update_modified_column();

-- Episodic replace-by-source looks up every alive row for one buyer message.
CREATE INDEX IF NOT EXISTS idx_memory_episodic_source_msg
    ON adi_character_memory_episodic (source_msg_id)
    WHERE NOT is_deleted;
