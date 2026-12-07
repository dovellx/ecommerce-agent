# 电商智能客服改造进度与跨会话交接台账

> **使用规则**：每个阶段（Phase）新开会话时，**先阅读本文件与 `plans/cs-transformation/PLAN.md`**；每个阶段结束提交前，**必须更新本文件的状态表、契约登记表与阶段交接日志**，确保下一会话零偏差无缝衔接。

---

## 一、阶段状态总览

| Phase | 阶段名称 | 状态 | 对应分支 / Commit | 完成日期 | 校验状态（mvn / user-web / admin-web） |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Phase 0** | 工程减法与底座重构 | `DONE` | `main` | 2026-12-04 | mvn PASS (247/247) / user-web PASS / admin-web PASS |
| **Phase 1** | 电商模拟域与客服数据地基 | `DONE` | `main` | 2026-12-04 | mvn PASS (266/266) / admin-web PASS / DB Seed & E2E PASS |
| **Phase 2** | AI 电商客服核心引擎 | `DONE` | `main` | 2026-12-04 | mvn PASS (293/293) / DB Migration 024 & pg_trgm PASS |
| **Phase 3** | 管理端能力收拢与配置化 | `DONE` | `main` | 2026-12-05 | mvn PASS (301/301) / admin-web PASS / user-web PASS / E2E & UI PASS |
| **Phase 4** | 人机协同、坐席工作台与全新买家端 | `DONE` | `main` | 2026-12-07 | mvn PASS (313/313) / user-web PASS / admin-web PASS |
| **Phase 5** | 工单闭环、运营监控与知识飞轮 | `DONE` | `main` | 2026-12-07 | mvn PASS (321/321) / user-web PASS / admin-web PASS |

状态约定：`TODO` / `IN_PROGRESS` / `DONE`

---

## 二、已冻结的核心契约登记表（Contract Registry）

> 跨会话最容易漂移的是：**SQL 迁移编号、枚举值、API 路径、WebSocket 事件名、富媒体卡片 JSON Schema、Redis Key 前缀**。每个阶段一旦定型，必须登记于此，后续阶段严格遵守。

### 2.1 数据库迁移编号
- 改造前基线最新脚本：`server/db_migration/019_character_memory_ssot.sql`
- 下一可用迁移脚本编号：**`026`**
- 已新增迁移脚本清单：
  - `server/db_migration/020_user_role_rbac.sql`：为 `adi_user` 新增 `role varchar(32) NOT NULL DEFAULT 'USER'`，将历史 `is_admin = true` 迁移为 `ADMIN`，增加 `chk_adi_user_role` CHECK 约束与 `idx_adi_user_role` 索引（已同步全量基线 `all_ddl.sql` 与 `all_dml.sql`）
  - `server/db_migration/021_ecommerce_sim_tables.sql`：新增轻量电商模拟域 6 张表（`ec_product`、`ec_product_sku`、`ec_order`、`ec_order_item`、`ec_logistics`、`ec_after_sale`），统一携带 `id`/`uuid`(UUIDv7 32位)/`create_time`/`update_time` 触发器/`is_deleted`、状态 CHECK 约束与业务唯一索引（已同步 `all_ddl.sql`）
  - `server/db_migration/022_cs_core_tables.sql`：新增客服核心域 7 张表（`cs_bot`、`cs_customer`、`cs_session`、`cs_message`、`cs_agent_profile`、`cs_quick_reply`、`cs_session_transfer_log`），遵循同一建表规范与枚举 CHECK 约束（已同步 `all_ddl.sql`）
  - `server/db_migration/023_cs_demo_seed.sql`：可重复执行（幂等）的演示 Seed SQL（3 个 RBAC 演示员工账号 + 2 个坐席档案、1 个电商政策 FAQ 知识库含 10 组 QA 问答对、1 个默认客服机器人、6 条全局快捷短语、4 个演示买家、16 个多品类商品 + 32 个 SKU、13 笔全状态订单 + 10 条正常/异常物流轨迹 + 5 笔全状态售后单、1 条演示历史会话）
  - `server/db_migration/024_cs_ai_engine_schema.sql`：可重复执行（幂等）的 Phase 2 增量脚本：启用 `pg_trgm` 扩展并在 `adi_document_segment.content` / `adi_document_segment_question.content` 建立 GIN trigram 索引；为 `adi_knowledge_base` 新增 `biz_category`（`PRODUCT`/`POLICY`/`PROMOTION`/`FAQ`）并标记种子知识库为 `POLICY`；为 3 张长期记忆表新增 `(scope_type, scope_id)`（`CHARACTER`/`CUSTOMER`/`BOT`）解耦 `character_id`；预置 LangGraph4j 售后标准 SOP 工作流（`uuid: 019b8500080070008000000000000001`）并绑定至默认机器人 `cs_bot.after_sale_workflow_uuid`，预置 3 条机器人全局口径指令与 1 条 VIP 买家画像事实（已同步 `all_ddl.sql`）
  - `server/db_migration/025_cs_ticket_tables.sql`：可重复执行（幂等）的 Phase 5 工单闭环迁移脚本，新增 `cs_ticket` / `cs_ticket_log`（含 `source`/`category`/`priority`/`status` CHECK 约束、SLA 索引、`update_time` 触发器及 3 条演示工单与时间线日志；已同步 `all_ddl.sql`）
  - `server/db_migration/999_cleanup_legacy_draw_tables.sql`：独立的存量冗余文生图/图库表清理脚本（附带执行前 `pg_dump` 备份说明与只读 Pre-flight 核查 SQL，安全删除 `adi_draw_comment`/`adi_draw_star`/`adi_draw` 并软删除 `adi_workflow_component` 历史生图组件；已同步移除 `FileGcMapper.xml` 对 `adi_draw` 的全部引用）

### 2.2 RBAC 角色枚举（`adi_user.role`）与注解用法
- `ADMIN`：超级管理员（全量权限，兼容原 `is_admin = true`）
- `OPERATOR`：客服运营/知识库管理员（机器人配置、KB/FAQ、工作流、工具、质检、大盘、模拟电商数据）
- `AGENT`：人工坐席（坐席工作台、快捷短语、工单处理）
- `USER`：保留的普通登录用户角色
- **鉴权注解与拦截器契约**（`com.moyz.adi.common.annotation.RequireRoles` + `com.moyz.adi.common.enums.UserRoleEnum` + `AdminAuthInterceptor`）：
  - 用法：在 Controller 类或方法上标注 `@RequireRoles({UserRoleEnum.ADMIN, UserRoleEnum.OPERATOR})`（命中任一角色放行；方法级注解优先并覆盖类级注解；不限于 `adi-admin` 包）。
  - 兜底策略：位于 `com.moyz.adi.admin*` 包内且未标注 `@RequireRoles` 的接口默认 fail-closed，仅放行 `ADMIN`。
  - 状态码约定：未登录返回 `401 Unauthorized`；已登录但角色不匹配返回 `403 Forbidden`（避免 `admin-web` 中低权限员工触发 401 被强制登出）。
  - 向后兼容：`User#resolveRole()` 优先读取 `role`，缺失时按 `isAdmin` 回退（`true -> ADMIN`，否则 `USER`）；`UserService` 新建/编辑用户时双向同步 `role` 与 `isAdmin`。
  - 异步分发约定：`AdminAuthInterceptor#preHandle` 放行 `DispatcherType.ASYNC` 与 `DispatcherType.ERROR`（首次 `REQUEST` 分发已完成鉴权），确保 `/admin/workflow/run/**`、`/admin/workflow/runtime/resume/**` 等 `SseEmitter` 异步完成后不会因 `ThreadContext` 清空返回 401。
  - 已打标分组：系统级（`ADMIN`：`AdminUserController`、`SystemConfigController`、`AdminModelController`、`ModelPlatformController`、`AdminFileController#search/del`、`AdminWfComponentController`）；运营级（`ADMIN`/`OPERATOR`：`AdminKbController`、`AdminDocumentController`、`AdminDocumentSegmentController`、`AdminKbGraphController`、`AdminWorkflowController`、`AdminWorkflowRuntimeController`、`AdminMcpController`、`AdminCsBotController`、`AdminCsEngineController`、`AdminEc*Controller`、`AdminFileController#upload/imageUpload`、`AdminCharacterController`、`AdminCharacterPresetController`、`TokenMonitorController`、`StatisticController`）。

### 2.3 API 与实时端点前缀规范
- C 端访客/买家客服接口：`/cs/api/**`（`adi-chat`）
  - **鉴权与隔离契约**：由 `CsVisitorAuthFilter`（`@Order(Ordered.LOWEST_PRECEDENCE - 3)`，早于 `ExtApiAuthFilter` 和 `TokenFilter`）独占拦截 `/cs/api/` 子树：
    - `/cs/api/auth/**` 放行匿名访问（签发/续期 `visitor_token`），同时标记 `ThreadContext.setCsApiRequest(true)`；
    - 其余 `/cs/api/**` 强校验请求头 `X-Visitor-Token`（兼容 `Authorization: Bearer <token>` / `Visitor <token>` / 裸令牌），校验通过后仅填充 `CsVisitorContext` 与 `ThreadContext.setCsApiRequest(true)`，**绝不填充 `ThreadContext.currentUser`**；
    - `TokenFilter` 仅凭 `ThreadContext.isCsApiRequest()` 放行，未经过 `CsVisitorAuthFilter` 的 `/cs/api/**` 请求仍 fail-closed 返回 `401`；`visitor_token` 存于独立 Redis 空间 `cs:visitor:token:{token}`，无法访问任何 `/admin/**` 或普通用户接口。
  - **Phase 1 已落地 C 端端点**：
    - `POST /cs/api/auth/visitor`：签发或续期访客令牌
    - `GET /cs/api/visitor/me`：获取当前访客/买家档案
    - `GET /cs/api/visitor/demo-buyers`：获取 4 个预置测试买家列表
    - `POST /cs/api/visitor/bind-buyer`：演示环境绑定/切换 `external_buyer_id`（传空解绑回匿名访客）
    - `GET /cs/api/visitor/bot/default`：获取默认启用客服机器人公开信息
    - `POST /cs/api/sessions`、`GET /cs/api/sessions`、`GET /cs/api/sessions/{sessionUuid}`、`POST /cs/api/sessions/{sessionUuid}/close`、`POST /cs/api/sessions/{sessionUuid}/csat`
    - `GET /cs/api/sessions/{sessionUuid}/messages`、`POST /cs/api/sessions/{sessionUuid}/messages`（Phase 2 已升级接入 4 层 AI 混合编排引擎，返回 `CsChatTurnResp`，支持可选 `images`/`contextProductUuid`/`contextOrderNo`/`triggerAi`）、`POST /cs/api/sessions/{sessionUuid}/messages/{messageUuid}/feedback`
    - `POST /cs/api/actions/confirm`（Phase 2 新增：确定性幂等写操作确认执行接口，支持 `decision: CONFIRM | CANCEL`，强制校验 `customerId + buyerId` 归属）
    - `GET /cs/api/ec/products`、`GET /cs/api/ec/products/{productUuid}`、`GET /cs/api/ec/orders`、`GET /cs/api/ec/orders/{orderNo}`、`GET /cs/api/ec/orders/{orderNo}/logistics`、`GET /cs/api/ec/after-sales`（订单/物流/售后强制取 `CsVisitorContext.requireBoundBuyerId()`）
  - **Phase 4 新增 C 端实时协同与附件端点**：
    - `POST /cs/api/sessions/{sessionUuid}/handoff`（请求转人工排队或自动路由）、`POST /cs/api/sessions/{sessionUuid}/handoff/cancel`（买家取消排队返回 AI）、`GET /cs/api/sessions/{sessionUuid}/queue`（查询当前排队位次与在线坐席状态）
    - `POST /cs/api/files/image/upload`（买家破损图/面单上传）、`POST /cs/api/files/upload`（买家语音/附件上传，若已配 ASR 自动附带 `transcript`）、`GET /cs/api/files/public/{uuidWithExt}`（32 位不可猜测 UUIDv7 附件只读访问，供买家端、跨域浮窗与坐席端统一展示）
  - **Phase 5 新增 C 端买家工单端点**（`CsTicketController`）：
    - `POST /cs/api/tickets`（买家离线/排队超时留言或 AI 复杂售后引导建单）、`GET /cs/api/tickets`（查询“我的工单”）、`GET /cs/api/tickets/{ticketUuid}`（查看工单详情与处理时间线）、`POST /cs/api/tickets/{ticketUuid}/reply`（买家补充回复，处于 `PENDING_CUSTOMER` 时自动切回 `IN_PROGRESS`）
- B 端管理与运营接口：`/admin/**`、`/admin/cs/**`、`/admin/ec/**`（`adi-admin`）
  - **Phase 1 已落地 B 端模拟电商端点**（全部标注 `@RequireRoles({ADMIN, OPERATOR})`）：
    - 商品：`POST /admin/ec/products/search`、`GET /admin/ec/products/{uuid}`、`POST /admin/ec/products/save`、`POST /admin/ec/products/{uuid}/inventory`、`POST /admin/ec/products/del/{uuid}`
    - 订单与物流：`POST /admin/ec/orders/search`、`GET /admin/ec/orders/{uuid}`、`POST /admin/ec/orders/{uuid}/status`、`GET /admin/ec/orders/{uuid}/logistics`、`POST /admin/ec/orders/{uuid}/logistics/advance`
    - 售后：`POST /admin/ec/after-sales/search`、`GET /admin/ec/after-sales/{uuid}`、`POST /admin/ec/after-sales/{uuid}/audit`
  - **Phase 2 已落地 B 端 AI 客服引擎运维端点**（全部标注 `@RequireRoles({ADMIN, OPERATOR})`）：
    - `GET /admin/cs/tools`：查询内置 9 个电商系统级工具注册表元数据
    - `GET /admin/cs/bots/{botUuid}/instructions`、`POST /admin/cs/bots/{botUuid}/instructions`：查询与新增按 `BOT:botId` 隔离的客服口径指令
    - `POST /admin/cs/kb/{kbUuid}/reindex`：一键触发知识库全库向量化重建（可用于种子 FAQ 知识库向量化）
  - **Phase 3 已落地 B 端运营管理与机器人配置中心端点**（全部标注 `@RequireRoles({ADMIN, OPERATOR})`）：
    - 客服机器人与策略配置（`AdminCsBotController` + `AdminCsEngineController`）：`GET /admin/cs/bots`、`GET /admin/cs/bots/{botUuid}`、`POST /admin/cs/bots/save`、`POST /admin/cs/bots/{botUuid}/enable`、`POST /admin/cs/bots/{botUuid}/default`、`POST /admin/cs/bots/{botUuid}/del`、`GET /admin/cs/models`（脱敏可选模型列表）、`POST /admin/cs/bots/{botUuid}/instructions/{instructionUuid}/update`、`POST /admin/cs/bots/{botUuid}/instructions/{instructionUuid}/del`（注：HTTP DTO 使用标准 camelCase，持久化 `cs_bot.handoff_policy`/`guardrail_config` JSONB 时严格映射 snake_case 且保留未知扩展键，`CsBotAdminResp` 仅返回 `uuid` 不暴露数据库自增 `id`）
    - 知识库深度管理（`AdminKbController`、`AdminDocumentController`、`AdminDocumentSegmentController`、`AdminKbGraphController`）：
      - 知识库：`POST /admin/kb/search`、`GET /admin/kb/info/{uuid}`、`POST /admin/kb/saveOrUpdate`、`POST /admin/kb/edit`、`POST /admin/kb/del/{uuid}`、`POST /admin/kb/upload/{uuid}`、`POST /admin/kb/uploadDocs/{uuid}`、`POST /admin/kb/indexing/{uuid}`、`POST /admin/kb/rebuild/{uuid}`、`POST /admin/kb/item/indexing-list`、`GET /admin/kb/indexing/check`
      - 文档与 QA：`GET/POST /admin/document/search`、`GET /admin/document/info/{uuid}`、`POST /admin/document/saveOrUpdate`、`POST /admin/document/edit`、`GET /admin/document/attachment/{uuid}`、`POST /admin/document/del/{uuid}`、`POST /admin/document/del-batch`、`POST /admin/document/toggle-status`、`POST /admin/document/retryIndex/{uuid}`、`POST /admin/document/rebuild/{uuid}`、`GET /admin/document/indexFailures/{uuid}`、`GET /admin/document/indexProgress/{uuid}`、`POST /admin/document/autoGenerateQa/{uuid}`、`POST /admin/document/importQa/{uuid}`、`POST /admin/document/uploadQa/{kbUuid}`、`GET /admin/document/qaImportTemplate`
      - 分段/QA/子块：`GET /admin/document-segment/list/{docUuid}`、`POST /admin/document-segment/saveOrUpdate`、`POST /admin/document-segment/del/{uuid}`、`POST /admin/document-segment/toggle-status`、`POST /admin/document-segment/repairVector/{uuid}`、`POST /admin/document-segment/qaPair/saveOrUpdate`、`POST /admin/document-segment/question/saveOrUpdate`、`POST /admin/document-segment/question/del/{uuid}`、`POST /admin/document-segment/child/saveOrUpdate`、`POST /admin/document-segment/child/del/{uuid}`、`POST /admin/document-segment/child/regenerate`
      - 知识图谱：`GET /admin/knowledge-base-graph/list/{kbItemUuid}`
    - 工作流可视化编排与试运行（`AdminWorkflowController`、`AdminWorkflowRuntimeController`）：`POST /admin/workflow/search`、`GET /admin/workflow/info/{uuid}`、`POST /admin/workflow/add`、`POST /admin/workflow/copy/{wfUuid}`、`POST /admin/workflow/update`、`POST /admin/workflow/base-info/update`、`POST /admin/workflow/set-public/{wfUuid}`、`POST /admin/workflow/enable`、`POST /admin/workflow/del/{uuid}`、`POST /admin/workflow/run/{wfUuid}`（SSE）、`GET /admin/workflow/operators`、`GET /admin/workflow/component/list`、`POST /admin/workflow/runtime/resume/{runtimeUuid}`（SSE）、`GET /admin/workflow/runtime/page`、`GET /admin/workflow/runtime/nodes/{runtimeUuid}`、`POST /admin/workflow/runtime/clear`、`POST /admin/workflow/runtime/del/{wfRuntimeUuid}`
    - 运营上传与 MCP 运维：`POST /admin/file/upload`、`POST /admin/file/image/upload`（`@RequireRoles({ADMIN, OPERATOR})`；`/admin/file/search` 与 `/admin/file/del/{uuid}` 维持 `ADMIN` 独占）；`AdminMcpController` 修复 `OPERATOR` 写操作（移除错误的 `adi_mcp.user_id` 权限过滤并透传 `decryptEnv=true`）
  - **Phase 4 已落地 B 端人工坐席工作台与快捷短语端点**：
    - 人工坐席工作台（`AdminCsAgentWorkbenchController`，`@RequireRoles({ADMIN, AGENT})`）：
      - `GET /admin/cs/agent/profile`、`POST /admin/cs/agent/status`（切换 `ONLINE`/`BUSY`/`BREAK`/`OFFLINE` 并在上线时触发自动派单）、`POST /admin/cs/agent/heartbeat`、`GET /admin/cs/agent/online-agents`
      - `GET /admin/cs/agent/sessions/active`、`GET /admin/cs/agent/sessions/queue`、`GET /admin/cs/agent/sessions/{sessionUuid}/detail`（右栏聚合：买家画像、长期记忆、订单/售后、转接日志、AI 摘要）、`GET /admin/cs/agent/sessions/{sessionUuid}/messages`、`POST /admin/cs/agent/sessions/{sessionUuid}/messages`（同步写入 `RedisChatMemoryStore`）
      - `POST /admin/cs/agent/sessions/{sessionUuid}/claim`（抢单）、`POST /admin/cs/agent/sessions/{sessionUuid}/transfer`（转坐席/转技能组）、`POST /admin/cs/agent/sessions/{sessionUuid}/release-ai`（释放回 AI）、`POST /admin/cs/agent/sessions/{sessionUuid}/close`（结束并推送 `CARD_CSAT`）
      - `POST /admin/cs/agent/sessions/{sessionUuid}/copilot/summary`、`POST /admin/cs/agent/sessions/{sessionUuid}/copilot/suggest`、`POST /admin/cs/agent/sessions/{sessionUuid}/ticket-draft`（一键建工单草稿回执）、`POST /admin/cs/agent/upload-image`
    - 快捷短语库（`AdminCsQuickReplyController`，`@RequireRoles({ADMIN, OPERATOR, AGENT})`）：`GET /admin/cs/quick-replies`、`POST /admin/cs/quick-replies/save`（`GLOBAL` 仅 `ADMIN`/`OPERATOR` 可写，`PERSONAL` 仅本人可写）、`POST /admin/cs/quick-replies/{uuid}/del`、`POST /admin/cs/quick-replies/{uuid}/use`
  - **Phase 5 已落地 B 端工单中心、运营监控大盘与质检知识飞轮端点**：
    - 工单管理中心（`AdminCsTicketController`，`@RequireRoles({ADMIN, OPERATOR, AGENT})`；`sla/inspect` 仅 `ADMIN`/`OPERATOR`）：`POST /admin/cs/tickets/search`、`GET /admin/cs/tickets/stats`、`GET /admin/cs/tickets/assignees`、`GET /admin/cs/tickets/{ticketUuid}`、`POST /admin/cs/tickets/create`、`POST /admin/cs/tickets/{ticketUuid}/assign`、`POST /admin/cs/tickets/{ticketUuid}/status`、`POST /admin/cs/tickets/{ticketUuid}/reply`、`POST /admin/cs/tickets/sla/inspect`
    - 客服运营监控大盘（`AdminCsAnalyticsController`，`@RequireRoles({ADMIN, OPERATOR})`）：`GET /admin/cs/analytics/overview?days=7`（会话总量、AI 独立解决率、转人工率、FRT、AHT、CSAT 1~5 星分布、工单 SLA 达标率、单会话 Token 成本及每日多维趋势）
    - 会话质检与知识飞轮（`AdminCsQualityController`，质检与聚类 `@RequireRoles({ADMIN, OPERATOR})`，一键沉淀 FAQ `@RequireRoles({ADMIN, OPERATOR, AGENT})`）：`POST /admin/cs/quality/sessions/search`、`GET /admin/cs/quality/sessions/{sessionUuid}/messages`、`GET /admin/cs/quality/missed-questions`、`POST /admin/cs/quality/promote-faq`
- WebSocket 端点：`/ws/customer`（访客/买家）、`/ws/agent`（人工坐席）
- 所有外部 URL / 路径参数 / WebSocket 标识与对外 DTO：**仅使用 `uuid`（32位无连字符 UUIDv7）或业务编号（`orderNo`/`afterSaleNo`/`spuCode`），严禁暴露数据库自增 `id`**

### 2.4 会话状态与富媒体消息类型契约
- `cs_session.status`：`AI_SERVING` | `QUEUING` | `AGENT_SERVING` | `CLOSED`
- `cs_message.sender_type`：`CUSTOMER` | `AI` | `AGENT` | `SYSTEM`
- `cs_message.msg_type`：
  - `TEXT` / `IMAGE` / `AUDIO`
  - `CARD_PRODUCT`（商品推荐卡）
  - `CARD_ORDER`（订单详情/列表卡）
  - `CARD_LOGISTICS`（物流轨迹卡）
  - `CARD_ACTION_CONFIRM`（写操作二次确认卡，含幂等 `action_token`）
  - `CARD_CSAT`（满意度评价 1~5 星卡）
  - `SYSTEM_EVENT`（排队、坐席接入、工单进展、确认执行回执等系统事件）
- **意图枚举（`CsIntentEnum`）**：`PRE_SALE` | `IN_SALE` | `AFTER_SALE` | `POLICY_FAQ` | `CHITCHAT_OTHER`
- **知识库业务分类标签（`adi_knowledge_base.biz_category` / `KbBizCategoryEnum`）**：`PRODUCT` | `POLICY` | `PROMOTION` | `FAQ`
- **长期记忆作用域枚举（`MemoryScopeType`）**：`CHARACTER`（兼容旧角色）| `CUSTOMER`（买家画像：semantic + episodic 按 `customerId` 隔离）| `BOT`（客服口径指令：instruction 按 `botId` 隔离）
- **预置 LangGraph4j 售后 SOP 工作流 UUID**：`019b8500080070008000000000000001`（已绑定默认机器人 `cs_bot.after_sale_workflow_uuid`）

#### 2.4.1 冻结的富媒体卡片 `payload` JSON Schema（v1.0，供 Phase 4 前端精确对接）

> 所有卡片 `payload` 由 `CsCardPayloadBuilder` 统一生成，严格遵守 **Schema v1.0** 且 **绝不包含任何数据库自增 `id` 字段**。

1. **`CARD_PRODUCT`（售前商品推荐/详情卡）**
```json
{
  "schemaVersion": "1.0",
  "cardType": "CARD_PRODUCT",
  "title": "为您精选以下在售商品",
  "products": [
    {
      "productUuid": "string (UUIDv7 32位)",
      "spuCode": "string (如 SPU-DIG-001)",
      "title": "string",
      "brand": "string",
      "category": "DIGITAL | APPAREL | HOME | FRESH | BEAUTY",
      "price": 1299.00,
      "originalPrice": 1599.00,
      "stock": 42,
      "status": "ON_SALE | OUT_OF_STOCK | OFF_SHELF",
      "imageUrl": "string",
      "highlights": "string",
      "support7dayReturn": true,
      "warrantyMonths": 12,
      "skus": [
        {
          "skuUuid": "string (UUIDv7 32位)",
          "skuCode": "string",
          "skuName": "string",
          "price": 1299.00,
          "stock": 22
        }
      ]
    }
  ]
}
```

2. **`CARD_ORDER`（售中/售后订单列表与详情卡）**
```json
{
  "schemaVersion": "1.0",
  "cardType": "CARD_ORDER",
  "mode": "DETAIL | LIST",
  "title": "订单详情 | 您的近期订单",
  "orders": [
    {
      "orderUuid": "string (UUIDv7 32位)",
      "orderNo": "string (如 ORD202612030002)",
      "status": "PENDING_PAY | PAID_UNSHIPPED | SHIPPED | DELIVERED | AFTER_SALE | COMPLETED | CANCELLED",
      "statusLabel": "string (中文状态名)",
      "payAmount": 899.00,
      "totalAmount": 999.00,
      "receiverName": "string",
      "receiverPhone": "string",
      "shippingAddress": "string",
      "paidAt": "yyyy-MM-dd HH:mm:ss | null",
      "shippedAt": "yyyy-MM-dd HH:mm:ss | null",
      "deliveredAt": "yyyy-MM-dd HH:mm:ss | null",
      "canCancel": false,
      "canChangeAddress": false,
      "canApplyAfterSale": true,
      "items": [
        {
          "productUuid": "string",
          "skuUuid": "string",
          "productTitle": "string",
          "skuName": "string",
          "imageUrl": "string",
          "unitPrice": 899.00,
          "quantity": 1,
          "support7dayReturn": true
        }
      ]
    }
  ]
}
```

3. **`CARD_LOGISTICS`（物流轨迹卡）**
```json
{
  "schemaVersion": "1.0",
  "cardType": "CARD_LOGISTICS",
  "orderUuid": "string (UUIDv7 32位)",
  "orderNo": "string",
  "carrierCode": "string (如 SF / JD / YTO)",
  "carrierName": "string (如 顺丰速运)",
  "trackingNo": "string",
  "status": "IN_TRANSIT | OUT_FOR_DELIVERY | DELIVERED | EXCEPTION",
  "statusLabel": "string",
  "isException": false,
  "exceptionReason": "string",
  "estimatedDelivery": "yyyy-MM-dd HH:mm:ss | null",
  "tracks": [
    {
      "time": "yyyy-MM-dd HH:mm:ss",
      "location": "string",
      "description": "string"
    }
  ]
}
```

4. **`CARD_ACTION_CONFIRM`（写操作二次确认卡，含幂等 `actionToken`）**
```json
{
  "schemaVersion": "1.0",
  "cardType": "CARD_ACTION_CONFIRM",
  "actionToken": "string (UUIDv7 32位，对应 Redis cs:action:confirm:{actionToken})",
  "actionType": "CREATE_AFTER_SALE | CANCEL_ORDER | UPDATE_ADDRESS",
  "title": "string",
  "summary": "string",
  "orderNo": "string",
  "status": "PENDING | EXECUTED | CANCELLED | EXPIRED",
  "riskLevel": "LOW | HIGH",
  "requiresHumanReview": false,
  "suggestHandoff": false,
  "suggestTicket": false,
  "riskReasons": ["string"],
  "expiresAt": "yyyy-MM-dd HH:mm:ss",
  "confirmEndpoint": "/cs/api/actions/confirm",
  "confirmButtonText": "确认提交 | 确认提交人工审核",
  "cancelButtonText": "取消操作",
  "params": {
    "// CREATE_AFTER_SALE": "{ orderNo, afterSaleType: REFUND_ONLY|RETURN_REFUND|EXCHANGE, reason, refundAmount, evidenceImages: [], visionAssessment: string|null }",
    "// CANCEL_ORDER": "{ orderNo, reason, refundAmount }",
    "// UPDATE_ADDRESS": "{ orderNo, receiverName, receiverPhone, shippingAddress, oldShippingAddress }"
  }
}
```
- **确认接口请求**：`POST /cs/api/actions/confirm`，Body `{ "actionToken": "...", "decision": "CONFIRM" | "CANCEL" }`
- **确认接口响应（`CsActionConfirmResp`）**：`{ actionToken, actionType, status: "EXECUTED"|"CANCELLED", idempotentReplay, sessionUuid, orderNo, message, requiresHumanReview, suggestHandoff, suggestTicket, riskReasons, resultData, systemMessage, executedAt }`

5. **`SYSTEM_EVENT`（系统状态/转人工/确认回执/工单草稿卡片）**
```json
{
  "schemaVersion": "1.0",
  "cardType": "SYSTEM_EVENT",
  "eventType": "HANDOFF_TRIGGERED | HANDOFF_SUGGESTED | ACTION_CONFIRMED | ACTION_CANCELLED | SESSION_ASSIGNED | SESSION_TRANSFERRED_TO_QUEUE | SESSION_RELEASED_TO_AI | QUEUE_CANCELLED | TICKET_DRAFT_CREATED",
  "title": "string",
  "reason": "EXPLICIT_REQUEST | COMPLAINT_ESCALATION | NEGATIVE_SENTIMENT | LOW_CONFIDENCE | CONSECUTIVE_DISLIKES | HIGH_RISK_AFTER_SALE | LOGISTICS_EXCEPTION | ACTION_CONFIRMED | ACTION_CANCELLED | CUSTOMER_CANCELLED_QUEUE",
  "skillGroup": "GENERAL | PRE_SALE | AFTER_SALE | VIP | ''",
  "handoffSuggested": true,
  "suggestTicket": false,
  "actionToken": "string | null",
  "data": {}
}
```

6. **`CARD_CSAT`（会话结束 1~5 星满意度评价卡，Phase 4 冻结）**
```json
{
  "schemaVersion": "1.0",
  "cardType": "CARD_CSAT",
  "sessionUuid": "string (UUIDv7 32位)",
  "title": "本次服务已结束，请为我们的服务打分",
  "subtitle": "您的 1~5 星评价将帮助我们不断提升电商服务品质",
  "minScore": 1,
  "maxScore": 5,
  "submitted": false,
  "score": null,
  "comment": "",
  "submitEndpoint": "/cs/api/sessions/{sessionUuid}/csat"
}
```

#### 2.4.2 冻结的系统级电商工具清单（`CsToolRegistry`，脱离 `adi_user_mcp`）

> **安全红线**：全部 9 个工具的 LLM 入参（`CsLlmBoundEcommerceTools` `@Tool` 方法与 `CsToolRegistry` 描述）**严格禁止声明 `buyerId`/`customerId`**；涉及订单、物流、售后的全部工具一律强制从服务端 `CsSessionContext` 注入已认证 `buyerId` 并校验订单归属。

| `toolCode` | 只读 | 需绑定买家 | 二次确认 | 允许 LLM 参数 | 底层 Port / 服务 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `search_products` | 是 | 否 | 否 | `keyword`, `category`, `limit` | `EcommerceQueryPort#searchProducts` |
| `get_product_detail` | 是 | 否 | 否 | `productUuid`, `spuCode` | `EcommerceQueryPort#getProductByUuid/getProductBySpuCode` |
| `list_orders` | 是 | **是（服务端注入）** | 否 | `status`, `limit` | `EcommerceQueryPort#listBuyerOrders` |
| `get_order_detail` | 是 | **是（服务端注入）** | 否 | `orderNo` | `EcommerceQueryPort#getBuyerOrderDetail` |
| `get_logistics` | 是 | **是（服务端注入）** | 否 | `orderNo` | `EcommerceQueryPort#getBuyerLogistics` |
| `check_after_sale_eligibility` | 是 | **是（服务端注入）** | 否 | `orderNo`, `afterSaleType`, `refundAmount` | `EcommerceQueryPort#checkAfterSaleEligibility` |
| `prepare_after_sale` | 否 | **是（服务端注入）** | **是** | `orderNo`, `afterSaleType`, `reason`, `refundAmount` | `CsActionConfirmService#prepareAfterSaleDraft` -> `EcommerceActionPort#createAfterSale` |
| `prepare_cancel_order` | 否 | **是（服务端注入）** | **是** | `orderNo`, `reason` | `CsActionConfirmService#prepareCancelOrderDraft` -> `EcommerceActionPort#cancelOrder` |
| `prepare_address_change` | 否 | **是（服务端注入）** | **是** | `orderNo`, `receiverName`, `receiverPhone`, `shippingAddress` | `CsActionConfirmService#prepareAddressChangeDraft` -> `EcommerceActionPort#updateOrderShippingAddress` |

### 2.5 Redis Key 命名规范（按阶段补充）
- 短期会话记忆：`cs:memory:{sessionUuid}`（已落地：`RedisKeyConstant.CS_MEMORY` + `RedisChatMemoryStore`，默认 TTL 24h，可由 `adi.memory.short-term-ttl-hours` 覆盖；Phase 1 已在 `adi-cs` 落地 `CsChatMemoryReplayProvider` 实现 `cs_message` 最近 30 条未命中回放并回填 Redis）
- 访客会话鉴权：`cs:visitor:token:{visitorToken}`（已落地：`RedisKeyConstant.CS_VISITOR_TOKEN` + `CsVisitorAuthService`，TTL 7d，缓存未命中自动回查 `cs_customer` 并回填，切换绑定 `external_buyer_id` 时同步刷新缓存）
- 写操作确认令牌：`cs:action:confirm:{actionToken}`（已落地：`RedisKeyConstant.CS_ACTION_CONFIRM` + `CsActionConfirmService`，待确认草稿 TTL 15m，已执行/已取消幂等回执缓存 TTL 24h）及互斥锁 `cs:action:confirm:lock:{actionToken}`（`RedisKeyConstant.CS_ACTION_CONFIRM_LOCK`，TTL 30s）
- 坐席在线状态与排队队列：
  - `cs:agent:status:{userId}`（已落地：`RedisKeyConstant.CS_AGENT_STATUS` + `CsAgentProfileService`，JSON 快照含 `agentUuid`/`userUuid`/`displayName`/`workStatus`/`maxConcurrent`/`currentLoad`/`skillGroups`/`updatedAt`，TTL 120s，WS `PING` 与 HTTP 心跳续期，`OFFLINE` 时删除）
  - `cs:queue:{skillGroup}`（已落地：`RedisKeyConstant.CS_QUEUE` + `CsHandoffQueueService`，Redis SortedSet，member=`sessionUuid`，score=`nowMs - vipBoostMs`，`VIP` -3600s / `GOLD` -1200s / `SILVER` -300s / `NORMAL` 0）
- WebSocket 跨实例广播：`cs:ws:broadcast`（已落地：`RedisKeyConstant.CS_WS_BROADCAST` + `CsWsRedisBroadcaster` + `RedisMessageListenerContainer`，发布/订阅 `CsWsBroadcastEnvelope { targetType: CUSTOMER|AGENT|ALL_AGENTS, targetUuid, frame }`）
- 工单 SLA 定时巡检分布式锁：`lock:jobs:cs-ticket-sla`（已落地：`RedisKeyConstant.LOCK_JOBS_CS_TICKET_SLA` + `Jobs#inspectCsTicketSla` + `CsTicketSlaJobHook` SPI）

### 2.6 WebSocket 事件协议（Phase 4 已冻结 v1.0）
- **连接端点与握手鉴权**：
  - 买家端：`ws(s)://{host}/ws/customer?token={visitorToken}`（开发环境走 `/api/ws/customer?token=...`），由 `CsVisitorAuthFilter` + `CsWsHandshakeInterceptor` 校验访客令牌（不污染员工 `ThreadContext.currentUser`），失败返回 `401`。
  - 坐席端：`ws(s)://{host}/ws/agent?token={staffToken}`（开发环境走 `/api/ws/agent?token=...`），由 `TokenFilter`（`TOKEN_IN_PARAMS` 含 `/ws/`）+ `CsWsHandshakeInterceptor` 强校验 `ADMIN`/`AGENT` 角色（未登录 `401`，非坐席角色 `403`）。
- **统一事件帧外层信封（`CsWsFrame`）**（严禁暴露任何数据库自增 `id`）：
  ```json
  {
    "event": "EVENT_TYPE",
    "requestId": "string | null",
    "sessionUuid": "string (UUIDv7 32位) | null",
    "timestamp": 1733539200000,
    "data": {}
  }
  ```
- **下行事件（Server -> Client）**：
  - `CONNECTED`：`{ role: "CUSTOMER"|"AGENT", principalUuid, displayName?, workStatus?, serverTime }`
  - `PONG`：`{ serverTime }`
  - `AI_STREAM_CHUNK`：`{ messageUuid, chunk, seq }`
  - `AI_STREAM_DONE`：`CsChatTurnResp`（`{ customerMessage, replyMessages, sessionUuid, sessionStatus, intentCategory, faqFastHit, handoffSuggested, suggestTicket, handoffReason, skillGroup, confidenceScore, sentimentScore, elapsedMs }`）
  - `MSG_NEW`：`{ message: CsMessageResp, actionResult?: CsActionConfirmResp }`
  - `QUEUE_POSITION`：`CsQueueStatusResp`（`{ sessionUuid, status, skillGroup, position, queueLength, estimatedWaitSeconds, assignedAgentUuid, assignedAgentName, onlineAgentCount, suggestTicket, reason }`）
  - `SESSION_ASSIGNED`：`{ sessionUuid, status: "AGENT_SERVING", agentUuid, agentName, skillGroup, aiSummary, transferType: "AUTO_ROUTE"|"MANUAL_CLAIM"|"AGENT_TRANSFER", transferredOut?, systemMessage }`
  - `SESSION_RELEASED`：`{ sessionUuid, status: "AI_SERVING", reason, systemMessage }`
  - `SESSION_CLOSED`：`{ sessionUuid, status: "CLOSED", closedBy: "CUSTOMER"|"AGENT"|"SYSTEM", csatCard: CARD_CSAT, systemMessage }`
  - `COPILOT_SUGGESTION`：`{ sessionUuid, triggerMessageUuid, summary, suggestions: [{ reply, tag, confidence, refSources }], usedFastModel, generatedAt }`
  - `QUEUE_UPDATED`（广播全体在线坐席）：`{ skillGroup, sessionUuid, action: "ENQUEUED"|"CLAIMED"|"CANCELLED"|"CLOSED", queueLength }`
  - `AGENT_STATUS_UPDATED`：`CsAgentProfileResp`
  - `TICKET_UPDATED`（Phase 5 新增）：`{ eventType, message, ticket: CsTicketResp }`（工单创建/指派/状态变更/客服回复实时通知买家与处理坐席）
  - `TICKET_SLA_ALERT`（Phase 5 新增，推送处理坐席并广播全体在线坐席）：`{ alertType: "SLA_WARNING"|"SLA_BREACHED", message, ticket: CsTicketResp }`
  - `TYPING`：`{ sessionUuid, senderType: "CUSTOMER"|"AGENT", senderUuid, isTyping }`
  - `ERROR`：`{ code, message }`
- **上行事件（Client -> Server）**：
  - `PING`：`{}`（坐席端同步续期 `cs:agent:status:{userId}` 120s TTL，服务端回 `PONG`）
  - `SEND_MSG`：`{ sessionUuid?, msgType?: "TEXT"|"IMAGE"|"AUDIO", content, payload?, images?, contextProductUuid?, contextOrderNo? }`
  - `CONFIRM_ACTION`：`{ actionToken, decision: "CONFIRM"|"CANCEL" }`
  - `REQUEST_HANDOFF`：`{ sessionUuid?, action?: "REQUEST"|"CANCEL", skillGroup?, reason? }`
  - `AGENT_STATUS_CHANGE`：`{ workStatus: "ONLINE"|"BUSY"|"BREAK"|"OFFLINE" }`
  - `TYPING`：`{ sessionUuid?, isTyping: boolean }`

### 2.7 `embed.js` 浮窗嵌入参数与 `postMessage` 协议（Phase 4 已冻结 v1.0）
- **脚本地址与最小路由**：`user-web/public/embed.js`（挂载 `/#/widget` 极简路由；演示页 `/embed-demo.html`）。
- **`<script>` 标签 `data-*` 配置参数**：
  - `data-cs-url`：浮窗 iframe 地址（默认同源 `{origin}/#/widget`）
  - `data-buyer-id`：外部电商买家 ID（如 `BUYER_1001`）
  - `data-nickname`：外部买家昵称（可选）
  - `data-product-uuid`：当前浏览商品 UUID（可选）
  - `data-order-no`：当前查看订单号（可选）
  - `data-title`：浮窗标题（默认 `小智电商客服`）
  - `data-launcher-text`：右下角悬浮按钮文案（默认同 `data-title` 或 `在线客服`）
  - `data-theme-color`：主题色（默认 `#2563eb`）
  - `data-position`：`bottom-right`（默认）| `bottom-left`
  - `data-width` / `data-height`：面板尺寸（默认 `390px` / `620px`）
  - `data-auto-open`：`true` | `false`（默认 `false`）
  - `data-manual-init`：`true` 时不自动挂载，等待调用 `window.AgyCsWidget.init(options)`
- **宿主页面 JS API（`window.AgyCsWidget`）**：
  - `init(options)`、`open()`、`close()`、`toggle()`、`setContext({ buyerId, nickname, productUuid, orderNo })`、`sendPrompt(text, { productUuid, orderNo })`、`destroy()`
- **`postMessage` 双向事件契约**：
  - Host -> Widget（`source: "agy-cs-host"`）：
    - `CS_WIDGET_INIT`：`{ buyerId, nickname, productUuid, orderNo, title, themeColor }`
    - `CS_WIDGET_SET_CONTEXT`：`{ buyerId, nickname, productUuid, orderNo }`
    - `CS_WIDGET_SEND_PROMPT`：`{ text, buyerId?, productUuid?, orderNo? }`
  - Widget -> Host（`source: "agy-cs-widget"`）：
    - `CS_WIDGET_READY`：`{ visitorUuid, sessionUuid }`
    - `CS_WIDGET_UNREAD`：`{ count }`
    - `CS_WIDGET_CLOSE`：`{}`

---

## 三、分阶段交接日志（Phase Handoff Logs）

### Phase 0 交接日志
- **状态**：`DONE`
- **关键改动摘要**：
  1. **应用层裁剪文生图 / 图库 / 画廊**：删除后端 `Draw*`（Controller/Service/Entity/Mapper/XML/DTO/VO/校验器/4 个单测）、`ExtDrawController`、文生图模型服务与 `ImageModelContext`、工作流 `OpenAiImage`/`ImageGenerator` 节点与 `ImageMetrics`，移除 `ModelController#imageModels`、`StatisticService#calImageCostStat`、`BeanConfig#imagesExecutor`、`/draw/*` 鉴权白名单与 `ExtApiResourceType.DRAW`；清理 `user-web` 的 `draw`/`gallery` 路由、页面、store、API、生图工作流节点组件及 `admin-web` 看板生图卡片。`AiModelInitializer` 中独立保留了 Google 搜索初始化以及完整的 `TEXT`/`VISION`/`ASR`/`TTS` 能力；`adi_draw*` 库表及 `FileGcMapper.xml` 保持不动。
  2. **升级 RBAC 权限体系**：新增 `020_user_role_rbac.sql`（同步 `all_ddl.sql`/`all_dml.sql`），新增 `UserRoleEnum` 与 `@RequireRoles` 注解，升级 `User`/`UserService`/`PrivilegeUtil`/`ExtApiService`/`AdminAuthInterceptor`（支持类/方法级 `@RequireRoles`、401/403 分离、历史 `is_admin=true` 兼容回退），并为 14 个 `adi-admin` 控制器完成角色打标，扩充 `AdminAuthInterceptorTest`（13 个用例）。
  3. **Redis 短期记忆替换 MapDB**：新增 `ChatMemoryReplayProvider` SPI 与 `RedisChatMemoryStore`（Key `cs:memory:{memoryId}`、TTL 24h、消息清洗、支持 `appendMessage` 与未命中时 DB 回放回填），全面替换 `AbstractLLMService`、`CompositeRag`、`CharacterChatService`、`KnowledgeBaseService` 中的调用；删除 `MapDBChatMemoryStore`、移除 `org.mapdb:mapdb` 依赖及 `local.chat-memory` 初始化配置，新增 `RedisChatMemoryStoreTest`（7 个用例）。
  4. **Maven 多模块骨架**：在 `server/` 下新增 `adi-ecommerce`（依赖 `adi-common`）与 `adi-cs`（依赖 `adi-common`、`adi-ecommerce`），建立 `EcommerceModuleConfiguration` / `CsModuleConfiguration` 装配入口与对应模块测试，完成 `server/pom.xml`、`adi-chat/pom.xml`、`adi-admin/pom.xml`、`adi-bootstrap/pom.xml` 及 `server/Dockerfile` 依赖编排与装配。
- **新增/修改的迁移脚本与模块**：
  - 迁移脚本：新增 `server/db_migration/020_user_role_rbac.sql`，同步更新 `server/db_migration/all_ddl.sql`、`server/db_migration/all_dml.sql`。
  - 新增 Maven 模块：`server/adi-ecommerce`（`com.moyz.adi.ecommerce.*`）、`server/adi-cs`（`com.moyz.adi.cs.*`）。
- **校验结果**：
  - `cd server && mvn -B -ntp test`：PASS（7 模块全绿：`adi-common` 244、`adi-ecommerce` 1、`adi-cs` 1、`adi-bootstrap` 1，合计 247 tests，0 failures/errors/skipped）。
  - `cd user-web && pnpm run type-check && pnpm lint`：PASS。
  - `cd admin-web && pnpm lint && pnpm run type-check`：PASS。
- **遗留事项 / 下一阶段注意事项**：
  1. Phase 1 新增 SQL 迁移脚本请从 **`021_*`** 起顺延（`020_user_role_rbac.sql` 已占用 020）。
  2. Phase 1/2 落地 `cs_message` 表后，在 `adi-cs` 中实现 `ChatMemoryReplayProvider` 并注册为 Spring Bean，即可自动接入 `RedisChatMemoryStore` 的缓存未命中回放与回填机制；Phase 4 人工坐席回复可直接调用 `RedisChatMemoryStore#appendMessage` 同步写入同一上下文窗口。
  3. 存量库表（`adi_draw*`）、`adi_workflow_component` 历史生图行（`WorkflowComponentService#listAvailable` 已在应用层自动过滤）与 `FileGcMapper.xml` 均暂留至 Phase 5 统一清理，请勿提前删除表或改动 `FileGcMapper.xml`。
  4. Phase 1 在 `adi-admin` 新增 `/admin/ec/**` 与 `/admin/cs/**` 控制器时，请按角色契约显式标注 `@RequireRoles`（例如运营端 `{ADMIN, OPERATOR}`，坐席端 `{ADMIN, AGENT}` 或 `{ADMIN, OPERATOR, AGENT}`）。
  5. 当前工作区中在 Phase 0 之前即存在的 5 处本地开发改动（`admin-web/.env*`、`user-web/vite.config.ts`、`GoogleSearchEngineService.java`、`CharacterService.java`）以及未跟踪的 `docker/dev/` 未被修改，提交 Phase 0 时请注意按需分批暂存。

### Phase 1 交接日志
- **状态**：`DONE`
- **关键改动摘要**：
  1. **数据库与幂等演示数据**：新增 `021_ecommerce_sim_tables.sql`（6 张 `ec_*` 表）、`022_cs_core_tables.sql`（7 张 `cs_*` 表）并同步至 `all_ddl.sql`；新增可重复执行的 `023_cs_demo_seed.sql`（含 RBAC 演示员工、政策 FAQ 知识库与 10 组 QA 问答对、默认客服机器人、快捷短语、4 测试买家、16 商品/32 SKU、13 全状态订单、10 物流轨迹含滞留异常件、5 全状态售后单与 1 条演示会话）。
  2. **`adi-ecommerce` 模拟电商与 Port 抽象**：完成 6 套 `ec_*` 实体/Mapper/枚举/UUID-only DTO 与 `EcProductService`/`EcOrderService`/`EcLogisticsService`/`EcAfterSaleService`；定义面向 AI 层的统一抽象端口 `EcommerceQueryPort`、`EcommerceActionPort`（含 `checkAfterSaleEligibility` 资格校验与高额/超期/生鲜规则判定），提供默认本地表实现 `LocalEcommercePortAdapter`，强制 `buyerId` 归属校验。
  3. **`adi-cs` 与 `adi-chat` 访客鉴权与会话基础 API**：实现 7 套 `cs_*` 实体/Mapper/枚举、`CsVisitorAuthFilter` + `CsVisitorContext` + `CsVisitorAuthService`（与 `TokenFilter` 严格隔离，独立 Redis 空间 `cs:visitor:token:{token}`）、`CsSessionService`、`CsMessageService`、`CsChatMemoryReplayProvider`（自动接入 Phase 0 的 `RedisChatMemoryStore` 回放 SPI），在 `adi-chat` 暴露 `/cs/api/auth/**`、`/cs/api/visitor/**`、`/cs/api/sessions/**` 与只读 `/cs/api/ec/**` 预览接口。
  4. **`adi-admin` 与 `admin-web` 模拟电商数据后台**：新增 `AdminEcProductController`、`AdminEcOrderController`、`AdminEcAfterSaleController`（均打标 `@RequireRoles({ADMIN, OPERATOR})`）；在 `admin-web` 新增「模拟电商数据」一级菜单与三个页面（商品与库存/SKU 编辑、订单状态快捷切换与物流轨迹模拟推进、售后单查看与审核），同步补齐中英文 i18n。
- **新增/修改的迁移脚本与接口**：
  - 迁移脚本：`server/db_migration/021_ecommerce_sim_tables.sql`、`server/db_migration/022_cs_core_tables.sql`、`server/db_migration/023_cs_demo_seed.sql`，同步更新 `server/db_migration/all_ddl.sql`。
  - 新增/修改模块文件：`adi-common`（`RedisKeyConstant`、`ThreadContext`、`TokenFilter`、`TokenFilterTest`）、`adi-ecommerce`（全部 `ec_*` 领域类 + `EcommerceQueryPort`/`EcommerceActionPort` + `LocalEcommerceServiceTest`）、`adi-cs`（全部 `cs_*` 领域类 + `CsVisitorAuthFilter` + `CsChatMemoryReplayProvider` + 2 个单测）、`adi-chat`（4 个 `Cs*Controller`）、`adi-admin`（3 个 `AdminEc*Controller` + `AdminEcControllersRbacTest`）、`admin-web`（`api/ecommerce.ts`、`router/modules/ecommerce.ts`、`views/ecommerce/{products,orders,after-sales}/*`、`locales/{zh-CN,en-US}.ts`）。
- **演示测试买家与 Seed 数据速查**：
  - **演示员工账号**（统一密码 `123456`）：
    - 超级管理员 `catkeeper@aideepin.com`（`ADMIN`）
    - 客服运营 `operator@aideepin.com`（`OPERATOR`）
    - 人工坐席 `agent01@aideepin.com`（`AGENT`，客服林小满，`GENERAL/PRE_SALE/AFTER_SALE`）、`agent02@aideepin.com`（`AGENT`，VIP专席陈悦，`AFTER_SALE/VIP`）
  - **默认机器人与政策 FAQ 知识库**：
    - `cs_bot`：`小智电商客服`（`uuid: 019b8500030070008000000000000001`，`is_default=true`）
    - `adi_knowledge_base`：`电商客服政策与FAQ知识库`（`uuid: 019b8500020070008000000000000001`，QA 模式，1 文档 / 10 答案段 / 20 问法，当前 `embedding_status=1` 待 Phase 2/3 向量化）
  - **4 个测试买家与核心订单号速查**：

    | buyerId | 昵称 / 手机 | 等级 | 预置订单号（状态） | 典型测试场景 |
    | :--- | :--- | :--- | :--- | :--- |
    | `BUYER_1001` | 林晓萌 (`138****1001`) | `NORMAL` | `ORD202612040001` (`PENDING_PAY` ¥249 移动电源)<br>`ORD202612030002` (`SHIPPED` ¥899 羽绒服，顺丰 `OUT_FOR_DELIVERY`)<br>`ORD202612010003` (`DELIVERED` 2天前 ¥369 护眼台灯)<br>`ORD202612020004` (`DELIVERED` 1天前 ¥268 智利车厘子) | 待付款改址/取消、在途查物流、7天内合规自助退货、生鲜不支持7天无理由 |
    | `BUYER_1002` | 陈志远 (`139****2002`) | `SILVER` | `ORD202612040005` (`PAID_UNSHIPPED` ¥599 跑鞋)<br>`ORD202611180006` (`DELIVERED` 12天前 ¥229 卫衣，关联 `AS202611280005` `REJECTED`)<br>`ORD202611290007` (`AFTER_SALE` ¥299 电动牙刷，关联 `AS202612030001` `PENDING_REVIEW`) | 未发货改地址/催发货、超7天签收退货争议、后台售后审核 |
    | `BUYER_1003` | 苏晚晴 (`136****3003`) | `GOLD` | `ORD202611280008` (`SHIPPED` ¥1899 咖啡机，圆通 `EXCEPTION` 滞留>48h)<br>`ORD202611250009` (`AFTER_SALE` ¥3299 扫拖机器人，关联 `AS202612010003` `RETURNING` 换货)<br>`ORD202612010010` (`CANCELLED` ¥98 鲜牛奶) | 物流异常滞留催件/丢件核实、换货在途查询、已取消订单校验 |
    | `BUYER_1004` | 顾明哲 (`135****8888`) | `VIP` | `ORD202612020011` (`DELIVERED` 1天前 ¥1299 降噪耳机)<br>`ORD202611200012` (`COMPLETED` ¥4999 手机，关联 `AS202611240004` `REFUNDED` ¥200价保)<br>`ORD202611300013` (`AFTER_SALE` ¥388 和牛牛排，关联 `AS202612020002` `APPROVED`) | VIP 大额(>500元)破损理赔升级转人工、已完成/已退款历史查询 |

  - **商品特殊状态速查**：共 16 SPU / 32 SKU（`DIGITAL` 4、`APPAREL` 4、`HOME` 4、`FRESH` 3、`BEAUTY` 1）；其中 `SPU-HOM-003`（电动牙刷）及 3 款 `FRESH` 商品 `support_7day_return=false`；`SPU-APP-004`（风衣）为 `OFF_SHELF`；`SPU-BTY-001`（玻色因精华）为 `OUT_OF_STOCK`（库存 0）。
- **校验结果**：
  - `cd server && mvn -B -ntp test`：PASS（7 模块全绿：`adi-common` 246、`adi-ecommerce` 7、`adi-cs` 11、`adi-admin` 1、`adi-bootstrap` 1，合计 266 tests，0 failures/errors/skipped）。
  - `cd admin-web && pnpm lint && pnpm run type-check`：PASS（ESLint + Prettier + `vue-tsc --noEmit` 0 errors）。
  - 数据库与实时联调验证：在本地 `ecommerce-agent-postgres` 依次执行 `020`~`023` 且重复执行 `023_cs_demo_seed.sql` 第二次全部 `INSERT 0 0` 验证幂等；启动 `adi-bootstrap` 实测访客令牌签发、未鉴权/跨端令牌 `401` 隔离、买家切换与跨买家查单防越权、会话创建/欢迎语落库/消息持久化及 Redis `cs:memory:{sessionUuid}` 同步、关单与 CSAT、`/admin/ec/**` 全量查询与 RBAC（`OPERATOR` 200 / `AGENT` 403）及递归校验无数据库自增 `id` 暴露，全部通过并已清理临时冒烟数据。
- **遗留事项 / 下一阶段注意事项**：
  1. Phase 2 新增 SQL 迁移脚本请从 **`024_*`** 起顺延（例如 `pg_trgm` 扩展/索引与 `adi_knowledge_base` 业务分类标签字段）。
  2. `POST /cs/api/sessions/{sessionUuid}/messages` 当前仅完成 Phase 1 基础买家消息落库与短期记忆追加，未接入 AI 编排；Phase 2 在 `adi-cs` 落地 4 层编排引擎后，直接复用 `EcommerceQueryPort`/`EcommerceActionPort` 与 `CsVisitorContext.requireBoundBuyerId()` 注入服务端买家身份（严禁 LLM 传 `buyerId`）。
  3. 种子知识库 `019b8500020070008000000000000001` 的 10 组 FAQ 问答对已落入 `adi_document_segment` 与 `adi_document_segment_question`（`embedding_status=1`），Phase 2 接入 Hybrid RAG + FAQ 快筛时需触发向量化索引或提供一键重建向量入口。
  4. 仓库中旧构建产物曾残留 Phase 0 删除前的 `target/classes/mapper/Draw*.xml`，打包运行前建议执行 `mvn clean package` 以防旧 XML 残留。

### Phase 2 交接日志
- **状态**：`DONE`
- **关键改动摘要**：
  1. **RAG 专项增强（`adi-common/rag`）**：
     - 实现 `@Primary` `HttpContentReranker`（替换 `NoOpContentReranker`），支持硅基流动 SiliconFlow / Cohere / OpenAI 兼容协议与阿里灵积 DashScope 文本重排协议，并在 `AdiProperties.Rag.Rerank` 未启用/未配置 API Key 或远端失败时安全降级为原序直通返回，重排结果写入 `rerank_score` 元数据。
     - 落地 PostgreSQL `pg_trgm` 扩展与 GIN trigram 索引（`024_cs_ai_engine_schema.sql`），新增 `DocumentSegmentMapper#searchSegmentsByTrgm`、`DocumentSegmentQuestionMapper#searchQuestionsByTrgm`、`RrfFusion` 与 `HybridSearchService`，完成 pgvector 语义召回 + `pg_trgm` 全文关键词召回的 RRF 融合去重与 Rerank 精排；升级 `SegmentExpandProcessor` 附加 `segment_uuid`/`matched_question`/`vector_score`。
     - 为知识库新增业务分类标签 `adi_knowledge_base.biz_category`（`KbBizCategoryEnum`：`PRODUCT` / `POLICY` / `PROMOTION` / `FAQ`），打通 `KnowledgeBase` / `KbEditReq` / `KbInfoResp` / `KbSearchReq` / `KnowledgeBaseService#filterKbUuidsByCategories` 按意图动态过滤检索范围。
  2. **4 层电商客服混合编排引擎（`adi-cs/engine`）**：
     - **L1 前置护栏与信号探测（`CsGuardrailService`）**：敏感词拦截、显式转人工关键词识别（`handoff_policy.explicit_keywords`）、愤怒/投诉负向情绪打分强触发 `QUEUING` + `SYSTEM_EVENT(HANDOFF_TRIGGERED)`、自动抽取订单号（`ORD...`）/售后单号（`AS...`）/商品编码（`SPU-...`）。
     - **L2 高置信 FAQ 快筛（`CsFaqFastScreenService`）**：复用 `adi_document_segment_question`（向量 QA 检索 + `pg_trgm` 兜底），命中阈值 `>= 0.88`（且非个人写操作请求）直出官方标准答复与关联快捷引导。
     - **L3 意图路由与 4 大专业子链路（`CsIntentRouterService` + `PreSalePipeline` / `InSalePipeline` / `AfterSalePipeline` / `PolicyFaqPipeline`）**：优先调用 `cs_bot.fast_model_id` 进行 JSON 四分类（离线/未配置时回退确定性电商规则路由）；售前输出 `CARD_PRODUCT`、售中查单/物流输出 `CARD_ORDER`/`CARD_LOGISTICS`（滞留异常自动标红并引导转人工/工单）、规则政策走限定 `POLICY`/`FAQ` 的 Hybrid RAG 强依据生成。
     - **售后 SOP（LangGraph4j）与多模态看图定损（`CsAfterSaleSopEngine` + `CsVisionDamageAnalyzer`）**：编排编译真实 LangGraph4j `StateGraph<AfterSaleSopState>`（`extract_context -> vision_inspect -> check_eligibility -> prompt_order/reject_ineligible/escalate_high_risk/prepare_draft -> render_wf_copy`），复用现有 Vision `AbstractLLMService` + `ImageUtil` 解析买家破损/错发图片并自动附带至售后草稿；在 `024_cs_ai_engine_schema.sql` 预置 `adi_workflow`（`019b8500080070008000000000000001`）并绑定至默认机器人 `after_sale_workflow_uuid`。
     - **L4 后置置信度与安全校验（`CsPostCheckService`）**：违禁承诺脱敏（`guardrail_config.forbidden_promises`）、低置信度（`< 0.55`）、连续点踩（`>= 2`）与高风险售后/异常物流透传，统一输出 `SYSTEM_EVENT(HANDOFF_SUGGESTED)`。
  3. **系统级电商工具与安全红线（`adi-cs/tool` + `adi-cs/action` + `adi-chat/cs`）**：
     - 封装 `CsToolRegistry`、`CsEcommerceToolExecutor` 与 LangChain4j `@Tool` 会话绑定工具 `CsLlmBoundEcommerceTools`，完全脱离 `adi_user_mcp` 个人绑定，所有涉及订单/物流/售后的工具严格禁止 LLM 传 `buyerId`/`customerId`，统一从服务端 `CsSessionContext` 注入并做订单归属与 `cs_bot.tool_codes` 白名单校验。
     - 实现 `CsActionConfirmService` 与 `POST /cs/api/actions/confirm`（`CsActionController`）：退换货、取消订单、改地址仅生成 Redis 待确认草稿（`cs:action:confirm:{actionToken}`）并返回 `CARD_ACTION_CONFIRM`；确认执行强制校验 `customerId + buyerId` 归属、分布式锁防并发重放与幂等返回；大额退款（`>500`元）或超 7 天争议单自动标记 `riskLevel=HIGH`、`requiresHumanReview=true`、`suggestHandoff=true`、`suggestTicket=true`。
     - 升级 `POST /cs/api/sessions/{sessionUuid}/messages` 返回 `CsChatTurnResp`；新增 B 端运营端点 `AdminCsEngineController`（`@RequireRoles({ADMIN, OPERATOR})`）：`/admin/cs/tools`、`/admin/cs/bots/{botUuid}/instructions`、`/admin/cs/kb/{kbUuid}/reindex`。
  4. **长期记忆重构（`adi-common/memory` + `adi-cs/memory`）**：
     - 新增 `MemoryScopeType`（`CHARACTER`/`CUSTOMER`/`BOT`）与 `MemoryScope`，为 3 张记忆表及实体/Mapper/Service 扩展 `(scope_type, scope_id)`，重构 `MemoryAddParam`、`SemanticMemoryService`、`EpisodicMemoryService`、`InstructionMemoryService`、`InstructionMemoryCompressor`、`LongTermMemoryService` 彻底解耦 `characterId`（同时 100% 向后兼容旧 `CHARACTER` 路径与既有单测）。
     - 在 `adi-cs` 实现 `CsLongTermMemoryService`：买家画像（语义+情景）按 `CUSTOMER:customerId` 隔离并支持对话后异步提取（强制 `skipInstructionExtraction=true` 防止买家输入污染全局口径），客服口径指令按 `BOT:botId` 隔离全量注入。
- **冻结的富媒体卡片 `payload` Schema 与工具列表**：已完整登记于上方契约登记表 `2.4.1`（5 类卡片 Schema v1.0）与 `2.4.2`（9 个系统级工具清单），供 Phase 3 配置后台与 Phase 4 前端精确对接。
- **校验结果**：
  - `cd server && mvn -B -ntp test`：PASS（7 模块全绿：`adi-common` 253、`adi-ecommerce` 7、`adi-cs` 31、`adi-admin` 1、`adi-bootstrap` 1，合计 **293 tests**，0 failures / 0 errors / 0 skipped；含新增 `HttpContentRerankerTest`、`HybridSearchRrfTest`、`CsLongTermMemoryDecouplingTest`、`CsToolSecurityAndConfirmTest`、`CsHybridOrchestratorTest`、`CsVisionDamageAnalyzerTest` 及扩展的 `AdminEcControllersRbacTest`）。
  - 本地 PostgreSQL 实测验证：在 `ecommerce-agent-postgres` 连续执行两遍 `024_cs_ai_engine_schema.sql` 验证首跑成功与二次全量幂等（`INSERT 0 0` / `UPDATE 0`）；实测 `pg_trgm` 对种子 FAQ 问题库检索 `'支持7天无理由退货吗'` 精准首命中（`trgm_score = 1.000`）。
- **遗留事项 / 下一阶段注意事项**：
  1. Phase 3 新增 SQL 迁移脚本请从 **`025_*`** 起顺延（`024_cs_ai_engine_schema.sql` 已占用 024）。
  2. Phase 3 迁移知识库管理页面至 `admin-web` 时，请暴露新增的 `bizCategory`（`PRODUCT`/`POLICY`/`PROMOTION`/`FAQ`）下拉筛选与编辑项，并可对接 `POST /admin/cs/kb/{kbUuid}/reindex` 一键向量化种子政策知识库。
  3. Phase 3 开发客服机器人配置页与业务工具管理页时，可直接读取 `GET /admin/cs/tools` 渲染系统级内置工具清单，读取/编辑 `GET/POST /admin/cs/bots/{botUuid}/instructions` 管理按 `botId` 隔离的客服口径指令，并支持选择预置的 LangGraph4j 售后工作流 `019b8500080070008000000000000001`。
  4. Phase 4 实现前端富媒体消息渲染与确认动作时，请严格遵循 `2.4.1` 冻结的 `CARD_PRODUCT`/`CARD_ORDER`/`CARD_LOGISTICS`/`CARD_ACTION_CONFIRM`/`SYSTEM_EVENT` Schema v1.0，并在点击确认卡按钮时调用 `POST /cs/api/actions/confirm`。
  5. Phase 4 接入 WebSocket + 排队路由引擎时，`CsHybridOrchestrator` 在 L1 触发强转人工时已自动将 `cs_session.status` 置为 `QUEUING` 并写入 `handoff_reason` / `skill_group`，在 L4 触发软转人工时输出 `SYSTEM_EVENT(HANDOFF_SUGGESTED)`，可直接无缝衔接排队分发与坐席接管通知。

### Phase 3 交接日志
- **状态**：`DONE`
- **关键改动摘要**：
  1. **后端运营权限与接口补齐（`adi-common` + `adi-cs` + `adi-admin`）**：
     - 在 `User` 新增 `canManageOperations()`（`ADMIN`/`OPERATOR`），升级 `PrivilegeUtil`（新增 `*ForOps` 变体，保持原 `checkAndGet` 给 `UserMcpService`）、`KnowledgeBaseService`、`KbDocumentService`、`WorkflowService`、`WorkflowRuntimeService`、`WorkflowRuntimeNodeService`、`FileService` 放通 `OPERATOR` 运营级读写；修复 `McpService` 因 `adi_mcp` 无 `user_id` 列导致的 `OPERATOR` 报错；升级 `AdminAuthInterceptor` 放行 `ASYNC`/`ERROR` 异步分发，根治 `/admin/**` SSE 端点完成时 401 问题。
     - 在 `adi-cs` 完善 `CsBotService` 全量 CRUD（`listAllAdminBots`/`getAdminBotByUuid`/`saveOrUpdateBot`/`setBotEnabled`/`setDefaultBot`/`softDeleteBot`，含 `kbUuids -> kbIds` 同步、模型/工具/工作流合法性校验、默认机器人互斥与删除保护、snake_case JSONB 映射与未知键保留），新增 `CsBotAdminResp`/`CsBotSaveReq`/`CsHandoffPolicyDto`/`CsGuardrailConfigDto`（UUID-only），并在 `CharacterMemoryInstructionService` + `CsLongTermMemoryService` 补齐作用域安全的指令更新与软删。
     - 在 `adi-admin` 补齐 `AdminKbController`、`AdminDocumentController`、`AdminDocumentSegmentController`、`AdminKbGraphController`、`AdminWorkflowController`、`AdminWorkflowRuntimeController`、`AdminCsBotController`、`AdminCsEngineController`、`AdminMcpController`、`AdminFileController` 全部运营端点与 RBAC 护栏，新增 `CsBotServiceTest`、`AdminPhase3ControllersRbacTest` 并扩充 `AdminAuthInterceptorTest`、`KnowledgeBaseServiceAuthorizationTest`。
  2. **管理端深度能力迁入与配置中心建设（`admin-web`）**：
     - **RBAC 菜单与路由守卫**：完善 `types/user.d.ts`、`roleEnum.ts`、`store/modules/user.ts`、`store/modules/asyncRoute.ts`（修复父路由权限绕过与切换账号时动态路由残留），为全量菜单路由配置 `meta.roles`；修复 `axios` 请求拦截器对 `FormData` 的 multipart boundary 破坏问题。
     - **知识库深度管理**（`views/knowledge-base/`）：支持业务分类标签（`PRODUCT`/`POLICY`/`PROMOTION`/`FAQ`）筛选与编辑、文档上传（通用/QA/父子三模式）、QA Excel/CSV 批量导入与模板下载、AI 一键生成/重生成 QA、分段/QA/子块浏览编辑与向量修复、Cytoscape 知识图谱分页可视化。
     - **工作流可视化画布**（`views/workflow/`）：基于 `@vue-flow/core` + `@vue-flow/background` 迁入可视化拖拽画布、15 类节点属性配置面板、连线与删除、SSE 试运行与 HumanFeedback 人工恢复、运行日志与节点详情抽屉，可直接打开编辑预置 LangGraph4j 售后 SOP 工作流（`019b8500080070008000000000000001`）。
     - **工具与 MCP 统一管理**（`views/mcp/index.vue`）：双 Tab 统一管理——Tab 1 展示 9 个内置系统级电商工具状态（只读/买家绑定/二次确认标签与默认机器人绑定态），Tab 2 提供外部 MCP 服务全量 CRUD（补齐新建弹窗与 Markdown 预览）。
     - **客服机器人与策略配置中心**（`views/cs-bot/index.vue`）：多机器人切换/新建/启停/设默认/删除 + 4 分组表单（基础人设/头像上传/欢迎语/猜你想问、主力与轻量模型/绑定知识库/电商工具/售后工作流一键跳转画布、转人工策略阈值与安全护栏配置、全局客服口径指令 Instruction Memory CRUD）。
  3. **清理 `user-web` 创作者页面与路由**：
     - 移除 `views/knowledge-base-manage/`、`views/knowledge-base/`、`views/workflow/`、`views/mcp/`、`store/modules/knowledge-base/`、`store/modules/workflow/`、`typings/workflow.d.ts`、`utils/workflow-util.ts`、`hooks/api-doc/use{Knowledge,Workflow,Mcp}Doc.ts`，并同步清理 `App.vue` 左侧导航、`router/index.ts`、`store/modules/index.ts`、`api/index.ts`、`utils/functions/index.ts`、`ApiKeyModal.vue`、`ApiDocPanel.vue`、`InputToolbar.vue`、`EditConvDetail.vue` 与中英文 locales（完整保留 `views/chat/*` 仍依赖的 `cytoscape`、`store/modules/mcp` 与 4 个引用 i18n 键）。
- **`admin-web` 依赖、构建与菜单路由变更说明**：
  - **`admin-web/package.json` 依赖变更**：
    - 新增运行时依赖：`@vue-flow/core`、`@vue-flow/background`、`cytoscape`、`markdown-it`、`markdown-it-link-attributes`、`highlight.js`、`@microsoft/fetch-event-source`、`uuid`、`random-words`、`@iconify/vue`；新增类型依赖：`@types/cytoscape`、`@types/markdown-it`、`@types/markdown-it-link-attributes`、`@types/uuid`。
    - 构建优化（解决 Vite 3.2 生产打包 V8 OOM）：不引入 `@vicons/fluent`/`@vicons/fa`（改用已有 `@vicons/antd`），并将 `views/ai-model/index.vue` 的 `@vicons/material` 与 `router/modules/{workflow,mcp}.ts` 的 `@vicons/carbon` 改为直接子路径导入（`@vicons/material/es/MonitorHeartRound`、`@vicons/carbon/es/{Flow,Tools}`），将生产构建模块数由 28,000+ 降至 ~6,000，`pnpm build` 在默认堆限制下 17s 内成功完成；`vite.config.ts` 新增 `optimizeDeps.include` 预构建列表。
  - **`user-web/package.json` 依赖清理**：移除 `@vue-flow/core`、`@vue-flow/background`、`json-editor-vue`、`random-words`、`@vicons/carbon`（保留 `views/chat/RefGraph.vue` 依赖的 `cytoscape` 与 `@types/cytoscape`）。
  - **`admin-web` 菜单与路由结构（含 RBAC）**：
    - `ADMIN`/`OPERATOR` 可见：`Dashboard`（`/dashboard/console`）、`CsBot`（`/cs-bot/config` 客服机器人配置）、`Ecommerce`（`/ecommerce/{products,orders,after-sales}` 模拟电商数据）、`KnowledgeBase`（`/knowledge-base/list`、`/knowledge-base/documents` 及隐藏详情子路由 `detail/:kbUuid`、`document/:docUuid/detail`、`document/:docUuid/graph`）、`Workflow`（`/workflow/list` 及隐藏画布路由 `designer/:uuid`，子菜单 `component` 仅 `ADMIN`）、`Mcp`（`/mcp/servers` 工具与 MCP 管理）、`Character`（`/character/*`）、`TokenMonitor`（`/token-monitor/*`）。
    - 仅 `ADMIN` 可见：`User`（`/user/*`）、`AiModel`（`/model/*`）、`System`（`/system/*`）、`FileCleanup`（`/file-cleanup/*`）。
- **校验结果**：
  - `cd server && mvn -B -ntp test`：PASS（7 模块全绿：`adi-common` 255、`adi-ecommerce` 7、`adi-cs` 35、`adi-admin` 3、`adi-bootstrap` 1，合计 **301 tests**，0 failures / 0 errors / 0 skipped）。
  - `cd admin-web && pnpm lint && pnpm run type-check`：PASS（ESLint + Prettier + `vue-tsc --noEmit` 0 errors），且 `pnpm build` 17s 成功打包无 OOM。
  - `cd user-web && pnpm run type-check && pnpm lint`：PASS（`vue-tsc --noEmit` + ESLint 0 errors），且 `pnpm run build-only` 15s 成功打包。
  - 端到端与真实浏览器验证：启动 `adi-bootstrap`（连本地 PG+Redis）与 `admin-web` Vite 开发服务器（`/api` 代理），实测：
    1. RBAC 验证：`AGENT` 访问 `/admin/{kb,workflow,cs/bots,cs/tools,mcp}/**` 均返回 `403`；`OPERATOR` 放行全部运营接口且访问 `/admin/file/search` 返回 `403`；`ADMIN` 全通。
    2. 全链路运营闭环（`OPERATOR` 身份）：创建 `bizCategory=FAQ` 知识库 → 下载 QA CSV 模板并上传 FAQ CSV（本地 `bge-small-zh-v1.5` 向量化至 `DONE`）→ 浏览/新增/编辑 QA 问答对与图谱接口 → 加载预置售后 SOP 工作流（6 节点 7 边）并新建 `Start -> Template -> End` 工作流完成 SSE 试运行（`[START]..[DONE]` 无异步 401）与运行日志查询 → 校验 9 个内置工具、脱敏模型列表与 `OPERATOR` 外部 MCP 增改启停 → 新建客服机器人绑定新知识库/新工作流/电商工具并直查 PostgreSQL 确认 `cs_bot` JSONB 严格为 snake_case 且响应不暴露 `id` → 完成口径指令 CRUD，最后清理全部临时测试数据保持种子库洁净。
    3. 无头 Chrome 真实 UI 冒烟：以 `operator@aideepin.com` 通过 `admin-web` 登录页登录，验证侧边栏 RBAC 菜单正确隐藏系统级菜单，依次渲染知识库列表/详情、工作流列表/可视化画布（实测渲染 6 个 `.vue-flow__node` 与 7 条 `.vue-flow__edge`）、工具与 MCP 中心、客服机器人配置中心，全程 0 未捕获 JS 异常。
- **遗留事项 / 下一阶段注意事项**：
  1. Phase 3 未改动数据库表结构，下一可用 SQL 迁移脚本编号仍为 **`025_*`**。
  2. Phase 4 建设人工坐席工作台时，可直接在 `admin-web` 中新增面向 `RoleEnum.AGENT`（以及 `ADMIN`/`OPERATOR`）的路由模块（如 `/agent/workbench`），并在 `login/index.vue` 或路由守卫中为 `AGENT` 配置登录默认首页跳转至坐席工作台。
  3. Phase 4 重做 `user-web` 全新买家端（独立购物客服页 + 嵌入式 `embed.js` 挂件）时，可彻底替换剩余的旧 `views/chat/*` 通用聊天组件与 `store/modules/mcp`，并按 `2.4.1` 冻结 Schema 渲染富媒体卡片及对接 `POST /cs/api/actions/confirm` 与 `/ws/customer`。
  4. 存量 `adi_draw*` 表与 `FileGcMapper.xml` 仍保持不动，留待 Phase 5 统一清理。

### Phase 4 交接日志
- **状态**：`DONE`
- **关键改动摘要**：
  1. **后端 WebSocket 双工通信与 Redis Pub/Sub 实时总线（`adi-cs` + `adi-common`）**：
     - 在 `server/adi-cs/pom.xml` 引入 `spring-boot-starter-websocket`；在 `RedisKeyConstant` 登记 `CS_AGENT_STATUS`、`CS_QUEUE`、`CS_WS_BROADCAST`。
     - 扩展 `CsVisitorAuthFilter`（支持 `/ws/customer?token=` 握手鉴权与 `/cs/api/files/public/**` 只读附件访问，保持零员工上下文污染）与 `TokenFilter`（`TOKEN_IN_PARAMS` 增加 `/ws/` 支持 `/ws/agent?token=`）；落地 `CsWsHandshakeInterceptor`（`/ws/agent` 严格校验 `ADMIN`/`AGENT` RBAC）、`CsWsSessionRegistry`（多标签并发安全）、`CsWsRedisBroadcaster`（Redis Pub/Sub `cs:ws:broadcast` 跨实例转发）、`CsCustomerWebSocketHandler`（支持 AI 分片流式帧 `AI_STREAM_CHUNK`/`AI_STREAM_DONE`、实时消息、确认动作、转人工与输入态）、`CsAgentWebSocketHandler`（支持心跳续期、状态切换自动派单、实时回复与输入态）及 `CsWebSocketConfig`。
  2. **人机协同排队路由、记忆连续性与坐席 AI Copilot（`adi-cs` + `adi-chat` + `adi-admin`）**：
     - 落地 `CsAgentProfileService`（坐席档案自动初始化、状态切换、Redis 心跳 TTL 120s、真实并发负载校准）、`CsHandoffQueueService`（Redis SortedSet 技能组排队 + VIP/GOLD/SILVER 加权插队；自动路由优先「同技能组在线未满载 → 熟客历史坐席优先 → 最少负载」；支持手动抢单、坐席间转接/转技能组队列、释放回 AI、买家取消排队、结束会话自动落库并推送 `CARD_CSAT` 1~5 星卡片）。
     - 落地 `CsAgentWorkbenchService`（坐席回复强制同步写入 `RedisChatMemoryStore` 确保释放回 AI 后上下文无缝衔接；右栏聚合买家画像/长期记忆/订单/售后/转接轨迹；提供一键建工单草稿回执 `TICKET_DRAFT_CREATED` 衔接 Phase 5）。
     - 落地 `CsCopilotService`（接管瞬间调用 `fast_model` 自动生成结构化会话摘要落库 `cs_session.ai_summary` 并推送；买家在人工接待期间发新消息时异步检索 Hybrid RAG 知识库 + `fast_model` 推送 1~3 条候选回复与引用知识出处；无在线模型时安全降级确定性规则）与 `CsQuickReplyService`（全局/个人快捷短语 CRUD 与使用计数）。
     - 升级 `CsHybridOrchestrator`（L1 强转人工自动触发排队路由，`AGENT_SERVING` 收到买家消息自动推送坐席并触发 Copilot）、`CsSessionService#closeMySession`（联动清理队列/负载并下发 `CARD_CSAT`），在 `adi-chat` 新增 `/cs/api/sessions/{uuid}/handoff*`、`/queue` 与 `CsFileController`（买家图片/语音上传与可选 ASR），在 `adi-admin` 新增 `AdminCsAgentWorkbenchController`（`ADMIN`/`AGENT`）与 `AdminCsQuickReplyController`（`ADMIN`/`OPERATOR`/`AGENT`）。
  3. **人工坐席三栏工作台与 RBAC 路由（`admin-web`）**：
     - 新增 `router/modules/agentWorkbench.ts`（`ADMIN`/`AGENT` 可见，`sort: 0`），为 `dashboard.ts` 补齐 `ADMIN`/`OPERATOR` 权限并在 `router/guards.ts` 与 `login/index.vue` 为 `AGENT` 角色配置登录默认跳转 `/agent/workbench`。
     - 落地 `api/agentWorkbench.ts`、`views/agent-workbench/components/CsMessageCard.vue`（全套 v1.0 富媒体卡片渲染）与 `views/agent-workbench/index.vue`（经典三栏：左栏坐席状态切换/心跳/接待中会话/排队池抢单，中栏 WebSocket 实时图文与卡片消息流/图片上传/`/` 快捷短语触发与 CRUD 弹窗/转接/释放AI/一键建工单/结束会话，右栏 AI Copilot 摘要与 1~3 条候选回复一键采纳/买家画像与长期记忆/买家订单与售后记录）。
  4. **彻底重塑 `user-web` 为轻量化买家客服端 + 可嵌入浮窗**：
     - 清理剩余非客服平台组件与旧路由/Store（删除 `PromptStore`、`ApiKeyModal`、`ApiDocPanel`、`LLMSelector`、`Setting`、`UserAvatar`、`views/chat`、`views/user`、`store/modules/{chat,prompt,mcp,auth,user,settings}`、`hooks/api-doc`、`router/permission.ts`），在 `vite.config.ts` 补齐 `/api` 的 `ws: true` 代理；保留并改造 `AudioRecorder.vue` 对接 `/cs/api/files/upload`。
     - 构建 `/cs` 独立体验页（`views/cs/index.vue` + 左侧折叠式 `StorefrontDrawer.vue`：一键切换 4 个测试买家与匿名访客、浏览在售商品点「咨询该商品」、查看本人订单/展开物流轨迹/售后单与工单入口 + 主区 `CsChatWindow.vue` + `CsRichCard.vue`：欢迎语、猜你想问、WebSocket AI 流式帧与人工双工、图文上传、轻量语音输入、全套富媒体卡片含 `CARD_ACTION_CONFIRM` 确认交互、排队提示与取消排队、点赞/点踩、结束后弹出 1~5 星 `CARD_CSAT` 评价卡）。
     - 构建 `/widget` 极简路由（`views/widget/index.vue`）、`user-web/public/embed.js` 浮窗嵌入脚本与 `user-web/public/embed-demo.html` 演示页，支持 URL 参数与 `postMessage` 动态注入外部 `buyerId`/`productUuid`/`orderNo`。
- **冻结的 WebSocket 帧协议与 `embed.js` 集成参数**：已完整登记于上方契约登记表 `2.6`（WebSocket 帧协议 v1.0）与 `2.7`（`embed.js` 接入参数与 `postMessage` 协议 v1.0），并补充 `2.4.1` 第 6 类卡片 `CARD_CSAT` Schema v1.0。
- **校验结果**：
  - `cd server && mvn -B -ntp test`：PASS（7 模块全绿：`adi-common` 255、`adi-ecommerce` 7、`adi-cs` 45、`adi-admin` 5、`adi-bootstrap` 1，合计 **313 tests**，0 failures / 0 errors / 0 skipped；含新增 `CsWsProtocolAndAuthTest`、`CsHandoffAndCopilotTest`、`AdminPhase4ControllersRbacTest`）。
  - `cd user-web && pnpm run type-check && pnpm lint`：PASS（0 errors / 0 warnings），且 `pnpm run build-only` 5.33s 成功打包。
  - `cd admin-web && pnpm lint && pnpm run type-check`：PASS（0 errors / 0 warnings），且 `pnpm build` 39s 成功打包。
- **遗留事项 / 下一阶段注意事项**：
  1. Phase 4 未新增数据库迁移脚本，下一可用 SQL 迁移脚本编号仍为 **`025_*`**（Phase 5 新增 `cs_ticket` / `cs_ticket_log` 表从 `025_*` 起递增）。
  2. Phase 4 已在坐席工作台提供「一键建工单」入口（`POST /admin/cs/agent/sessions/{sessionUuid}/ticket-draft`，写入 `SYSTEM_EVENT(TICKET_DRAFT_CREATED)` 并同步推送买家），Phase 5 落地 `cs_ticket` 实体与状态机后可直接在该入口落库正式工单并复用 `CsWsRedisBroadcaster` 回推工单进展给买家。
  3. Phase 5 更新 Docker/Nginx 部署配置时，请为 `/ws/customer` 与 `/ws/agent`（以及 `/api/ws/`）配置标准 `proxy_http_version 1.1`、`Upgrade`、`Connection "upgrade"` 与长连接 `proxy_read_timeout`。
  4. 存量 `adi_draw*` 表与 `FileGcMapper.xml` 仍保持不动，留待 Phase 5 收尾统一提供并执行清理脚本。

### Phase 5 交接日志
- **状态**：`DONE`
- **关键改动摘要**：
  1. **工单闭环系统与 SLA 巡检（`adi-common` + `adi-cs` + `adi-chat` + `adi-admin` + `admin-web` + `user-web`）**：
     - 新增幂等迁移脚本 `server/db_migration/025_cs_ticket_tables.sql`（已同步 `all_ddl.sql`），创建 `cs_ticket`、`cs_ticket_log` 与 3 条演示工单/时间线日志；在 `adi-cs` 落地 `CsTicketStatusEnum`（严格校验 `OPEN -> ASSIGNED -> IN_PROGRESS -> PENDING_CUSTOMER -> RESOLVED -> CLOSED` 状态机）、`CsTicketCategoryEnum`、`CsTicketPriorityEnum`（P1=2h / P2=8h / P3=24h / P4=48h SLA）、`CsTicketSourceEnum` 及全套 UUID-only DTO 与 `CsTicketService`。
     - 打通 3 大建单入口：① 买家离线/排队超时留言建单（`CsTicketController` `/cs/api/tickets/**` + `user-web` 排队横幅「留言建工单」与模拟商城抽屉弹窗）；② AI 复杂售后自动引导与升级建单（`CsHybridOrchestrator` 在 L4 `suggestTicket=true` 注入预填工单卡片，且 `CsActionConfirmService` 在高风险/大额售后确认提交时自动创建 `AI_ESCALATION` 工单并带入破损证据图）；③ 坐席工作台一键转工单（升级 `CsAgentWorkbenchService#createTicketDraft` 正式落库 `cs_ticket` 并自动收集关联会话图片附件）。
     - 在 `adi-common` 新增 `CsTicketSlaJobHook` SPI 与 `RedisKeyConstant.LOCK_JOBS_CS_TICKET_SLA`，复用 `Jobs.java` 的 `@DistributeLock` + `@Scheduled(fixedDelay = 60_000)` 定时执行 SLA 超时/临期（≤30 分钟）巡检并广播 `TICKET_SLA_ALERT`；工单创建、指派、状态变更与进展回复实时写入 `SYSTEM_EVENT` 消息卡片并通过 `CsWsRedisBroadcaster` 回推 `TICKET_UPDATED` + `MSG_NEW` 至买家端。
     - `admin-web` 上线工单管理中心（`router/modules/csTicket.ts`、`api/csTicket.ts`、`views/cs-ticket/index.vue`），支持 KPI/SLA 告警条、多维检索、新建/指派/状态流转/回复抽屉与时间线；`user-web` 模拟商城抽屉（`StorefrontDrawer.vue`）上线「我的工单」列表、状态与 SLA 展示、展开处理进展时间线与买家补充回复，聊天窗口（`CsChatWindow.vue` + `CsRichCard.vue`）实时渲染工单进展卡片并响应 `TICKET_UPDATED`。
  2. **客服运营监控大盘与质检知识飞轮（`adi-cs` + `adi-admin` + `admin-web`）**：
     - 在 `LLMCallRecordSourceType` 新增 `CS_CHAT(8)` 并在 `CsModelResolver` 接入异步调用埋点；落地 `CsAnalyticsService` 与 `AdminCsAnalyticsController`（`GET /admin/cs/analytics/overview`），聚合 `cs_session`、`cs_session_transfer_log`、`cs_ticket` 与 `adi_llm_call_record` 计算会话总量、AI 独立解决率、转人工率、FRT、AHT、CSAT 1~5 星分布、工单 SLA 达标率、单会话 Token 消耗与成本及每日趋势；全面升级 `admin-web/src/views/dashboard/console/console.vue` 为基于 **ECharts 5.5** 的可视化运营大盘。
     - 落地 `CsQualityInspectionService` 与 `AdminCsQualityController`（`/admin/cs/quality/**`），支持按差评（CSAT≤2）、点踩（DISLIKE）、低置信度（<0.55）、未命中知识库筛选历史会话与对话复盘，自动聚类高频未命中/差评买家问题 Top N；实现**一键沉淀 FAQ**（`POST /admin/cs/quality/promote-faq`），复用 `DocumentSegmentManageService#saveOrUpdateQuestion` 写入指定知识库 QA 文档并自动触发向量索引，同时支持 `admin-web` 质检飞轮页（`views/cs-quality/index.vue`）与坐席工作台（`views/agent-workbench/index.vue`）一键反哺知识库。
  3. **部署配置、集成测试、冗余表清理脚本与文档收尾**：
     - 更新 `docker/nginx/nginx.conf`（增加 `map $http_upgrade $connection_upgrade`、`/ws/` 与 `/api/ws/` WebSocket Upgrade 及 3600s 长连接超时、SSE 与 30MB 上传配置）与 `docker/docker-compose.yml`（增加 Redis healthcheck、重启策略及可选 Rerank/短期记忆环境变量）。
     - 新增 Phase 5 完整测试矩阵：`CsTicketLifecycleAndSlaTest`、`CsAnalyticsAndFlywheelTest`、`CsEndToEndCoreFlowIntegrationTest`、`AdminPhase5ControllersRbacTest`。
     - 编写独立存量表清理脚本 `server/db_migration/999_cleanup_legacy_draw_tables.sql`（附完整 `pg_dump` 备份命令、只读 Pre-flight 核查 SQL 及事务安全清理），并从 `FileGcMapper.xml` 彻底移除全部 4 路 `adi_draw` 历史引用（同步更新 `FileGcMapperSqlTest`）。
     - 全面更新根目录 `README.zh-CN.md` 反映电商智能客服平台定位、能力全景、数据库迁移 `020`~`025`、本地/Docker 快速启动、预置演示账号/测试买家速查与 `embed.js` 嵌入示例。
- **存量表清理脚本说明与执行状态**：
  - 清理脚本路径：`server/db_migration/999_cleanup_legacy_draw_tables.sql`（不纳入自动初始化，按需人工备份后手动执行）。
  - 代码层引用确认：全仓 `server/`（排除 `target/` 与 `db_migration/`）已实现 **0 运行时 `adi_draw` 引用**（`FileGcMapper.xml` 已清理并通过 `FileGcMapperSqlTest` 校验）。
  - 执行状态：当前环境未启动本地 Docker Postgres 实例，脚本已提供完整备份步骤与幂等 SQL，运维/验收环境确认无需保留旧文生图历史数据后可直接按脚本头部指引备份并执行。
- **全链路验收结果**：
  - `cd server && mvn -B -ntp test`：PASS（7 模块全绿：`adi-common` 255、`adi-ecommerce` 7、`adi-cs` 51、`adi-admin` 7、`adi-bootstrap` 1，合计 **321 tests**，0 failures / 0 errors / 0 skipped）。
  - `cd user-web && pnpm run type-check && pnpm lint`：PASS（0 errors / 0 warnings），且 `pnpm run build-only` 5.15s 生产打包成功。
  - `cd admin-web && pnpm lint && pnpm run type-check`：PASS（0 errors / 0 warnings），且 `pnpm build` 生产打包成功。
  - `PLAN.md` Phase 0~5 全部验收标准逐项核对通过，电商智能客服系统改造全链路圆满收官。
