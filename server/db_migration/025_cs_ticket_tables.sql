-- ============================================================
-- Phase 5: Customer Service Ticket Closed-Loop Tables (cs_ticket / cs_ticket_log)
-- 工单闭环主表与处理流转日志表（幂等可执行）
-- Follows docs/cn/dev/database.md:
--   id (bigserial), uuid (varchar(32) UUIDv7 no dashes),
--   create_time, update_time (BEFORE UPDATE trigger), is_deleted
-- ============================================================

-- 1. cs_ticket: async after-sale / complex issue ticket master table
CREATE TABLE IF NOT EXISTS cs_ticket
(
    id             bigserial primary key,
    uuid           varchar(32)  default ''                not null,
    ticket_no      varchar(40)  default ''                not null,
    session_id     bigint       default 0                 not null,
    session_uuid   varchar(32)  default ''                not null,
    customer_id    bigint       default 0                 not null,
    customer_uuid  varchar(32)  default ''                not null,
    buyer_id       varchar(64)  default ''                not null,
    order_no       varchar(64)  default ''                not null,
    after_sale_no  varchar(64)  default ''                not null,
    source         varchar(32)  default 'CUSTOMER_OFFLINE' not null,
    category       varchar(32)  default 'OTHER'           not null,
    priority       varchar(16)  default 'P3'              not null,
    status         varchar(32)  default 'OPEN'            not null,
    title          varchar(200) default ''                not null,
    description    text         default ''                not null,
    attachments    jsonb        default '[]'              not null,
    assignee_id    bigint       default 0                 not null,
    assignee_uuid  varchar(32)  default ''                not null,
    assignee_name  varchar(120) default ''                not null,
    sla_deadline   timestamp,
    sla_breached   boolean      default false             not null,
    sla_warned_at  timestamp,
    resolution     text         default ''                not null,
    resolved_at    timestamp,
    closed_at      timestamp,
    create_time    timestamp    default CURRENT_TIMESTAMP not null,
    update_time    timestamp    default CURRENT_TIMESTAMP not null,
    is_deleted     boolean      default false             not null,
    CONSTRAINT chk_cs_ticket_source CHECK (source IN ('CUSTOMER_OFFLINE', 'AI_ESCALATION', 'AGENT_TRANSFER')),
    CONSTRAINT chk_cs_ticket_category CHECK (category IN ('REFUND', 'EXCHANGE', 'LOGISTICS', 'COMPLAINT', 'INVOICE', 'OTHER')),
    CONSTRAINT chk_cs_ticket_priority CHECK (priority IN ('P1', 'P2', 'P3', 'P4')),
    CONSTRAINT chk_cs_ticket_status CHECK (status IN ('OPEN', 'ASSIGNED', 'IN_PROGRESS', 'PENDING_CUSTOMER', 'RESOLVED', 'CLOSED'))
);

COMMENT ON TABLE cs_ticket IS 'Customer service async ticket for after-sale, logistics exception, and offline follow-up';
COMMENT ON COLUMN cs_ticket.uuid IS 'Public ticket UUID (UUIDv7, 32 chars without dashes)';
COMMENT ON COLUMN cs_ticket.ticket_no IS 'Business ticket number, e.g. TKT202612070001';
COMMENT ON COLUMN cs_ticket.source IS 'Creation source: CUSTOMER_OFFLINE | AI_ESCALATION | AGENT_TRANSFER';
COMMENT ON COLUMN cs_ticket.category IS 'Ticket category: REFUND | EXCHANGE | LOGISTICS | COMPLAINT | INVOICE | OTHER';
COMMENT ON COLUMN cs_ticket.priority IS 'Priority: P1 (2h SLA) | P2 (8h SLA) | P3 (24h SLA) | P4 (48h SLA)';
COMMENT ON COLUMN cs_ticket.status IS 'Ticket lifecycle: OPEN | ASSIGNED | IN_PROGRESS | PENDING_CUSTOMER | RESOLVED | CLOSED';
COMMENT ON COLUMN cs_ticket.attachments IS 'Attachment URL list JSONB array (evidence photos, screenshots, etc.)';
COMMENT ON COLUMN cs_ticket.sla_deadline IS 'Expected SLA resolution deadline timestamp';
COMMENT ON COLUMN cs_ticket.sla_breached IS 'Whether SLA deadline has been breached by scheduled patrol';

CREATE UNIQUE INDEX IF NOT EXISTS uk_cs_ticket_uuid ON cs_ticket (uuid);
CREATE UNIQUE INDEX IF NOT EXISTS uk_cs_ticket_no ON cs_ticket (ticket_no);
CREATE INDEX IF NOT EXISTS idx_cs_ticket_customer ON cs_ticket (customer_id, create_time DESC);
CREATE INDEX IF NOT EXISTS idx_cs_ticket_buyer ON cs_ticket (buyer_id, create_time DESC);
CREATE INDEX IF NOT EXISTS idx_cs_ticket_session ON cs_ticket (session_uuid);
CREATE INDEX IF NOT EXISTS idx_cs_ticket_status_sla ON cs_ticket (status, sla_deadline);
CREATE INDEX IF NOT EXISTS idx_cs_ticket_assignee ON cs_ticket (assignee_id, status);

DROP TRIGGER IF EXISTS trigger_cs_ticket_update_time ON cs_ticket;
CREATE TRIGGER trigger_cs_ticket_update_time
    BEFORE UPDATE
    ON cs_ticket
    FOR EACH ROW
EXECUTE PROCEDURE update_modified_column();


-- 2. cs_ticket_log: ticket handling timeline and audit trail
CREATE TABLE IF NOT EXISTS cs_ticket_log
(
    id            bigserial primary key,
    uuid          varchar(32)  default ''                not null,
    ticket_id     bigint       default 0                 not null,
    ticket_uuid   varchar(32)  default ''                not null,
    operator_type varchar(32)  default 'SYSTEM'          not null,
    operator_id   bigint       default 0                 not null,
    operator_uuid varchar(32)  default ''                not null,
    operator_name varchar(120) default ''                not null,
    action        varchar(64)  default ''                not null,
    from_status   varchar(32)  default ''                not null,
    to_status     varchar(32)  default ''                not null,
    content       text         default ''                not null,
    attachments   jsonb        default '[]'              not null,
    create_time   timestamp    default CURRENT_TIMESTAMP not null,
    update_time   timestamp    default CURRENT_TIMESTAMP not null,
    is_deleted    boolean      default false             not null,
    CONSTRAINT chk_cs_ticket_log_operator CHECK (operator_type IN ('SYSTEM', 'AI', 'AGENT', 'CUSTOMER'))
);

COMMENT ON TABLE cs_ticket_log IS 'Customer service ticket status transition and follow-up timeline log';
COMMENT ON COLUMN cs_ticket_log.uuid IS 'Public ticket log UUID (UUIDv7, 32 chars without dashes)';
COMMENT ON COLUMN cs_ticket_log.operator_type IS 'Actor type: SYSTEM | AI | AGENT | CUSTOMER';
COMMENT ON COLUMN cs_ticket_log.action IS 'Action verb: CREATED | ASSIGNED | STATUS_CHANGED | AGENT_REPLY | CUSTOMER_REPLY | SLA_WARNING | SLA_BREACHED | RESOLVED | CLOSED';

CREATE UNIQUE INDEX IF NOT EXISTS uk_cs_ticket_log_uuid ON cs_ticket_log (uuid);
CREATE INDEX IF NOT EXISTS idx_cs_ticket_log_ticket_id ON cs_ticket_log (ticket_id, id);
CREATE INDEX IF NOT EXISTS idx_cs_ticket_log_ticket_uuid ON cs_ticket_log (ticket_uuid, id);

DROP TRIGGER IF EXISTS trigger_cs_ticket_log_update_time ON cs_ticket_log;
CREATE TRIGGER trigger_cs_ticket_log_update_time
    BEFORE UPDATE
    ON cs_ticket_log
    FOR EACH ROW
EXECUTE PROCEDURE update_modified_column();


-- 3. Idempotent demo seed tickets (linked to Phase 1 seeded buyers & agents)
INSERT INTO cs_ticket
(uuid, ticket_no, session_id, session_uuid, customer_id, customer_uuid, buyer_id, order_no, after_sale_no,
 source, category, priority, status, title, description, attachments,
 assignee_id, assignee_uuid, assignee_name, sla_deadline, sla_breached, resolution, resolved_at, create_time)
SELECT '019b8500090070008000000000000001',
       'TKT202612060001',
       0,
       '',
       c.id,
       c.uuid,
       c.external_buyer_id,
       'ORD202611280008',
       '',
       'AI_ESCALATION',
       'LOGISTICS',
       'P1',
       'IN_PROGRESS',
       '咖啡机圆通快递滞留超48小时催件核实',
       '买家反馈订单 ORD202611280008 物流轨迹在杭州转运中心停滞超过48小时，AI 核查确认物流状态为 EXCEPTION，自动升级 P1 丢件/催件工单。',
       '[]'::jsonb,
       COALESCE(u.id, 0),
       COALESCE(u.uuid, ''),
       COALESCE(p.display_name, '客服林小满'),
       CURRENT_TIMESTAMP + INTERVAL '90 minutes',
       false,
       '',
       NULL,
       CURRENT_TIMESTAMP - INTERVAL '2 hours'
FROM cs_customer c
LEFT JOIN adi_user u ON u.email = 'agent01@aideepin.com' AND u.is_deleted = false
LEFT JOIN cs_agent_profile p ON p.user_id = u.id AND p.is_deleted = false
WHERE c.uuid = '019b8500040070008000000000000003'
  AND NOT EXISTS (SELECT 1 FROM cs_ticket WHERE uuid = '019b8500090070008000000000000001');

INSERT INTO cs_ticket
(uuid, ticket_no, session_id, session_uuid, customer_id, customer_uuid, buyer_id, order_no, after_sale_no,
 source, category, priority, status, title, description, attachments,
 assignee_id, assignee_uuid, assignee_name, sla_deadline, sla_breached, resolution, resolved_at, create_time)
SELECT '019b8500090070008000000000000002',
       'TKT202612060002',
       0,
       '',
       c.id,
       c.uuid,
       c.external_buyer_id,
       'ORD202612020011',
       '',
       'AGENT_TRANSFER',
       'REFUND',
       'P2',
       'ASSIGNED',
       'VIP黑卡买家降噪耳机大额破损理赔审核',
       '黑卡VIP买家反馈降噪耳机签收外包装压损、耳机壳划痕，金额 ¥1299 超过 ¥500 自动审核阈值，坐席工作台一键转单至 VIP 售后专席复核。',
       '[]'::jsonb,
       COALESCE(u.id, 0),
       COALESCE(u.uuid, ''),
       COALESCE(p.display_name, 'VIP专席陈悦'),
       CURRENT_TIMESTAMP + INTERVAL '5 hours',
       false,
       '',
       NULL,
       CURRENT_TIMESTAMP - INTERVAL '3 hours'
FROM cs_customer c
LEFT JOIN adi_user u ON u.email = 'agent02@aideepin.com' AND u.is_deleted = false
LEFT JOIN cs_agent_profile p ON p.user_id = u.id AND p.is_deleted = false
WHERE c.uuid = '019b8500040070008000000000000004'
  AND NOT EXISTS (SELECT 1 FROM cs_ticket WHERE uuid = '019b8500090070008000000000000002');

INSERT INTO cs_ticket
(uuid, ticket_no, session_id, session_uuid, customer_id, customer_uuid, buyer_id, order_no, after_sale_no,
 source, category, priority, status, title, description, attachments,
 assignee_id, assignee_uuid, assignee_name, sla_deadline, sla_breached, resolution, resolved_at, create_time)
SELECT '019b8500090070008000000000000003',
       'TKT202612050003',
       COALESCE(s.id, 0),
       COALESCE(s.uuid, ''),
       c.id,
       c.uuid,
       c.external_buyer_id,
       'ORD202612010003',
       '',
       'CUSTOMER_OFFLINE',
       'INVOICE',
       'P3',
       'RESOLVED',
       '护眼台灯订单补开企业增值税电子普通发票',
       '买家夜间离线留言申请为订单 ORD202612010003 补开公司抬头电子发票，已提供税号与接收邮箱。',
       '[]'::jsonb,
       COALESCE(u.id, 0),
       COALESCE(u.uuid, ''),
       COALESCE(p.display_name, '客服林小满'),
       CURRENT_TIMESTAMP - INTERVAL '6 hours',
       false,
       '已通过财务开票系统补开增值税电子普通发票并发送至买家预留邮箱，买家确认收到。',
       CURRENT_TIMESTAMP - INTERVAL '10 hours',
       CURRENT_TIMESTAMP - INTERVAL '26 hours'
FROM cs_customer c
LEFT JOIN cs_session s ON s.uuid = '019b8500070070008000000000000001' AND s.is_deleted = false
LEFT JOIN adi_user u ON u.email = 'agent01@aideepin.com' AND u.is_deleted = false
LEFT JOIN cs_agent_profile p ON p.user_id = u.id AND p.is_deleted = false
WHERE c.uuid = '019b8500040070008000000000000001'
  AND NOT EXISTS (SELECT 1 FROM cs_ticket WHERE uuid = '019b8500090070008000000000000003');

-- Seed initial timeline logs for the 3 demo tickets
INSERT INTO cs_ticket_log
(uuid, ticket_id, ticket_uuid, operator_type, operator_id, operator_uuid, operator_name, action, from_status, to_status, content, attachments)
SELECT '019b8500091070008000000000000001', t.id, t.uuid, 'AI', 0, '', '小智电商客服',
       'CREATED', '', 'OPEN',
       'AI 客服检测到物流异常滞留（>48小时），自动引导升级为 P1 物流催件工单。', '[]'::jsonb
FROM cs_ticket t
WHERE t.uuid = '019b8500090070008000000000000001'
  AND NOT EXISTS (SELECT 1 FROM cs_ticket_log WHERE uuid = '019b8500091070008000000000000001');

INSERT INTO cs_ticket_log
(uuid, ticket_id, ticket_uuid, operator_type, operator_id, operator_uuid, operator_name, action, from_status, to_status, content, attachments)
SELECT '019b8500091070008000000000000002', t.id, t.uuid, 'AGENT', t.assignee_id, t.assignee_uuid, t.assignee_name,
       'STATUS_CHANGED', 'OPEN', 'IN_PROGRESS',
       '已联系圆通杭州转运中心核查包裹去向，预计2小时内反馈物流异常核查结果。', '[]'::jsonb
FROM cs_ticket t
WHERE t.uuid = '019b8500090070008000000000000001'
  AND NOT EXISTS (SELECT 1 FROM cs_ticket_log WHERE uuid = '019b8500091070008000000000000002');

INSERT INTO cs_ticket_log
(uuid, ticket_id, ticket_uuid, operator_type, operator_id, operator_uuid, operator_name, action, from_status, to_status, content, attachments)
SELECT '019b8500091070008000000000000003', t.id, t.uuid, 'AGENT', t.assignee_id, t.assignee_uuid, t.assignee_name,
       'CREATED', '', 'ASSIGNED',
       '坐席工作台一键转单并分配至 VIP 售后专席核验破损理赔方案。', '[]'::jsonb
FROM cs_ticket t
WHERE t.uuid = '019b8500090070008000000000000002'
  AND NOT EXISTS (SELECT 1 FROM cs_ticket_log WHERE uuid = '019b8500091070008000000000000003');

INSERT INTO cs_ticket_log
(uuid, ticket_id, ticket_uuid, operator_type, operator_id, operator_uuid, operator_name, action, from_status, to_status, content, attachments)
SELECT '019b8500091070008000000000000004', t.id, t.uuid, 'CUSTOMER', t.customer_id, t.customer_uuid, '林晓萌',
       'CREATED', '', 'OPEN',
       '买家离线提交发票补开工单（订单 ORD202612010003）。', '[]'::jsonb
FROM cs_ticket t
WHERE t.uuid = '019b8500090070008000000000000003'
  AND NOT EXISTS (SELECT 1 FROM cs_ticket_log WHERE uuid = '019b8500091070008000000000000004');

INSERT INTO cs_ticket_log
(uuid, ticket_id, ticket_uuid, operator_type, operator_id, operator_uuid, operator_name, action, from_status, to_status, content, attachments)
SELECT '019b8500091070008000000000000005', t.id, t.uuid, 'AGENT', t.assignee_id, t.assignee_uuid, t.assignee_name,
       'RESOLVED', 'IN_PROGRESS', 'RESOLVED',
       '已通过财务开票系统补开增值税电子普通发票并发送至买家预留邮箱，买家确认收到。', '[]'::jsonb
FROM cs_ticket t
WHERE t.uuid = '019b8500090070008000000000000003'
  AND NOT EXISTS (SELECT 1 FROM cs_ticket_log WHERE uuid = '019b8500091070008000000000000005');
