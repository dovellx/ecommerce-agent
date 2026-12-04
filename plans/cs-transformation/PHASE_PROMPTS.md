# 分阶段新会话启动提示词模板（Phase 0 ~ Phase 5）

> **跨会话最佳实践**：
> 1. 每完成一个 Phase，请确认当前会话已更新 `plans/cs-transformation/PROGRESS.md` 并完成 `git commit`（推荐一个 Phase 一个独立分支或清晰里程碑提交）。
> 2. 启动下一个新会话时，直接复制对应阶段的提示词发送即可。
> 3. 如果单阶段内代码量较大、需要多轮深度自检，可在发完提示词后配合使用 `/goal` 或 `/compact`。

---

## 通用交接纪律（已内嵌在下方各阶段提示词中）

- **开场必读**：`plans/cs-transformation/PLAN.md`、`plans/cs-transformation/PROGRESS.md`、`docs/cn/dev/database.md`、`git status` 与近期 `git log`。
- **边界严守**：只做当前 Phase 的目标，不擅自提前越界开发下一 Phase。
- **收尾必做**：运行对应 CI 校验命令（`mvn test` / `pnpm type-check` / `pnpm lint`）→ 更新 `PROGRESS.md`（状态表、新冻结的契约/表/接口/Schema、交接日志与下一阶段注意事项）→ 给出本阶段变更总结与建议的 Git Commit Message。

---

## Phase 0 启动提示词（工程减法与底座重构）

```text
我们正在将当前仓库（原 LangChain4j-AIDeepIn）按阶段改造为电商智能客服系统。
请你先阅读以下文档并检查仓库当前状态（git status & git log -n 5）：
1. plans/cs-transformation/PLAN.md
2. plans/cs-transformation/PROGRESS.md
3. docs/cn/dev/database.md

本会话聚焦执行 **Phase 0：工程减法与底座重构**，请严格控制在 Phase 0 范围内：
1. 应用层裁剪文生图/图库/画廊相关业务代码（Draw* Controller/Service/Entity/Mapper、ExtDrawController、OpenAiImage/ImageGenerator 工作流节点，以及 user-web 的 draw/gallery 路由与页面）；注意：
   - 存量数据库表（如 adi_draw*）暂保留不删除，待全部改造完在 Phase 5 统一清理；
   - 保留多模态图片识别与 ASR/TTS 语音能力，不得破坏。
2. 升级权限体系：新增 SQL 迁移脚本（020_*）为 adi_user 增加 role 字段（ADMIN/OPERATOR/AGENT/USER，历史 is_admin=true 迁移为 ADMIN），升级 AdminAuthInterceptor / 注解支持基于角色的细粒度权限校验。
3. 短期记忆改造：实现基于 Redis 的 RedisChatMemoryStore（预留从 DB 回放的扩展口），全面替换 MapDBChatMemoryStore，移除 MapDB 依赖与初始化代码。
4. Maven 多模块骨架搭建：在 server/ 下新增 adi-ecommerce 与 adi-cs 两个子模块并完成依赖编排与装配。

要求：
- 先给出本阶段的详细执行清单，确认无遗漏后分步实施。
- 完成后执行后端 `cd server && mvn -B -ntp test` 及受影响前端的 `type-check` / `lint`，确保全绿。
- 最后务必更新 `plans/cs-transformation/PROGRESS.md`（记录新增迁移脚本编号、RBAC 注解用法、Phase 0 交接日志与注意事项），并给出建议的 git commit 说明。
```

---

## Phase 1 启动提示词（电商模拟域与客服数据地基）

```text
继续推进电商智能客服系统改造。请先阅读：
1. plans/cs-transformation/PLAN.md
2. plans/cs-transformation/PROGRESS.md（重点关注 Phase 0 交接日志与契约登记表）
3. docs/cn/dev/database.md（严格遵循 id/uuid v7/update_time 触发器/is_deleted 及对外仅暴露 uuid 规范）
并查看近期 git log 确认 Phase 0 落地结果。

本会话聚焦执行 **Phase 1：电商模拟域与客服数据地基**（暂不开发复杂 AI 编排与 WebSocket）：
1. 数据库设计与迁移脚本（紧接 PROGRESS.md 中最新编号递增）：
   - 轻量电商模拟域表：ec_product、ec_product_sku、ec_order、ec_order_item、ec_logistics、ec_after_sale；
   - 客服核心表：cs_bot、cs_customer、cs_session、cs_message、cs_agent_profile、cs_quick_reply、cs_session_transfer_log；
   - 提供可重复执行的演示 Seed SQL（3~4 个测试买家含普通/VIP、15+ 多品类商品含支持/不支持7天无理由、覆盖全状态的订单与正常/异常物流轨迹、默认客服机器人配置与基础电商政策 FAQ 样例）。
2. 在 `adi-ecommerce` 模块实现 `ec_*` 实体/Mapper/Service，并定义面向 AI 层的统一抽象接口 `EcommerceQueryPort` 与 `EcommerceActionPort`（默认对接本地表，预留未来切换真实 ERP/OMS）。
3. 在 `adi-cs` 与 `adi-chat` 实现：
   - 访客/买家免注册鉴权（`/cs/api/auth/visitor` 签发 visitor_token + 演示环境切换测试买家绑定 `external_buyer_id`）；
   - 会话创建/历史查询/消息持久化的基础 `/cs/api/**` 接口（注意 TokenFilter 放行与隔离）。
4. 在 `adi-admin` 与 `admin-web` 增加「模拟电商数据后台」（商品/库存查看编辑、订单状态快捷切换、物流轨迹查看/模拟推进、售后单查看与审核），便于后续联调与演示。

要求：
- 严格遵守对外 API 只暴露 uuid、不暴露数据库自增 id。
- 完成后运行 `cd server && mvn -B -ntp test` 与 `cd admin-web && pnpm lint && pnpm run type-check`，并验证 Seed 数据与核心接口可用。
- 最后更新 `plans/cs-transformation/PROGRESS.md`（更新迁移脚本清单、测试买家账号/订单号速查、新增接口与 Phase 1 交接日志）。
```

---

## Phase 2 启动提示词（AI 电商客服核心引擎）

```text
继续推进电商智能客服系统改造。请先阅读：
1. plans/cs-transformation/PLAN.md
2. plans/cs-transformation/PROGRESS.md（重点关注 Phase 0~1 交接日志、契约登记表与演示数据）
并检查 `adi-ecommerce`、`adi-cs` 与 `adi-common/rag`、`workflow` 的现状代码。

本会话聚焦执行 **Phase 2：AI 电商客服核心引擎**（聚焦 AI 对话链路与单元测试/接口验证，暂不做 WebSocket 与前端全面重构）：
1. RAG 专项增强（`adi-common/rag`）：
   - 实现 `HttpContentReranker`（替换 `NoOpContentReranker`，支持硅基流动/灵积等 Rerank API，未配置时安全降级）；
   - 基于 PostgreSQL `pg_trgm` 补充关键词检索，与 pgvector 向量检索做 RRF 混合融合（Hybrid Search）；
   - 为知识库增加业务分类标签（PRODUCT/POLICY/PROMOTION/FAQ）并支持按意图过滤检索。
2. 实现 4 层电商客服混合编排引擎（`adi-cs`）：
   - L1 前置护栏与信号探测（敏感词、愤怒/投诉情绪识别、显式转人工识别、订单号抽取）；
   - L2 高置信 FAQ 快筛（复用 DocumentSegmentQuestion，高阈值命中直出）；
   - L3 意图路由（优先使用 cs_bot.fast_model_id 分流：售前导购 / 售中查单物流 / 售后维权 / 规则政策问答）；
   - L4 置信度与安全后置校验（低分、连续点踩或高风险规则时返回引导转人工信号）。
3. 电商业务工具接入与安全红线：
   - 基于 `EcommerceQueryPort` / `EcommerceActionPort` 封装系统级工具（脱离原 `adi_user_mcp` 个人绑定）；
   - **安全强制**：所有工具禁止由 LLM 传 buyerId/customerId，必须从服务端 `CsSessionContext` 强制注入并做订单归属校验；
   - **写操作二次确认**：退换货、取消订单、改地址仅生成带幂等 `action_token`（存 Redis）的待确认草稿并返回 `CARD_ACTION_CONFIRM` 卡片；新增确定性确认执行接口 `/cs/api/actions/confirm`；大额退款（如 >500 元）或超 7 天争议单自动标记需转人工/建工单；
   - 售前/售中/售后分别输出结构化富媒体消息卡片（`CARD_PRODUCT`、`CARD_ORDER`、`CARD_LOGISTICS`、`CARD_ACTION_CONFIRM`）；
   - 售后破损/发错货场景支持复用现有 Vision 多模态能力解析买家图片；配置并打通售后 SOP 工作流（LangGraph4j）。
4. 长期记忆重构：将三通道长期记忆解耦出 `characterId`，改造为「买家画像记忆（按 customerId）」+「客服口径指令（按 botId）」。

要求：
- 编写覆盖安全越权防护、确认卡幂等执行、Hybrid RRF、4 大电商场景编排的单元测试/集成测试。
- 运行 `cd server && mvn -B -ntp test` 全部通过。
- 最后更新 `plans/cs-transformation/PROGRESS.md`，**务必完整登记冻结的富媒体卡片 `payload` JSON Schema 与工具清单**，供 Phase 4 前端精确对接。
```

---

## Phase 3 启动提示词（管理端能力收拢与配置化）

```text
继续推进电商智能客服系统改造。请先阅读：
1. plans/cs-transformation/PLAN.md
2. plans/cs-transformation/PROGRESS.md（重点关注 Phase 0~2 交接日志与已冻结契约）
并检查 `admin-web` 与 `user-web` 的 package.json 及知识库/工作流/MCP 页面现状。

本会话聚焦执行 **Phase 3：管理端能力收拢与配置化**（聚焦 `admin-web` 与对应 `adi-admin` 接口，暂不做坐席工作台与 `user-web` 买家端重做）：
1. 依赖与构建兼容排查：对齐 `admin-web` 所需前端依赖（`@vue-flow/core`、`@vue-flow/background`、`cytoscape`、`markdown-it` 等），确保 Vite 开发与打包、type-check、lint 正常。
2. 能力迁入 `admin-web`（同时补齐 `adi-admin` 侧需要的管理接口，并挂接 RBAC `ADMIN`/`OPERATOR` 权限）：
   - 知识库深度管理：文档上传、分段浏览/编辑、**QA 问答对批量导入（Excel/CSV）与 AI 自动生成**、知识图谱可视化、知识库业务分类标签配置；
   - 工作流可视化画布：迁入节点拖拽编排、节点参数面板与试运行日志查看，可用于可视化维护售后 SOP 工作流；
   - 工具与 MCP 统一管理：同时展示系统内置电商业务工具状态与外部 MCP 服务配置。
3. 新增「客服机器人与策略配置中心」（`admin-web` + `adi-admin`）：
   - 管理 `cs_bot`：名称/头像、欢迎语、猜你想问快捷问题、系统提示词、主力模型与轻量模型选择、绑定知识库/工具/售后工作流、转人工策略阈值（低分阈值/连踩次数/情绪开关/大额门槛）、敏感词护栏配置；
   - 管理全局客服口径指令（Instruction Memory）。
4. 清理 `user-web` 中已迁入 `admin-web` 的 `knowledge-base-manage`、`knowledge-base`、`workflow`、`mcp` 等创作者页面与路由。

要求：
- 运行 `cd server && mvn -B -ntp test`、`cd admin-web && pnpm lint && pnpm run type-check`、`cd user-web && pnpm run type-check && pnpm lint` 全部通过。
- 端到端验证：完全在 `admin-web` 中能完成“建知识库/导 FAQ → 编排工作流 → 绑定到客服机器人”。
- 最后更新 `plans/cs-transformation/PROGRESS.md`（记录 `admin-web` 依赖变化、菜单路由结构与 Phase 3 交接日志）。
```

---

## Phase 4 启动提示词（人机协同、坐席工作台与全新买家端）

```text
继续推进电商智能客服系统改造。请先阅读：
1. plans/cs-transformation/PLAN.md
2. plans/cs-transformation/PROGRESS.md（重点关注 Phase 2 冻结的富媒体卡片 Schema、Redis Key 与 Phase 0~3 交接日志）
并检查 `adi-cs`、`adi-chat`、`adi-admin`、`user-web`、`admin-web` 现状。

本会话聚焦执行 **Phase 4：人机协同、坐席工作台与全新买家端**：
1. 后端实时通信与人机协同引擎（`adi-cs`）：
   - 引入 `spring-boot-starter-websocket`，建立 `/ws/customer` 与 `/ws/agent` 鉴权握手与心跳管理；
   - 基于 Redis Pub/Sub 实现跨实例消息转发与统一事件帧协议（含 AI 流式帧、实时消息、排队位置、坐席接入、会话结束、Copilot 推送）；
   - 实现转人工排队引擎（Redis SortedSet，VIP 加权 + 技能组分类）与坐席自动路由（在线 + 未满载 + 最少负载 + 熟客优先）+ 手动抢单/坐席间转接/释放回 AI；
   - 实现人工坐席消息同步写入 `RedisChatMemoryStore`，确保退回 AI 后上下文连续；
   - 实现坐席 AI Copilot：接管瞬间用 `fast_model` 自动生成会话摘要；买家发消息时异步推送 1~3 条候选回复与引用知识；提供快捷短语 CRUD 接口。
2. 人工坐席工作台（`admin-web`，按 RBAC `AGENT`/`ADMIN` 可见）：
   - 经典三栏布局：左栏（坐席状态切换 在线/忙碌/小休/离线 + 接待中会话 + 排队池抢单）、中栏（WebSocket 实时图文与卡片消息流 + 快捷短语 + 转接/结束/一键建工单入口）、右栏（买家画像/长期记忆 + 买家订单列表 + AI 会话摘要与实时候选回复一键采纳）。
3. 彻底重塑 `user-web` 为轻量化电商买家客服端 + 可嵌入浮窗：
   - 清理剩余非客服平台组件（PromptStore、ApiKeyModal、LLMSelector 等）；
   - 构建 `/cs` 独立体验页：左侧折叠式「模拟商城体验抽屉」（一键切换测试买家、浏览商品点“咨询该商品”、查看本人订单/物流与工单入口）+ 主区电商客服聊天窗（欢迎语、猜你想问、文本/图片上传、按需保留轻量化语音输入、全套富媒体卡片渲染含确认操作卡交互、转人工排队提示、点赞/点踩、结束后弹出 1~5 星 CSAT 评价卡）；
   - 构建 `/widget` 极简路由与 `user-web/public/embed.js` 浮窗嵌入脚本（支持 `postMessage` 注入外部 `buyerId`/`productUuid`/`orderNo`）。

要求：
- 运行 `cd server && mvn -B -ntp test`、`cd user-web && pnpm run type-check && pnpm lint`、`cd admin-web && pnpm lint && pnpm run type-check` 全通过。
- 最后更新 `plans/cs-transformation/PROGRESS.md`，**务必登记最终冻结的 WebSocket 事件帧字段与 `embed.js` 接入参数**，以及 Phase 4 交接日志。
```

---

## Phase 5 启动提示词（工单闭环、运营监控与知识飞轮）

```text
继续推进电商智能客服系统改造的收官阶段。请先阅读：
1. plans/cs-transformation/PLAN.md
2. plans/cs-transformation/PROGRESS.md（重点关注 Phase 0~4 全部交接日志与契约登记表）

本会话聚焦执行 **Phase 5：工单闭环、运营监控与知识飞轮**：
1. 工单闭环系统（`adi-cs` + `adi-admin` + `admin-web` + `user-web`）：
   - 新增 `cs_ticket` / `cs_ticket_log` 迁移脚本与服务（流转：OPEN -> ASSIGNED -> IN_PROGRESS -> PENDING_CUSTOMER -> RESOLVED -> CLOSED）；
   - 打通 3 个建单入口：买家离线/排队超时留言建单、AI 复杂售后自动引导建单、坐席工作台一键转工单（带入会话与附件）；
   - 复用 `Jobs.java` 实现 SLA 超时巡检与预警；工单状态变更实时回推买家消息卡片；
   - `admin-web` 上线工单管理中心，`user-web` 模拟商城抽屉展示“我的工单”及处理进展。
2. 客服运营大盘与质检复盘（`adi-admin` + `admin-web`）：
   - 结合 `cs_session`、`cs_message`、`cs_ticket` 与 `LLMCallRecord`，提供大盘统计接口与 ECharts 可视化看板（会话总量、AI 独立解决率、转人工率、FRT、AHT、CSAT 分布、单会话 Token 成本）；
   - 上线会话质检与知识飞轮页：按差评/低置信度/未命中筛选历史会话，聚合高频未命中问题 Top N，支持运营/坐席**一键沉淀为指定知识库的 FAQ 问答对并触发向量索引**。
3. 部署配置、文档与收尾清理：
   - 更新 `docker/nginx/nginx.conf`（增加 `/ws/` WebSocket Upgrade 与超时配置）及 `docker/docker-compose.yml`；
   - 补充端到端核心链路集成测试；
   - 编写独立的存量冗余表清理脚本（如 `server/db_migration/999_cleanup_legacy_draw_tables.sql`，附带执行前备份说明，确认无引用后再按需执行）；
   - 更新项目根目录 `README.zh-CN.md` 反映全新的电商智能客服定位与快速启动指南。

要求：
- 完整跑通 `cd server && mvn -B -ntp test`、`cd user-web && pnpm run type-check && pnpm lint`、`cd admin-web && pnpm lint && pnpm run type-check`。
- 逐项核对 `PLAN.md` 全部验收标准，更新 `plans/cs-transformation/PROGRESS.md` 将全链路标记为完成，并输出最终项目验收报告。
```
