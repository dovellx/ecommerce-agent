# 买家画像异步提取接入 Kafka

> **范围**：只把客服一轮回复结束后的买家长期记忆提取，从进程内 `@Async` 换成 Kafka。  
> **不改**：买家当轮编排、Redis 短期记忆、过期会话查表回放、口径指令的管理端写入、角色对话的 `asyncAdd`、FAQ 快筛。  
> **默认**：开关落地后仍走 `@Async`。Kafka 路径验收通过后再改默认值。

买家当轮的回复已经在请求线程里算完。`CsHybridOrchestrator` 更新会话、把回复写入 Redis 短期记忆之后，才调用 `CsLongTermMemoryService.extractBuyerMemoryAsync`。这一步现在丢进 Spring 的 `@Async` 线程池，和知识库问答、工作流、文档 QA、索引入队、调用记账挤在一起。Kafka 要换掉的是这次提取的投递和消费，不是当轮回复本身。

---

## 已确认的决策

1. 生产者和消费者都留在现有这一个 Spring Boot 进程里。提取要走 `LLMContext` 里的模型，以及进程内 ONNX embedding 和 pgvector。
2. 依赖只加在 `adi-cs`：`spring-boot-starter-kafka`，版本跟随 Spring Boot 4.1.2 的 BOM。`adi-common` 不引用 Kafka。
3. Topic 一个：`cs.memory.buyer-extract`。死信：`cs.memory.buyer-extract.dlt`。分区键是 `customerId`，分区数 6。
4. 消费者调用同步提取，禁止再套一层 `@Async`。
5. 买家线程不等 broker。发送使用异步 `send`，`acks=all`，开启生产者幂等。
6. 幂等先落在现有 `@Async` 路径上，Kafka 和 `@Async` 共用同一张任务表。
7. 本地 Compose 加一台 KRaft 模式的 Kafka，不引入 ZooKeeper。开发环境默认 `transport=async`，普通单元测试不启动 broker。
8. 第一版不做 transactional outbox。进程在记录还停在发送缓冲区时被杀掉，任务仍会丢。已经写入 broker 且未提交偏移的记录，消费者拉起后会继续处理。

---

## 现状调用链

FAQ 高置信命中在 `CsHybridOrchestrator` 里直接返回，不会提取。其余轮次走到：

1. `updateSessionAfterTurn`
2. `appendAiMemorySafely`，写入 `cs:memory:{sessionUuid}`
3. `csModelResolver.resolveFastModel(bot)` 有可用模型时，调用 `extractBuyerMemoryAsync(ctx, postCheck.getSanitizedReply(), fastModel)`

`extractBuyerMemoryAsync` 在 `customerId`、模型、买家原话或消毒后的回复任一缺失时直接返回。否则组装 `MemoryAddParam`：

| 字段 | 来源 |
|---|---|
| `semanticScope` / `episodicScope` | `MemoryScope.ofCustomer(customerId)` |
| `instructionScope` | `MemoryScope.ofBot(botId)`，仅随消息传递 |
| `skipInstructionExtraction` | `true` |
| `sourceMsgId` | `CsSessionContext.customerMessageId` |
| 模型 | fast model 的平台与名称 |
| `isFreeToken` | 该模型的免费标记 |
| `user` | 访客为空，不依赖 `ThreadLocal` |

`LongTermMemoryService.asyncAdd` 带 `@Async`。没有自定义 `AsyncConfigurer`，也没有 `spring.task.execution` 配置，实际用的是 Spring Boot 的 `taskExecutor`：核心 8 线程，队列不封顶。`BeanConfig.mainExecutor` 不接这条 `@Async`。

`asyncAdd` 的同步工作是：一次模型调用抽出事实和情景；有事实再做一次合并分析；情景写入 `adi_character_memory_episodic`；语义合并写入 `adi_character_memory_semantic` 并更新向量。`skipInstructionExtraction=true` 时不进入 `dispatchInstructions`，因此也不会触发口径压缩。

两个和重试有关的缺口：

- 语义表没有 `source_msg_id`。
- 情景表有 `source_msg_id`，没有唯一约束，一条买家消息可以对应多条事件。重复执行会再插情景，并再跑一次语义合并。

---

## 1. 拆开同步提取

`LongTermMemoryService.asyncAdd` 只保留“丢进 `@Async`”。提取、合并、落库收成一个同步方法，例如 `add`。`asyncAdd` 改为调用它。

Kafka 消费者、以及以后的重试，都只调用同步方法。消费者如果再调用 `asyncAdd`，限流会回到那 8 条共享线程，开关就失去隔离作用。

角色对话里现有的 `longTermMemoryService.asyncAdd(...)` 调用点不动，仍然走 `@Async`，不进客服这个 topic。

## 2. 传输开关

配置放在客服侧：

- `adi.cs.memory.extract.transport=async|kafka`
- 默认 `async`

唯一分支点是 `CsLongTermMemoryService.extractBuyerMemoryAsync`。校验和 `MemoryAddParam` 的组装保持在这一处。`transport=async` 时调用 `asyncAdd`；`transport=kafka` 时发消息。

broker 发送失败时回退到 `asyncAdd`，并打一条失败日志。回退保证功能还在；第一版不把“发送失败”做成买家当轮的错误。

## 3. 任务表

下一号迁移。当前最大编号是 `025_cs_ticket_tables.sql`，新脚本用 `026`。动手前再对一次 `server/db_migration` 的最高编号。

任务表按买家消息幂等，建议名 `cs_memory_extract_job`：

| 列 | 用途 |
|---|---|
| `source_msg_id` | 唯一键，即 `customerMessageId`。小于等于 0 的消息不入队 |
| `customer_id` / `bot_id` | 作用域 |
| `status` | `RECEIVED`、`DONE`、`FAILED` |
| `extract_json` | 第一次模型的提取结果。非空则重试不再调这次模型 |
| `actions_json` | 第二次模型的合并动作。非空则重试不再调这次模型 |
| `semantic_applied` | 语义合并是否已经提交 |
| `error_msg` | 最后一次失败原因 |
| `create_time` / `update_time` | 与现有表一致 |

处理顺序：

1. 插入任务行。唯一键冲突且状态已是 `DONE`，直接跳过。
2. `extract_json` 为空才调第一次模型，然后把结果写回。模型返回空事实时，按现在的逻辑把任务标成 `DONE`，不重试。
3. `actions_json` 为空且存在待合并事实时，才调第二次模型。
4. 情景按这个 `source_msg_id` 先删后插，和任务完成标记放在同一个数据库事务里。替换前先按旧 uuid 删除向量，新行再 upsert。
5. 语义合并与 `semantic_applied=true` 放在同一个事务里。崩溃回滚后，重试会再次应用已保存的 `actions_json`，不再次调用模型。

`@Async` 路径也走这张表。否则 Kafka 与现有路径的写入语义不一致，重复投递只在一边被挡住。

消费者线程上仍然执行 `skipInstructionExtraction`。客服消息这个字段恒为 `true`。验收时，这批 `source_msg_id` 在 `adi_character_memory_instruction` 上的新增行数必须是 0。

## 4. 消息合同

分区键：`customerId` 的十进制字符串。同一买家的合并因此落在同一分区；一个分区同一时刻只交给一个消费线程，合并按买家串行。

消息体：

| 字段 | 必填 | 说明 |
|---|---|---|
| `schemaVersion` | 是 | 从 1 开始 |
| `customerId` | 是 | 同时是分区键 |
| `botId` | 否 | 没有机器人时为空 |
| `userMessage` | 是 | 买家原话 |
| `assistantMessage` | 是 | `postCheck.getSanitizedReply()`，不用未消毒的模型原文 |
| `sourceMsgId` | 是 | 幂等键 |
| `modelPlatform` / `modelName` | 是 | 消费端用 `LLMContext.getServiceOrDefault` |
| `isFreeToken` | 是 | 记账用 |
| `skipInstructionExtraction` | 是 | 客服路径恒为 `true` |

不放会话历史、Redis 记忆、口径原文、访客 token。

反序列化失败：写入死信并提交偏移，避免一条坏消息堵住该买家后面的记录。模型限流：有限次退避，仍失败则进死信，任务行标 `FAILED`。空事实：任务 `DONE`，提交偏移。

## 5. 生产者

在 `extractBuyerMemoryAsync` 里，`transport=kafka` 时异步发送。不要在买家线程上对发送结果 `.get()`。

生产者幂等开启，`acks=all`，`linger.ms=0`。发送回调失败时回退 `asyncAdd`。

## 6. 消费者

消费组 `cs-memory-extract`。

- 并发默认 2，可配置。同一分区不会被两个线程同时拉，因此同一 `customerId` 串行。
- `max.poll.records=1`。模型调用按数十秒计，批量拉取容易顶满 `max.poll.interval`，造成整批重新投递。
- 手动提交。任务 `DONE` 或确定进死信之后才提交偏移。
- 收到消息后只调用同步 `add`。`add` 内部先查任务表。

消费端不读 `CsVisitorContext` 或 `ThreadContext`。模型名、作用域和原文都以消息体为准。

## 7. 运行与配置

`docker/docker-compose.yml` 增加一台 KRaft Kafka，应用通过环境变量拿 broker 地址。开发配置默认：

- `spring.kafka.bootstrap-servers` 指向本机
- `adi.cs.memory.extract.transport=async`

`transport=kafka` 但容器没起时，发送失败会回退 `@Async`，买家当轮仍成功。

## 8. 落地顺序

1. 同步 `add`、任务表、情景按 `source_msg_id` 替换。开关保持 `async`。角色对话调用点不改。
2. 回归：同一 `sourceMsgId` 执行两次只保留一套情景；空提取标 `DONE`；`skipInstructionExtraction=true` 不写口径表。
3. 接入生产者、消费者、死信和 Compose。默认值仍是 `async`。
4. Testcontainers 覆盖四件事：消息键是 `customerId`；重复投递不产生第二套情景；坏消息进死信且偏移前进；客服这条路径的口径表无新增。
5. 以上通过后，再把需要的环境改成 `transport=kafka`。代码里的默认值先保持 `async`。

## 不在本计划内

- 性能对照实验。
- 把角色对话、Copilot、WebSocket 广播、定时任务、索引队列改成 Kafka。
- FAQ 快筛补一次提取。
- 用 Kafka 替换 Redis 短期记忆或 `cs:ws:broadcast`。
- 第一版的 outbox。若以后要消掉“尚未进入 broker 就被杀掉”的窗口，再在买家消息同一个事务里写 outbox，由中继投递。
