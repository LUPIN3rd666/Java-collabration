# 迭代 4 批次 C：权益曲线、指标计算与排行榜扩展

> 状态：已完成；全量测试通过（196 个用例）。
> **v5 提示**：后续修复批次把 `SCHEMA_VERSION` 升到 5，`trades.csv` 为 19 列（费用 6 位小数），并改为每次 run 独立目录；equity/leaderboard 列不变。详见 [csv-contract-v5.md](csv-contract-v5.md)。
> 范围：per-tick 聚合 `equity_curve.csv`、`MetricsCalculator`、`ClosedTrade` 平仓记录、Leaderboard/leaderboard.csv 扩展。
> 兼容：orders.csv、market_snapshot.csv、Agent 异常隔离/HALTED、position.fraction 均未改。

---

## 1. 权益曲线

### 1.1 文件与字段

`equity_curve_<runId>.csv`，每个 tick 一行：

```text
tick,timestamp,totalCash,totalMarketValue,totalEquity,totalPositionQty
```

- `totalCash`：所有 agent 可用现金 + 冻结现金。
- `totalMarketValue`：`totalEquity - totalCash`，即所有持仓按最新估值价计算的总市值。
- `totalEquity`：所有 agent `现金 + 持仓市值` 之和。
- `totalPositionQty`：所有 agent 在**所有 symbol** 上的可用 + 冻结 + T+1 股数总和。
- `timestamp`：采样时本地时间 `yyyy-MM-dd HH:mm:ss.SSS`。

### 1.2 采样时机

`SimulationRunner.tick(tick)`：

```text
setCurrentTick
applyScheduledBlackSwan
for each agent: decide / submit / match
recordPrices
afterMatchAndValuation(tick)   <-- 唯一的估值后钩子
```

`afterMatchAndValuation` 每个 tick 都执行：

1. 计算所有 agent 的当前权益，记录到 `Agent.equityHistory`；
2. 如果注入了 `EquityCurveListener`，写一条聚合 `equity_curve`；
3. 如果 market snapshot 开关/间隔命中，再写 `market_snapshot`。

因此 equity_curve 不依赖 market snapshot 开关，也不受 interval 影响；每个 tick 必写。

### 1.3 与批次 A 占位的关系

批次 A 留的是按 agent 的 7 列占位（`timestamp,tick,agent,...`），但从未写数据。批次 C 按任务要求改为聚合 6 列。4C 时 `SCHEMA_VERSION` 保持 4；v5 修复批次后为 5（`trades.csv` 19 列、费用 6 位），详见 [csv-contract-v5.md](csv-contract-v5.md)；orders / market_snapshot 未改。

---

## 2. MetricsCalculator

位置：`com.trading.metrics.MetricsCalculator`，只依赖 `EquityPoint`、`ClosedTrade`、`Trade`，不依赖 GUI、引擎或配置文件。

### 2.1 指标口径

| 指标 | 口径 |
| --- | --- |
| 最大回撤 | `max(1 - equity_t / peak_t)`，基于**每 tick**权益曲线；peak 为截至当前的历史最高权益；空曲线返回 0 |
| 夏普比率 | 周期收益率均值 / 样本标准差 × `sqrt(annualizationFactor)`；`std=0`（含少于 2 个有效收益）返回 0 |
| 胜率 | `realizedPnl > 0` 的平仓记录数 / 平仓记录总数；未平仓不计；无平仓返回 0。口径为“卖出订单成交时，将成交价与当前持仓加权均价比较，并扣除买入/卖出双边手续费后的盈亏” |
| 换手率 | 该 agent 的成交金额 / 其权益曲线平均值；平均权益 ≤0 返回 0 |
| closedTradeCount | 平仓记录条数（每笔卖出成交一条，见下） |

**夏普的周期口径**：
- 当 `ticksPerDay > 1` 时，先按模拟日聚合（每个模拟日取最后一个 tick 的权益），再计算日收益率并年化；
- 当 `ticksPerDay <= 1` 时，直接使用每个 tick 的权益作为周期。
- `metrics.annualizationFactor=252` 表示一年 252 个交易日。
- 只对前值 >0 的相邻点计算收益率；有效收益少于 2 个返回 0。

### 2.2 ClosedTrade 来源

`Account` 已维护买入加权平均成本（含买入手续费）。引擎在每笔**卖出成交**结算时，用卖出前平均成本记录一条 `ClosedTrade`：

```text
realizedPnl = (exitPrice - entryPrice) * quantity - sellerFee
```

- 一条卖出成交（fill）对应一条平仓记录；部分成交会形成多条记录。
- `entryPrice` 是卖出前的加权平均成本（含历史买入手续费），`sellerFee` 是本笔卖方费用。
- **胜率口径**：卖出订单成交时，将成交价与当前持仓加权均价比较，扣除买入和卖出双边手续费后的 P&L；`P&L > 0` 计为盈利平仓。
- 若平均成本未知（≤0，仅可能出现在非引擎构造的测试账户），跳过该条记录。
- 自成交在本工程允许；卖出方仍按自己的平均成本记录平仓。

### 2.3 换手率

`MetricsCalculator.tradedNotional(trades, agentId)` 对每笔 `Trade`，如果该 agent 是买方或卖方，加一次成交金额（自成交只加一次）。换手率 = 该金额 / 权益曲线平均值。

---

## 3. Leaderboard 扩展

`LeaderboardRow` 在原有 8 个字段后追加：

```text
maxDrawdown, sharpeRatio, winRate, turnoverRate,
closedTradeCount, totalErrors, consecutiveErrors, agentStatus
```

- `maxDrawdown`、`winRate` 以**小数**存（0.25 = 25%），CSV 保留 4 位。
- `sharpeRatio` 为年化值。
- `turnoverRate` 为倍数（1.5 = 150%）。
- `agentStatus` 为 `NORMAL` / `HALTED`。
- `totalErrors` / `consecutiveErrors` 从 `Agent` 读取。
- HALTED agent 仍保留在排行榜和内存中。

`leaderboard.csv` 在旧 8 列后追加上述 8 列，旧列顺序不变：

```text
rank,agent,type,strategy,cash,positionsValue,equity,returnPercent,
maxDrawdown,sharpeRatio,winRate,turnoverRate,closedTradeCount,
totalErrors,consecutiveErrors,agentStatus
```

`Leaderboard.rank()` 复用 `MetricsCalculator`，不重复实现公式。

---

## 4. 配置

```properties
# 夏普年化因子
metrics.annualizationFactor=252

# 已有：模拟日长度用于日聚合
simulation.ticks.per.day=20
```

默认 252；范围 `[1, 10000]`，非法值启动失败。

### 4.1 运行态隔离（多次运行不污染）

每次构造 `SimulationRunner` 或开始一次新的 `run()` 时，统一执行 `resetRunState()`：

- `MatchingEngine.resetHistory()`：清空成交历史 `trades` 与平仓历史 `closedTrades`；
- `Agent.resetRuntimeState()`：清空权益历史、`totalErrors`、`consecutiveErrors`、`haltReason`，状态恢复 `NORMAL`，决策时钟归零；
- 重新初始化 runner 的价格历史与随机种子；
- `market.currentTick` 归零。

**不重置**：账户资金/持仓、挂单簿、最新成交价、订单 id/sequence。这样新的一轮从当前组合继续，但指标、HALTED 状态和成交/平仓历史完全独立。

`SimulationRunIsolationTest` 覆盖：构造 runner 后引擎成交/平仓清零、Agent 错误与权益清零；同一 runner 第二次 `run()` 的成交数与第一次相同而非累计。

```text
run 1: 1 trade, 1 closed trade
run 2: 1 trade, 1 closed trade   （不是 2）
```

---

## 5. 测试

```bash
mvn test
```

```text
Tests run: 196, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

新增/更新：

| 测试 | 覆盖点 |
| --- | --- |
| `MetricsCalculatorTest` | 最大回撤（含权益 0）、夏普（含 std=0、年化）、按日聚合、胜率、换手率、组合计算 |
| `ClosedTradeTest` | 卖出按平均成本生成平仓记录，净 P&L 正确 |
| `CsvEquityCurveWriterTest` | equity_curve 6 列表头/值 |
| `EquityCurveRunnerTest` | 每 tick 一行、表头一次、totalCash/MarketValue/Equity/PositionQty 口径、Agent 历史记录 |
| `LeaderboardMetricsTest` | HALTED 状态、错误计数、最大回撤进入排行榜 |
| `CsvPersistenceTest` | leaderboard.csv 16 列顺序与指标值、HALTED 状态 |
| `CsvWriterTest` | v4 契约：equity 6 列、leaderboard 16 列 |
| `ConfigLoaderTest` | `metrics.annualizationFactor` 解析与非法值 |
| `SimulationRunIsolationTest` | **构造 runner / 第二次 run 清空成交、平仓、权益与 Agent 错误状态；第二轮不累计第一轮** |

---

## 6. 修改/新增文件

新增：

- `src/main/java/com/trading/metrics/EquityPoint.java`
- `src/main/java/com/trading/metrics/Metrics.java`
- `src/main/java/com/trading/metrics/MetricsCalculator.java`
- `src/main/java/com/trading/model/ClosedTrade.java`
- `src/main/java/com/trading/simulation/EquityCurveEvent.java`
- `src/main/java/com/trading/simulation/EquityCurveListener.java`
- `src/main/java/com/trading/io/CsvEquityCurveWriter.java`
- `src/test/java/com/trading/metrics/MetricsCalculatorTest.java`
- `src/test/java/com/trading/engine/ClosedTradeTest.java`
- `src/test/java/com/trading/io/CsvEquityCurveWriterTest.java`
- `src/test/java/com/trading/simulation/EquityCurveRunnerTest.java`
- `src/test/java/com/trading/simulation/LeaderboardMetricsTest.java`
- `src/test/java/com/trading/simulation/SimulationRunIsolationTest.java`

修改：

- `Agent`：每 tick 权益历史、HALTED/error 查询；`resetRuntimeState()`（HALTED 核心逻辑未改）
- `MatchingEngine`：卖出时记录 `ClosedTrade`、`resetHistory()`（不改撮合/订单/拒绝逻辑）
- `SimulationRunner`：`afterMatchAndValuation` 记录权益曲线、equity listener、每次构造/run 重置运行态
- `ConsoleApp`：equity_curve 文件接线、控制台排行榜指标列
- `Leaderboard` / `LeaderboardRow`：指标与 HALTED/error 汇总
- `CsvSchemas`：equity_curve 6 列、leaderboard 16 列
- `CsvReportWriter`：leaderboard 追加 8 列
- `AppConfig` / `ConfigLoader`：`metrics.annualizationFactor`
- `config.properties`、`README.md`、`iteration-4A` 说明

---

## 7. 遗留项

- 批次 C 范围内无未完成功能。
- `ClosedTrade` 以“每条卖出成交”计一次平仓，不是按持仓周期（round trip）聚合；若课程报告需要“完整买卖周期”口径，需要再定义并调整。
- 未实现 GUI；本批只保证指标对象与 JSON/CSV 侧可复用。
- `MetricsCalculator` 的夏普假设日收益独立同分布；未实现无风险利率参数。

---

## 8. 已确认口径（2026-12-02）

1. **平仓次数按卖出 fill 计数**；胜率是“卖出成交时对比当前持仓均价、扣除双边手续费后的盈亏”口径。
2. **胜率含手续费**：entry 成本含买方费用，P&L 扣卖方费用。
3. **夏普按模拟日聚合 + 252**：每个模拟日取最后 tick 权益；`ticksPerDay` 生效。
4. **换手率**：买方 + 卖方成交金额之和，自成交计一次。
5. **多次运行隔离**：构造 runner 或每次 `run()` 清空权益/成交/平仓历史与 Agent 错误状态；该问题已修复并有测试覆盖。
