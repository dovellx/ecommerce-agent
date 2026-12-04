-- ============================================================
-- Phase 2: AI E-Commerce Customer Service Core Engine Schema & Seeds
-- 1. Enable pg_trgm extension and GIN trigram indexes for Hybrid Search (RRF)
-- 2. Add biz_category (PRODUCT/POLICY/PROMOTION/FAQ) to adi_knowledge_base
-- 3. Decouple 3-channel long-term memory from character_id via (scope_type, scope_id)
-- 4. Seed default After-Sale SOP LangGraph4j workflow & initial Bot Script Instructions
-- ============================================================

-- ------------------------------------------------------------
-- 1. pg_trgm extension & trigram GIN indexes for Hybrid RAG
-- ------------------------------------------------------------
CREATE EXTENSION IF NOT EXISTS pg_trgm;

CREATE INDEX IF NOT EXISTS idx_document_segment_content_trgm
    ON adi_document_segment USING gin (content gin_trgm_ops);

CREATE INDEX IF NOT EXISTS idx_document_segment_question_content_trgm
    ON adi_document_segment_question USING gin (content gin_trgm_ops);

-- ------------------------------------------------------------
-- 2. Knowledge Base business category tag (PRODUCT/POLICY/PROMOTION/FAQ)
-- ------------------------------------------------------------
ALTER TABLE adi_knowledge_base
    ADD COLUMN IF NOT EXISTS biz_category varchar(32) NOT NULL DEFAULT 'FAQ';

COMMENT ON COLUMN adi_knowledge_base.biz_category IS 'E-commerce KB business category tag: PRODUCT | POLICY | PROMOTION | FAQ';

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'chk_adi_kb_biz_category'
    ) THEN
        ALTER TABLE adi_knowledge_base
            ADD CONSTRAINT chk_adi_kb_biz_category
                CHECK (biz_category IN ('PRODUCT', 'POLICY', 'PROMOTION', 'FAQ'));
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_adi_kb_biz_category ON adi_knowledge_base (biz_category);

-- Tag the seeded e-commerce policy & FAQ knowledge base as POLICY
UPDATE adi_knowledge_base
SET biz_category = 'POLICY'
WHERE uuid = '019b8500020070008000000000000001'
  AND biz_category = 'FAQ';

-- ------------------------------------------------------------
-- 3. Long-term memory scope decoupling (CHARACTER / CUSTOMER / BOT)
-- ------------------------------------------------------------
ALTER TABLE adi_character_memory_semantic
    ADD COLUMN IF NOT EXISTS scope_type varchar(32) NOT NULL DEFAULT 'CHARACTER',
    ADD COLUMN IF NOT EXISTS scope_id   bigint      NOT NULL DEFAULT 0;

UPDATE adi_character_memory_semantic
SET scope_id = character_id
WHERE scope_id = 0 AND character_id > 0;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'chk_memory_semantic_scope_type'
    ) THEN
        ALTER TABLE adi_character_memory_semantic
            ADD CONSTRAINT chk_memory_semantic_scope_type
                CHECK (scope_type IN ('CHARACTER', 'CUSTOMER', 'BOT'));
    END IF;
END $$;

COMMENT ON COLUMN adi_character_memory_semantic.scope_type IS 'Memory owner scope type: CHARACTER | CUSTOMER | BOT';
COMMENT ON COLUMN adi_character_memory_semantic.scope_id IS 'Memory owner internal id (character_id / cs_customer.id / cs_bot.id)';
CREATE INDEX IF NOT EXISTS idx_memory_semantic_scope
    ON adi_character_memory_semantic (scope_type, scope_id);

ALTER TABLE adi_character_memory_episodic
    ADD COLUMN IF NOT EXISTS scope_type varchar(32) NOT NULL DEFAULT 'CHARACTER',
    ADD COLUMN IF NOT EXISTS scope_id   bigint      NOT NULL DEFAULT 0;

UPDATE adi_character_memory_episodic
SET scope_id = character_id
WHERE scope_id = 0 AND character_id > 0;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'chk_memory_episodic_scope_type'
    ) THEN
        ALTER TABLE adi_character_memory_episodic
            ADD CONSTRAINT chk_memory_episodic_scope_type
                CHECK (scope_type IN ('CHARACTER', 'CUSTOMER', 'BOT'));
    END IF;
END $$;

COMMENT ON COLUMN adi_character_memory_episodic.scope_type IS 'Memory owner scope type: CHARACTER | CUSTOMER | BOT';
COMMENT ON COLUMN adi_character_memory_episodic.scope_id IS 'Memory owner internal id (character_id / cs_customer.id / cs_bot.id)';
CREATE INDEX IF NOT EXISTS idx_memory_episodic_scope_time
    ON adi_character_memory_episodic (scope_type, scope_id, create_time);

ALTER TABLE adi_character_memory_instruction
    ADD COLUMN IF NOT EXISTS scope_type varchar(32) NOT NULL DEFAULT 'CHARACTER',
    ADD COLUMN IF NOT EXISTS scope_id   bigint      NOT NULL DEFAULT 0;

UPDATE adi_character_memory_instruction
SET scope_id = character_id
WHERE scope_id = 0 AND character_id > 0;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'chk_memory_instruction_scope_type'
    ) THEN
        ALTER TABLE adi_character_memory_instruction
            ADD CONSTRAINT chk_memory_instruction_scope_type
                CHECK (scope_type IN ('CHARACTER', 'CUSTOMER', 'BOT'));
    END IF;
END $$;

COMMENT ON COLUMN adi_character_memory_instruction.scope_type IS 'Memory owner scope type: CHARACTER | CUSTOMER | BOT';
COMMENT ON COLUMN adi_character_memory_instruction.scope_id IS 'Memory owner internal id (character_id / cs_customer.id / cs_bot.id)';
CREATE INDEX IF NOT EXISTS idx_memory_instruction_scope
    ON adi_character_memory_instruction (scope_type, scope_id);

-- ------------------------------------------------------------
-- 4. Seed default After-Sale SOP LangGraph4j Workflow & bind to default bot
-- ------------------------------------------------------------
INSERT INTO adi_workflow (uuid, title, remark, user_id, is_public, is_enable)
SELECT '019b8500080070008000000000000001',
       '电商售后标准SOP工作流',
       '内置 LangGraph4j 售后标准作业流程：按订单售后资格、超7天/大额(>500元)高风险规则与多模态破损定损结果分流处理，输出自助确认草稿或升级人工/工单指引。',
       COALESCE((SELECT id FROM adi_user WHERE is_admin = true ORDER BY id LIMIT 1), 1),
       true,
       true
WHERE NOT EXISTS (SELECT 1 FROM adi_workflow WHERE uuid = '019b8500080070008000000000000001');

-- Start Node
INSERT INTO adi_workflow_node
    (uuid, workflow_id, workflow_component_id, user_id, title, remark, input_config, node_config, position_x, position_y)
SELECT '019b8500081070008000000000000001',
       wf.id,
       comp.id,
       wf.user_id,
       '售后请求入参',
       '接收订单号、售后类型、资格状态、高风险标记与视觉定损摘要',
       '{
         "ref_inputs": [],
         "user_inputs": [
           {"name": "order_no", "type": 1, "uuid": "019b8500082070008000000000000001", "title": "订单号", "required": true},
           {"name": "eligibility_status", "type": 1, "uuid": "019b8500082070008000000000000002", "title": "资格状态(ELIGIBLE/HIGH_RISK/INELIGIBLE)", "required": true},
           {"name": "risk_summary", "type": 1, "uuid": "019b8500082070008000000000000003", "title": "风险与核验说明", "required": false},
           {"name": "vision_summary", "type": 1, "uuid": "019b8500082070008000000000000004", "title": "多模态破损定损摘要", "required": false}
         ]
       }'::jsonb,
       '{}'::jsonb,
       100, 240
FROM adi_workflow wf
JOIN adi_workflow_component comp ON comp.name = 'Start' AND comp.is_deleted = false
WHERE wf.uuid = '019b8500080070008000000000000001'
  AND NOT EXISTS (SELECT 1 FROM adi_workflow_node WHERE uuid = '019b8500081070008000000000000001');

-- Switcher Node: route by eligibility_status
INSERT INTO adi_workflow_node
    (uuid, workflow_id, workflow_component_id, user_id, title, remark, input_config, node_config, position_x, position_y)
SELECT '019b8500081070008000000000000002',
       wf.id,
       comp.id,
       wf.user_id,
       '售后资格与风控分流',
       '根据资格状态分流至：自助退换草稿 / 高风险人工复核 / 不可办理驳回',
       '{"ref_inputs": [], "user_inputs": []}'::jsonb,
       '{
         "default_target_node_uuid": "019b8500081070008000000000000003",
         "cases": [
           {
             "uuid": "019b8500083070008000000000000001",
             "operator": "and",
             "target_node_uuid": "019b8500081070008000000000000004",
             "conditions": [
               {
                 "uuid": "019b8500083170008000000000000001",
                 "node_uuid": "019b8500081070008000000000000001",
                 "node_param_name": "eligibility_status",
                 "operator": "=",
                 "value": "HIGH_RISK"
               }
             ]
           },
           {
             "uuid": "019b8500083070008000000000000002",
             "operator": "and",
             "target_node_uuid": "019b8500081070008000000000000005",
             "conditions": [
               {
                 "uuid": "019b8500083170008000000000000002",
                 "node_uuid": "019b8500081070008000000000000001",
                 "node_param_name": "eligibility_status",
                 "operator": "=",
                 "value": "INELIGIBLE"
               }
             ]
           }
         ]
       }'::jsonb,
       380, 240
FROM adi_workflow wf
JOIN adi_workflow_component comp ON comp.name = 'Switcher' AND comp.is_deleted = false
WHERE wf.uuid = '019b8500080070008000000000000001'
  AND NOT EXISTS (SELECT 1 FROM adi_workflow_node WHERE uuid = '019b8500081070008000000000000002');

-- Template Node: Self-Service Draft Branch
INSERT INTO adi_workflow_node
    (uuid, workflow_id, workflow_component_id, user_id, title, remark, input_config, node_config, position_x, position_y)
SELECT '019b8500081070008000000000000003',
       wf.id,
       comp.id,
       wf.user_id,
       '自助售后草稿指引',
       '标准合规订单生成待确认草稿话术',
       '{
         "ref_inputs": [
           {"name": "order_no", "node_uuid": "019b8500081070008000000000000001", "node_param_name": "order_no"},
           {"name": "vision_summary", "node_uuid": "019b8500081070008000000000000001", "node_param_name": "vision_summary"}
         ],
         "user_inputs": []
       }'::jsonb,
       '{
         "template": "订单 {order_no} 已通过售后资格校验，为您生成待确认售后草稿。{vision_summary}请核对下方确认卡片信息并点击「确认提交」完成受理。"
       }'::jsonb,
       680, 100
FROM adi_workflow wf
JOIN adi_workflow_component comp ON comp.name = 'Template' AND comp.is_deleted = false
WHERE wf.uuid = '019b8500080070008000000000000001'
  AND NOT EXISTS (SELECT 1 FROM adi_workflow_node WHERE uuid = '019b8500081070008000000000000003');

-- Template Node: High-Risk Human Escalation Branch
INSERT INTO adi_workflow_node
    (uuid, workflow_id, workflow_component_id, user_id, title, remark, input_config, node_config, position_x, position_y)
SELECT '019b8500081070008000000000000004',
       wf.id,
       comp.id,
       wf.user_id,
       '高风险人工升级指引',
       '大额退款(>500元)、超7天争议或生鲜/个护限制单标记需转人工/建工单',
       '{
         "ref_inputs": [
           {"name": "order_no", "node_uuid": "019b8500081070008000000000000001", "node_param_name": "order_no"},
           {"name": "risk_summary", "node_uuid": "019b8500081070008000000000000001", "node_param_name": "risk_summary"},
           {"name": "vision_summary", "node_uuid": "019b8500081070008000000000000001", "node_param_name": "vision_summary"}
         ],
         "user_inputs": []
       }'::jsonb,
       '{
         "template": "订单 {order_no} 触发高风险售后复核规则（{risk_summary}），已自动标记需转人工专员或建立售后工单跟进。{vision_summary}您可点击下方确认卡片提交待审核售后单，或直接转接人工客服优先处理。"
       }'::jsonb,
       680, 260
FROM adi_workflow wf
JOIN adi_workflow_component comp ON comp.name = 'Template' AND comp.is_deleted = false
WHERE wf.uuid = '019b8500080070008000000000000001'
  AND NOT EXISTS (SELECT 1 FROM adi_workflow_node WHERE uuid = '019b8500081070008000000000000004');

-- Template Node: Ineligible Branch
INSERT INTO adi_workflow_node
    (uuid, workflow_id, workflow_component_id, user_id, title, remark, input_config, node_config, position_x, position_y)
SELECT '019b8500081070008000000000000005',
       wf.id,
       comp.id,
       wf.user_id,
       '不可受理说明',
       '订单状态不满足售后条件时返回清晰说明',
       '{
         "ref_inputs": [
           {"name": "order_no", "node_uuid": "019b8500081070008000000000000001", "node_param_name": "order_no"},
           {"name": "risk_summary", "node_uuid": "019b8500081070008000000000000001", "node_param_name": "risk_summary"}
         ],
         "user_inputs": []
       }'::jsonb,
       '{
         "template": "抱歉，订单 {order_no} 当前暂无法提交售后申请：{risk_summary}。如有疑问可随时转人工客服进一步核实。"
       }'::jsonb,
       680, 420
FROM adi_workflow wf
JOIN adi_workflow_component comp ON comp.name = 'Template' AND comp.is_deleted = false
WHERE wf.uuid = '019b8500080070008000000000000001'
  AND NOT EXISTS (SELECT 1 FROM adi_workflow_node WHERE uuid = '019b8500081070008000000000000005');

-- End Node
INSERT INTO adi_workflow_node
    (uuid, workflow_id, workflow_component_id, user_id, title, remark, input_config, node_config, position_x, position_y)
SELECT '019b8500081070008000000000000006',
       wf.id,
       comp.id,
       wf.user_id,
       '结束',
       '输出售后 SOP 结论',
       '{"ref_inputs": [], "user_inputs": []}'::jsonb,
       '{"result": "{output}"}'::jsonb,
       980, 260
FROM adi_workflow wf
JOIN adi_workflow_component comp ON comp.name = 'End' AND comp.is_deleted = false
WHERE wf.uuid = '019b8500080070008000000000000001'
  AND NOT EXISTS (SELECT 1 FROM adi_workflow_node WHERE uuid = '019b8500081070008000000000000006');

-- Workflow Edges
INSERT INTO adi_workflow_edge (uuid, workflow_id, source_node_uuid, source_handle, target_node_uuid)
SELECT e.uuid, wf.id, e.src, e.handle, e.dst
FROM (VALUES
    ('019b8500084070008000000000000001', '019b8500081070008000000000000001', '', '019b8500081070008000000000000002'),
    ('019b8500084070008000000000000002', '019b8500081070008000000000000002', 'default_handle', '019b8500081070008000000000000003'),
    ('019b8500084070008000000000000003', '019b8500081070008000000000000002', '019b8500083070008000000000000001', '019b8500081070008000000000000004'),
    ('019b8500084070008000000000000004', '019b8500081070008000000000000002', '019b8500083070008000000000000002', '019b8500081070008000000000000005'),
    ('019b8500084070008000000000000005', '019b8500081070008000000000000003', '', '019b8500081070008000000000000006'),
    ('019b8500084070008000000000000006', '019b8500081070008000000000000004', '', '019b8500081070008000000000000006'),
    ('019b8500084070008000000000000007', '019b8500081070008000000000000005', '', '019b8500081070008000000000000006')
) AS e(uuid, src, handle, dst)
JOIN adi_workflow wf ON wf.uuid = '019b8500080070008000000000000001'
WHERE NOT EXISTS (SELECT 1 FROM adi_workflow_edge existing WHERE existing.uuid = e.uuid);

-- Bind the SOP workflow UUID to the default bot
UPDATE cs_bot
SET after_sale_workflow_uuid = '019b8500080070008000000000000001'
WHERE uuid = '019b8500030070008000000000000001'
  AND COALESCE(after_sale_workflow_uuid, '') = '';

-- ------------------------------------------------------------
-- 5. Seed initial Bot Script Instructions (scope_type='BOT') & Demo Buyer Profile (scope_type='CUSTOMER')
-- ------------------------------------------------------------
INSERT INTO adi_character_memory_instruction
    (uuid, character_id, scope_type, scope_id, content, source_msg_id, user_id)
SELECT seed.uuid, 0, 'BOT', bot.id, seed.content, -1, -1
FROM (VALUES
    ('019b8500090070008000000000000001', '严禁对买家承诺「无条件全额赔付」「私下微信/支付宝转账」或超出商城官方政策范围的补偿。'),
    ('019b8500090070008000000000000002', '解答发货、退换货、发票与质保政策时必须严格以商城官方知识库条款为依据；无法确认时主动引导转人工专员核实。'),
    ('019b8500090070008000000000000003', '面向黑卡 VIP 买家主动提醒其享有无门槛顺丰包邮、免费退货运费险及 VIP 专席绿色通道权益。')
) AS seed(uuid, content)
JOIN cs_bot bot ON bot.uuid = '019b8500030070008000000000000001'
ON CONFLICT (uuid) DO NOTHING;

INSERT INTO adi_character_memory_semantic
    (uuid, character_id, scope_type, scope_id, content, user_id)
SELECT '019b8500091070008000000000000001', 0, 'CUSTOMER', cust.id,
       '黑卡VIP买家，偏好顺丰速运配送，沟通风格偏好简洁直接、优先给出明确处理方案。', -1
FROM cs_customer cust
WHERE cust.uuid = '019b8500040070008000000000000004'
ON CONFLICT (uuid) DO NOTHING;
