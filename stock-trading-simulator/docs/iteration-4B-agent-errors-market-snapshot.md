# 迭代 4 批次 B：策略异常隔离 + 定时市场快照

> 状态：已完成；全部测试通过（182 个用例）。
> **v5 提示**：后续修复批次把 `SCHEMA_VERSION` 升到 5，`trades.csv` 为 19 列，费用 6 位小数；本批的 orders/market_snapshot 列不变。详见 [csv-contract-v5.md](csv-contract-v5.md)。
> 范围：`Agent` 健康状态与异常计数、`SimulationRunner` 异常隔离、`agent_errors.csv`、`market_snapshot.csv` 定时导出。
> 说明：当前工程的 tick 循环在 `SimulationRunner`（没有单独的 `SimulationEngine` 类），本批在该类实现异常隔离和采样钩子。

---

## 1. 任务一：策略异常隔离与 HALTED

### 1.1 Agent 状态

`Agent` 新增：

| 字段/方法 | 含义 |
| --- | --- |
| `Status status` | `NORMAL` / `HALTED` |
| `totalErrors` | 累计异常次数 |
| `consecutiveErrors` | 连续异常次数，成功决策后清零 |
| `haltReason` | 进入 HALTED 时的原因，包含 tick、异常类型和 300 字符内摘要 |
| `getStatus()` / `isHalted()` | 状态查询 |
| `getTotalErrors()` / `getConsecutiveErrors()` | 计数查询 |
| `getHaltReason()` | HALTED 原因查询 |
| `recordDecisionSuccess()` | 成功决策，`consecutiveErrors=0` |
| `recordDecisionFailure(tick, type, summary)` | 失败计数；达到阈值返回 `true` 并转 HALTED |

### 1.2 隔离规则

`SimulationRunner.decideFor` 的结构：

```text
if agent.isHalted()  -> 直接 skipped，不再调用策略
else if 未到决策 tick -> skipped
else:
    markDecided(tick)
    try:
        decideAndSubmit(...)
    catch (Exception ex):
        handleDecisionFailure(...)
```

- 捕获 `Exception`（含策略抛出的运行时/受检异常），不是只捕获 `RuntimeException`。
- 每次失败只产生**一条** `System.err` 日志和**至多一条** `agent_errors.csv` 记录；同一 agent 在同一 tick 只调用一次 `decideAll`，因此不会重复。
- 异常时返回 `OrderIntent.hold("strategy failure")` 的 `Decision`，本 tick 不产生任何新订单；其他 agent 继续执行。
- `decideAll` 正常返回时调用 `recordDecisionSuccess()`，即使后续个别订单被风控/资金拒绝，也算策略成功。
- 连续失败达到 `maxConsecutiveErrors` 后置 `HALTED`，记录 `haltReason`；后续 tick 直接 skipped，不再刷日志，不再产生新订单，但仍保留账户、策略对象和排行榜位置。
- HALTED 不再执行决策，因此其已有挂单保持原状（本批不强制撤单）。

### 1.3 配置

```properties
agent.maxConsecutiveErrors=3
# 单 agent 覆盖：
# agent.AI_1.maxConsecutiveErrors=1
```

- 全局 `agent.maxConsecutiveErrors` 默认 3，范围 `[1, 1000]`。
- 单 agent 覆盖键 `agent.<id>.maxConsecutiveErrors` 优先级更高。
- 非法值（0、负数、非整数）在 `ConfigLoader` 启动时失败。

### 1.4 agent_errors.csv

固定 7 列：

```text
tick,agent,exceptionType,message,consecutiveErrors,totalErrors,halted
```

- `message` 截断到 **300 字符**；逗号、引号、换行由 `CsvWriter` 按 RFC 4180 转义。
- 表头只写一次；同一文件内追加写。
- 文件名为 `agent_errors_<runId>.csv`，runId 取自会话目录 `run_<runId>`，避免覆盖。
- `halted` 取 `true`/`false`；触发 HALTED 的那一行是 `true`。

示例：

```csv
tick,agent,exceptionType,message,consecutiveErrors,totalErrors,halted
1,AI_1,IllegalStateException,boom-1,1,1,false
2,AI_1,IllegalStateException,boom-2,2,2,false
3,AI_1,IllegalStateException,boom-3,3,3,true
```

---

## 2. 任务二：market_snapshot.csv 定时导出

### 2.1 字段（固定 6 列，长表）

```text
tick,timestamp,symbol,lastPrice,totalCash,totalPositionQty
```

- 每个采样 tick、每个 symbol 一行。
- `lastPrice`：该 symbol 在采样时点的最新成交价/最新估值价（`MatchingEngine.getLastPrices()`）；若当日尚无成交，取开盘价/最近一次估值价。
- `totalCash`：所有 agent 的现金之和，包含可用现金与冻结现金（`getTotalCash()`），同一 tick 的所有 symbol 行相同。
- `totalPositionQty`：所有 agent 对该 symbol 的持仓总股数，包含可用、冻结和 T+1 股（`getTotalShares()`），不是流通股本。
- `timestamp`：采样时的本地时间，格式 `yyyy-MM-dd HH:mm:ss.SSS`。

### 2.2 配置

```properties
market.snapshot.enabled=true
market.snapshot.interval=10
```

- `enabled=false` 或 `interval<=0`：完全不生成文件（`ConsoleApp` 不创建 writer）。
- `interval=N`：在 `tick % N == 0` 时采样；`N=10` 即第 10、20、30... tick。
- 文件名 `market_snapshot_<runId>.csv`，表头只写一次。

### 2.3 采样时机

`SimulationRunner.tick(tick)` 的顺序：

```text
setCurrentTick
applyScheduledBlackSwan
for each agent: decide / submit / match
recordPrices
afterMatchAndValuation(tick)   <-- 唯一采样钩子
```

`afterMatchAndValuation` 只在配置开启且 `tick % interval == 0` 时执行；此时所有撮合已完成，`lastPrice` 已更新。本批只挂 `market_snapshot`，**不写 equity_curve**。

### 2.4 与批次 A 占位契约的关系

批次 A 在 `CsvSchemas.MARKET_SNAPSHOT` 中留过 9 列占位，但明确说明“写入留到批次 B”。本批按任务二的 6 列定义替换占位，且此前从未写出过 `market_snapshot.csv` 数据，因此不存在旧数据兼容问题。4B 时 `SCHEMA_VERSION` 为 4；v5 修复批次后为 5（`trades.csv` 19 列、费用 6 位），详见 [csv-contract-v5.md](csv-contract-v5.md)；orders / leaderboard / equity_curve 未改。

---

## 3. 测试

```bash
mvn test
```

结果：

```text
Tests run: 182, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

新增测试：

| 测试 | 覆盖点 |
| --- | --- |
| `AgentErrorIsolationTest` | 连续 3 次异常后 HALTED；第 4 tick 不再产生订单/日志；其他 agent 继续正常决策和挂单；成功一次重置 consecutive；错误事件每 tick 一条 |
| `CsvAgentErrorRecorderTest` | 7 列表头；message 截断 300；逗号/换行转义；append 不重复表头 |
| `CsvMarketSnapshotWriterTest` | 6 列固定字段；价格/现金两位小数；时间格式 |
| `MarketSnapshotRunnerTest` | enabled=false 不采样；interval=0 不采样；interval=10 只在第 10/20 tick 采样；文件表头一次、两行；totalCash=2000、totalQty=20 的多 agent 合计 |
| `ConsoleSessionFileTest` | enabled=false / interval=0 时 Console 会话不创建 market_snapshot 文件；agent_errors 文件存在 |
| `ConfigLoaderTest` 扩展 | `agent.maxConsecutiveErrors` 全局/单 agent；`market.snapshot.*` 解析；默认配置值 |

既有测试全部保持通过。

---

## 4. 修改/新增文件

新增：

- `src/main/java/com/trading/simulation/AgentErrorEvent.java`
- `src/main/java/com/trading/simulation/AgentErrorListener.java`
- `src/main/java/com/trading/simulation/MarketSnapshotEvent.java`
- `src/main/java/com/trading/simulation/MarketSnapshotListener.java`
- `src/main/java/com/trading/io/CsvAgentErrorRecorder.java`
- `src/main/java/com/trading/io/CsvMarketSnapshotWriter.java`
- `src/test/java/com/trading/simulation/AgentErrorIsolationTest.java`
- `src/test/java/com/trading/simulation/MarketSnapshotRunnerTest.java`
- `src/test/java/com/trading/ui/console/ConsoleSessionFileTest.java`
- `src/test/java/com/trading/io/CsvAgentErrorRecorderTest.java`
- `src/test/java/com/trading/io/CsvMarketSnapshotWriterTest.java`

修改：

- `Agent`：状态、计数、HALTED 方法
- `AgentConfig`：`maxConsecutiveErrors` 字段/构造/查询
- `ConfigLoader`：全局/单 agent 阈值；`market.snapshot.*`
- `SimulationRunner`：异常隔离、HALTED、`afterMatchAndValuation`、监听器注入
- `SimulationConfig` / `AppConfig`：快照开关与间隔缓存
- `ConsoleApp`：runId、agent_errors/market_snapshot 文件接线
- `CsvSchemas`：agent_errors 常量；market_snapshot 6 列
- `CsvSupport`：300 字符截断工具
- `config.properties`：新增配置项
- `CsvWriterTest` / `ConfigLoaderTest`：契约与配置断言
- `README.md`：配置、输出文件、测试数

---

## 5. 遗留项

- **批次 C**：`equity_curve.csv` 每 tick 写入 + `MetricsCalculator` + Leaderboard 扩展（本批不做）。
- `leaderboard.csv` 列不扩展；HALTED 状态目前只可通过 `Agent` 查询，不进入排行榜列。
- `agent_errors.csv` 对无异常的运行只写表头；这是刻意保留的固定契约。
- `market_snapshot` 的第 0 tick 不采样；只在 `tick % interval == 0` 且 `tick >= 1` 时采样。

---

## 6. 已确认口径（2026-12-02）

1. **market_snapshot 采用本批 6 列**：`tick,timestamp,symbol,lastPrice,totalCash,totalPositionQty`；批次 A 的 9 列占位废弃（此前从未写数据）。
2. **totalCash 为纯现金口径**：所有 agent 的可用现金 + 冻结现金，不含持仓市值。
3. **HALTED 不强制撤销已有挂单**：只是不再产生新订单，已有挂单仍可继续撮合，符合真实市场行为。
4. **maxConsecutiveErrors 作为 `AgentConfig` 显式字段**：不混入批次 A 的 `strategy.*` 通用参数 map。

其他保持文档现有说明：`lastPrice` 取采样时点最新成交价/估值价（无成交时取开盘价/最近估值价）；`interval=N` 在第 N、2N、... tick 采样；`agent_errors.csv` 每 agent 每 tick 至多一行。

---

## 7. 最终状态

- 批次 B 范围内无待确认问题。
- 全量测试：**182 个通过**。
- 批次 C 待办：equity_curve、MetricsCalculator、Leaderboard 扩展。

