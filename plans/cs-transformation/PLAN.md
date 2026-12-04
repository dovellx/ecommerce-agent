# 电商智能客服系统改造架构与实施计划

> **改造基准**：当前仓库基于 **LangChain4j-AIDeepIn**（Java 21 + Spring Boot 4.1 + LangChain4j 1.22 + LangGraph4j 1.9 + PostgreSQL/pgvector/Apache AGE + Redis + Vue 3 `user-web` / `admin-web`）。  
> **改造目标**：彻底转型为一套**自包含、可演示、可平滑对接真实 ERP/OMS 的电商智能客服系统**，完整覆盖「售前导购 → 售中查单/物流 → 售后退换/理赔 → AI 兜底转人工坐席 → 工单闭环 → 运营复盘与知识反哺」。

---

## 已确认的核心决策（已冻结）

1. **业务场景**：电商场景智能客服（售前导购、查订单/物流、售后退换货、规则政策问答）。
2. **人机协同深度**：AI 自动接待 + 人工坐席实时接管（排队分配、WebSocket 双工、坐席 AI Copilot 辅助）+ 工单闭环。
3. **动态业务数据接入**：内置轻量电商模拟业务域（`ec_*` 表 + 演示数据），通过统一 Port 接口 / 工具抽象接入 AI，未来可平滑切换真实 ERP/OMS 或外部 MCP Server。
4. **前后端重构定位**：彻底转型。应用层裁剪文生图/图库等非客服模块；`user-web` 改造为轻量化访客/买家客服端（含模拟商城体验栏与可嵌入浮窗 `/widget` + `embed.js`）；知识库深度管理、工作流可视化画布、MCP/工具配置全部收拢至 `admin-web`，同时新增人工坐席工作台与客服运营中心。
5. **语音能力（ASR / TTS）**：后端完整保留不破坏，C 端按需轻量接入、不干扰核心图文+富媒体卡片主流程；多模态视觉能力保留并用于买家破损商品/面单照片识别。
6. **存量数据库表策略**：改造期间**保留存量无关表（如 `adi_draw*`）不删除**，所有新增表从迁移脚本 `020_*` 起递增；待全部阶段改造并验收完成后，在 Phase 5 统一提供并执行存量表清理脚本。

---

## 一、现有代码资产盘点：复用、改造与裁剪

| 模块/能力 | 现有实现位置 | 处置策略 | 改造要点说明 |
| :--- | :--- | :--- | :--- |
| 多模型平台与流式调用 | `server/adi-common/.../languagemodel/AbstractLLMService.java` | **直接复用** | 保留多平台切换、多模态视觉（识别破损商品/面单图）、ASR/TTS 语音能力；按场景分层选模型（分类/摘要用轻量模型，主对话用主力模型） |
| 知识库 RAG 与 QA 导入 | `server/adi-common/.../rag/CompositeRag.java`、`service/DocumentQaModeService.java` | **深度增强** | 复用 Excel/CSV QA 问答对导入与分段索引；补齐真实 Reranker（替换 `NoOpContentReranker`）+ 全文关键词混合检索（`pg_trgm` + RRF） |
| LangGraph4j 工作流引擎 | `server/adi-common/.../workflow/WfComponentNameEnum.java`、`node/agent/AgentNode.java` | **定向复用** | 保留 `Classifier` / `KnowledgeRetrieval` / `Switcher` / `HttpRequest` / `Agent` / `HumanFeedback` 等节点编排售后 SOP；剔除生图节点 |
| MCP 工具生态 | `server/adi-common/.../entity/Mcp.java`、`util/CharacterChatHelper.java` | **架构改造** | 从“按个人用户绑定 `adi_user_mcp`”改为“客服机器人系统级工具池”，兼容内置电商工具与外部标准 MCP Server |
| 长短期记忆 | `server/adi-common/.../memory/shortterm/MapDBChatMemoryStore.java`、`memory/longterm/*` | **重构升级** | 短期记忆从本地单机 MapDB 替换为 **Redis + DB 持久化**；长期记忆从挂 `character_id` 改为「买家画像记忆 + 客服口径指令」 |
| Character 角色对话 | `server/adi-common/.../entity/Character.java`、`service/CharacterChatService.java` | **领域解耦** | 拆分「机器人配置 `cs_bot`」与「买家会话 `cs_session`」，支持访客身份、富媒体卡片与人工实时接管 |
| 认证与权限控制 | `server/adi-common/.../filter/TokenFilter.java`、`interceptor/AdminAuthInterceptor.java` | **扩展升级** | 拆分 C 端访客/买家免注册鉴权与 B 端 RBAC 角色（`ADMIN` / `OPERATOR` / `AGENT`） |
| 观测与文件管理 | `server/adi-common/.../entity/LLMCallRecord.java`、`FileGcService`、`TokenMonitor` | **复用扩展** | 复用 LLM Token/耗时监控与 OSS/本地文件上传清理；在此基础上叠加客服核心业务指标大盘 |
| 文生图 / 图库 / 画廊 | `Draw*`、`ExtDrawController`、`user-web/src/views/draw` & `gallery` | **应用层裁剪（库表暂留）** | 清理前后端业务代码、路由与生图工作流组件；存量 `adi_draw*` 表改造期间暂不删，Phase 5 收尾清理 |
| 用户端 KB/WF/MCP 编排页 | `user-web/src/views/knowledge-base-manage`、`workflow`、`mcp` | **迁移收拢** | 目前 `admin-web` 仅有基础列表页，需将文档上传、QA 管理、图谱查看、工作流可视化画布全部迁入 `admin-web` |

### 现状代码中 5 个必须提前处理的架构级约束

1. **概念耦合**：`adi_character` 同时扮演“AI 角色设定”和“单个用户的聊天会话容器”，智能客服必须拆分为 `cs_bot`（配置）与 `cs_session`（会话）。
2. **单机内存瓶颈**：短期记忆依赖本地嵌入式文件库 `MapDBChatMemoryStore`，既无法水平扩展，也无法将人工坐席插话同步进后续 AI 上下文。
3. **工具鉴权倒挂**：`CharacterChatHelper` 当前通过 `userMcpService.createMcpClients(character.getUserId(), ...)` 加载个人 MCP，而买家端不能拥有工具配置权限，且必须强制透传服务端认证的 `customerId`/`buyerId` 防越权查单。
4. **单向推送限制**：当前仅有单向 `SseManager`（且限制 `MAX_WEB_CONCURRENT = 1`），无法支撑“买家 ↔ 人工坐席”双工实时聊天与排队状态推送，必须引入 WebSocket + Redis Pub/Sub。
5. **前端依赖差异**：工作流画布（`@vue-flow/core`）和知识图谱（`cytoscape`）目前只安装在 `user-web`（Vue 3.5 / Vite 4.5），迁移到 `admin-web`（Vue 3.4 / Vite 3.2）前需同步对齐依赖与构建配置。

---

## 二、目标系统架构设计

### 2.1 系统分层架构

```mermaid
flowchart TB
    subgraph Client["前端与触点层"]
        C1["买家独立客服页 /cs (user-web) - 含内置模拟商城体验栏"]
        C2["可嵌入浮窗 /widget + embed.js - 支持 postMessage 透传上下文"]
        A1["人工坐席工作台 (admin-web) - 三栏实时接待 + AI Copilot"]
        A2["客服运营与配置后台 (admin-web) - KB/FAQ、工作流画布、机器人、工单、模拟电商、大盘"]
    end

    subgraph Gateway["统一接入与鉴权层 (Spring Boot 4)"]
        G1["C 端网关 (adi-chat -> /cs/api/**) - 访客 Token / 模拟买家切换"]
        G2["B 端网关 (adi-admin -> /admin/**) - RBAC: ADMIN / OPERATOR / AGENT"]
        G3["实时消息网关 (/ws/customer, /ws/agent) - Spring WebSocket + Redis Pub/Sub"]
    end

    subgraph Core["智能客服核心业务域"]
        S1["AI 客服编排引擎 (护栏 -> FAQ快筛 -> 意图路由 -> RAG/Agent/SOP)"]
        S2["会话与人机协同引擎 (状态机 / 排队路由 / 坐席负载 / 转接 / Copilot)"]
        S3["工单与质检闭环 (工单流转 / SLA 预警 / CSAT / 未命中聚类)"]
        S4["内置轻量电商域 + 业务工具适配层 (商品 / 订单 / 物流 / 售后)"]
    end

    subgraph Base["复用的 AI 能力底座 (adi-common)"]
        B1["多模型服务 (Chat / Vision / ASR / TTS)"]
        B2["Hybrid RAG (pgvector + pg_trgm全文 + Reranker + AGE图谱)"]
        B3["LangGraph4j 工作流 (售后 SOP / 审批流)"]
        B4["长短期记忆 (Redis短期 + 买家画像/口径指令)"]
        B5["MCP 工具与观测 (LLMCallRecord / File GC)"]
    end

    subgraph Data["数据存储层"]
        D1["PostgreSQL (pgvector + Apache AGE + 业务表)"]
        D2["Redis (会话路由 / 排队 / 短期记忆 / PubSub)"]
        D3["本地存储 / 阿里云 OSS (买家破损图 / 文档)"]
    end

    C1 --> G1
    C2 --> G1
    C1 --> G3
    C2 --> G3
    A1 --> G2
    A1 --> G3
    A2 --> G2

    G1 --> S1
    G1 --> S2
    G1 --> S4
    G2 --> S2
    G2 --> S3
    G2 --> S4
    G3 --> S2

    S1 --> B1
    S1 --> B2
    S1 --> B3
    S1 --> B4
    S1 --> S4
    S2 --> B4
    S4 --> B5

    Core --> Data
    Base --> Data
```

### 2.2 会话生命周期状态机

```mermaid
stateDiagram-v2
    [*] --> AI_SERVING: 买家进入会话 (欢迎语 + 猜你想问)
    AI_SERVING --> AI_SERVING: 多轮 AI 问答 / 工具查单 / 售后 SOP
    AI_SERVING --> QUEUING: 触发转人工 (用户主动 / 情绪投诉 / 置信度低 / 高风险售后)
    AI_SERVING --> CLOSED: 买家结束或超时自动关闭

    QUEUING --> AGENT_SERVING: 路由引擎分配坐席 / 坐席手动接单 (推送 AI 会话摘要)
    QUEUING --> AI_SERVING: 买家取消排队继续 AI 咨询
    QUEUING --> TICKET_CREATED: 非工作时间或排队超时引导留言建工单
    TICKET_CREATED --> CLOSED: 工单已受理

    AGENT_SERVING --> AGENT_SERVING: 坐席实时对话 / AI Copilot 推荐回复 / 建工单
    AGENT_SERVING --> AGENT_SERVING: 坐席转接其他技能组坐席
    AGENT_SERVING --> AI_SERVING: 坐席释放回 AI 托管
    AGENT_SERVING --> CLOSED: 坐席或买家结束会话

    CLOSED --> [*]: 触发 CSAT 满意度评价卡片 + 异步提取买家长期画像
```

---

## 三、核心领域模型与数据库设计

> 严格遵循 `docs/cn/dev/database.md` 规范：
> - 每张新表必须携带：`id (bigserial)`、`uuid (varchar(32) UUIDv7 无连字符)`、`create_time (timestamp default CURRENT_TIMESTAMP)`、`update_time (timestamp default CURRENT_TIMESTAMP)`（配 `trigger_<表名>_update_time` BEFORE UPDATE 触发器）、`is_deleted (boolean default false)`。
> - 外键格式 `xx_id`，按需冗余 `xx_uuid varchar(32)`。
> - **URL、API 路径、WebSocket、文件名、Redis Key、向量/图谱元数据，凡与表数据绑定的只能使用 `uuid`，严禁暴露 `id`。**
> - 迁移脚本放在 `server/db_migration/`，紧接 `019_character_memory_ssot.sql` 从 `020_*` 递增。

### 3.1 客服主体与会话域（`cs_*`）

| 表名 | 核心字段 | 职责说明 |
| :--- | :--- | :--- |
| `cs_bot` | `uuid`, `name`, `avatar`, `welcome_message`, `quick_questions (jsonb)`, `system_prompt`, `chat_model_id`, `fast_model_id`, `kb_ids`, `tool_codes`, `after_sale_workflow_uuid`, `handoff_policy (jsonb)`, `guardrail_config (jsonb)`, `is_default`, `is_enable` | 客服机器人全局配置；区分主力对话模型与轻量分类/摘要模型 |
| `cs_customer` | `uuid`, `visitor_token`, `external_buyer_id`, `nickname`, `phone_masked`, `vip_level`, `channel (WEB/WIDGET)`, `tags (jsonb)`, `last_active_time` | 访客与电商买家统一身份；匿名访客自动签发 `visitor_token`，演示切换/外部注入后绑定 `external_buyer_id` |
| `cs_session` | `uuid`, `bot_id/bot_uuid`, `customer_id/customer_uuid`, `status (AI_SERVING/QUEUING/AGENT_SERVING/CLOSED)`, `skill_group`, `assigned_agent_id`, `intent_category`, `sentiment_score`, `context_product_uuid`, `context_order_no`, `ai_summary`, `handoff_reason`, `csat_score (1-5)`, `csat_comment`, `first_response_ms`, `closed_at` | 一通完整客服接待会话，记录上下文商品/订单、分配坐席、情绪与满意度、AI 交接摘要及 SLA 基础字段 |
| `cs_message` | `uuid`, `session_id/session_uuid`, `sender_type (CUSTOMER/AI/AGENT/SYSTEM)`, `sender_id`, `msg_type (TEXT/IMAGE/AUDIO/CARD_PRODUCT/CARD_ORDER/CARD_LOGISTICS/CARD_ACTION_CONFIRM/CARD_CSAT/SYSTEM_EVENT)`, `content`, `payload (jsonb)`, `ref_sources (jsonb)`, `tool_calls (jsonb)`, `feedback (NONE/LIKE/DISLIKE)`, `is_hit_kb`, `kb_top_score` | 统一消息存储；富媒体卡片结构存 `payload`；记录知识命中最高分与点踩，直接支撑“未命中问题聚类” |

### 3.2 坐席、权限与路由域

| 表名 | 核心字段 | 职责说明 |
| :--- | :--- | :--- |
| `adi_user`（增量变更） | 新增 `role (varchar(32) default 'USER')`：`ADMIN` / `OPERATOR` / `AGENT` / `USER` | 升级单布尔 `is_admin` 为最小可用 RBAC，向后兼容原管理员账号（`is_admin = true` 迁移为 `ADMIN`） |
| `cs_agent_profile` | `uuid`, `user_id`, `display_name`, `work_status (ONLINE/BUSY/BREAK/OFFLINE)`, `skill_groups (jsonb: PRE_SALE/AFTER_SALE/VIP)`, `max_concurrent (default 5)`, `current_load`, `last_heartbeat` | 人工坐席档案与实时负载配置，配合 Redis 维护在线心跳与并发接待数 |
| `cs_quick_reply` | `uuid`, `category`, `shortcut`, `title`, `content`, `scope (GLOBAL/PERSONAL)`, `owner_user_id`, `use_count` | 坐席快捷短语库（如 `/fh` 快捷触发发货时效说明） |
| `cs_session_transfer_log` | `uuid`, `session_id`, `session_uuid`, `from_type`, `from_agent_id`, `to_agent_id`, `to_skill_group`, `reason` | 会话转人工、坐席间转接、退回 AI 的完整审计轨迹 |

### 3.3 工单闭环域（`cs_ticket*`）

| 表名 | 核心字段 | 职责说明 |
| :--- | :--- | :--- |
| `cs_ticket` | `uuid`, `ticket_no`, `session_id/session_uuid`, `customer_id/customer_uuid`, `order_no`, `after_sale_no`, `category (REFUND/EXCHANGE/LOGISTICS/COMPLAINT/INVOICE/OTHER)`, `priority (P1/P2/P3/P4)`, `status (OPEN/ASSIGNED/IN_PROGRESS/PENDING_CUSTOMER/RESOLVED/CLOSED)`, `title`, `description`, `attachments (jsonb)`, `assignee_id`, `sla_deadline`, `resolution`, `resolved_at` | 异步售后与复杂问题工单主表，支持 AI 自动建单、坐席一键转单、访客离线留言建单 |
| `cs_ticket_log` | `uuid`, `ticket_id`, `ticket_uuid`, `operator_type (SYSTEM/AI/AGENT/CUSTOMER)`, `operator_id`, `action`, `content`, `attachments (jsonb)` | 工单处理时间线与流转记录 |

### 3.4 内置轻量电商模拟业务域（`ec_*`）

| 表名 | 核心字段 | 演示与业务覆盖 |
| :--- | :--- | :--- |
| `ec_product` & `ec_product_sku` | `uuid`, `spu_code`, `title`, `category`, `brand`, `price`, `original_price`, `stock`, `specs (jsonb)`, `highlights`, `after_sale_policy (jsonb: support_7day_return, warranty_months)`, `image_url`, `status` | 预置 15~20 个典型多品类电商商品（服饰尺码、3C 数码参数、生鲜不支持 7 天无理由等，覆盖不同售后策略） |
| `ec_order` & `ec_order_item` | `uuid`, `order_no`, `buyer_id`, `status (PENDING_PAY/PAID_UNSHIPPED/SHIPPED/DELIVERED/AFTER_SALE/COMPLETED/CANCELLED)`, `total_amount`, `pay_amount`, `receiver_name`, `receiver_phone`, `shipping_address`, `paid_at`, `shipped_at`, `delivered_at` | 预置 3~4 个典型测试买家及覆盖全状态的测试订单（含超 7 天签收、未发货改地址、已发货在途、破损待理赔等） |
| `ec_logistics` | `uuid`, `order_no`, `carrier_name`, `tracking_no`, `status (IN_TRANSIT/OUT_FOR_DELIVERY/DELIVERED/EXCEPTION)`, `tracks (jsonb)`, `estimated_delivery` | 含正常在途、已签收、滞留异常件等场景，支撑催件/丢件核实工单流程 |
| `ec_after_sale` | `uuid`, `after_sale_no`, `order_no`, `buyer_id`, `type (REFUND_ONLY/RETURN_REFUND/EXCHANGE)`, `reason`, `refund_amount`, `evidence_images (jsonb)`, `status (PENDING_REVIEW/APPROVED/RETURNING/REFUNDED/REJECTED)`, `audit_remark` | 记录 AI 辅助提交并经买家确认生成的售后单，后台可审批并实时回推买家消息 |

---

## 四、核心引擎与关键能力设计

### 4.1 AI 电商客服混合编排引擎（Hybrid Orchestrator）

```mermaid
flowchart LR
    In["买家消息 (文本/图片/商品订单上下文)"] --> L1["L1 前置护栏与信号探测 (敏感词/情绪/显式转人工/订单号抽取)"]
    L1 -- "触发强转人工" --> Handoff["转人工排队引擎"]
    L1 -- "通过" --> L2["L2 精准 FAQ 快筛 (DocumentSegmentQuestion >= 0.88)"]
    L2 -- "高置信命中" --> Out["输出标准答复 + 关联快捷引导"]
    L2 -- "未命中" --> L3["L3 轻量意图路由 Classifier (售前/售中/售后/规则)"]

    L3 -- "售前导购" --> P1["商品检索工具 + 商品知识库 -> CARD_PRODUCT"]
    L3 -- "售中查单/物流" --> P2["订单/物流工具(绑定buyerId) -> CARD_ORDER/CARD_LOGISTICS"]
    L3 -- "售后退换/破损" --> P3["LangGraph4j 售后 SOP + Vision看图 -> CARD_ACTION_CONFIRM"]
    L3 -- "政策规则问答" --> P4["Hybrid RAG (向量+全文+Rerank) -> 强依据约束生成"]

    P1 --> L4["L4 后置置信度与安全校验 (低置信/点踩/大额争议 -> 引导转人工)"]
    P2 --> L4
    P3 --> L4
    P4 --> L4
    L4 --> Out
```

**关键技术要求**：
1. **Hybrid RAG + Rerank**：
   - 在 `adi-common/rag` 中新增 `HttpContentReranker`（实现现有 `ContentReranker` 接口，替换 `NoOpContentReranker`），支持对接硅基流动 / 阿里灵积等 Rerank API（未配置时安全降级为 NoOp）。
   - 在 PostgreSQL `adi_document_segment` 上基于 `pg_trgm` 补充关键词检索，与 `pgvector` 语义召回执行 **RRF（Reciprocal Rank Fusion）融合**。
   - 知识库支持业务分类标签（`PRODUCT` / `POLICY` / `PROMOTION` / `FAQ`），按意图动态过滤检索范围。
2. **电商业务工具与安全红线**：
   - 抽象 `EcommerceQueryPort`、`EcommerceActionPort`（默认读写本地 `ec_*` 表；未来可平滑替换为外部 ERP/OMS 或远程 MCP Server）。
   - **越权防护**：工具签名**严禁由 LLM 传入 `buyerId`/`customerId`**；统一由服务端鉴权上下文 `CsSessionContext` 强制注入并校验订单归属。
   - **写操作二次确认**：`prepareAfterSale`、`prepareCancelOrder`、`prepareAddressChange` 只生成带幂等 `action_token` 的待确认草稿并返回 `CARD_ACTION_CONFIRM` 卡片；仅在买家点击“确认提交”调用确定性后端 API 后才修改业务状态。大额退款（如 `> 500 元`）或超 7 天争议单自动升级转人工/建工单。
   - **多模态看图定损**：复用现有 Vision 模型能力解析买家上传的破损商品/面单照片，自动附带到售后草稿或工单中。
3. **长短期记忆重构**：
   - **短期记忆**：新增 `RedisChatMemoryStore` 替换 `MapDBChatMemoryStore`（Key `cs:memory:{sessionUuid}`，TTL 24h，缺失时从 `cs_message` 最近 N 轮重建），人工坐席回复同步写入同一上下文窗口。
   - **长期记忆**：解耦原 `characterId`，拆分为「买家画像记忆（按 `customerId`）」+「客服口径指令（按 `botId`）」。

### 4.2 人机协同、WebSocket 双工通信与坐席 Copilot

1. **WebSocket + Redis Pub/Sub**：
   - 新增 `spring-boot-starter-websocket`，提供 `/ws/customer?token={visitorToken}` 与 `/ws/agent?token={staffToken}`。
   - 通过 Redis Pub/Sub 实现跨实例消息投递，定义统一 JSON 帧：`AI_STREAM_CHUNK`、`AI_STREAM_DONE`、`MSG_NEW`、`QUEUE_POSITION`、`SESSION_ASSIGNED`、`SESSION_CLOSED`、`COPILOT_SUGGESTION`。
2. **转人工策略与路由排队**：
   - 4 类可配置触发规则：显式请求转人工、负向情绪/投诉词、低置信度/连续点踩、高风险售后规则。
   - Redis SortedSet 按技能组排队（VIP 买家加权），分配给同技能组 + `ONLINE` + 未满载 + 当前负载最低的坐席（同客户历史坐席优先）；无在线坐席时引导离线建工单。
3. **坐席 AI Copilot**：
   - **接管自动摘要**：切到 `AGENT_SERVING` 时用 `fast_model` 生成结构化摘要（诉求、情绪、关联订单、AI 已核查结论）。
   - **实时回复推荐**：买家每发一条新消息异步生成 1~3 条候选回复与知识出处，坐席一键采纳或编辑发送。
   - **知识反哺**：坐席可将优质人工问答一键收录进指定 FAQ 知识库并触发索引。

### 4.3 工单闭环与运营监控

- 工单状态机：`OPEN` → `ASSIGNED` → `IN_PROGRESS` → `PENDING_CUSTOMER` → `RESOLVED` → `CLOSED`。
- 复用 `Jobs.java` 定时巡检 SLA 超时工单；工单处理进展通过系统消息卡片回推买家。
- 运营大盘核心指标：会话总量、**AI 独立解决率**、转人工率、首响时长（FRT）、平均处理时长（AHT）、满意度（CSAT）、Token 单会话成本、**未命中/点踩高频问题 Top N 一键转 FAQ**。

---

## 五、前后端重构与模块规划

### 5.1 后端 Maven 模块组织

```text
server/
├── adi-common/      # 纯基础底座：多模型(含Vision/ASR/TTS)、Hybrid RAG/Rerank、LangGraph4j、记忆、MCP、文件、观测、RBAC
├── adi-ecommerce/   # 新增：轻量模拟电商域 (ec_* 实体/服务/演示数据) + EcommerceQueryPort/ActionPort
├── adi-cs/          # 新增：智能客服核心域 (cs_* 实体/服务、AI 编排引擎、WebSocket、路由排队、Copilot、工单)
├── adi-chat/        # 改造为 C 端访客/买家客服与模拟体验 API 网关 (/cs/api/**) —— 清理 Draw/Prompt/自建入口
├── adi-admin/       # 升级为 B 端运营 + 坐席工作台网关 (/admin/**)，接入 RBAC 细粒度权限控制
└── adi-bootstrap/   # 启动装配模块
```

### 5.2 前端职责划分

- **`user-web`（买家客服端 + 可嵌入 Widget）**：
  - 裁剪 `draw/`、`gallery/`、`knowledge-base/`、`knowledge-base-manage/`、`workflow/`、`mcp/`、`PromptStore`、`ApiKeyModal`、`LLMSelector`。
  - 新增 `/cs`（含折叠式「模拟商城体验抽屉」：切换测试买家、挑商品咨询、查本人订单/物流/工单）+ 全套富媒体卡片组件 + `/widget` & `public/embed.js`。
- **`admin-web`（客服运营中心 + 人工坐席工作台）**：
  - 迁入 `user-web` 的知识库深度管理（文档上传、分段、QA 批量导入/生成、知识图谱）与工作流可视化画布（补齐并兼容 `@vue-flow/core`、`cytoscape`、`markdown-it`）。
  - 新增：人工坐席三栏工作台（含 AI Copilot）、工单管理中心、机器人与转人工策略配置、会话质检与知识反哺、模拟电商数据后台、客服运营大盘。

---

## 六、分阶段实施路线图与验收标准

| 阶段 | 名称 | 核心交付内容 | 验收标准（Milestone） |
| :--- | :--- | :--- | :--- |
| **Phase 0** | **工程减法与底座重构** | 1. 裁剪前后端 `Draw`/图库/生图节点等无关业务代码（存量库表暂保留，ASR/TTS 保留）；2. 升级 `adi_user.role` + RBAC 拦截器；3. `RedisChatMemoryStore` 替换 MapDB；4. 创建 `adi-ecommerce`、`adi-cs` Maven 子模块。 | `mvn test`、`user-web`/`admin-web` type-check 与 lint 全通过；不同角色鉴权生效；MapDB 彻底移除；存量库表未破坏。 |
| **Phase 1** | **电商模拟域与客服数据地基** | 1. 编写 `020_*`/`021_*` SQL 迁移脚本与演示 Seed 数据；2. 实现 `ec_*` CRUD 与 `EcommerceQueryPort`/`EcommerceActionPort`；3. 实现 `cs_bot`/`cs_customer`/`cs_session`/`cs_message` 基础 API 与访客鉴权；4. `admin-web` 增加模拟电商数据管理页。 | 访客免注册可获取 Token 创建会话；支持切换测试买家；管理端可查看和修改模拟商品、订单、物流状态。 |
| **Phase 2** | **AI 电商客服核心引擎** | 1. 落地 `HttpContentReranker` + `pg_trgm` Hybrid Search；2. 实现 4 层编排管线（护栏 → FAQ → 意图路由 → 4 条专业子链路）；3. 接入安全电商工具（强制 `buyerId` 隔离 + 写操作确认卡）与售后 SOP 工作流（含 Vision 破损图识别）；4. 重构长期记忆为「买家画像 + 机器人口径指令」。 | 实测 4 大核心场景通过：商品导购出商品卡、查订单/物流出轨迹卡、退货申请经资格校验+确认卡落库、规则政策问答精准引用不幻觉。 |
| **Phase 3** | **管理端能力收拢与配置化** | 1. 将 `user-web` 的知识库深度管理（文档/分段/QA/图谱）与工作流可视化画布迁入 `admin-web`；2. 开发机器人与转人工/护栏策略配置页；3. 升级统一业务工具与 MCP 管理页。 | 运营人员全部在 `admin-web` 内完成“导入电商政策与 FAQ → 编辑售后工作流 → 绑定客服机器人 → 生效”。 |
| **Phase 4** | **人机协同、坐席工作台与全新买家端** | 1. 引入 WebSocket + Redis Pub/Sub 实时消息总线；2. 实现转人工排队与技能组路由分配；3. 开发 `admin-web` 三栏人工坐席工作台 + AI Copilot（摘要、回复推荐、快捷短语、转接）；4. 重构 `user-web` 为买家客服端（含模拟商城抽屉、富媒体卡片、CSAT）+ `/widget` & `embed.js`。 | 端到端演示无缝接管：买家转人工 → 排队 → 坐席接单看摘要与推荐回复 → 双方实时图文沟通 → 结束触发满意度评价；`embed.js` 可独立嵌入外部 HTML 页面。 |
| **Phase 5** | **工单闭环、运营监控与知识飞轮** | 1. 实现 `cs_ticket` 工单流转、SLA 巡检与买家通知回推；2. 开发客服运营大盘；3. 上线会话质检与“未命中/点踩 Top N → 一键转 FAQ”闭环；4. 补充集成测试、更新 Docker/Nginx（含 WebSocket Upgrade）与文档，并提供存量冗余库表清理脚本。 | 工单全流程与回推畅通；大盘指标准确；未命中问题转 FAQ 后再次提问命中；Docker/Nginx 全链路可运行；历史表按清理脚本可安全收尾。 |

---

## 七、统一工程校验命令（对应 `.github/workflows/ci.yml`）

每个阶段收尾提交前必须执行并通过以下校验（按该阶段涉及范围）：

```bash
# 后端编译与单元测试
cd server && mvn -B -ntp test

# 买家端类型检查与代码规范
cd user-web && pnpm run type-check && pnpm lint

# 管理端代码规范与类型检查
cd admin-web && pnpm lint && pnpm run type-check
```
