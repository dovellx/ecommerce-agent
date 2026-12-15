[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)

# 电商智能客服系统（E-Commerce Intelligent Customer Service）

> 基于 **LangChain4j-AIDeepIn**（Java 21 + Spring Boot 4.1 + LangChain4j 1.22 + LangGraph4j 1.9 + PostgreSQL/pgvector/pg_trgm/Apache AGE + Redis + Vue 3）演进重构。  
> 一套**自包含、可演示、可平滑对接真实 ERP/OMS** 的端到端电商智能客服平台，完整覆盖「**售前导购 → 售中查单/物流 → 售后退换/看图定损 → AI 兜底转人工坐席 → 工单闭环与 SLA 预警 → 运营监控大盘与知识飞轮**」。

---

## 核心能力全景

| 能力模块 | 核心特性 |
| :--- | :--- |
| **4 层混合 AI 客服引擎** | **L1 前置护栏**（敏感词拦截、情绪/投诉强转人工、订单/售后号抽取）→ **L2 高置信 FAQ 快筛**（向量 + `pg_trgm` ≥ 0.88 直出）→ **L3 轻量意图路由**（售前商品卡 / 售中订单物流卡 / 售后 LangGraph4j SOP + Vision 破损图识别 / 政策 Hybrid RAG + Reranker）→ **L4 后置安全与置信度校验**。 |
| **安全电商工具与模拟业务域** | 内置 `ec_*` 模拟电商数据域（16 商品/32 SKU、13 全状态订单、正常与滞留异常物流、全状态售后单）并抽象 `EcommerceQueryPort` / `EcommerceActionPort`；**严格防越权**（禁止 LLM 传 `buyerId`，强制服务端会话注入）；写操作全部走**幂等二次确认卡（`CARD_ACTION_CONFIRM`）**。 |
| **人机协同与人工坐席工作台** | Spring WebSocket + Redis Pub/Sub 双工通信（`/ws/customer`、`/ws/agent`）；Redis SortedSet 技能组排队与 VIP 加权插队；三栏坐席工作台内置 **AI Copilot**（接管自动摘要、实时 1~3 条推荐回复与知识出处、`/` 快捷短语、转接/释放回 AI），坐席回复实时同步 `RedisChatMemoryStore` 保证上下文连续。 |
| **买家独立客服页 & 可嵌入浮窗** | `user-web` 提供 `/cs` 独立体验页（含折叠式「模拟商城抽屉」：切换测试买家、挑品咨询、查物流、追踪我的工单与售后单）、全套富媒体卡片与 1~5 星 CSAT 评价；提供 `/widget` 极简路由与 `embed.js`，一行 `<script>` 即可嵌入任意电商站点并通过 `postMessage` 注入买家/商品/订单上下文。 |
| **工单闭环与 SLA 巡检** | 支持 `OPEN → ASSIGNED → IN_PROGRESS → PENDING_CUSTOMER → RESOLVED → CLOSED` 全生命周期；打通**买家离线/排队留言、AI 复杂售后自动升级、坐席工作台一键转单（带入会话附件）**三大建单入口；复用 `Jobs.java` 分布式锁定时巡检 SLA 超时/临期预警；工单进展实时回推买家消息卡片。 |
| **运营监控大盘与知识飞轮** | 管理端提供基于 **ECharts** 的运营大盘（会话总量、AI 独立解决率、转人工率、FRT、AHT、CSAT 分布、工单 SLA 达标率、单会话 Token 成本）；会话质检页支持按差评/点踩/低置信/未命中筛选历史会话、聚类高频未命中问题 Top N，并**一键沉淀为知识库 FAQ 问答对自动触发向量索引**。 |
| **RBAC 与运营配置收拢** | 支持 `ADMIN` / `OPERATOR` / `AGENT` / `USER` 细粒度角色权限；知识库深度管理（文档/分段/QA 批量导入/Cytoscape 知识图谱）、LangGraph4j 工作流可视化画布、机器人策略与外部 MCP 管理全部收拢至 `admin-web`。 |

---

## 仓库结构

| 目录 | 说明 |
| :--- | :--- |
| `server/adi-common/` | 基础底座：多模型平台（Chat / Vision / ASR / TTS）、Hybrid RAG（pgvector + pg_trgm + RRF + HttpContentReranker）、LangGraph4j 工作流、Redis 短期记忆、买家画像/口径长期记忆、观测与 RBAC |
| `server/adi-ecommerce/` | 模拟电商业务域（`ec_*`）与 `EcommerceQueryPort` / `EcommerceActionPort` 适配接口 |
| `server/adi-cs/` | 智能客服核心域（`cs_*`）：4 层 AI 编排引擎、安全工具与确认卡、WebSocket + Redis Pub/Sub、排队路由、坐席 Copilot、工单与 SLA、运营大盘与质检知识飞轮 |
| `server/adi-chat/` | C 端访客/买家客服网关（`/cs/api/**`、`/ws/customer`），独立访客鉴权空间 |
| `server/adi-admin/` | B 端运营管理与人工坐席工作台网关（`/admin/**`、`/ws/agent`） |
| `server/adi-bootstrap/` | Spring Boot 4 启动装配模块 |
| `user-web/` | Vue 3 + Naive UI 买家客服端（`/cs`、`/widget`、`public/embed.js`、`public/embed-demo.html`） |
| `admin-web/` | Vue 3 + Naive UI 客服运营中心与人工坐席工作台（大盘、工作台、工单、质检飞轮、机器人、知识库、工作流画布、模拟电商） |
| `docker/` | Docker Compose 与支持 WebSocket Upgrade 的 Nginx 反向代理配置 |
| `plans/cs-transformation/` | 完整改造架构方案（`PLAN.md`）与分阶段契约台账（`PROGRESS.md`） |

---

## 快速启动指南

### 1. 环境准备

- **JDK 21+** & **Maven 3.9+**
- **Node.js 20+** & **pnpm 9+**
- **PostgreSQL 16+**（需启用 `pgvector`、`pg_trgm` 扩展；如需知识图谱同步启用 Apache AGE）
- **Redis 6.2+**

### 2. 数据库初始化与演示数据导入

全新环境依次执行基线建表、基础数据及电商智能客服迁移脚本（`020`~`026` 均支持幂等重复执行）：

```bash
# 1. 基线 DDL/DML（全新空库）
psql -h localhost -U postgres -d aideepin -f server/db_migration/all_ddl.sql
psql -h localhost -U postgres -d aideepin -f server/db_migration/all_dml.sql

# 2. 电商智能客服增量迁移与演示 Seed 数据（已有库直接从 020 起执行）
psql -h localhost -U postgres -d aideepin -f server/db_migration/020_user_role_rbac.sql
psql -h localhost -U postgres -d aideepin -f server/db_migration/021_ecommerce_sim_tables.sql
psql -h localhost -U postgres -d aideepin -f server/db_migration/022_cs_core_tables.sql
psql -h localhost -U postgres -d aideepin -f server/db_migration/023_cs_demo_seed.sql
psql -h localhost -U postgres -d aideepin -f server/db_migration/024_cs_ai_engine_schema.sql
psql -h localhost -U postgres -d aideepin -f server/db_migration/025_cs_ticket_tables.sql
psql -h localhost -U postgres -d aideepin -f server/db_migration/026_cs_memory_extract_job.sql
```

> **存量历史表清理（按需）**：若由旧版 LangChain4j-AIDeepIn 升级并确认不再保留历史文生图数据，请先按脚本头部说明完成 `pg_dump` 备份，再按需手动执行 `server/db_migration/999_cleanup_legacy_draw_tables.sql`。

### 3. 本地开发启动

```bash
# 启动后端（默认端口 9999）
cd server && mvn -pl adi-bootstrap -am spring-boot:run

# 启动管理端 & 坐席工作台（admin-web）
cd admin-web && pnpm install && pnpm dev

# 启动买家客服端 & 浮窗演示（user-web）
cd user-web && pnpm install && pnpm dev
```

### 4. Docker Compose 一键部署（含 Nginx WebSocket Upgrade）

```bash
cd docker
cp .env .env.local # 按需填写 PostgreSQL / Redis / 模型与 Rerank 配置
docker compose up -d --build
```

部署完成后访问入口：
- 买家客服体验页：`http://localhost/#/cs`
- 外部商城浮窗嵌入演示：`http://localhost/embed-demo.html`
- 管理运营中心 & 坐席工作台：`http://localhost/admin/`

---

## 预置演示账号与测试买家

### B 端员工账号（默认密码：`123456`）

| 角色 | 登录邮箱 | 典型权限与落地页 |
| :--- | :--- | :--- |
| `ADMIN` | `catkeeper@aideepin.com` | 全量系统与客服运营权限、人工坐席工作台、工单中心、质检飞轮 |
| `OPERATOR` | `operator@aideepin.com` | 运营大盘、机器人策略、知识库/FAQ、工作流画布、工单中心、质检飞轮、模拟电商 |
| `AGENT` | `agent01@aideepin.com` | 登录后直达人工坐席工作台（林小满：`GENERAL/PRE_SALE/AFTER_SALE`）+ 工单中心 |
| `AGENT` | `agent02@aideepin.com` | 登录后直达人工坐席工作台（VIP 专席陈悦：`AFTER_SALE/VIP`）+ 工单中心 |

### C 端模拟测试买家（买家端左侧抽屉一键切换）

| 买家 ID | 昵称 / 等级 | 覆盖的典型测试场景 |
| :--- | :--- | :--- |
| `BUYER_1001` | 林晓萌 (`NORMAL`) | 待付款取消/改址（`ORD202612040001`）、在途查物流（`ORD202612030002`）、7 天内自助退货（`ORD202612010003`）、生鲜不支持 7 天无理由（`ORD202612020004`） |
| `BUYER_1002` | 陈志远 (`SILVER`) | 已付款未发货改址（`ORD202612040005`）、超 7 天签收退货争议（`ORD202611180006`）、售后待审核（`ORD202611290007`） |
| `BUYER_1003` | 苏晚晴 (`GOLD`) | 圆通滞留超 48h 异常物流与 P1 催件工单（`ORD202611280008`）、换货在途（`ORD202611250009`） |
| `BUYER_1004` | 顾明哲 (`VIP`) | 黑卡 VIP 大额（¥1299 > ¥500）破损理赔升级转人工/自动建单（`ORD202612020011`）、VIP 排队优先插队 |

---

## 外部电商页面一键嵌入浮窗（`embed.js`）

在任意商城商品详情页或订单页引入以下代码即可挂载右下角智能客服浮窗，并透传买家、商品与订单上下文：

```html
<script
  src="http://localhost/embed.js"
  data-cs-url="http://localhost/#/widget"
  data-buyer-id="BUYER_1001"
  data-nickname="林晓萌"
  data-product-uuid="019b8500050070008000000000000001"
  data-order-no="ORD202612030002"
  data-title="小智电商客服"
  data-theme-color="#2563eb"
></script>
```

宿主页面也可通过 `window.AgyCsWidget.setContext({ buyerId, productUuid, orderNo })` 与 `window.AgyCsWidget.sendPrompt('帮我查物流')` 动态联动。

---

## 工程校验命令

```bash
# 后端全模块编译与单元测试/集成测试
cd server && mvn -B -ntp test

# 买家端类型检查与代码规范
cd user-web && pnpm run type-check && pnpm lint

# 管理端代码规范与类型检查
cd admin-web && pnpm lint && pnpm run type-check
```
