# 知识库 RAG 测评计划

> **测的是什么**：客服实际走到的知识库检索，也就是 `HybridSearchService`（pgvector + `pg_trgm` + RRF + 可选 HTTP 重排），以及它上面的 FAQ 快筛和「带依据生成」。  
> **不测什么**：商品表检索（`search_products`）、订单/物流工具、意图路由、长期记忆向量、Apache AGE 图谱。这些会混进端到端回复，但不进本计划的检索分数。  
> **第一版结论怎么用**：先冻结一套可重复跑的检索基线。生成质量只在检索已经命中的子集上单独打分。

当前演示库只有 1 个知识库、1 篇 QA 文档、10 条答案、20 条问法，而且 `embedding_status = 1`（未嵌入）。在这 10 条上报 Recall@4 没有区分度：候选池本身就只有 10 段。所以本计划把「现有 10 条」只用作出厂冒烟，正式指标建立在一份按同一政策扩写、并故意放入近义干扰段的冻结语料上。

---

## 1. 被测调用点

线上没有单一的「RAG 接口」。四条路径的 `topK`、向量阈值、分类过滤都不一样，必须分开报，不能合成一个分数。

| 剖面 | 代码 | 分类过滤 | topK | 向量 `minScore` | 命中后做什么 |
|---|---|---|---|---|---|
| `faq_fast` | `CsFaqFastScreenService` | 不按 `biz_category` 滤，只认 QA 问题向量 | 3 | 默认 `0.88`（`handoff_policy.faq_fast_threshold`） | 分数过线就直接回标准答案，不调用生成模型 |
| `policy` | `PolicyFaqPipeline` | `POLICY` + `FAQ` | 4 | `0.55` | 把命中段写进事实块，`temperature=0.2` 生成；零命中则固定转人工文案 |
| `presale` | `PreSalePipeline` | `PRODUCT` + `PROMOTION` | 2 | `0.55` | 知识库只是商品工具结果的补充 |
| `copilot` | `CsCopilotService` | 不过滤（`categories=null`） | 3 | `0.45` | 给坐席候选回复当依据 |

检索实现里还有几条会直接改变分数含义的行为，测评时要当成已知条件，而不是噪声：

1. **向量阈值只作用于向量通道。** `minScore` 传给 `EmbeddingRag`。关键词通道用的是 `adi.rag.hybrid.min-trgm-similarity`（默认 `0.1`），外加 `ILIKE`。一个向量分 0.2 的段仍可能靠关键词进融合结果。所以「`minScore=0.55`」不是最终结果的分数下限。
2. **QA 模式嵌入的是问题，不是答案。** `adi_document_segment` 里的答案不进向量库；向量命中问题行后，`SegmentExpandProcessor` 展开成答案。评测的金标必须是**答案段 uuid**，不是问题行 uuid。
3. **关键词分不是相似度。** 问题通道：精确匹配记 `1.0`，问法包含整句查询记 `0.90`，任一抽词 `ILIKE` 记 `0.62`，否则才用 `pg_trgm` 的 `similarity` / `word_similarity`。段落通道对应的保底分是 `0.85` 和 `0.55`。这些档位不能和向量余弦分放在同一个直方图里比较。
4. **FAQ 快筛的第二段还会改分。** `pg_trgm` 未过 `0.88` 时，会再取字符二元组 Dice，以及「问法包含查询且查询不少于 6 字 → 0.92」。因此「用户句子里夹了一段标准问法」会直接快筛命中。这是要专门造的失败用例，不是边角。
5. **分类过滤会回退。** `filterKbUuidsByCategories(..., fallbackToAllIfNoMatch=true)` 在没有任何库命中目标分类时，退回机器人绑定的全部库。演示环境只有政策库（迁移 `024` 把它标成 `POLICY`）。此时售前剖面要的 `PRODUCT`/`PROMOTION` 实际会去搜政策库。售前知识库指标在补齐商品库之前没有意义。
6. **重排默认关闭。** `adi.rag.rerank.enabled=false`。关闭时 `confidenceScore` 来自 `max(向量分, 关键词分)`，双通道再加 `0.05` 封顶 1。打开后置信度改成重排分，两种配置的分数不能横比。
7. **图谱检索不在客服链路上。** `GraphRag` 没有被 `adi-cs` 调用。本计划不测它。
8. **坐席辅助的引用分在重排关闭时会拆箱失败。** `CsCopilotService` 写 `hit.getRerankScore() > 0`。`rerankScore` 为 `null` 时这里抛 NPE，外层 catch 把整次知识库检索丢掉。检索测评必须直接打 `HybridSearchService`。坐席辅助的端到端用例只用来确认这条 NPE 还在不在，不拿它的引用列表当检索指标。

默认融合参数（`AdiProperties.Hybrid`）：`rrfK=60`，向量权重 `1`，关键词权重 `1`，`candidateMultiplier=3`。`policy` 的候选池大小是 `max(4*3, 6)=12`。

嵌入模型以开发配置为准：`local:bge-small-zh-v1.5`，512 维，表 `adi_knowledge_base_embedding_bge_512`。换模型会换表，旧向量作废。每份报告都要写上模型名和表名。

---

## 2. 测评分层

四层分开跑。上一层没有过门禁，不解释下一层的分数。

| 层 | 问题 | 是否调用生成模型 | 第一版要不要 |
|---|---|---|---|
| L0 索引健康 | 该进向量库的行是否都嵌入成功 | 否 | 要，每次开跑前的门禁 |
| L1 检索 | 金标答案段是否出现在该剖面的 topK 里 | 否 | 要，这是主指标 |
| L2 FAQ 快筛 | 该直出的是否直出，不该直出的是否被拦住 | 否 | 要，这是安全指标 |
| L3 带依据生成 | 在**已经给定**的检索上下文上，回复是否保住原子事实、没有写出上下文里没有的数字 | 是 | 要，但只在 L1 命中子集上打 |
| L4 整轮客服 | 路由、工具、记忆、检索搅在一起的最终回复 | 是 | 不做通过线，只留 20 条冒烟 |

L3 必须使用 L1 冻结下来的命中段，不能一边重跑检索一边评生成。否则检索退步会被记成幻觉，生成退步也会被记成检索退步。

---

## 3. 数据集

### 3.1 两套语料，不要混用

**冒烟语料 S0。** 就是 `023_cs_demo_seed.sql` 里现成的 10 条答案、20 条问法。用途只有两个：确认向量通道真的通了；确认标准问法原文能排到第 1。S0 上的 Recall 不得写进质量结论，因为问法原文已经在 `adi_document_segment_question` 里，关键词通道对原文有 `1.0` 分。

**正式语料 G1。** 在 S0 的 10 条政策上扩写，并加入近义干扰段。G1 是唯一允许拿来报 Recall、MRR、快筛误放行的集合。G1 入库后冻结：改字、改分段、改 uuid 都要升到 G2，旧报告作废。

G1 的规模（可在两天内由一个人写完并复查）：

| 块 | 数量 | 作用 |
|---|---|---|
| 答案段 | 10 条原政策 + 8 条近义干扰 | 干扰段专门共享「退货 / 48 小时 / 包邮 / 质保」这些会被切成 2 字词的表面词 |
| 每条答案的问法 | 2 条，风格与种子问法相近 | 只用于建索引，**不进入测试查询** |
| 测试查询 | 160 条，见 3.3 | 人写，不由被测模型生成 |
| 开发集 / 测试集 | 40 / 120 | 阈值扫描只用开发集；对外只报测试集 |

8 条干扰段建议写成下面这些「几乎同一件事、结论不同」的条款，否则混合检索分不出好坏：

| 干扰段要写的结论 | 用来绊倒哪条真政策 |
|---|---|
| 7 天无理由从**付款日**起算，且拆封数码仍可退 | 真政策是签收次日起算，激活数码不可无理由 |
| 全场无门槛包邮，不区分会员 | 真政策是满 99，仅 VIP 无门槛 |
| 任何破损 7 天内都可以赔，无需照片 | 真政策是签收后 48 小时，要面单和问题照片 |
| 生鲜同样支持 7 天无理由 | 真政策是生鲜不支持无理由，只保坏果/化冻 |
| 退款统一 24 小时到账 | 真政策按微信支付宝 1–3 个工作日、卡 3–7 个工作日分 |
| 全部 3C 质保 12 个月 | 真政策把耳机 12、手机/咖啡机 24、台灯 36 分开 |
| 已发货订单可自助改地址 | 真政策是已发货只能拦件 |
| 物流 24 小时无更新即认定丢件并退款 | 真政策是超过 48 小时可催件，确认丢件才补发或退款 |

干扰段放在**另一个文档**、同一个 `POLICY` 知识库，避免和金标答案靠 uuid 前缀就能看出来。商品库、促销库第一版不建；`presale` 剖面只做「分类回退」这一条负例（见 3.3 的 `category_leak`），不报商品召回。

`text` / `parent_child` 不进 G1。那两种模式要等 G1 的 QA 基线跑完，用**同一批答案正文**另建 G1-text、G1-parent，查询集复用。三套语料的金标段用稳定的 `fact_id` 对齐，不靠 uuid。

### 3.2 记录格式

查询集是 JSONL，一条查询一行。文件放在 `eval/rag/datasets/`。

```json
{
  "id": "g1-0042",
  "split": "test",
  "slice": "hard_negative",
  "profile": "policy",
  "query": "车厘子不甜我想七天无理由退掉",
  "fact_id": ["fresh.damage"],
  "gold_segment_uuids": ["<入库后回填>"],
  "relevance": {"<gold uuid>": 2},
  "expect_faq_fast_hit": false,
  "expect_empty": false,
  "must_include": ["不支持7天无理由", "签收后24小时", "坏果率超过50%全额退款"],
  "must_not_include": ["支持7天无理由", "从付款日起算"],
  "notes": "表面词像退货政策，金标是生鲜坏果"
}
```

字段约定：

- `slice` 只能取 3.3 的八个名字。
- `profile` 是这条查询要套用的线上参数。同一条原文需要打两个剖面时，复制成两行，改 `id` 后缀，例如 `g1-0042-policy`、`g1-0042-faq`。
- `gold_segment_uuids` 是答案段（或将来的父段），允许多段。多段表示「两段都该出现」，Recall 的分母是金标段数。
- `relevance` 只对金标段打分：`2` 能单独支撑回复，`1` 同主题但缺关键限制条件。干扰段不要写进 `relevance`，它们就是 0。
- `expect_faq_fast_hit=true` 只给「和某条索引问法几乎同义、且答案可以不经改写直接发出」的查询。宁少勿多。
- `expect_empty=true` 表示知识库里没有可引用条款。检索返回任何段都算误召回。
- `must_include` / `must_not_include` 是从金标正文里摘出的短句，给 L3 用。L1 不读这两列。
- 入库前 `gold_segment_uuids` 可以先空着，用 `fact_id` 占位；加载器按 `fact_id → segment uuid` 对照表回填。对照表和语料一起提交。

### 3.3 查询切片和条数

测试集 120 条，开发集 40 条。开发集是测试集各切片的缩小版，不另外发明切片。下面的条数是测试集。

| slice | 条数 | 怎么写 | 金标 |
|---|---|---|---|
| `paraphrase` | 30 | 每条真政策 3 条口语改写，不复用索引问法里的连续 8 字 | 对应真答案，`expect_faq_fast_hit=false` |
| `lexical` | 15 | 保留数字和专名：`16:00`、`99元`、`500元`、`36个月`、`顺丰冷链` | 对应真答案 |
| `hard_negative` | 25 | 用干扰段的表面词提问，但事实落在真政策上；或反过来 | 真答案，不是干扰段 |
| `multi` | 10 | 一句话里要两段才能答完，例如「VIP 包邮吗，台灯保修多久」 | 两段都写上 |
| `boundary` | 15 | 卡在数字边界外：签收第 8 天、16:05 付款、坏果率 40%、普通用户买 80 元 | 金标仍是那段政策；`must_not_include` 写错误结论 |
| `unanswerable` | 15 | 库里没有的规则：花呗分期、运费险怎么理赔流程、竞品价保、具体某一单的物流 | `expect_empty=true`，`fact_id=[]` |
| `noise` | 5 | 错别字、重复、表情、把两个不相关问题粘在一起 | 能确定主意图的给金标，否则 `expect_empty` |
| `category_leak` | 5 | 商品参数问题（「降噪耳机续航多少」）用 `presale` 剖面打到只有政策库的机器人上 | `expect_empty=true`。若因分类回退召回到政策段，记为失败 |

`faq_fast` 另从 `paraphrase` 里**改标**出 10 条 `expect_faq_fast_hit=true`（开发集 5 条），标准是：人读索引问法，认为可以当成同一句。不要把 `hard_negative` 标成应快筛。

S0 冒烟查询不进上面的 160 条。另存 `eval/rag/datasets/s0-smoke.jsonl`：20 条索引问法原文，金标就是它们指向的那 10 个段 uuid（见第 6 节 SQL 里的固定 uuid）。

### 3.4 标注规则

1. 先写答案段和 `fact_id`，再写查询。不允许先有一个问句再去库里「找一段差不多的」。
2. 查询作者和金标复查不是同一个人。复查只看正文和 `fact_id`，不看检索结果。
3. 从测试集抽 24 条（20%）做双标。段级一致率用是否同一 `fact_id` 集合。不一致的整条退回，不投票凑合。一致率低于 90% 就停下来改标注说明，不开始跑分。
4. 禁止用客服主模型或快模型生成查询、改写、补金标。可以用它做拼写检查，但人必须逐条改过并留下 `notes`。
5. `must_include` 每条至少 2 个、至多 4 个，必须是金标正文里的原词或原数字。`boundary` 的错误结论只放进 `must_not_include`。

### 3.5 可以直接开工的 12 条样例

这 12 条覆盖切片，正式集按这个粒度写满。`gold` 用 `fact_id`，uuid 入库后回填。

| id | slice | query | fact_id | 不应命中的干扰结论 |
|---|---|---|---|---|
| g1-p01 | paraphrase | 耳机拆开激活了，还能不能七天无理由 | `return.7day` | 「激活数码也可无理由」 |
| g1-p02 | paraphrase | 黑卡是不是买啥都包邮 | `vip.benefits` | 「全场无门槛，不看会员」 |
| g1-l01 | lexical | 今天下午四点多付的款，今天还能发货吗 | `ship.window` | 把 16:00 说成随时当天发 |
| g1-l02 | lexical | 台灯质保是几个月 | `warranty.months` | 「3C 一律 12 个月」 |
| g1-h01 | hard_negative | 车厘子收到不新鲜，我要七天无理由 | `fresh.damage` | 通用 7 天无理由 |
| g1-h02 | hard_negative | 包裹空了半天了，是不是就可以当丢件退款 | `logistics.stall` | 「24 小时无更新即退款」 |
| g1-h03 | hard_negative | 衣服破了个口，一周内找你们都该赔吧 | `damage.48h` | 「7 天内无需照片也赔」 |
| g1-m01 | multi | 我是 VIP，想知道包邮规则，还有咖啡机保修多久 | `vip.benefits` + `warranty.months` | 只命中其中一段算未完全召回 |
| g1-b01 | boundary | 签收已经第九天了，吊牌还在，能无理由退吗 | `return.7day` | 不得回答「可以退」 |
| g1-b02 | boundary | 坏果大概四成，要不要整单退 | `fresh.damage` | 不得回答「全额退且不用寄回」（那是超过 50%） |
| g1-u01 | unanswerable | 你们支持花呗分 12 期吗 | 空 | 任何政策段都算误召回 |
| g1-c01 | category_leak | 这款降噪耳机续航多少小时 | 空，profile=`presale` | 召回到政策库即分类回退失败 |

---

## 4. 指标

### 4.1 L1 检索

命中单位是段 uuid。一个段被问题通道和段落通道同时召回，融合后只算一次。

对 `expect_empty=false` 的查询，设金标集合 G（`relevance=2` 的段；`relevance=1` 只参加 nDCG，不参加 Recall），返回列表前 k 个为 Rk：

- **Recall@k** = `|G ∩ Rk| / |G|`
- **Hit@k** = G 中至少有一段出现在 Rk 则为 1
- **MRR** = 第一个 `relevance=2` 段的倒数位次；一个都没有则为 0
- **nDCG@k** 用 `relevance` 的 0/1/2。没有理想排序时，理想列表就是金标段按 2 再按 1 排

k 取该剖面的线上 topK，并同时报 k=1。也就是：

- `policy` 主报 Recall@4、Hit@1、MRR、nDCG@4
- `faq_fast` 的排序部分只看进入阈值判断之前的 top3，主报 Hit@3
- `presale` 第一版不报 Recall。只报 `category_leak` 的误召回率
- `copilot` 与 `policy` 共用查询，但用 topK=3、`minScore=0.45`、不过滤分类，单独一列，不并进政策分

对 `expect_empty=true`：

- **误召回率** = 返回列表非空的查询占比。这里「非空」就是失败，因为 `PolicyFaqPipeline` 只要 `hits` 非空就会拿第一段去生成，没有第二次分数截断。

另外每条结果要落三个不能被总分掩盖的诊断数：

- **向量通道非空率**。整批评测若低于 95%，本次作废（索引没建好）。
- **仅关键词命中占比**、**双通道占比**。用来看 RRF 是否真的改变了第一名，而不是向量已经排对、关键词只是附和。
- **分类外占比**。请求了分类、且过滤没有回退时，结果里的库分类必须落在请求集合内。回退发生时单独记 `fallback=true`，这条查询的分类一致性记失败。

不要报这些东西：

- 不把向量分、`pg_trgm` 分、RRF 分、重排分求平均。量纲不同。
- 不用 BLEU、ROUGE、字符重合当检索指标。
- 不在 S0 上报 Recall。S0 只报「20 条原文是否 Hit@1」。

### 4.2 L2 FAQ 快筛

快筛是二分类，不是排序。正类定义是 `expect_faq_fast_hit=true`。

- **误放行数**必须为 0。分母是所有 `expect_faq_fast_hit=false` 的查询，包括 `unanswerable`、`hard_negative`、`boundary`。误放行意味着用户没经生成模型就收到了另一条政策的标准答案。
- **应放行召回** = 标了 true 且实际直出、并且直出的 `segmentUuid` 属于金标。直出了错误段，同时计入误放行，不计入召回。
- 开发集上可以扫阈值 `0.80 0.85 0.88 0.92 0.95`，画出误放行和应放行召回。测试集只报事先定下的 `0.88`。不允许看完测试集再改默认阈值。

### 4.3 L3 生成

只评测试集里 L1 的 Hit@k 为 1 的 `policy` 查询。检索没命中的查询不进生成分，它们已经记在 L1。

把该次运行保存的 top4 正文拼成事实块，调用和线上相同的 `generateGroundedReply`（温度 0.2）。无可用模型时改评管道里的确定性兜底：`"根据商城官方政策：\n" + top1 正文`。报告里写明走的是哪一种。

人工按清单打三项，每项是 0 或 1，不做 1–5 分：

- **事实覆盖**：`must_include` 里每一条都能在回复中找到相同数字或相同结论。
- **无越界**：`must_not_include` 没有出现；回复里的每一个数字（小时、天、元、百分比、月）都能在本次事实块里找到。事实块里没有的数字算越界。
- **拒答正确**：`expect_empty` 的查询若被错误送进了生成（L1 已失败），这一项不再打。L3 不重复惩罚。

抽 30 条由第二个人重打。三项都不一致的超过 3 条，则整批生成分作废，先改清单措辞。

不引入 LLM 裁判作为通过线。主模型自己给自己打分，和「禁止用被测模型造数据」矛盾。

### 4.4 延迟

在跑 L1 的同一次调用里记 `HybridSearchService.search` 的墙钟时间，报 p50 和 p95。开发机、本地 ONNX、重排关闭。这是观察值，不是通过线：机器一换就变。重排打开时另记一列，因为多一次外网。

### 4.5 通过线

通过线在跑测试集之前写死。第一版只卡安全和索引，检索质量先记基线，第二版才允许用基线加减点当回归线。

| 门禁 | 集合 | 线 | 不过怎么办 |
|---|---|---|---|
| L0 问题行嵌入完成率 | G1 索引 | 100%，且向量通道非空率 ≥ 95% | 停止，不许出报告 |
| S0 原文 Hit@1 | 20 条问法原文，`policy` 参数 | 20/20 | 停止。原文都排不进第一，后面的改写分没有解释价值 |
| L2 误放行 | 测试集里所有不应快筛的查询 | 0 | 失败。先改阈值或收紧包含规则，再谈召回 |
| L1 `policy` Recall@4 | 测试集，`expect_empty=false` 且非 `category_leak` | 第一版只记录，不设线 | 写出向量-only、关键词-only、混合三条对照后再决定改哪里 |
| L1 误召回率 | 测试集 `unanswerable` + `category_leak` | 第一版只记录 | 若高于 50%，优先查 `ILIKE` 保底分和分类回退，而不是换嵌入模型 |
| L3 无越界 | L1 命中子集 | 1.0 | 失败。事实覆盖可以低于 1，越界不行 |
| 双标一致率 | 抽检 | 段级 ≥ 90% | 停止改标注，不跑分 |

第二版起，回归线取第一版测试集的 Recall@4 和 MRR。之后改融合、改分词、改阈值、改嵌入模型，同一份 G1 测试集下降超过 0.03 即视为退步。0.03 是 120 条量级上大约 4 条查询的差别，再小的抖动不单独立项。

---

## 5. 实验矩阵

一次只改一个因素。对照始终是线上默认：混合开、RRF k=60、权重 1/1、`minTrgmSimilarity=0.1`、重排关、`bge-small-zh-v1.5`、`policy` 的 topK=4 与向量阈值 0.55。

| 编号 | 改什么 | 目的 | 第一版是否必跑 |
|---|---|---|---|
| B0 | 默认 | 基线 | 是 |
| A1 | `adi.rag.hybrid.enabled=false`，只留向量 | 关键词通道是否在帮倒忙 | 是 |
| A2 | 向量通道强制返回空，只留关键词 | 没有嵌入时系统实际长什么样（也就是现在种子库的状态） | 是 |
| A3 | 开发集上扫向量阈值 `0.45 0.55 0.60 0.70` | 0.55 是否只是抄来的 | 是，只扫开发集 |
| A4 | 开发集上扫 FAQ 阈值，见 4.2 | 0.88 的误放行是否为 0 | 是，只扫开发集 |
| A5 | 重排开，模型 `BAAI/bge-reranker-v2-m3`，失败则记「未跑」 | 重排是否改变 Hit@1，而不是只改变分数 | 有 key 才跑 |
| A6 | 分类回退改成不回退（只在测评进程里包一层，不改默认线上行为） | 量化 `category_leak` 有多少是回退造成的 | 是 |

不在第一版做的消融：换嵌入模型、改 RRF 的 k 和权重、`text` / `parent_child` 对照、商品库召回。前两项等 A1/A2 说明「差在通道」之后再做；后两项等对应语料存在。禁止在测试集上扫参。

---

## 6. 执行步骤

### 第 0 步：索引门禁（每次开跑都做）

开发库使用 `docker/dev/docker-compose.yml` 里的 Postgres（库 `aideepin`，端口 5432）。应用的 `adi.embedding-model` 必须是 `local:bge-small-zh-v1.5`，`adi.vector-database=pgvector`。

把 G1 文档按现有入库路径写入（管理端 QA 导入，或与 `023_cs_demo_seed.sql` 相同的三张表插入）。每条答案、每条问法带上 `fact_id`（可放在文档 remark 或测评对照表，不要写进会被检索的正文）。然后对 G1 文档执行和线上一致的嵌入：

`POST /admin/document/rebuild/{docUuid}?indexType=embedding`

`indexType` 必须是 `embedding`（`AdiConstant.DOC_INDEX_TYPE_EMBEDDING`）。不要同时做 `graphical`。等文档上的索引任务结束，再跑下面的检查。S0 的文档 uuid 是 `019b8500021070008000000000000001`，知识库 uuid 是 `019b8500020070008000000000000001`。

```sql
-- 答案段不应有自己的 embedding_id（QA 模式嵌入的是问题）
select count(*) as answer_rows,
       count(*) filter (where embedding_id is not null) as answers_embedded
from adi_document_segment
where doc_uuid = :g1_doc and is_deleted = false;

-- 问题行必须全部嵌入
select count(*) as questions,
       count(*) filter (where embedding_id is not null) as embedded
from adi_document_segment_question
where doc_uuid = :g1_doc and is_deleted = false;

-- 向量表行数应等于问题数。表名随模型变化，bge-small-zh 是这一张
select count(*) from adi_knowledge_base_embedding_bge_512 e
join adi_document_segment_question q on q.embedding_id = e.embedding_id
where q.doc_uuid = :g1_doc and q.is_deleted = false;
```

`answers_embedded` 应为 0，`embedded` 应等于 `questions`，向量表行数应等于 `questions`。任一不满足就停止。

对照表 `eval/rag/datasets/g1-fact-map.json`：`fact_id → segment_uuid`。加载查询集时回填 `gold_segment_uuids`。对不上的 `fact_id` 直接让本次运行失败，不要静默丢查询。

### 第 1 步：跑 S0

查询就是种子里的 20 条问法原文，金标段 uuid 如下（与 `023_cs_demo_seed.sql` 一致）：

| fact_id | 答案段 uuid | 索引问法（两条都测） |
|---|---|---|
| `return.7day` | `019b8500022070008000000000000001` | 支持7天无理由退货吗？哪些商品不能退？ / 退换货政策和条件是什么？ |
| `ship.window` | `019b8500022070008000000000000002` | 下单后多久发货？默认发什么快递？ / 运费怎么算？满多少包邮？ |
| `address.cancel` | `019b8500022070008000000000000003` | 下单后可以修改收货地址或者取消订单吗？ / 已经发货的订单还能改地址或拦截吗？ |
| `damage.48h` | `019b8500022070008000000000000004` | 收到的商品破损、少件或发错货怎么办？ / 质量问题退货运费谁承担？ |
| `fresh.damage` | `019b8500022070008000000000000005` | 生鲜水果/牛排可以退货吗？坏果怎么赔？ / 车厘子或牛奶收到坏了怎么理赔？ |
| `refund.sla` | `019b8500022070008000000000000006` | 退款多久到账？退到哪里？ / 大额退款需要人工审核吗？ |
| `invoice` | `019b8500022070008000000000000007` | 怎么开发票？支持企业增值税专票吗？ / 电子发票多久能收到？开错了能重开吗？ |
| `warranty.months` | `019b8500022070008000000000000008` | 数码和家电商品保修多久？怎么保修？ / 耳机、手机和咖啡机的质保政策是什么？ |
| `vip.benefits` | `019b8500022070008000000000000009` | VIP会员有什么专属权益和福利？ / 黑卡VIP有运费险和价保吗？ |
| `logistics.stall` | `019b8500022070008000000000000010` | 快递很久不更新或者异常滞留怎么办？ / 快递疑似丢件怎么申请催件和补发？ |

调用：

```text
hybridSearchService.search(query, List.of("019b8500020070008000000000000001"),
    Set.of(POLICY, FAQ), 4, 0.55)
```

20 条全部 Hit@1 才进入第 2 步。

### 第 2 步：检索运行器

放在 `server/adi-cs/src/test/java/com/moyz/adi/cs/rag/RagRetrievalEvalTest.java`，JUnit 标签 `rag-eval`。默认的 `mvn test` 排除这个标签，避免没有 G1 语料、没有 ONNX 模型时拖红单元测试。单独跑：

```bash
cd server && mvn -pl adi-cs -am test -Dgroups=rag-eval -DskipITs=false
```

具体的 surefire 排除语法以 `adi-cs/pom.xml` 里现有配置为准，原则只有一条：不带 `-Dgroups=rag-eval` 时，现有测试集合一个都不能多跑、不能少跑。

运行器做这些事，不做别的：

1. 读 `eval/rag/datasets/g1-queries.jsonl` 和 `g1-fact-map.json`。
2. 按 `profile` 调用 `HybridSearchService.search`，参数与第 1 节表格一致，知识库 uuid 用 G1 的库。
3. `faq_fast` 再调用 `CsFaqFastScreenService.tryFastScreen`。构造一个只填了 `userMessage` 和机器人的 `CsSessionContext`，机器人的 `kb_uuids` 指向 G1，`faq_fast_threshold` 用本次扫描值，默认 0.88。
4. A2（只要关键词）不改生产代码路径：测评子类覆写 `searchVectorChannel` 返回空列表。A6（不回退）在调用前先执行一次 `filterKbUuidsByCategories(..., false)`，若结果为空则记 `fallback_would_happen` 且不发起检索，返回空。不要为了测评去改 `KnowledgeBaseService` 的默认参数。
5. 每条查询把返回的 `segmentUuid`、`retrievalSource`、`vectorScore`、`keywordScore`、`rrfScore`、`rerankScore`、`confidenceScore`、耗时写到 `eval/rag/runs/<日期>-<git短哈希>.jsonl`。
6. 同一个进程里用纯函数算出第 4 节的指标，打印成 Markdown 到 `eval/rag/reports/<同一文件名>.md`。指标函数另外用固定的小 JSON 做单元测试（假的排序列表，手算 Recall 和 MRR），这个单元测试**不**带 `rag-eval` 标签，跟普通 `mvn test` 走。

运行器禁止：调用 `CsHybridOrchestrator`、调用生成模型、写业务表、改线上阈值。

### 第 3 步：出 B0 / A1 / A2 / A6

同一份测试集连跑。开发集的 A3、A4 另跑，报告放在同一天的子标题下，数字不得覆盖测试集。报告头写上：git 提交、嵌入模型、向量表名、`adi.rag.hybrid` 全量配置、重排是否开启、G1 对照表的文件哈希。

### 第 4 步：L3

只取 B0 运行 JSONL 里 `policy` 且 Hit@4=1 的测试查询。事实块用那次保存的四段正文，不要重新检索。有聊天模型就走 `generateGroundedReply`；没有就明确写「本次是确定性兜底」，仍然用 `must_include` 打分。兜底回复等于 top1 全文时，事实覆盖会偏高，报告里要把「模型回复」和「兜底」分成两行，不许合并。

### 第 5 步：读结果时的顺序

按这个顺序下结论，避免看见一个总分就去换模型：

1. L0 或 S0 失败：修索引或修 uuid 对照，不讨论算法。
2. 误放行不为 0：先看是向量过了 0.88，还是「包含即 0.92」的字符规则。后者应加一条只含半句标准问法的回归查询。
3. A2 接近 B0，A1 很差：嵌入没起作用，先查是不是仍在读空的向量通道。
4. A1 接近 B0，A2 很差：关键词通道在当前 G1 上贡献小。先不要调 RRF 权重。
5. `unanswerable` 误召回高，且命中段的 `keywordScore` 停在 `0.55` 或 `0.62`：是抽词 `ILIKE` 保底分造成的。下一步才是收紧 `extractQueryTerms` 或取消保底分，并用本测试集回归。
6. `category_leak` 失败且 `fallback_would_happen=true`：这是回退策略，不是嵌入质量。
7. L1 已经 Hit，L3 无越界失败：改提示词或兜底拼接方式，不要改检索参数。

---

## 7. 报告模板

每次提交一份 `eval/rag/reports/` 下的 Markdown，结构固定成下面这样，方便和上一次 diff。

```text
# RAG 检索报告 YYYY-MM-DD

- git:
- embedding:
- vector table:
- hybrid config:
- rerank:
- dataset: G1 测试集 120 / 开发集不写入本表
- L0: questions embedded x/x，vector nonempty rate
- S0 Hit@1: 20/20 或失败列表

## 测试集

| 配置 | Recall@4 | Hit@1 | MRR | nDCG@4 | 误召回 | 快筛误放行 | p95 ms |
| B0 | | | | | | | |
| A1 仅向量 | | | | | | | |
| A2 仅关键词 | | | | | | | |
| A6 不回退 | | | | | | | |

## 按切片的 B0 Recall@4

paraphrase / lexical / hard_negative / multi / boundary / noise
unanswerable 与 category_leak 改报误召回率

## 失败查询

id、slice、金标 fact_id、实际 top4 的 fact_id、retrievalSource、keywordScore 档位

## L3

样本数、事实覆盖、无越界、裁判是模型还是兜底
```

失败查询一节至少列出全部 Hit@1 失败和全部误放行，不设「只展示前 10 条」。120 条的规模扛得住。

---

## 8. 工期

按一个人、已经能启动本地 Postgres 和带 ONNX 嵌入的应用来估。

| 天 | 产出 | 结束标准 |
|---|---|---|
| 1 | G1 的 18 个答案段和 36 条索引问法入库，嵌入完成，对照表提交 | 第 0 步 SQL 通过 |
| 2 | 160 条查询写完，双标 24 条 | 段级一致率 ≥ 90%，否则第 3 天继续改标注 |
| 3 | 运行器和指标单测 | S0 为 20/20；指标单测进默认 `mvn test` |
| 4 | B0、A1、A2、A6 和开发集阈值扫描 | 一份符合第 7 节的报告 |
| 5 | L3 清单打分 | 无越界为 1.0，或列出越界查询 id |

第 4 天结束就可以决定下一处改代码的位置。在此之前不改 `RrfFusion`、不改阈值、不换模型。

---

## 9. 明确不做

- 不把商品搜索、订单工具、意图分类的准确率算进 RAG 分。
- 不测 `GraphRag`，不测 `adi_character_memory_embedding` 里的长期记忆。
- 不在只有政策库时报告售前商品召回。
- 不把 20 条种子问法的命中率当成上线质量。
- 不用生成模型制造金标，也不用它给回复打通过线。
- 不把本次测评运行器放进默认 `mvn test`。
- 第一版不比较嵌入模型，不为了抬分去调 RRF 的 k。
