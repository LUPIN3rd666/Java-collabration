# CSV v5 契约修订（迭代 4 修复批次）

> 适用版本：`CsvSchemas.SCHEMA_VERSION = 5`
> 决策来源：2026-12-02 验收决策——保留 19 列 `trades.csv`，实验数据不要求兼容旧文件。

---

## 1. 版本变化

| 项 | v4（历史） | v5（当前） |
| --- | --- | --- |
| `trades.csv` | 14 列 | **19 列**：前 14 列顺序不变，末尾追加 `buyerCommission, sellerCommission, buyerTransferFee, sellerTransferFee, sellerStampTax` |
| 费用精度 | 2 位小数 | **6 位小数**；聚合费用 = 逐边费用之和，避免 1 分对账差 |
| `SCHEMA_VERSION` | 4 | **5** |
| 每次模拟输出 | 会话目录内追加 | 每次 run 独立 `run_N/` 子目录；`equity_curve`/`market_snapshot`/`agent_errors` 不跨 run 混合 |
| `appliedPercent` 基准 | 冲击前 lastPrice | **preClose（前收盘价）**，符合 A 股涨跌停口径 |
| 策略状态 | 跨 run 保留 | 新 run 重置（风控 cooldown、网格基准、做市 requote、随机种子） |
| 事件 listener 异常 | 中断 tick | 捕获、告警一次、继续后续 listener 和 tick |

---

## 2. 最终 `trades.csv` 表头

```text
sequence,tradeId,time,symbol,price,quantity,notional,
commission,stampTax,transferFee,
buyer,seller,buyOrderId,sellOrderId,
buyerCommission,sellerCommission,buyerTransferFee,sellerTransferFee,sellerStampTax
```

- `commission`：买卖双边佣金合计。
- `stampTax`：卖方印花税（聚合）。
- `transferFee`：买卖双边过户费合计。
- 逐边列用于对账；聚合列等于对应逐边列之和（6 位小数下精确一致）。

## 3. 其他文件（不变）

```text
orders.csv       12 列（前 11 列 + rationale）
events.csv        5 列（changePercent 为请求幅度，appliedPercent 以 preClose 为基准）
leaderboard.csv  16 列（旧 8 列 + 8 列指标/健康状态）
agent_errors_<runId>.csv   7 列
market_snapshot_<runId>.csv  6 列
equity_curve_<runId>.csv     6 列
```

## 4. 输出目录

```text
data/run_<session>/
├── trades.csv / orders.csv / events.csv / agent_errors_<session>.csv
├── equity_curve_<session>.csv / market_snapshot_<session>.csv   # 手工会话
├── run_1/    # 第一次模拟；tick 从 1 开始
│   ├── trades.csv
│   ├── orders.csv
│   ├── events.csv
│   ├── agent_errors_run_1.csv
│   ├── equity_curve_run_1.csv
│   ├── market_snapshot_run_1.csv
│   └── leaderboard.csv
└── run_2/    # 第二次模拟，完全独立
```

## 5. 迁移说明

- 旧 v4 的 14 列 `trades.csv` **不能**直接 append 到 v5 文件；`CsvWriter` 的 header 校验会抛 `IOException`。
- 新实验请使用新的 `run_<session>/run_N/` 目录，不做原地追加。
- 下游脚本若按表头解析，请更新为 19 列；若按列下标读取前 14 列，可继续工作。
- 下游若按分对账，请对 6 位小数费用列自行四舍五入；聚合与逐边在原始精度上已一致。
