-- ============================================================
-- Phase 1: Customer Service core domain tables (cs_*)
-- 智能客服核心表结构（机器人配置、访客/买家身份、会话、消息、坐席档案、快捷短语、转接日志）
-- Follows docs/cn/dev/database.md:
--   id (bigserial), uuid (varchar(32) UUIDv7 no dashes),
--   create_time, update_time (BEFORE UPDATE trigger), is_deleted
-- ============================================================

-- 1. cs_bot: customer service bot global configuration
CREATE TABLE IF NOT EXISTS cs_bot
(
    id                       bigserial primary key,
    uuid                     varchar(32)  default ''                not null,
    name                     varchar(120) default ''                not null,
    avatar                   varchar(512) default ''                not null,
    welcome_message          text         default ''                not null,
    quick_questions          jsonb        default '[]'              not null,
    system_prompt            text         default ''                not null,
    chat_model_id            bigint       default 0                 not null,
    fast_model_id            bigint       default 0                 not null,
    kb_ids                   varchar(512) default ''                not null,
    kb_uuids                 jsonb        default '[]'              not null,
    tool_codes               jsonb        default '[]'              not null,
    after_sale_workflow_uuid varchar(32)  default ''                not null,
    handoff_policy           jsonb        default '{}'              not null,
    guardrail_config         jsonb        default '{}'              not null,
    is_default               boolean      default false             not null,
    is_enable                boolean      default true              not null,
    create_time              timestamp    default CURRENT_TIMESTAMP not null,
    update_time              timestamp    default CURRENT_TIMESTAMP not null,
    is_deleted               boolean      default false             not null
);

COMMENT ON TABLE cs_bot IS 'Customer service AI bot configuration';
COMMENT ON COLUMN cs_bot.uuid IS 'Public bot UUID (UUIDv7, 32 chars without dashes)';
COMMENT ON COLUMN cs_bot.quick_questions IS 'Recommended starter questions JSONB string array';
COMMENT ON COLUMN cs_bot.chat_model_id IS 'Primary chat model id (adi_ai_model.id)';
COMMENT ON COLUMN cs_bot.fast_model_id IS 'Lightweight model id for classification/summary (adi_ai_model.id)';
COMMENT ON COLUMN cs_bot.kb_ids IS 'Comma-separated bound knowledge base internal ids';
COMMENT ON COLUMN cs_bot.kb_uuids IS 'Bound knowledge base UUIDs JSONB array';
COMMENT ON COLUMN cs_bot.tool_codes IS 'Enabled built-in/MCP tool codes JSONB array';
COMMENT ON COLUMN cs_bot.after_sale_workflow_uuid IS 'Bound LangGraph4j after-sale SOP workflow UUID';
COMMENT ON COLUMN cs_bot.handoff_policy IS 'Human handoff rules JSONB (low_score_threshold, max_dislikes, high_value_threshold, etc.)';
COMMENT ON COLUMN cs_bot.guardrail_config IS 'Guardrail & sensitive word policy JSONB';

CREATE UNIQUE INDEX IF NOT EXISTS uk_cs_bot_uuid ON cs_bot (uuid);
CREATE INDEX IF NOT EXISTS idx_cs_bot_default_enable ON cs_bot (is_default, is_enable);

DROP TRIGGER IF EXISTS trigger_cs_bot_update_time ON cs_bot;
CREATE TRIGGER trigger_cs_bot_update_time
    BEFORE UPDATE
    ON cs_bot
    FOR EACH ROW
EXECUTE PROCEDURE update_modified_column();


-- 2. cs_customer: visitor / bound e-commerce buyer identity
CREATE TABLE IF NOT EXISTS cs_customer
(
    id                bigserial primary key,
    uuid              varchar(32)  default ''                not null,
    visitor_token     varchar(64)  default ''                not null,
    external_buyer_id varchar(64)  default ''                not null,
    nickname          varchar(120) default ''                not null,
    phone_masked      varchar(32)  default ''                not null,
    vip_level         varchar(32)  default 'NORMAL'          not null,
    channel           varchar(32)  default 'WEB'             not null,
    tags              jsonb        default '[]'              not null,
    last_active_time  timestamp    default CURRENT_TIMESTAMP not null,
    create_time       timestamp    default CURRENT_TIMESTAMP not null,
    update_time       timestamp    default CURRENT_TIMESTAMP not null,
    is_deleted        boolean      default false             not null,
    CONSTRAINT chk_cs_customer_vip_level CHECK (vip_level IN ('NORMAL', 'SILVER', 'GOLD', 'VIP')),
    CONSTRAINT chk_cs_customer_channel CHECK (channel IN ('WEB', 'WIDGET'))
);

COMMENT ON TABLE cs_customer IS 'Customer service visitor and e-commerce buyer identity';
COMMENT ON COLUMN cs_customer.uuid IS 'Public customer UUID (UUIDv7, 32 chars without dashes)';
COMMENT ON COLUMN cs_customer.visitor_token IS 'Cryptographic random visitor session token (not sequential)';
COMMENT ON COLUMN cs_customer.external_buyer_id IS 'Bound e-commerce buyer id (e.g. BUYER_1001); empty for anonymous visitors';
COMMENT ON COLUMN cs_customer.vip_level IS 'Buyer tier: NORMAL | SILVER | GOLD | VIP';
COMMENT ON COLUMN cs_customer.channel IS 'Access channel: WEB | WIDGET';
COMMENT ON COLUMN cs_customer.tags IS 'Buyer profile tags JSONB array';

CREATE UNIQUE INDEX IF NOT EXISTS uk_cs_customer_uuid ON cs_customer (uuid);
CREATE UNIQUE INDEX IF NOT EXISTS uk_cs_customer_visitor_token ON cs_customer (visitor_token) WHERE visitor_token <> '';
CREATE INDEX IF NOT EXISTS idx_cs_customer_external_buyer_id ON cs_customer (external_buyer_id);

DROP TRIGGER IF EXISTS trigger_cs_customer_update_time ON cs_customer;
CREATE TRIGGER trigger_cs_customer_update_time
    BEFORE UPDATE
    ON cs_customer
    FOR EACH ROW
EXECUTE PROCEDURE update_modified_column();


-- 3. cs_session: customer service conversation session
CREATE TABLE IF NOT EXISTS cs_session
(
    id                   bigserial primary key,
    uuid                 varchar(32)   default ''                not null,
    bot_id               bigint        default 0                 not null,
    bot_uuid             varchar(32)   default ''                not null,
    customer_id          bigint        default 0                 not null,
    customer_uuid        varchar(32)   default ''                not null,
    title                varchar(200)  default ''                not null,
    status               varchar(32)   default 'AI_SERVING'      not null,
    skill_group          varchar(32)   default 'GENERAL'         not null,
    assigned_agent_id    bigint        default 0                 not null,
    assigned_agent_uuid  varchar(32)   default ''                not null,
    intent_category      varchar(64)   default ''                not null,
    sentiment_score      numeric(4, 2) default 0.00              not null,
    context_product_uuid varchar(32)   default ''                not null,
    context_order_no     varchar(64)   default ''                not null,
    ai_summary           text          default ''                not null,
    handoff_reason       varchar(255)  default ''                not null,
    csat_score           smallint,
    csat_comment         varchar(500)  default ''                not null,
    first_response_ms    int           default 0                 not null,
    last_message_time    timestamp     default CURRENT_TIMESTAMP not null,
    closed_at            timestamp,
    create_time          timestamp     default CURRENT_TIMESTAMP not null,
    update_time          timestamp     default CURRENT_TIMESTAMP not null,
    is_deleted           boolean       default false             not null,
    CONSTRAINT chk_cs_session_status CHECK (status IN ('AI_SERVING', 'QUEUING', 'AGENT_SERVING', 'CLOSED')),
    CONSTRAINT chk_cs_session_csat CHECK (csat_score IS NULL OR (csat_score >= 1 AND csat_score <= 5))
);

COMMENT ON TABLE cs_session IS 'Customer service conversation session';
COMMENT ON COLUMN cs_session.uuid IS 'Public session UUID (UUIDv7, 32 chars without dashes)';
COMMENT ON COLUMN cs_session.status IS 'Session lifecycle state: AI_SERVING | QUEUING | AGENT_SERVING | CLOSED';
COMMENT ON COLUMN cs_session.skill_group IS 'Routing skill group: GENERAL | PRE_SALE | AFTER_SALE | VIP';
COMMENT ON COLUMN cs_session.context_product_uuid IS 'Product UUID attached from storefront or widget entry';
COMMENT ON COLUMN cs_session.context_order_no IS 'Order number attached from storefront or widget entry';
COMMENT ON COLUMN cs_session.csat_score IS 'Customer satisfaction rating 1-5 after session close';

CREATE UNIQUE INDEX IF NOT EXISTS uk_cs_session_uuid ON cs_session (uuid);
CREATE INDEX IF NOT EXISTS idx_cs_session_customer ON cs_session (customer_id, last_message_time DESC);
CREATE INDEX IF NOT EXISTS idx_cs_session_customer_uuid ON cs_session (customer_uuid, last_message_time DESC);
CREATE INDEX IF NOT EXISTS idx_cs_session_status_agent ON cs_session (status, assigned_agent_id);

DROP TRIGGER IF EXISTS trigger_cs_session_update_time ON cs_session;
CREATE TRIGGER trigger_cs_session_update_time
    BEFORE UPDATE
    ON cs_session
    FOR EACH ROW
EXECUTE PROCEDURE update_modified_column();


-- 4. cs_message: unified message persistence (text, media, rich cards, system events)
CREATE TABLE IF NOT EXISTS cs_message
(
    id           bigserial primary key,
    uuid         varchar(32)   default ''                not null,
    session_id   bigint        default 0                 not null,
    session_uuid varchar(32)   default ''                not null,
    sender_type  varchar(32)   default 'CUSTOMER'        not null,
    sender_id    bigint        default 0                 not null,
    sender_uuid  varchar(32)   default ''                not null,
    msg_type     varchar(32)   default 'TEXT'            not null,
    content      text          default ''                not null,
    payload      jsonb         default '{}'              not null,
    ref_sources  jsonb         default '[]'              not null,
    tool_calls   jsonb         default '[]'              not null,
    feedback     varchar(16)   default 'NONE'            not null,
    is_hit_kb    boolean       default false             not null,
    kb_top_score numeric(5, 4) default 0.0000            not null,
    create_time  timestamp     default CURRENT_TIMESTAMP not null,
    update_time  timestamp     default CURRENT_TIMESTAMP not null,
    is_deleted   boolean       default false             not null,
    CONSTRAINT chk_cs_message_sender_type CHECK (sender_type IN ('CUSTOMER', 'AI', 'AGENT', 'SYSTEM')),
    CONSTRAINT chk_cs_message_msg_type CHECK (msg_type IN (
        'TEXT', 'IMAGE', 'AUDIO', 'CARD_PRODUCT', 'CARD_ORDER', 'CARD_LOGISTICS',
        'CARD_ACTION_CONFIRM', 'CARD_CSAT', 'SYSTEM_EVENT'
    )),
    CONSTRAINT chk_cs_message_feedback CHECK (feedback IN ('NONE', 'LIKE', 'DISLIKE'))
);

COMMENT ON TABLE cs_message IS 'Unified customer service conversation messages';
COMMENT ON COLUMN cs_message.uuid IS 'Public message UUID (UUIDv7, 32 chars without dashes)';
COMMENT ON COLUMN cs_message.sender_type IS 'Sender role: CUSTOMER | AI | AGENT | SYSTEM';
COMMENT ON COLUMN cs_message.msg_type IS 'Message type: TEXT | IMAGE | AUDIO | CARD_PRODUCT | CARD_ORDER | CARD_LOGISTICS | CARD_ACTION_CONFIRM | CARD_CSAT | SYSTEM_EVENT';
COMMENT ON COLUMN cs_message.payload IS 'Structured rich card or media payload JSONB';
COMMENT ON COLUMN cs_message.ref_sources IS 'RAG knowledge reference sources JSONB array';
COMMENT ON COLUMN cs_message.tool_calls IS 'Executed business/MCP tool trace JSONB array';
COMMENT ON COLUMN cs_message.feedback IS 'Buyer rating on AI message: NONE | LIKE | DISLIKE';

CREATE UNIQUE INDEX IF NOT EXISTS uk_cs_message_uuid ON cs_message (uuid);
CREATE INDEX IF NOT EXISTS idx_cs_message_session_id ON cs_message (session_id, id);
CREATE INDEX IF NOT EXISTS idx_cs_message_session_uuid ON cs_message (session_uuid, id);
CREATE INDEX IF NOT EXISTS idx_cs_message_feedback_kb ON cs_message (feedback, is_hit_kb);

DROP TRIGGER IF EXISTS trigger_cs_message_update_time ON cs_message;
CREATE TRIGGER trigger_cs_message_update_time
    BEFORE UPDATE
    ON cs_message
    FOR EACH ROW
EXECUTE PROCEDURE update_modified_column();


-- 5. cs_agent_profile: human agent profile, skills, and live load capacity
CREATE TABLE IF NOT EXISTS cs_agent_profile
(
    id             bigserial primary key,
    uuid           varchar(32)  default ''                not null,
    user_id        bigint       default 0                 not null,
    user_uuid      varchar(32)  default ''                not null,
    display_name   varchar(120) default ''                not null,
    work_status    varchar(32)  default 'OFFLINE'         not null,
    skill_groups   jsonb        default '[]'              not null,
    max_concurrent int          default 5                 not null,
    current_load   int          default 0                 not null,
    last_heartbeat timestamp,
    create_time    timestamp    default CURRENT_TIMESTAMP not null,
    update_time    timestamp    default CURRENT_TIMESTAMP not null,
    is_deleted     boolean      default false             not null,
    CONSTRAINT chk_cs_agent_work_status CHECK (work_status IN ('ONLINE', 'BUSY', 'BREAK', 'OFFLINE')),
    CONSTRAINT chk_cs_agent_concurrent CHECK (max_concurrent >= 1 AND current_load >= 0)
);

COMMENT ON TABLE cs_agent_profile IS 'Human customer service agent profile and concurrency load';
COMMENT ON COLUMN cs_agent_profile.uuid IS 'Public agent profile UUID (UUIDv7, 32 chars without dashes)';
COMMENT ON COLUMN cs_agent_profile.user_id IS 'Bound staff user internal id (adi_user.id)';
COMMENT ON COLUMN cs_agent_profile.user_uuid IS 'Bound staff user UUID (adi_user.uuid)';
COMMENT ON COLUMN cs_agent_profile.work_status IS 'Agent work status: ONLINE | BUSY | BREAK | OFFLINE';
COMMENT ON COLUMN cs_agent_profile.skill_groups IS 'Agent skill groups JSONB array (e.g. ["PRE_SALE","AFTER_SALE","VIP"])';

CREATE UNIQUE INDEX IF NOT EXISTS uk_cs_agent_profile_uuid ON cs_agent_profile (uuid);
CREATE UNIQUE INDEX IF NOT EXISTS uk_cs_agent_profile_user_id ON cs_agent_profile (user_id);
CREATE INDEX IF NOT EXISTS idx_cs_agent_profile_status ON cs_agent_profile (work_status);

DROP TRIGGER IF EXISTS trigger_cs_agent_profile_update_time ON cs_agent_profile;
CREATE TRIGGER trigger_cs_agent_profile_update_time
    BEFORE UPDATE
    ON cs_agent_profile
    FOR EACH ROW
EXECUTE PROCEDURE update_modified_column();


-- 6. cs_quick_reply: global & personal quick reply templates for agents
CREATE TABLE IF NOT EXISTS cs_quick_reply
(
    id              bigserial primary key,
    uuid            varchar(32)  default ''                not null,
    category        varchar(64)  default ''                not null,
    shortcut        varchar(64)  default ''                not null,
    title           varchar(120) default ''                not null,
    content         text         default ''                not null,
    scope           varchar(32)  default 'GLOBAL'          not null,
    owner_user_id   bigint       default 0                 not null,
    owner_user_uuid varchar(32)  default ''                not null,
    use_count       int          default 0                 not null,
    create_time     timestamp    default CURRENT_TIMESTAMP not null,
    update_time     timestamp    default CURRENT_TIMESTAMP not null,
    is_deleted      boolean      default false             not null,
    CONSTRAINT chk_cs_quick_reply_scope CHECK (scope IN ('GLOBAL', 'PERSONAL')),
    CONSTRAINT chk_cs_quick_reply_use_count CHECK (use_count >= 0)
);

COMMENT ON TABLE cs_quick_reply IS 'Agent quick reply snippet library';
COMMENT ON COLUMN cs_quick_reply.uuid IS 'Public quick reply UUID (UUIDv7, 32 chars without dashes)';
COMMENT ON COLUMN cs_quick_reply.shortcut IS 'Shortcut trigger command, e.g. /fh, /th';
COMMENT ON COLUMN cs_quick_reply.scope IS 'Visibility scope: GLOBAL | PERSONAL';

CREATE UNIQUE INDEX IF NOT EXISTS uk_cs_quick_reply_uuid ON cs_quick_reply (uuid);
CREATE INDEX IF NOT EXISTS idx_cs_quick_reply_scope_owner ON cs_quick_reply (scope, owner_user_id);
CREATE INDEX IF NOT EXISTS idx_cs_quick_reply_shortcut ON cs_quick_reply (shortcut);

DROP TRIGGER IF EXISTS trigger_cs_quick_reply_update_time ON cs_quick_reply;
CREATE TRIGGER trigger_cs_quick_reply_update_time
    BEFORE UPDATE
    ON cs_quick_reply
    FOR EACH ROW
EXECUTE PROCEDURE update_modified_column();


-- 7. cs_session_transfer_log: handoff / transfer / release-to-AI audit trail
CREATE TABLE IF NOT EXISTS cs_session_transfer_log
(
    id              bigserial primary key,
    uuid            varchar(32)  default ''                not null,
    session_id      bigint       default 0                 not null,
    session_uuid    varchar(32)  default ''                not null,
    from_type       varchar(32)  default ''                not null,
    from_agent_id   bigint       default 0                 not null,
    from_agent_uuid varchar(32)  default ''                not null,
    to_type         varchar(32)  default ''                not null,
    to_agent_id     bigint       default 0                 not null,
    to_agent_uuid   varchar(32)  default ''                not null,
    to_skill_group  varchar(32)  default ''                not null,
    reason          varchar(500) default ''                not null,
    create_time     timestamp    default CURRENT_TIMESTAMP not null,
    update_time     timestamp    default CURRENT_TIMESTAMP not null,
    is_deleted      boolean      default false             not null
);

COMMENT ON TABLE cs_session_transfer_log IS 'Audit log for AI-to-human handoff, inter-agent transfers, and release back to AI';
COMMENT ON COLUMN cs_session_transfer_log.uuid IS 'Public transfer log UUID (UUIDv7, 32 chars without dashes)';
COMMENT ON COLUMN cs_session_transfer_log.from_type IS 'Source handler type: AI | AGENT | QUEUE | SYSTEM';
COMMENT ON COLUMN cs_session_transfer_log.to_type IS 'Target handler type: AI | AGENT | QUEUE';

CREATE UNIQUE INDEX IF NOT EXISTS uk_cs_session_transfer_log_uuid ON cs_session_transfer_log (uuid);
CREATE INDEX IF NOT EXISTS idx_cs_session_transfer_log_session ON cs_session_transfer_log (session_id, create_time);
CREATE INDEX IF NOT EXISTS idx_cs_session_transfer_log_session_uuid ON cs_session_transfer_log (session_uuid);

DROP TRIGGER IF EXISTS trigger_cs_session_transfer_log_update_time ON cs_session_transfer_log;
CREATE TRIGGER trigger_cs_session_transfer_log_update_time
    BEFORE UPDATE
    ON cs_session_transfer_log
    FOR EACH ROW
EXECUTE PROCEDURE update_modified_column();
