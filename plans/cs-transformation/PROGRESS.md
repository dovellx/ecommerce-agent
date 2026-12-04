# 电商智能客服改造进度与跨会话交接台账

> **使用规则**：每个阶段（Phase）新开会话时，**先阅读本文件与 `plans/cs-transformation/PLAN.md`**；每个阶段结束提交前，**必须更新本文件的状态表、契约登记表与阶段交接日志**，确保下一会话零偏差无缝衔接。

---

## 一、阶段状态总览

| Phase | 阶段名称 | 状态 | 对应分支 / Commit | 完成日期 | 校验状态（mvn / user-web / admin-web） |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Phase 0** | 工程减法与底座重构 | `DONE` | `main` | 2026-12-04 | mvn PASS (247/247) / user-web PASS / admin-web PASS |
| **Phase 1** | 电商模拟域与客服数据地基 | `TODO` | - | - | - |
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
- 下一可用迁移脚本编号：**`021`**
- 已新增迁移脚本清单：
  - `server/db_migration/020_user_role_rbac.sql`：为 `adi_user` 新增 `role varchar(32) NOT NULL DEFAULT 'USER'`，将历史 `is_admin = true` 迁移为 `ADMIN`，增加 `chk_adi_user_role` CHECK 约束与 `idx_adi_user_role` 索引（已同步全量基线 `all_ddl.sql` 与 `all_dml.sql`）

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
- B 端管理与运营接口：`/admin/**`、`/admin/cs/**`、`/admin/ec/**`（`adi-admin`）
- WebSocket 端点：`/ws/customer`（访客/买家）、`/ws/agent`（人工坐席）
- 所有外部 URL / 路径参数 / WebSocket 标识：**仅使用 `uuid`（32位无连字符 UUIDv7），严禁使用 `id`**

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
- 短期会话记忆：`cs:memory:{sessionUuid}`（已落地：`RedisKeyConstant.CS_MEMORY` + `RedisChatMemoryStore`，默认 TTL 24h，可由 `adi.memory.short-term-ttl-hours` 覆盖；未命中时触发 `ChatMemoryReplayProvider` SPI 回放并回填 Redis）
- 访客会话鉴权：`cs:visitor:token:{visitorToken}`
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
- **状态**：`TODO`
- **关键改动摘要**：待填写
- **新增/修改的迁移脚本与接口**：待填写
- **演示测试买家与 Seed 数据说明**：待填写
- **校验结果**：待填写
- **遗留事项 / 下一阶段注意事项**：待填写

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
