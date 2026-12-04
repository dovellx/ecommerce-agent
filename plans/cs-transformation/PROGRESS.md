# 电商智能客服改造进度与跨会话交接台账

> **使用规则**：每个阶段（Phase）新开会话时，**先阅读本文件与 `plans/cs-transformation/PLAN.md`**；每个阶段结束提交前，**必须更新本文件的状态表、契约登记表与阶段交接日志**，确保下一会话零偏差无缝衔接。

---

## 一、阶段状态总览

| Phase | 阶段名称 | 状态 | 对应分支 / Commit | 完成日期 | 校验状态（mvn / user-web / admin-web） |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Phase 0** | 工程减法与底座重构 | `DONE` | `main` | 2026-12-04 | mvn PASS (247/247) / user-web PASS / admin-web PASS |
| **Phase 1** | 电商模拟域与客服数据地基 | `DONE` | `main` | 2026-12-04 | mvn PASS (266/266) / admin-web PASS / DB Seed & E2E PASS |
| **Phase 2** | AI 电商客服核心引擎 | `TODO` | - | - | - |
| **Phase 3** | 管理端能力收拢与配置化 | `TODO` | - | - | - |
| **Phase 4** | 人机协同、坐席工作台与全新买家端 | `TODO` | - | - | - |
| **Phase 5** | 工单闭环、运营监控与知识飞轮 | `TODO` | - | - | - |

状态约定：`TODO` / `IN_PROGRESS` / `DONE`

---

## 二、已冻结的核心契约登记表（Contract Registry）

> 跨会话最容易漂移的是：**SQL 迁移编号、枚举值、API 路径、WebSocket 事件名、富媒体卡片 JSON Schema、Redis Key 前缀**。每个阶段一旦定型，必须登记于此，后续阶段严格遵守。

### 2.1 数据库迁移编号
- 改造前基线最新脚本：`server/db_migration/019_character_memory_ssot.sql`
- 下一可用迁移脚本编号：**`024`**
- 已新增迁移脚本清单：
  - `server/db_migration/020_user_role_rbac.sql`：为 `adi_user` 新增 `role varchar(32) NOT NULL DEFAULT 'USER'`，将历史 `is_admin = true` 迁移为 `ADMIN`，增加 `chk_adi_user_role` CHECK 约束与 `idx_adi_user_role` 索引（已同步全量基线 `all_ddl.sql` 与 `all_dml.sql`）
  - `server/db_migration/021_ecommerce_sim_tables.sql`：新增轻量电商模拟域 6 张表（`ec_product`、`ec_product_sku`、`ec_order`、`ec_order_item`、`ec_logistics`、`ec_after_sale`），统一携带 `id`/`uuid`(UUIDv7 32位)/`create_time`/`update_time` 触发器/`is_deleted`、状态 CHECK 约束与业务唯一索引（已同步 `all_ddl.sql`）
  - `server/db_migration/022_cs_core_tables.sql`：新增客服核心域 7 张表（`cs_bot`、`cs_customer`、`cs_session`、`cs_message`、`cs_agent_profile`、`cs_quick_reply`、`cs_session_transfer_log`），遵循同一建表规范与枚举 CHECK 约束（已同步 `all_ddl.sql`）
  - `server/db_migration/023_cs_demo_seed.sql`：可重复执行（幂等）的演示 Seed SQL（3 个 RBAC 演示员工账号 + 2 个坐席档案、1 个电商政策 FAQ 知识库含 10 组 QA 问答对、1 个默认客服机器人、6 条全局快捷短语、4 个演示买家、16 个多品类商品 + 32 个 SKU、13 笔全状态订单 + 10 条正常/异常物流轨迹 + 5 笔全状态售后单、1 条演示历史会话）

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
  - 已打标分组：系统级（`ADMIN`：`AdminUserController`、`SystemConfigController`、`AdminModelController`、`ModelPlatformController`、`AdminFileController`、`AdminWfComponentController`）；运营级（`ADMIN`/`OPERATOR`：`AdminKbController`、`AdminDocumentController`、`AdminWorkflowController`、`AdminMcpController`、`AdminCharacterController`、`AdminCharacterPresetController`、`TokenMonitorController`、`StatisticController`）。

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
    - `GET /cs/api/sessions/{sessionUuid}/messages`、`POST /cs/api/sessions/{sessionUuid}/messages`、`POST /cs/api/sessions/{sessionUuid}/messages/{messageUuid}/feedback`
    - `GET /cs/api/ec/products`、`GET /cs/api/ec/products/{productUuid}`、`GET /cs/api/ec/orders`、`GET /cs/api/ec/orders/{orderNo}`、`GET /cs/api/ec/orders/{orderNo}/logistics`、`GET /cs/api/ec/after-sales`（订单/物流/售后强制取 `CsVisitorContext.requireBoundBuyerId()`）
- B 端管理与运营接口：`/admin/**`、`/admin/cs/**`、`/admin/ec/**`（`adi-admin`）
  - **Phase 1 已落地 B 端模拟电商端点**（全部标注 `@RequireRoles({ADMIN, OPERATOR})`）：
    - 商品：`POST /admin/ec/products/search`、`GET /admin/ec/products/{uuid}`、`POST /admin/ec/products/save`、`POST /admin/ec/products/{uuid}/inventory`、`POST /admin/ec/products/del/{uuid}`
    - 订单与物流：`POST /admin/ec/orders/search`、`GET /admin/ec/orders/{uuid}`、`POST /admin/ec/orders/{uuid}/status`、`GET /admin/ec/orders/{uuid}/logistics`、`POST /admin/ec/orders/{uuid}/logistics/advance`
    - 售后：`POST /admin/ec/after-sales/search`、`GET /admin/ec/after-sales/{uuid}`、`POST /admin/ec/after-sales/{uuid}/audit`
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
  - `SYSTEM_EVENT`（排队、坐席接入、工单进展等系统事件）

### 2.5 Redis Key 命名规范（按阶段补充）
- 短期会话记忆：`cs:memory:{sessionUuid}`（已落地：`RedisKeyConstant.CS_MEMORY` + `RedisChatMemoryStore`，默认 TTL 24h，可由 `adi.memory.short-term-ttl-hours` 覆盖；Phase 1 已在 `adi-cs` 落地 `CsChatMemoryReplayProvider` 实现 `cs_message` 最近 30 条未命中回放并回填 Redis）
- 访客会话鉴权：`cs:visitor:token:{visitorToken}`（已落地：`RedisKeyConstant.CS_VISITOR_TOKEN` + `CsVisitorAuthService`，TTL 7d，缓存未命中自动回查 `cs_customer` 并回填，切换绑定 `external_buyer_id` 时同步刷新缓存）
- 写操作确认令牌：`cs:action:confirm:{actionToken}`
- 坐席在线状态与排队队列：`cs:agent:status:{userId}`、`cs:queue:{skillGroup}`
- WebSocket 跨实例广播：`cs:ws:broadcast`

### 2.6 WebSocket 事件协议（Phase 4 定型后补全字段结构）
- 下行：`AI_STREAM_CHUNK`、`AI_STREAM_DONE`、`MSG_NEW`、`QUEUE_POSITION`、`SESSION_ASSIGNED`、`SESSION_CLOSED`、`COPILOT_SUGGESTION`
- 上行：`SEND_MSG`、`CONFIRM_ACTION`、`REQUEST_HANDOFF`、`AGENT_STATUS_CHANGE`、`TYPING`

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
- **状态**：`TODO`
- **关键改动摘要**：待填写
- **冻结的富媒体卡片 `payload` Schema 与工具列表**：待填写
- **校验结果**：待填写
- **遗留事项 / 下一阶段注意事项**：待填写

### Phase 3 交接日志
- **状态**：`TODO`
- **关键改动摘要**：待填写
- **`admin-web` 依赖与构建变更说明**：待填写
- **校验结果**：待填写
- **遗留事项 / 下一阶段注意事项**：待填写

### Phase 4 交接日志
- **状态**：`TODO`
- **关键改动摘要**：待填写
- **冻结的 WebSocket 帧协议与 `embed.js` 集成参数**：待填写
- **校验结果**：待填写
- **遗留事项 / 下一阶段注意事项**：待填写

### Phase 5 交接日志
- **状态**：`TODO`
- **关键改动摘要**：待填写
- **存量表清理脚本说明与执行状态**：待填写
- **全链路验收结果**：待填写
