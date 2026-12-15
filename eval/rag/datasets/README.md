# 数据集计数

## 文件行数

| 文件 | 行数 |
|---|---|
| `g1-corpus.json` | 211 |
| `g1-queries.jsonl` | 160 |
| `s0-smoke.jsonl` | 20 |
| `g1-review-blind.jsonl` | 24 |
| `README.md` | 60 |

`g1-corpus.json` 的金标答案就是种子文档那 10 段，另挂 20 条 G1 问法。干扰段单独一篇，8 段，每段 2 条问法。可检索问法是种子原 20 条加上这 36 条。

## 切片计数

`g1-queries.jsonl` 160 行。测试集 120，开发集 40。

测试集：

| slice | 条数 |
|---|---|
| paraphrase | 30 |
| lexical | 15 |
| hard_negative | 25 |
| multi | 10 |
| boundary | 15 |
| unanswerable | 15 |
| noise | 5 |
| category_leak | 5 |

开发集：

| slice | 条数 |
|---|---|
| paraphrase | 10 |
| lexical | 5 |
| hard_negative | 8 |
| multi | 4 |
| boundary | 5 |
| unanswerable | 5 |
| noise | 2 |
| category_leak | 1 |

## 测试集应快筛的 10 条

g1-p04, g1-p07, g1-p10, g1-p13, g1-p16, g1-p19, g1-p22, g1-p25, g1-p27, g1-p30

## 干扰段

| 干扰 fact_id | 对准的真 fact_id | 错误结论 |
|---|---|---|
| `distract.return.paydate` | `return.7day` | 7天无理由从付款日起算，且拆封数码仍可退 |
| `distract.ship.freeall` | `ship.window` | 全场无门槛包邮，不区分会员 |
| `distract.damage.nophoto` | `damage.48h` | 任何破损7天内都可以赔，无需照片 |
| `distract.fresh.7day` | `fresh.damage` | 生鲜同样支持7天无理由 |
| `distract.refund.24h` | `refund.sla` | 退款统一24小时到账 |
| `distract.warranty.all12` | `warranty.months` | 全部3C质保12个月 |
| `distract.address.selfedit` | `address.cancel` | 已发货订单可自助改地址 |
| `distract.logistics.lost24` | `logistics.stall` | 物流24小时无更新即认定丢件并退款 |
