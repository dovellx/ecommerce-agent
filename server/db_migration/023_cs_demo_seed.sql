-- ============================================================
-- Phase 1: Repeatable Demo Seed SQL (Idempotent)
-- 可重复执行的电商智能客服演示数据脚本：
--   1. 演示运营/坐席员工账号（RBAC）与坐席档案（cs_agent_profile）
--   2. 基础电商政策 FAQ 知识库与 10 组高频问答对（QA 模式）
--   3. 默认客服机器人配置（cs_bot）与坐席快捷短语（cs_quick_reply）
--   4. 4 个演示测试买家（含 NORMAL/SILVER/GOLD/VIP）
--   5. 16 个多品类商品 + 32 个 SKU（覆盖支持/不支持 7 天无理由、缺货、下架）
--   6. 13 笔全状态订单 + 订单明细 + 正常/派送/签收/异常滞留物流轨迹 + 5 笔全状态售后单
--   7. 1 条演示历史会话与消息记录
-- ============================================================

-- ------------------------------------------------------------
-- 1. Demo RBAC Staff Accounts (password for all demo staff: 123456)
-- ------------------------------------------------------------
INSERT INTO adi_user (name, password, uuid, email, user_status, is_admin, role)
SELECT 'cs_operator',
       '$2a$10$z44gncmQk6xCBCeDx55gMe1Zc8uYtOKcoT4/HE2F92VcF7wP2iquG',
       '019b8500010070008000000000000001',
       'operator@aideepin.com',
       2,
       false,
       'OPERATOR'
WHERE NOT EXISTS (SELECT 1 FROM adi_user WHERE email = 'operator@aideepin.com');

INSERT INTO adi_user (name, password, uuid, email, user_status, is_admin, role)
SELECT 'agent_lin',
       '$2a$10$z44gncmQk6xCBCeDx55gMe1Zc8uYtOKcoT4/HE2F92VcF7wP2iquG',
       '019b8500010070008000000000000002',
       'agent01@aideepin.com',
       2,
       false,
       'AGENT'
WHERE NOT EXISTS (SELECT 1 FROM adi_user WHERE email = 'agent01@aideepin.com');

INSERT INTO adi_user (name, password, uuid, email, user_status, is_admin, role)
SELECT 'agent_chen',
       '$2a$10$z44gncmQk6xCBCeDx55gMe1Zc8uYtOKcoT4/HE2F92VcF7wP2iquG',
       '019b8500010070008000000000000003',
       'agent02@aideepin.com',
       2,
       false,
       'AGENT'
WHERE NOT EXISTS (SELECT 1 FROM adi_user WHERE email = 'agent02@aideepin.com');

-- Agent profiles for demo human agents
INSERT INTO cs_agent_profile (uuid, user_id, user_uuid, display_name, work_status, skill_groups, max_concurrent, current_load)
SELECT '019b8500011070008000000000000001',
       u.id,
       u.uuid,
       '客服林小满',
       'ONLINE',
       '["GENERAL", "PRE_SALE", "AFTER_SALE"]'::jsonb,
       5,
       0
FROM adi_user u
WHERE u.email = 'agent01@aideepin.com'
ON CONFLICT (user_id) DO NOTHING;

INSERT INTO cs_agent_profile (uuid, user_id, user_uuid, display_name, work_status, skill_groups, max_concurrent, current_load)
SELECT '019b8500011070008000000000000002',
       u.id,
       u.uuid,
       'VIP专席陈悦',
       'ONLINE',
       '["AFTER_SALE", "VIP"]'::jsonb,
       5,
       0
FROM adi_user u
WHERE u.email = 'agent02@aideepin.com'
ON CONFLICT (user_id) DO NOTHING;


-- ------------------------------------------------------------
-- 2. Demo E-Commerce Policy FAQ Knowledge Base (QA Mode)
-- ------------------------------------------------------------
INSERT INTO adi_knowledge_base
    (uuid, title, remark, is_public, is_strict, retrieve_max_results, retrieve_min_score, query_llm_temperature,
     query_system_message, owner_id, owner_uuid, owner_name, item_count)
SELECT '019b8500020070008000000000000001',
       '电商客服政策与FAQ知识库',
       '内置商城售后服务规则、发货运费标准、发票政策、理赔流程与VIP权益等官方FAQ知识库',
       true,
       true,
       4,
       0.6,
       0.2,
       '请严格基于商城官方政策文档回答买家问题，不要编造未提及的赔付承诺。',
       COALESCE((SELECT id FROM adi_user WHERE is_admin = true ORDER BY id LIMIT 1), 1),
       COALESCE((SELECT uuid FROM adi_user WHERE is_admin = true ORDER BY id LIMIT 1), '019b8500010070008000000000000001'),
       COALESCE((SELECT name FROM adi_user WHERE is_admin = true ORDER BY id LIMIT 1), 'catkeeper'),
       1
WHERE NOT EXISTS (SELECT 1 FROM adi_knowledge_base WHERE uuid = '019b8500020070008000000000000001');

INSERT INTO adi_document
    (uuid, kb_id, kb_uuid, title, brief, remark, segment_mode, embedding_status, graphical_status, is_enabled)
SELECT '019b8500021070008000000000000001',
       kb.id,
       kb.uuid,
       '商城核心服务政策与高频FAQ',
       '覆盖7天无理由退换货、发货时效、改地址/取消、破损理赔、生鲜售后、退款时效、发票、质保、VIP权益与物流异常处理',
       '商城官方客服标准政策与高频FAQ集合，共10组标准问答对。',
       'qa',
       1,
       1,
       true
FROM adi_knowledge_base kb
WHERE kb.uuid = '019b8500020070008000000000000001'
  AND NOT EXISTS (SELECT 1 FROM adi_document WHERE uuid = '019b8500021070008000000000000001');

-- 10 FAQ Answer Segments
INSERT INTO adi_document_segment (uuid, kb_uuid, doc_uuid, position, content, source, is_enabled, embedding_status, graphical_status)
VALUES
('019b8500022070008000000000000001', '019b8500020070008000000000000001', '019b8500021070008000000000000001', 0,
 '自物流签收次日起7日内，支持7天无理由退换货的商品在保持原包装、配件及吊牌完好、不影响二次销售的前提下，均可自助申请退换货。注意：生鲜水果/低温乳品/冷链肉类、拆封后的个人护理用品（如电动牙刷）、已激活系统的数码设备不支持7天无理由退货；如存在质量问题，仍可申请售后维权。',
 'manual', true, 1, 1),
('019b8500022070008000000000000002', '019b8500020070008000000000000001', '019b8500021070008000000000000001', 1,
 '现货商品每日16:00前付款当天发货，16:00后付款次日发货（大促期间48小时内发货）。全场满99元包邮（VIP会员全场无门槛包邮），默认合作快递为顺丰速运、京东物流与圆通速递；生鲜冷链商品统一发顺丰冷链。',
 'manual', true, 1, 1),
('019b8500022070008000000000000003', '019b8500020070008000000000000001', '019b8500021070008000000000000001', 2,
 '订单在“待付款”或“已付款未发货”状态下，支持直接修改收货人信息/地址或全额取消订单。订单一旦进入“已发货”状态，无法自助改址或直接取消，如需拦截转寄，请联系客服发起快递拦件申请，拦截成功后办理退款。',
 'manual', true, 1, 1),
('019b8500022070008000000000000004', '019b8500020070008000000000000001', '019b8500021070008000000000000001', 3,
 '如收到商品出现外包装破损、物品损坏、少件或发错货情况，请在签收后48小时内拍摄快递面单照及商品问题清晰照片，发送给在线客服核验。核验通过后，支持免费补发、换货或全额退款，寄回运费由商家全额承担。',
 'manual', true, 1, 1),
('019b8500022070008000000000000005', '019b8500020070008000000000000001', '019b8500021070008000000000000001', 4,
 '生鲜食品因保质期短不支持7天无理由退货，但享受“坏果/化冻包赔”保障：签收后24小时内将坏果/变质商品与快递面单同框拍照发送客服，按坏果比例极速赔付；坏果率超过50%直接全额退款，无需寄回。',
 'manual', true, 1, 1),
('019b8500022070008000000000000006', '019b8500020070008000000000000001', '019b8500021070008000000000000001', 5,
 '售后审核通过并确认退款后，款项将原路退回您的支付账户：微信/支付宝零钱通常即时至1-3个工作日到账，储蓄卡/信用卡通常需3-7个工作日到账。金额超过500元的争议退款单将由高级售后专员复核处理。',
 'manual', true, 1, 1),
('019b8500022070008000000000000007', '019b8500020070008000000000000001', '019b8500021070008000000000000001', 6,
 '商城支持开具电子普通发票（个人/企业）和增值税专用发票。订单确认收货后可在订单详情或联系客服申请开票，电子发票1-3个工作日内推送至预留邮箱；如开票信息填写有误，支持在当月免费换开一次。',
 'manual', true, 1, 1),
('019b8500022070008000000000000008', '019b8500020070008000000000000001', '019b8500021070008000000000000001', 7,
 '商城所有3C数码与小家电均为品牌官方正品联保：蓝牙耳机、移动电源、个护小家电质保12个月；旗舰手机、笔记本电脑、咖啡机、扫拖机器人质保24个月；护眼台灯质保36个月。质保期内非人为损坏免费维修或换新。',
 'manual', true, 1, 1),
('019b8500022070008000000000000009', '019b8500020070008000000000000001', '019b8500021070008000000000000001', 8,
 '黑卡 VIP 会员享有以下专属权益：1）全场无门槛顺丰包邮与优先发货；2）每笔订单免费赠送退货运费险；3）转人工优先进入 VIP 专席绿色通道；4）大促价保周期延长至15天。',
 'manual', true, 1, 1),
('019b8500022070008000000000000010', '019b8500020070008000000000000001', '019b8500021070008000000000000001', 9,
 '如物流轨迹超过48小时无更新或显示异常滞留，您可以直接向客服提供订单号发起催件核实。我们将立即联系承运商排查并在24小时内反馈结果；如确认丢件，将第一时间为您安排补发或全额退款。',
 'manual', true, 1, 1)
ON CONFLICT (uuid) DO NOTHING;

-- 20 FAQ Questions pointing to the 10 Answer Segments
INSERT INTO adi_document_segment_question (uuid, kb_uuid, doc_uuid, answer_segment_id, position, content)
SELECT q.uuid, '019b8500020070008000000000000001', '019b8500021070008000000000000001', seg.id, q.pos, q.content
FROM (VALUES
    ('019b8500023070008000000000000001', '019b8500022070008000000000000001', 0, '支持7天无理由退货吗？哪些商品不能退？'),
    ('019b8500023070008000000000000002', '019b8500022070008000000000000001', 1, '退换货政策和条件是什么？'),
    ('019b8500023070008000000000000003', '019b8500022070008000000000000002', 0, '下单后多久发货？默认发什么快递？'),
    ('019b8500023070008000000000000004', '019b8500022070008000000000000002', 1, '运费怎么算？满多少包邮？'),
    ('019b8500023070008000000000000005', '019b8500022070008000000000000003', 0, '下单后可以修改收货地址或者取消订单吗？'),
    ('019b8500023070008000000000000006', '019b8500022070008000000000000003', 1, '已经发货的订单还能改地址或拦截吗？'),
    ('019b8500023070008000000000000007', '019b8500022070008000000000000004', 0, '收到的商品破损、少件或发错货怎么办？'),
    ('019b8500023070008000000000000008', '019b8500022070008000000000000004', 1, '质量问题退货运费谁承担？'),
    ('019b8500023070008000000000000009', '019b8500022070008000000000000005', 0, '生鲜水果/牛排可以退货吗？坏果怎么赔？'),
    ('019b8500023070008000000000000010', '019b8500022070008000000000000005', 1, '车厘子或牛奶收到坏了怎么理赔？'),
    ('019b8500023070008000000000000011', '019b8500022070008000000000000006', 0, '退款多久到账？退到哪里？'),
    ('019b8500023070008000000000000012', '019b8500022070008000000000000006', 1, '大额退款需要人工审核吗？'),
    ('019b8500023070008000000000000013', '019b8500022070008000000000000007', 0, '怎么开发票？支持企业增值税专票吗？'),
    ('019b8500023070008000000000000014', '019b8500022070008000000000000007', 1, '电子发票多久能收到？开错了能重开吗？'),
    ('019b8500023070008000000000000015', '019b8500022070008000000000000008', 0, '数码和家电商品保修多久？怎么保修？'),
    ('019b8500023070008000000000000016', '019b8500022070008000000000000008', 1, '耳机、手机和咖啡机的质保政策是什么？'),
    ('019b8500023070008000000000000017', '019b8500022070008000000000000009', 0, 'VIP会员有什么专属权益和福利？'),
    ('019b8500023070008000000000000018', '019b8500022070008000000000000009', 1, '黑卡VIP有运费险和价保吗？'),
    ('019b8500023070008000000000000019', '019b8500022070008000000000000010', 0, '快递很久不更新或者异常滞留怎么办？'),
    ('019b8500023070008000000000000020', '019b8500022070008000000000000010', 1, '快递疑似丢件怎么申请催件和补发？')
) AS q(uuid, seg_uuid, pos, content)
JOIN adi_document_segment seg ON seg.uuid = q.seg_uuid
ON CONFLICT (uuid) DO NOTHING;


-- ------------------------------------------------------------
-- 3. Default Customer Service Bot & Global Quick Replies
-- ------------------------------------------------------------
INSERT INTO cs_bot
    (uuid, name, avatar, welcome_message, quick_questions, system_prompt, chat_model_id, fast_model_id,
     kb_ids, kb_uuids, tool_codes, after_sale_workflow_uuid, handoff_policy, guardrail_config, is_default, is_enable)
SELECT '019b8500030070008000000000000001',
       '小智电商客服',
       '',
       '您好！欢迎来到智选商城，我是您的专属 AI 客服「小智」。我可以帮您推荐商品、查询订单与物流轨迹、办理退换货售后或解答商城服务政策，请问有什么可以帮您？',
       '["查询我的近期订单与物流进度", "推荐一款适合通勤的降噪耳机", "7天无理由退换货政策是什么？", "收到的商品有破损怎么申请理赔？", "帮我转人工客服"]'::jsonb,
       '你是智选商城的官方智能客服「小智」。请始终保持专业、礼貌、简洁的回复风格。涉及商品参数、订单状态、物流轨迹与售后规则时，必须严格以工具查询结果和官方知识库为依据，严禁凭空编造。涉及退换货、取消订单、修改收货地址等写操作时，必须先生成确认卡片由买家确认后方可执行。',
       0,
       0,
       COALESCE((SELECT id::text FROM adi_knowledge_base WHERE uuid = '019b8500020070008000000000000001' LIMIT 1), ''),
       '["019b8500020070008000000000000001"]'::jsonb,
       '["search_products", "get_product_detail", "list_orders", "get_order_detail", "get_logistics", "check_after_sale_eligibility", "prepare_after_sale", "prepare_cancel_order", "prepare_address_change"]'::jsonb,
       '',
       '{"low_score_threshold": 0.55, "max_consecutive_dislikes": 2, "enable_sentiment_handoff": true, "high_value_refund_threshold": 500, "explicit_keywords": ["转人工", "人工客服", "找人工", "投诉", "12315"]}'::jsonb,
       '{"enable_sensitive_filter": true, "strict_policy_grounding": true, "forbidden_promises": ["无条件全额赔付", "私下转账"]}'::jsonb,
       true,
       true
ON CONFLICT (uuid) DO NOTHING;

INSERT INTO cs_quick_reply (uuid, category, shortcut, title, content, scope, owner_user_id, owner_user_uuid, use_count)
VALUES
('019b8500031070008000000000000001', '物流发货', '/fh', '发货时效说明', '亲，现货订单每日16:00前付款当天发出，16:00后次日发出，满99元包邮（VIP全场顺丰包邮）哦~', 'GLOBAL', 0, '', 12),
('019b8500031070008000000000000002', '售后服务', '/th', '7天无理由说明', '亲，签收次日起7天内，商品完好不影响二次销售均支持7天无理由退换货（生鲜食品、已拆封个护及已激活数码除外）。', 'GLOBAL', 0, '', 18),
('019b8500031070008000000000000003', '物流异常', '/wl', '物流滞留催件安抚', '非常抱歉让您久等了！我已为您登记加急催件工单并联系承运商核实，预计24小时内同步最新进展，如确认丢件将第一时间安排补发或全额退款。', 'GLOBAL', 0, '', 9),
('019b8500031070008000000000000004', '破损理赔', '/ps', '破损拍照指引', '非常抱歉给您带来不好的体验！麻烦您拍一下快递面单照片和商品破损处清晰照片发我，核实后立即为您优先处理理赔或补发。', 'GLOBAL', 0, '', 15),
('019b8500031070008000000000000005', '发票服务', '/fp', '开票指引', '亲，订单确认收货后可为您开具电子普票或增值税专票，请提供发票抬头、税号及接收邮箱，1-3个工作日推送至您的邮箱。', 'GLOBAL', 0, '', 6),
('019b8500031070008000000000000006', '结束礼貌语', '/end', '满意度邀请', '很高兴为您服务！如没有其他问题，稍后本次会话结束时欢迎为我的服务打个好评，祝您生活愉快~', 'GLOBAL', 0, '', 25)
ON CONFLICT (uuid) DO NOTHING;


-- ------------------------------------------------------------
-- 4. Four Demo Test Buyers (cs_customer)
-- ------------------------------------------------------------
INSERT INTO cs_customer (uuid, visitor_token, external_buyer_id, nickname, phone_masked, vip_level, channel, tags, last_active_time)
VALUES
('019b8500040070008000000000000001', 'demo_token_buyer_1001_a1b2c3d4e5', 'BUYER_1001', '林晓萌', '138****1001', 'NORMAL', 'WEB', '["新客", "数码爱好者"]'::jsonb, CURRENT_TIMESTAMP - INTERVAL '1 hour'),
('019b8500040070008000000000000002', 'demo_token_buyer_1002_f6a7b8c9d0', 'BUYER_1002', '陈志远', '139****2002', 'SILVER', 'WEB', '["高频买家", "运动服饰"]'::jsonb, CURRENT_TIMESTAMP - INTERVAL '2 hours'),
('019b8500040070008000000000000003', 'demo_token_buyer_1003_1122334455', 'BUYER_1003', '苏晚晴', '136****3003', 'GOLD',   'WEB', '["家居品质客", "注重时效"]'::jsonb, CURRENT_TIMESTAMP - INTERVAL '30 minutes'),
('019b8500040070008000000000000004', 'demo_token_buyer_1004_6677889900', 'BUYER_1004', '顾明哲', '135****8888', 'VIP',    'WEB', '["黑卡VIP", "高客单价", "高敏感度"]'::jsonb, CURRENT_TIMESTAMP - INTERVAL '10 minutes')
ON CONFLICT (uuid) DO NOTHING;


-- ------------------------------------------------------------
-- 5. Sixteen Multi-Category Products (ec_product) + 32 SKUs (ec_product_sku)
-- ------------------------------------------------------------
INSERT INTO ec_product
    (uuid, spu_code, title, category, brand, price, original_price, stock, specs, highlights, after_sale_policy, image_url, status)
VALUES
-- DIGITAL (4)
('019b8500050070008000000000000001', 'SPU-DIG-001', '声籁 Pro Max 主动降噪头戴式蓝牙耳机', 'DIGITAL', '声籁 SoundPro',
 1299.00, 1599.00, 85,
 '{"color":["曜石黑","星光银"],"battery":"45小时续航","anc":"-48dB混合降噪","weight":"258g"}'::jsonb,
 '48dB深度主动降噪、空间音频、45小时超长续航、双设备无缝切换，通勤办公首选。',
 '{"support_7day_return":true,"warranty_months":12,"return_condition":"包装配件完好无划痕","notes":"支持7天无理由退换货，质保12个月"}'::jsonb,
 '/images/demo/ec-headphone.png', 'ON_SALE'),

('019b8500050070008000000000000002', 'SPU-DIG-002', '星耀 X15 旗舰 5G 智能手机', 'DIGITAL', '星耀 StarX',
 4999.00, 5499.00, 42,
 '{"color":["钛空灰","冰川白"],"storage":["256GB","512GB"],"screen":"6.78英寸 LTPO 120Hz","battery":"5500mAh 100W快充"}'::jsonb,
 '骁龙旗舰芯片、1英寸大底三摄潜望长焦、5500mAh大电池与100W超级闪充、IP68防水防尘。',
 '{"support_7day_return":true,"warranty_months":24,"return_condition":"未拆封激活可7天无理由退货","notes":"激活后仅支持质量问题三包，享24个月官方质保"}'::jsonb,
 '/images/demo/ec-phone.png', 'ON_SALE'),

('019b8500050070008000000000000003', 'SPU-DIG-003', '轻羽 Air 14 英寸超轻薄笔记本电脑', 'DIGITAL', '轻羽 AeroBook',
 5699.00, 6299.00, 26,
 '{"config":["16G+512G","32G+1T"],"screen":"2.8K OLED 120Hz","weight":"1.18kg"}'::jsonb,
 '1.18kg镁铝合金机身、2.8K高色域OLED护眼屏、16小时续航、双雷电4接口，差旅高效办公。',
 '{"support_7day_return":true,"warranty_months":24,"return_condition":"未联网激活系统可7天无理由退货","notes":"官方两年全国联保"}'::jsonb,
 '/images/demo/ec-laptop.png', 'ON_SALE'),

('019b8500050070008000000000000004', 'SPU-DIG-004', '极速 20000mAh 100W 双向快充移动电源', 'DIGITAL', '极速 VoltX',
 249.00, 299.00, 160,
 '{"color":["石墨黑","太空银"],"capacity":"20000mAh","output":"100W PD/PPS","flight_safe":"可登机"}'::jsonb,
 '支持给笔记本电脑100W满速快充、数显电量与功率、符合民航登机标准。',
 '{"support_7day_return":true,"warranty_months":12,"return_condition":"包装完好","notes":"支持7天无理由退换货，质保12个月只换不修"}'::jsonb,
 '/images/demo/ec-powerbank.png', 'ON_SALE'),

-- APPAREL (4)
('019b8500050070008000000000000005', 'SPU-APP-001', '极寒 90% 白鹅绒防风连帽羽绒服', 'APPAREL', '北境 NorthPeak',
 899.00, 1299.00, 95,
 '{"color":["曜石黑","暖米白"],"size":["M","L"],"fill":"90%白鹅绒 800蓬松度","waterproof":"防泼水面料"}'::jsonb,
 '高蓬松800FP白鹅绒填充，防风防泼水科技外壳，零下20度御寒锁温且轻盈不臃肿。',
 '{"support_7day_return":true,"warranty_months":0,"return_condition":"吊牌完好、未水洗、无异味","notes":"支持7天无理由退换货，免费换尺码"}'::jsonb,
 '/images/demo/ec-jacket.png', 'ON_SALE'),

('019b8500050070008000000000000006', 'SPU-APP-002', '疾风碳板缓震马拉松跑步鞋', 'APPAREL', '疾风 SwiftRun',
 599.00, 799.00, 70,
 '{"color":["荧光绿","极夜黑"],"size":["42","43"],"midsole":"全掌铲型碳板+超临界发泡"}'::jsonb,
 '单只仅重198g，全掌铲型碳板澎湃推进，透气贾卡鞋面与防滑橡胶大底，适合日常训练及半马全马。',
 '{"support_7day_return":true,"warranty_months":3,"return_condition":"鞋底无下地磨损、鞋盒完好","notes":"支持7天无理由退换货，3个月开胶断底质保"}'::jsonb,
 '/images/demo/ec-shoes.png', 'ON_SALE'),

('019b8500050070008000000000000007', 'SPU-APP-003', '质感重磅纯棉落肩连帽卫衣', 'APPAREL', '素序 MonoWear',
 229.00, 299.00, 140,
 '{"color":["雾霾蓝","燕麦灰"],"size":["M","L"],"fabric":"420g新疆长绒棉"}'::jsonb,
 '420g重磅双纱纯棉面料，版型挺括不起球、水洗预缩不变形，春秋百搭单品。',
 '{"support_7day_return":true,"warranty_months":0,"return_condition":"吊牌未摘、未水洗","notes":"支持7天无理由退换货"}'::jsonb,
 '/images/demo/ec-hoodie.png', 'ON_SALE'),

('019b8500050070008000000000000008', 'SPU-APP-004', '经典双排扣防泼水中长款风衣', 'APPAREL', '素序 MonoWear',
 680.00, 880.00, 18,
 '{"color":["卡其色"],"size":["M","L"],"fabric":"三防棉涤混纺"}'::jsonb,
 '经典英伦双排扣廓形，防风防小雨涂层，可拆卸腰带收腰显瘦。',
 '{"support_7day_return":true,"warranty_months":0,"return_condition":"吊牌完好、未穿着水洗","notes":"季节款暂下架，可在后台随时恢复上架"}'::jsonb,
 '/images/demo/ec-trench.png', 'OFF_SHELF'),

-- HOME (4)
('019b8500050070008000000000000009', 'SPU-HOM-001', '意式半自动家用高压泵浦咖啡机', 'HOME', '醇境 BrewCraft',
 1899.00, 2399.00, 34,
 '{"color":["奶油白","复古绿"],"pressure":"20Bar意大利泵","steam":"强劲干蒸汽奶泡系统"}'::jsonb,
 'PID精准恒温萃取、20Bar黄金压力、内置低压预浸泡与专业级拉花蒸汽棒，在家复刻咖啡馆风味。',
 '{"support_7day_return":true,"warranty_months":24,"return_condition":"未加豆过水试机可7天无理由退货","notes":"主机质保24个月，终身技术支持"}'::jsonb,
 '/images/demo/ec-coffee.png', 'ON_SALE'),

('019b8500050070008000000000000010', 'SPU-HOM-002', '净界 S9 全自动洗烘扫拖一体机器人', 'HOME', '净界 CleanBot',
 3299.00, 3999.00, 22,
 '{"version":["水箱版","上下水版"],"suction":"12000Pa飓风吸力","hot_wash":"65℃热水洗拖布+热风烘干"}'::jsonb,
 '12000Pa大吸力、机械臂贴边拖地、65℃热水自清洁+自动集尘，AI双目避障不缠毛发。',
 '{"support_7day_return":true,"warranty_months":24,"return_condition":"未下水试机且包装齐全","notes":"整机2年质保，免费预约上门安装上下水版"}'::jsonb,
 '/images/demo/ec-vacuum.png', 'ON_SALE'),

('019b8500050070008000000000000011', 'SPU-HOM-003', '护龈声波智能电动牙刷礼盒装', 'HOME', '洁齿 SmileCare',
 299.00, 399.00, 110,
 '{"color":["冰川蓝","樱花粉"],"frequency":"42000次/分钟","battery":"90天续航","heads":"含4支杜邦刷头"}'::jsonb,
 '42000次/分钟磁悬浮声波马达、智能压力感应护龈、IPX8全身水洗、90天超长续航。',
 '{"support_7day_return":false,"warranty_months":12,"return_condition":"个人口腔护理用品拆封后不支持7天无理由退货","notes":"未拆塑封可协商退货，12个月只换不修"}'::jsonb,
 '/images/demo/ec-toothbrush.png', 'ON_SALE'),

('019b8500050070008000000000000012', 'SPU-HOM-004', '护眼全光谱国AA级学生学习台灯', 'HOME', '明眸 LumiCare',
 369.00, 459.00, 125,
 '{"color":["象牙白","深空灰"],"grade":"国AA级照度","cri":"Ra98高显色","flicker":"RG0无蓝光无可视频闪"}'::jsonb,
 '全光谱太阳光拟合灯珠、Ra98高显色还原真实色彩、入座自动感应开灯与番茄钟护眼提醒。',
 '{"support_7day_return":true,"warranty_months":36,"return_condition":"配件包装完整","notes":"支持7天无理由退换货，36个月超长质保"}'::jsonb,
 '/images/demo/ec-lamp.png', 'ON_SALE'),

-- FRESH (3 - ALL support_7day_return = false)
('019b8500050070008000000000000013', 'SPU-FRS-001', '智利进口车厘子 JJ 级礼盒 2.5kg', 'FRESH', '鲜果记 FreshBox',
 268.00, 328.00, 65,
 '{"grade":["JJ级 28-30mm","JJJ级 30-32mm"],"weight":"2.5kg原箱","delivery":"顺丰冷链冰袋直达"}'::jsonb,
 '智利直采空运、果径28mm+脆甜爆汁、顺丰冷链全程控温，签收24小时内坏果按比例包赔。',
 '{"support_7day_return":false,"warranty_months":0,"return_condition":"生鲜水果不支持7天无理由退货","notes":"签收后24小时内拍照上传坏果与面单享极速赔付"}'::jsonb,
 '/images/demo/ec-cherry.png', 'ON_SALE'),

('019b8500050070008000000000000014', 'SPU-FRS-002', '草原牧场有机低温鲜牛奶 950ml×4 瓶', 'FRESH', '牧语 MeadowPure',
 98.00, 128.00, 80,
 '{"type":["全脂4瓶装","脱脂4瓶装"],"protein":"3.8g/100ml原生乳蛋白","shelf_life":"15天冷藏"}'::jsonb,
 '有机认证牧场当日挤奶、72℃巴氏杀菌锁鲜、3.8g高乳蛋白，全程2-6℃冷链配送。',
 '{"support_7day_return":false,"warranty_months":0,"return_condition":"低温短保乳品不支持7天无理由退货","notes":"破损或胀气漏液拍照即赔"}'::jsonb,
 '/images/demo/ec-milk.png', 'ON_SALE'),

('019b8500050070008000000000000015', 'SPU-FRS-003', '澳洲谷饲 M7 和牛雪花原切牛排套餐 1.2kg', 'FRESH', '牧语 MeadowPure',
 388.00, 468.00, 45,
 '{"combo":["眼肉+西冷组合","菲力尊享装"],"weight":"1.2kg共6片","grade":"澳洲M7谷饲300天"}'::jsonb,
 '整块原切无拼接调理、大理石花纹饱满、附赠海盐黑胡椒与干冰冷链保温箱。',
 '{"support_7day_return":false,"warranty_months":0,"return_condition":"冷冻生鲜肉类不支持7天无理由退货","notes":"收到若严重化冻变质，24小时内拍照全额赔付"}'::jsonb,
 '/images/demo/ec-steak.png', 'ON_SALE'),

-- BEAUTY (1 - OUT_OF_STOCK showcase)
('019b8500050070008000000000000016', 'SPU-BTY-001', '沁润修护玻色因抗老精华护肤礼盒', 'BEAUTY', '妍萃 LuminaSkin',
 760.00, 920.00, 0,
 '{"size":["标准装 50ml","奢享装 100ml"],"key_ingredient":"30%高纯玻色因溶液+泛醇B5"}'::jsonb,
 '专研高浓玻色因修护抗皱，温和无酒精香精，适合敏感肌与熬夜修护，目前热销补货中。',
 '{"support_7day_return":true,"warranty_months":0,"return_condition":"美妆护肤品仅限未拆外盒塑封支持7天无理由退货","notes":"拆封试用不支持无理由退货"}'::jsonb,
 '/images/demo/ec-skincare.png', 'OUT_OF_STOCK')
ON CONFLICT (uuid) DO NOTHING;

-- 32 Product SKUs
INSERT INTO ec_product_sku
    (uuid, product_id, product_uuid, sku_code, sku_name, spec_values, price, original_price, stock, image_url, status)
SELECT s.uuid, p.id, p.uuid, s.sku_code, s.sku_name, s.spec_values::jsonb, s.price, s.original_price, s.stock, p.image_url, s.status
FROM (VALUES
    ('019b8500051070008000000000000001', 'SPU-DIG-001', 'SKU-DIG-001-BLK', '曜石黑', '{"color":"曜石黑"}', 1299.00, 1599.00, 50, 'ON_SALE'),
    ('019b8500051070008000000000000002', 'SPU-DIG-001', 'SKU-DIG-001-SLV', '星光银', '{"color":"星光银"}', 1299.00, 1599.00, 35, 'ON_SALE'),
    ('019b8500051070008000000000000003', 'SPU-DIG-002', 'SKU-DIG-002-256', '钛空灰 / 256GB', '{"color":"钛空灰","storage":"256GB"}', 4999.00, 5499.00, 25, 'ON_SALE'),
    ('019b8500051070008000000000000004', 'SPU-DIG-002', 'SKU-DIG-002-512', '冰川白 / 512GB', '{"color":"冰川白","storage":"512GB"}', 5699.00, 6199.00, 17, 'ON_SALE'),
    ('019b8500051070008000000000000005', 'SPU-DIG-003', 'SKU-DIG-003-16G', '星河银 / 16G+512G', '{"color":"星河银","config":"16G+512G"}', 5699.00, 6299.00, 16, 'ON_SALE'),
    ('019b8500051070008000000000000006', 'SPU-DIG-003', 'SKU-DIG-003-32G', '深空灰 / 32G+1T', '{"color":"深空灰","config":"32G+1T"}', 6899.00, 7499.00, 10, 'ON_SALE'),
    ('019b8500051070008000000000000007', 'SPU-DIG-004', 'SKU-DIG-004-BLK', '石墨黑 / 100W', '{"color":"石墨黑"}', 249.00, 299.00, 100, 'ON_SALE'),
    ('019b8500051070008000000000000008', 'SPU-DIG-004', 'SKU-DIG-004-SLV', '太空银 / 100W', '{"color":"太空银"}', 259.00, 309.00, 60, 'ON_SALE'),

    ('019b8500051070008000000000000009', 'SPU-APP-001', 'SKU-APP-001-BM',  '曜石黑 / M', '{"color":"曜石黑","size":"M"}', 899.00, 1299.00, 40, 'ON_SALE'),
    ('019b8500051070008000000000000010', 'SPU-APP-001', 'SKU-APP-001-BL',  '曜石黑 / L', '{"color":"曜石黑","size":"L"}', 899.00, 1299.00, 30, 'ON_SALE'),
    ('019b8500051070008000000000000011', 'SPU-APP-001', 'SKU-APP-001-WM',  '暖米白 / M', '{"color":"暖米白","size":"M"}', 899.00, 1299.00, 25, 'ON_SALE'),
    ('019b8500051070008000000000000012', 'SPU-APP-002', 'SKU-APP-002-G42', '荧光绿 / 42码', '{"color":"荧光绿","size":"42"}', 599.00, 799.00, 40, 'ON_SALE'),
    ('019b8500051070008000000000000013', 'SPU-APP-002', 'SKU-APP-002-B43', '极夜黑 / 43码', '{"color":"极夜黑","size":"43"}', 599.00, 799.00, 30, 'ON_SALE'),
    ('019b8500051070008000000000000014', 'SPU-APP-003', 'SKU-APP-003-BL',  '雾霾蓝 / L', '{"color":"雾霾蓝","size":"L"}', 229.00, 299.00, 80, 'ON_SALE'),
    ('019b8500051070008000000000000015', 'SPU-APP-003', 'SKU-APP-003-GM',  '燕麦灰 / M', '{"color":"燕麦灰","size":"M"}', 229.00, 299.00, 60, 'ON_SALE'),
    ('019b8500051070008000000000000016', 'SPU-APP-004', 'SKU-APP-004-KM',  '卡其色 / M', '{"color":"卡其色","size":"M"}', 680.00, 880.00, 18, 'OFF_SHELF'),

    ('019b8500051070008000000000000017', 'SPU-HOM-001', 'SKU-HOM-001-WHT', '奶油白 / 标准套装', '{"color":"奶油白"}', 1899.00, 2399.00, 20, 'ON_SALE'),
    ('019b8500051070008000000000000018', 'SPU-HOM-001', 'SKU-HOM-001-GRN', '复古绿 / 磨豆机礼盒', '{"color":"复古绿"}', 2199.00, 2699.00, 14, 'ON_SALE'),
    ('019b8500051070008000000000000019', 'SPU-HOM-002', 'SKU-HOM-002-STD', '水箱版', '{"version":"水箱版"}', 3299.00, 3999.00, 14, 'ON_SALE'),
    ('019b8500051070008000000000000020', 'SPU-HOM-002', 'SKU-HOM-002-PRO', '自动上下水版', '{"version":"上下水版"}', 3699.00, 4399.00, 8, 'ON_SALE'),
    ('019b8500051070008000000000000021', 'SPU-HOM-003', 'SKU-HOM-003-BLU', '冰川蓝 / 礼盒装', '{"color":"冰川蓝"}', 299.00, 399.00, 60, 'ON_SALE'),
    ('019b8500051070008000000000000022', 'SPU-HOM-003', 'SKU-HOM-003-PNK', '樱花粉 / 礼盒装', '{"color":"樱花粉"}', 299.00, 399.00, 50, 'ON_SALE'),
    ('019b8500051070008000000000000023', 'SPU-HOM-004', 'SKU-HOM-004-WHT', '象牙白 / 国AA级', '{"color":"象牙白"}', 369.00, 459.00, 75, 'ON_SALE'),
    ('019b8500051070008000000000000024', 'SPU-HOM-004', 'SKU-HOM-004-GRY', '深空灰 / 国AA级', '{"color":"深空灰"}', 369.00, 459.00, 50, 'ON_SALE'),

    ('019b8500051070008000000000000025', 'SPU-FRS-001', 'SKU-FRS-001-JJ',  'JJ级 2.5kg 原箱', '{"grade":"JJ级","weight":"2.5kg"}', 268.00, 328.00, 40, 'ON_SALE'),
    ('019b8500051070008000000000000026', 'SPU-FRS-001', 'SKU-FRS-001-JJJ', 'JJJ级 2.5kg 尊享箱', '{"grade":"JJJ级","weight":"2.5kg"}', 348.00, 418.00, 25, 'ON_SALE'),
    ('019b8500051070008000000000000027', 'SPU-FRS-002', 'SKU-FRS-002-WHL', '全脂 950ml×4瓶', '{"type":"全脂4瓶装"}', 98.00, 128.00, 50, 'ON_SALE'),
    ('019b8500051070008000000000000028', 'SPU-FRS-002', 'SKU-FRS-002-SKM', '脱脂 950ml×4瓶', '{"type":"脱脂4瓶装"}', 98.00, 128.00, 30, 'ON_SALE'),
    ('019b8500051070008000000000000029', 'SPU-FRS-003', 'SKU-FRS-003-STD', '眼肉+西冷组合 1.2kg', '{"combo":"眼肉+西冷组合"}', 388.00, 468.00, 30, 'ON_SALE'),
    ('019b8500051070008000000000000030', 'SPU-FRS-003', 'SKU-FRS-003-PRO', '菲力尊享装 1.2kg', '{"combo":"菲力尊享装"}', 458.00, 548.00, 15, 'ON_SALE'),

    ('019b8500051070008000000000000031', 'SPU-BTY-001', 'SKU-BTY-001-50',  '标准装 50ml', '{"size":"50ml"}', 760.00, 920.00, 0, 'OUT_OF_STOCK'),
    ('019b8500051070008000000000000032', 'SPU-BTY-001', 'SKU-BTY-001-100', '奢享装 100ml', '{"size":"100ml"}', 1360.00, 1680.00, 0, 'OUT_OF_STOCK')
) AS s(uuid, spu_code, sku_code, sku_name, spec_values, price, original_price, stock, status)
JOIN ec_product p ON p.spu_code = s.spu_code
ON CONFLICT (uuid) DO NOTHING;


-- ------------------------------------------------------------
-- 6. Thirteen Full-Lifecycle Orders (ec_order) & Items (ec_order_item)
-- ------------------------------------------------------------
INSERT INTO ec_order
    (uuid, order_no, buyer_id, status, total_amount, pay_amount, receiver_name, receiver_phone, shipping_address,
     buyer_remark, cancel_reason, paid_at, shipped_at, delivered_at, completed_at, cancelled_at)
VALUES
-- BUYER_1001 (林晓萌 - NORMAL)
('019b8500060070008000000000000001', 'ORD202612040001', 'BUYER_1001', 'PENDING_PAY', 249.00, 249.00,
 '林晓萌', '13800131001', '浙江省杭州市西湖区文三路 90 号东部软件园 A 座 502',
 '请帮忙发顺丰', '', NULL, NULL, NULL, NULL, NULL),

('019b8500060070008000000000000002', 'ORD202612030002', 'BUYER_1001', 'SHIPPED', 899.00, 899.00,
 '林晓萌', '13800131001', '浙江省杭州市西湖区文三路 90 号东部软件园 A 座 502',
 '周末放丰巢柜即可', '', CURRENT_TIMESTAMP - INTERVAL '2 days', CURRENT_TIMESTAMP - INTERVAL '1 day 18 hours', NULL, NULL, NULL),

('019b8500060070008000000000000003', 'ORD202612010003', 'BUYER_1001', 'DELIVERED', 369.00, 369.00,
 '林晓萌', '13800131001', '浙江省杭州市西湖区文三路 90 号东部软件园 A 座 502',
 '', '', CURRENT_TIMESTAMP - INTERVAL '4 days', CURRENT_TIMESTAMP - INTERVAL '3 days 16 hours', CURRENT_TIMESTAMP - INTERVAL '2 days', NULL, NULL),

('019b8500060070008000000000000004', 'ORD202612020004', 'BUYER_1001', 'DELIVERED', 268.00, 268.00,
 '林晓萌', '13800131001', '浙江省杭州市西湖区文三路 90 号东部软件园 A 座 502',
 '冷链请务必多加冰袋', '', CURRENT_TIMESTAMP - INTERVAL '2 days 12 hours', CURRENT_TIMESTAMP - INTERVAL '2 days 6 hours', CURRENT_TIMESTAMP - INTERVAL '1 day', NULL, NULL),

-- BUYER_1002 (陈志远 - SILVER)
('019b8500060070008000000000000005', 'ORD202612040005', 'BUYER_1002', 'PAID_UNSHIPPED', 599.00, 599.00,
 '陈志远', '13900132002', '上海市浦东新区张江高科技园区科苑路 88 号 3 号楼',
 '急用，麻烦尽快发货', '', CURRENT_TIMESTAMP - INTERVAL '5 hours', NULL, NULL, NULL, NULL),

('019b8500060070008000000000000006', 'ORD202611180006', 'BUYER_1002', 'DELIVERED', 229.00, 229.00,
 '陈志远', '13900132002', '上海市浦东新区张江高科技园区科苑路 88 号 3 号楼',
 '', '', CURRENT_TIMESTAMP - INTERVAL '16 days', CURRENT_TIMESTAMP - INTERVAL '15 days', CURRENT_TIMESTAMP - INTERVAL '12 days', NULL, NULL),

('019b8500060070008000000000000007', 'ORD202611290007', 'BUYER_1002', 'AFTER_SALE', 299.00, 299.00,
 '陈志远', '13900132002', '上海市浦东新区张江高科技园区科苑路 88 号 3 号楼',
 '', '', CURRENT_TIMESTAMP - INTERVAL '5 days', CURRENT_TIMESTAMP - INTERVAL '4 days 12 hours', CURRENT_TIMESTAMP - INTERVAL '3 days', NULL, NULL),

-- BUYER_1003 (苏晚晴 - GOLD)
('019b8500060070008000000000000008', 'ORD202611280008', 'BUYER_1003', 'SHIPPED', 1899.00, 1899.00,
 '苏晚晴', '13600133003', '北京市朝阳区建国门外大街 1 号国贸公寓 B 座 1806',
 '易碎品请轻拿轻放', '', CURRENT_TIMESTAMP - INTERVAL '6 days', CURRENT_TIMESTAMP - INTERVAL '5 days 12 hours', NULL, NULL, NULL),

('019b8500060070008000000000000009', 'ORD202611250009', 'BUYER_1003', 'AFTER_SALE', 3299.00, 3299.00,
 '苏晚晴', '13600133003', '北京市朝阳区建国门外大街 1 号国贸公寓 B 座 1806',
 '', '', CURRENT_TIMESTAMP - INTERVAL '9 days', CURRENT_TIMESTAMP - INTERVAL '8 days', CURRENT_TIMESTAMP - INTERVAL '6 days', NULL, NULL),

('019b8500060070008000000000000010', 'ORD202612010010', 'BUYER_1003', 'CANCELLED', 98.00, 0.00,
 '苏晚晴', '13600133003', '北京市朝阳区建国门外大街 1 号国贸公寓 B 座 1806',
 '', '买家拍错规格主动取消', NULL, NULL, NULL, NULL, CURRENT_TIMESTAMP - INTERVAL '3 days'),

-- BUYER_1004 (顾明哲 - VIP)
('019b8500060070008000000000000011', 'ORD202612020011', 'BUYER_1004', 'DELIVERED', 1299.00, 1299.00,
 '顾明哲', '13500138888', '广东省深圳市南山区粤海街道科技南十二路 18 号 22F',
 'VIP加急，顺丰送货上门', '', CURRENT_TIMESTAMP - INTERVAL '3 days', CURRENT_TIMESTAMP - INTERVAL '2 days 18 hours', CURRENT_TIMESTAMP - INTERVAL '1 day 6 hours', NULL, NULL),

('019b8500060070008000000000000012', 'ORD202611200012', 'BUYER_1004', 'COMPLETED', 4999.00, 4999.00,
 '顾明哲', '13500138888', '广东省深圳市南山区粤海街道科技南十二路 18 号 22F',
 '需要企业电子发票', '', CURRENT_TIMESTAMP - INTERVAL '14 days', CURRENT_TIMESTAMP - INTERVAL '13 days 18 hours', CURRENT_TIMESTAMP - INTERVAL '11 days', CURRENT_TIMESTAMP - INTERVAL '5 days', NULL),

('019b8500060070008000000000000013', 'ORD202611300013', 'BUYER_1004', 'AFTER_SALE', 388.00, 388.00,
 '顾明哲', '13500138888', '广东省深圳市南山区粤海街道科技南十二路 18 号 22F',
 '干冰冷链务必保鲜', '', CURRENT_TIMESTAMP - INTERVAL '4 days', CURRENT_TIMESTAMP - INTERVAL '3 days 16 hours', CURRENT_TIMESTAMP - INTERVAL '2 days 8 hours', NULL, NULL)
ON CONFLICT (uuid) DO NOTHING;

-- Order Items
INSERT INTO ec_order_item
    (uuid, order_id, order_uuid, order_no, product_id, product_uuid, sku_id, sku_uuid,
     product_title, sku_name, sku_specs, image_url, unit_price, quantity, subtotal_amount, support_7day_return)
SELECT i.uuid, o.id, o.uuid, o.order_no, p.id, p.uuid, sk.id, sk.uuid,
       p.title, sk.sku_name, sk.spec_values, p.image_url, sk.price, i.qty, sk.price * i.qty,
       COALESCE((p.after_sale_policy ->> 'support_7day_return')::boolean, true)
FROM (VALUES
    ('019b8500061070008000000000000001', 'ORD202612040001', 'SKU-DIG-004-BLK', 1),
    ('019b8500061070008000000000000002', 'ORD202612030002', 'SKU-APP-001-BM',  1),
    ('019b8500061070008000000000000003', 'ORD202612010003', 'SKU-HOM-004-WHT', 1),
    ('019b8500061070008000000000000004', 'ORD202612020004', 'SKU-FRS-001-JJ',  1),
    ('019b8500061070008000000000000005', 'ORD202612040005', 'SKU-APP-002-G42', 1),
    ('019b8500061070008000000000000006', 'ORD202611180006', 'SKU-APP-003-BL',  1),
    ('019b8500061070008000000000000007', 'ORD202611290007', 'SKU-HOM-003-BLU', 1),
    ('019b8500061070008000000000000008', 'ORD202611280008', 'SKU-HOM-001-WHT', 1),
    ('019b8500061070008000000000000009', 'ORD202611250009', 'SKU-HOM-002-STD', 1),
    ('019b8500061070008000000000000010', 'ORD202612010010', 'SKU-FRS-002-WHL', 1),
    ('019b8500061070008000000000000011', 'ORD202612020011', 'SKU-DIG-001-BLK', 1),
    ('019b8500061070008000000000000012', 'ORD202611200012', 'SKU-DIG-002-256', 1),
    ('019b8500061070008000000000000013', 'ORD202611300013', 'SKU-FRS-003-STD', 1)
) AS i(uuid, order_no, sku_code, qty)
JOIN ec_order o ON o.order_no = i.order_no
JOIN ec_product_sku sk ON sk.sku_code = i.sku_code
JOIN ec_product p ON p.id = sk.product_id
ON CONFLICT (uuid) DO NOTHING;


-- ------------------------------------------------------------
-- 7. Logistics & Tracking Records (ec_logistics)
--    Covers IN_TRANSIT, OUT_FOR_DELIVERY, DELIVERED, EXCEPTION
-- ------------------------------------------------------------
INSERT INTO ec_logistics
    (uuid, order_id, order_uuid, order_no, carrier_code, carrier_name, tracking_no, status, tracks, estimated_delivery, exception_reason)
SELECT l.uuid, o.id, o.uuid, o.order_no, l.carrier_code, l.carrier_name, l.tracking_no, l.status, l.tracks::jsonb, l.est_delivery, l.exc_reason
FROM (VALUES
    -- Normal IN_TRANSIT (with OUT_FOR_DELIVERY ready to advance)
    ('019b8500062070008000000000000001', 'ORD202612030002', 'SF', '顺丰速运', 'SF102938475601', 'OUT_FOR_DELIVERY',
     '[
       {"time":"2026-12-02 20:15:00","location":"上海嘉定华东仓","status":"IN_TRANSIT","description":"顺丰速运已收取快件，发往上海青浦中转场"},
       {"time":"2026-12-03 06:40:00","location":"杭州萧山陆运中转场","status":"IN_TRANSIT","description":"快件已到达杭州萧山中转场，正发往西湖文三路营业点"},
       {"time":"2026-12-04 08:30:00","location":"杭州市西湖区文三路网点","status":"OUT_FOR_DELIVERY","description":"快递员周师傅(137****9921)正在为您派送，请保持电话畅通"}
     ]',
     CURRENT_TIMESTAMP + INTERVAL '4 hours', ''),

    -- DELIVERED within 7 days
    ('019b8500062070008000000000000002', 'ORD202612010003', 'JD', '京东物流', 'JDVA20261201003', 'DELIVERED',
     '[
       {"time":"2026-11-30 18:00:00","location":"苏州昆山亚洲一号仓","status":"IN_TRANSIT","description":"商品已出库，交付京东物流承运"},
       {"time":"2026-12-01 09:20:00","location":"杭州市西湖营业部","status":"OUT_FOR_DELIVERY","description":"配送员已出发，准备派送"},
       {"time":"2026-12-02 14:10:00","location":"杭州市西湖区东部软件园","status":"DELIVERED","description":"已由本人签收，感谢使用京东物流"}
     ]',
     CURRENT_TIMESTAMP - INTERVAL '2 days', ''),

    -- DELIVERED fresh cherry
    ('019b8500062070008000000000000003', 'ORD202612020004', 'SF', '顺丰冷链', 'SFCL20261202004', 'DELIVERED',
     '[
       {"time":"2026-12-02 09:30:00","location":"上海浦东冷链生鲜仓","status":"IN_TRANSIT","description":"顺丰冷链已揽收，全程2-6℃温控运输"},
       {"time":"2026-12-03 10:05:00","location":"杭州市西湖区东部软件园","status":"DELIVERED","description":"生鲜包裹已当面签收"}
     ]',
     CURRENT_TIMESTAMP - INTERVAL '1 day', ''),

    -- DELIVERED > 7 days ago
    ('019b8500062070008000000000000004', 'ORD202611180006', 'ZT', '中通快递', 'ZT778899001122', 'DELIVERED',
     '[
       {"time":"2026-11-19 15:00:00","location":"杭州萧山服装仓","status":"IN_TRANSIT","description":"已发货并完成揽收"},
       {"time":"2026-11-22 11:30:00","location":"上海市浦东新区张江驿站","status":"DELIVERED","description":"已签收（代收点签收）"}
     ]',
     CURRENT_TIMESTAMP - INTERVAL '12 days', ''),

    -- DELIVERED (now AFTER_SALE)
    ('019b8500062070008000000000000005', 'ORD202611290007', 'JD', '京东物流', 'JDVA20261129007', 'DELIVERED',
     '[
       {"time":"2026-11-29 19:20:00","location":"上海青浦仓","status":"IN_TRANSIT","description":"包裹已分拣装车"},
       {"time":"2026-12-01 13:45:00","location":"上海市浦东新区科苑路88号","status":"DELIVERED","description":"已签收"}
     ]',
     CURRENT_TIMESTAMP - INTERVAL '3 days', ''),

    -- EXCEPTION: stalled > 48h at transit hub!
    ('019b8500062070008000000000000006', 'ORD202611280008', 'YT', '圆通速递', 'YT889900112233', 'EXCEPTION',
     '[
       {"time":"2026-11-28 21:00:00","location":"广东顺德家电仓","status":"IN_TRANSIT","description":"圆通速递已揽收，发往广州转运中心"},
       {"time":"2026-11-29 16:40:00","location":"郑州华北集散转运中心","status":"IN_TRANSIT","description":"快件已到达郑州转运中心"},
       {"time":"2026-12-01 09:00:00","location":"郑州华北集散转运中心","status":"EXCEPTION","description":"【异常预警】快件在郑州转运中心滞留超过48小时，疑似面单破损等待核实"}
     ]',
     CURRENT_TIMESTAMP + INTERVAL '2 days', '中转中心滞留超48小时，面单破损待承运商核实'),

    -- DELIVERED (now AFTER_SALE exchange)
    ('019b8500062070008000000000000007', 'ORD202611250009', 'SF', '顺丰速运', 'SF202611250009', 'DELIVERED',
     '[
       {"time":"2026-11-26 14:00:00","location":"北京大兴华北仓","status":"IN_TRANSIT","description":"顺丰大件已揽收"},
       {"time":"2026-11-28 16:20:00","location":"北京市朝阳区国贸公寓","status":"DELIVERED","description":"已送货上门并签收"}
     ]',
     CURRENT_TIMESTAMP - INTERVAL '6 days', ''),

    -- DELIVERED VIP high-value headphone (potential damaged claim)
    ('019b8500062070008000000000000008', 'ORD202612020011', 'SF', '顺丰速运', 'SFVIP2026120211', 'DELIVERED',
     '[
       {"time":"2026-12-01 19:00:00","location":"深圳宝安旗舰仓","status":"IN_TRANSIT","description":"顺丰特快已揽收（VIP优先件）"},
       {"time":"2026-12-03 09:15:00","location":"深圳市南山区科技南十二路18号","status":"DELIVERED","description":"已由前台代签收"}
     ]',
     CURRENT_TIMESTAMP - INTERVAL '1 day 6 hours', ''),

    -- DELIVERED VIP phone (COMPLETED)
    ('019b8500062070008000000000000009', 'ORD202611200012', 'SF', '顺丰速运', 'SFVIP2026112012', 'DELIVERED',
     '[
       {"time":"2026-11-20 18:30:00","location":"深圳宝安旗舰仓","status":"IN_TRANSIT","description":"顺丰特快已发出"},
       {"time":"2026-11-23 10:00:00","location":"深圳市南山区科技南十二路18号","status":"DELIVERED","description":"本人凭验证码签收"}
     ]',
     CURRENT_TIMESTAMP - INTERVAL '11 days', ''),

    -- DELIVERED VIP steak (AFTER_SALE approved)
    ('019b8500062070008000000000000010', 'ORD202611300013', 'SF', '顺丰冷链', 'SFCL2026113013', 'DELIVERED',
     '[
       {"time":"2026-11-30 16:00:00","location":"广州南沙冷链仓","status":"IN_TRANSIT","description":"顺丰冷链干冰装箱发出"},
       {"time":"2026-12-02 07:30:00","location":"深圳市南山区科技南十二路18号","status":"DELIVERED","description":"已签收"}
     ]',
     CURRENT_TIMESTAMP - INTERVAL '2 days 8 hours', '')
) AS l(uuid, order_no, carrier_code, carrier_name, tracking_no, status, tracks, est_delivery, exc_reason)
JOIN ec_order o ON o.order_no = l.order_no
ON CONFLICT (uuid) DO NOTHING;


-- ------------------------------------------------------------
-- 8. Five After-Sale Records (ec_after_sale)
--    Covers PENDING_REVIEW, APPROVED, RETURNING, REFUNDED, REJECTED
-- ------------------------------------------------------------
INSERT INTO ec_after_sale
    (uuid, after_sale_no, order_id, order_uuid, order_no, buyer_id, type, reason, refund_amount,
     evidence_images, status, return_tracking_no, audit_remark, audited_by, audited_at)
SELECT a.uuid, a.after_sale_no, o.id, o.uuid, o.order_no, o.buyer_id, a.type, a.reason, a.refund_amount,
       a.evidence_images::jsonb, a.status, a.return_tracking_no, a.audit_remark, a.audited_by, a.audited_at
FROM (VALUES
    ('019b8500063070008000000000000001', 'AS202612030001', 'ORD202611290007', 'RETURN_REFUND',
     '牙刷开机后震动异响，充电底座接触不良，申请质量问题退货退款', 299.00,
     '["/images/demo/evidence-toothbrush-01.png"]', 'PENDING_REVIEW', '', '', '', NULL::timestamp),

    ('019b8500063070008000000000000002', 'AS202612020002', 'ORD202611300013', 'REFUND_ONLY',
     '收到时干冰已完全挥发，其中两盒牛排有解冻渗血情况', 194.00,
     '["/images/demo/evidence-steak-thawed.png"]', 'APPROVED', '',
     '已核验冷链照片属实，同意按50%比例极速赔付，无需寄回', 'cs_operator', (CURRENT_TIMESTAMP - INTERVAL '6 hours')::timestamp),

    ('019b8500063070008000000000000003', 'AS202612010003', 'ORD202611250009', 'EXCHANGE',
     '扫拖机器人基站清水箱轻微漏水，申请换发一台全新主机', 0.00,
     '["/images/demo/evidence-vacuum-tank.png"]', 'RETURNING', 'SF9988776655',
     '已同意换货并安排顺丰上门取件，收到旧机后立即发出新机', 'cs_operator', (CURRENT_TIMESTAMP - INTERVAL '2 days')::timestamp),

    ('019b8500063070008000000000000004', 'AS202611240004', 'ORD202611200012', 'REFUND_ONLY',
     '黑卡VIP 15天价保申请，活动期间降价200元补差价', 200.00,
     '[]', 'REFUNDED', '',
     '核实符合VIP价保政策，已原路退还差价200元', 'catkeeper', (CURRENT_TIMESTAMP - INTERVAL '6 days')::timestamp),

    ('019b8500063070008000000000000005', 'AS202611280005', 'ORD202611180006', 'RETURN_REFUND',
     '尺码偏大想退货', 229.00,
     '[]', 'REJECTED', '',
     '该订单已签收超过7天无理由期限，且买家反馈衣物已下水清洗，不符合退货标准', 'cs_operator', (CURRENT_TIMESTAMP - INTERVAL '3 days')::timestamp)
) AS a(uuid, after_sale_no, order_no, type, reason, refund_amount, evidence_images, status, return_tracking_no, audit_remark, audited_by, audited_at)
JOIN ec_order o ON o.order_no = a.order_no
ON CONFLICT (uuid) DO NOTHING;


-- ------------------------------------------------------------
-- 9. Sample Historical Customer Service Session & Messages
-- ------------------------------------------------------------
INSERT INTO cs_session
    (uuid, bot_id, bot_uuid, customer_id, customer_uuid, title, status, skill_group,
     context_product_uuid, context_order_no, last_message_time)
SELECT '019b8500070070008000000000000001',
       b.id, b.uuid,
       c.id, c.uuid,
       '咨询羽绒服物流进度',
       'AI_SERVING',
       'GENERAL',
       '019b8500050070008000000000000005',
       'ORD202612030002',
       CURRENT_TIMESTAMP - INTERVAL '40 minutes'
FROM cs_bot b, cs_customer c
WHERE b.uuid = '019b8500030070008000000000000001'
  AND c.uuid = '019b8500040070008000000000000001'
ON CONFLICT (uuid) DO NOTHING;

INSERT INTO cs_message
    (uuid, session_id, session_uuid, sender_type, sender_id, sender_uuid, msg_type, content, payload)
SELECT m.uuid, s.id, s.uuid, m.sender_type,
       CASE WHEN m.sender_type = 'CUSTOMER' THEN s.customer_id ELSE 0 END,
       CASE WHEN m.sender_type = 'CUSTOMER' THEN s.customer_uuid ELSE s.bot_uuid END,
       m.msg_type, m.content, m.payload::jsonb
FROM (VALUES
    ('019b8500071070008000000000000001', 'AI', 'TEXT',
     '您好！欢迎来到智选商城，我是您的专属 AI 客服「小智」。请问有什么可以帮您？', '{}'),
    ('019b8500071070008000000000000002', 'CUSTOMER', 'TEXT',
     '帮我看下羽绒服订单 ORD202612030002 到哪了？', '{}'),
    ('019b8500071070008000000000000003', 'AI', 'TEXT',
     '您的订单 ORD202612030002（顺丰速运 SF102938475601）已到达杭州市西湖区文三路网点，快递员周师傅正在派送中，预计今天送达。', '{}')
) AS m(uuid, sender_type, msg_type, content, payload)
JOIN cs_session s ON s.uuid = '019b8500070070008000000000000001'
ON CONFLICT (uuid) DO NOTHING;
