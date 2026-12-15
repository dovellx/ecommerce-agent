# G1 金标复查

对照范围是盲标 24 条。比较的是 `fact_id` 集合，顺序不同仍算相同。作者文件未改。

## 不一致

### g1-m01

- 作者 fact_id：`vip.benefits`、`warranty.months`
- 复查 fact_id：`ship.window`、`warranty.months`
- 理由：问句要两件事一起才答完，咖啡机保修多久，以及 VIP 的包邮规则。咖啡机保修只在 `warranty.months`（咖啡机质保 24 个月）。包邮规则在 `ship.window`：全场满 99 元包邮，并写明 VIP 会员全场无门槛包邮，这一段已经把 VIP 包邮规则说完。`vip.benefits` 里的全场无门槛顺丰包邮是同一件事的会员权益表述，回答不依赖它。

其余 23 条的 `fact_id` 集合与作者相同。

## 格式检查

### 切片条数

测试集 120 条，与 `plans/rag-evaluation/PLAN.md` 第 3.3 节一致：paraphrase 30、lexical 15、hard_negative 25、multi 10、boundary 15、unanswerable 15、noise 5、category_leak 5。测试集 paraphrase 覆盖 10 条真政策，每条 3 条。

开发集 40 条，与数据 agent 在 `eval/rag/datasets/README.md` 声明的条数一致：paraphrase 10、lexical 5、hard_negative 8、multi 4、boundary 5、unanswerable 5、noise 2、category_leak 1。

### paraphrase 与索引用问法

语料共 36 条索引用问法。测试集 30 条与开发集 10 条 paraphrase 都没有包含其中任一条的连续 8 字。

### 快筛标记

`hard_negative`、`boundary`、`unanswerable`、`category_leak` 中没有 `expect_faq_fast_hit=true`。

### must_include

有金标正文的 132 条，`must_include` 都是 2 个或 3 个，每一条都是对应 `fact_id` 答案段正文的子串。

`fact_id` 为空的 28 条（unanswerable 20、category_leak 6、noise 2）`must_include` 为空。这些条没有金标正文可摘。

### category_leak

6 条全部是 `profile=presale`、`expect_empty=true`、`fact_id` 为空。

### 测试集应快筛

测试集 `expect_faq_fast_hit=true` 正好 10 条，且都来自 paraphrase：g1-p04、g1-p07、g1-p10、g1-p13、g1-p16、g1-p19、g1-p22、g1-p25、g1-p27、g1-p30。

## 结论

段级一致率是 23/24。

可以交给代码 agent 跑 G1。
