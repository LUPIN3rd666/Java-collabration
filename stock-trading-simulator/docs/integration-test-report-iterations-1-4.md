# 迭代 1–4 全链路集成测试与验收报告

> **修复后更新（2026-12-02）**：本报告是**修复前**的审计快照。DEF-001～DEF-007 已按
> [fix-result-iterations-1-4.md](fix-result-iterations-1-4.md) 修复；最终基线为
> **206/0/0/0**，DefectsOnly 门禁 **5/0/0**。下文保留缺陷复现与根因，用于审计追踪。

> 被测对象：`stock-trading-simulator`（迭代 1、2、3A/3B/3C、4/4A/4B/4C 叠加后的当前代码）
> 测试日期：2026-12-02
> 测试方式：源码审查 + 全量单元测试 + 新增跨迭代验收测试 + 缺陷探针 + 控制台/CSV 实跑
> 结论：**正常主链路可运行，但当前版本不建议直接作为最终验收版本**。发现 3 个 P1、2 个 P2 跨迭代缺陷，以及 2 个 P3 数据契约/文档问题；其中 4 个已用可重复探针复现。

---

## 0. 执行摘要

| 指标 | 结果 |
| --- | --- |
| 原有测试 | **196 个，全部通过** |
| 本轮新增验收 | **5 个，全部通过**（`IterationChainAcceptanceTest`） |
| 默认全量 | `Tests run: 206, Failures: 0, Errors: 0, Skipped: 5`（5 个缺陷探针默认跳过） |
| 缺陷探针 | `-Dintegration.defects=true`：**5 run / 4 failures / 1 error**，全部为真实缺陷 |
| 编译/打包 | `mvn clean verify` 通过 |
| 网络/LLM 超时 | **无 HTTP/LLM 客户端，超时/重试用例 BLOCKED**（见 §3.5、§11） |
| 总判定 | 主流程 PASS；跨迭代一致性 **CONDITIONAL FAIL** |

**必须先修**：自成交平仓成本、二次运行 CSV 混写、事件监听器异常拖垮 tick。
**建议同批修**：跨运行策略状态泄漏、`trades.csv` 契约版本/文档漂移。

---

## 1. 迭代边界与集成链路概要

本系统是“增量叠加后的单体应用”，不是四个独立模块。四轮迭代的实际叠加关系如下：

| 迭代 | 新增/变更的核心能力 | 对后续迭代的直接影响 |
| --- | --- | --- |
| **I1** A 股规则 | 涨跌停、100 股整手、T+1、日切、佣金/印花税/过户费、允许自成交 | 所有后续策略/费用/指标都建立在“三桶账户 + 费用结算”上 |
| **I2** 仿真引擎 | 每 Agent 决策间隔、决策前撤单、黑天鹅/宏观冲击、事件总线、事件 CSV、紧凑上下文 | I3/I4 的所有策略、事件、错误隔离都在该 tick 调度上扩展 |
| **I3** 上下文与策略 | 单 Agent 撤单覆盖、全市场 Context、preClose 固定冲击、风险装饰器、均值回归/RSI、网格/做市 | I4 的 LLM 快照、指标、运行隔离必须兼容这些有状态策略和监听器 |
| **I4** 输出与观测 | events 逐标的/实际幅度、LLM 快照裁剪、CSV v4、rationale/拒绝落盘、异常 HALTED、market_snapshot、equity_curve、指标/排行榜、运行隔离 | 与 I1 的成交/费用、I2 的事件、I3 的策略状态发生交叉 |

### 1.1 链路清单（标注来源迭代）

| 链路 | 数据流 | 来源迭代 |
| --- | --- | --- |
| L1 配置→装配 | `config.properties` → `ConfigLoader` → `AppConfig/AgentConfig` → `MarketBootstrap` → `MatchingEngine + Agent + Strategy` | I1 基础配置；I2 间隔/撤单/黑天鹅；I3 风控/策略参数；I4 LLM/快照/错误阈值 |
| L2 tick→决策 | `SimulationRunner.tick` → `Agent.isDecisionDue` → 可选撤单 → `StrategyContext` → `decideAll` → `submitLimitOrder` | I2 间隔；I3 单 Agent 撤单/策略；I4A rationale |
| L3 撮合→账户 | `MatchingEngine` 订单簿/冻结 → 成交 → `Account` 三桶 → `Trade/ClosedTrade` | I1 规则；I3A 平均成本；I4C 平仓记录 |
| L4 事件→观测 | `SimulationMarket` 黑天鹅/宏观 → `MarketEvent` → 事件总线 → CSV/控制台；同时进入下一 tick 的 Context | I2 事件；I3 涨跌停截断；I4 逐标的/实际幅度 |
| L5 异常→健康 | 策略异常 → `SimulationRunner.handleDecisionFailure` → `Agent HALTED` → `agent_errors.csv` → `Leaderboard` | I4B/I4C |
| L6 估值→曲线 | 撮合后 `afterMatchAndValuation` → 每 tick equity → `equity_curve.csv`；间隔采样 → `market_snapshot.csv` | I4B/I4C |
| L7 会话→文件 | `ConsoleApp` 打开 `trades/orders/events/errors/snapshot/equity` 写入器 → 同一会话目录 | I1/I2/I4 |
| L8 运行隔离 | `SimulationRunner.resetRunState` → `MatchingEngine.resetHistory` + `Agent.resetRuntimeState` + 价格历史/种子 | I4C |

---

## 2. 全链路数据流图

```mermaid
flowchart LR
    CFG["config.properties<br/>I1/I2/I3/I4A/B/C"] --> CL["ConfigLoader<br/>I1..I4C"]
    CLI["Main / Console<br/>I1..I4"] --> MB
    CL --> AC["AppConfig / AgentConfig<br/>I1..I4C"]
    AC --> MB["MarketBootstrap<br/>I2..I4"]
    MB --> AG["Agent + Strategy<br/>I2/I3A/B/C/I4A"]
    MB --> ME["MatchingEngine<br/>I1/I3/I3A/I4C"]

    RUN["SimulationRunner<br/>I2/I3/I4B/C"] --> SM["SimulationMarket<br/>I2..I4"]
    RUN --> AG
    RUN --> ME
    AG --> CTX["StrategyContext<br/>I2..I4"]
    CTX --> STR["Strategy deciding<br/>I2..I4"]
    STR --> RUN

    ME --> BOOK["OrderBook / Account<br/>I1"]
    ME --> TR["Trade / ClosedTrade<br/>I1/I3A/I4C"]
    SM --> EV["MarketEvent bus<br/>I2/I3/I4"]
    RUN --> EQ["EquityCurveEvent<br/>I4C"]
    RUN --> MS["MarketSnapshotEvent<br/>I4B"]
    RUN --> AE["AgentErrorEvent<br/>I4B"]

    ME -. "listener" .-> ORD["orders.csv<br/>I1/I4A"]
    ME -. "listener" .-> TRD["trades.csv<br/>I1/I3A"]
    SM -. "listener" .-> EVT["events.csv<br/>I2/I4"]
    RUN -. "listener" .-> ERR["agent_errors_<runId>.csv<br/>I4B"]
    RUN -. "listener" .-> SNP["market_snapshot_<runId>.csv<br/>I4B"]
    RUN -. "listener" .-> EQC["equity_curve_<runId>.csv<br/>I4C"]
    LEAD["Leaderboard / Metrics<br/>I4C"] --> LCSV["leaderboard.csv<br/>I4C"]
```

**共享状态边界**

| 状态 | 归属 | 保护方式 | 生命周期 |
| --- | --- | --- | --- |
| 订单簿、账户、成交/平仓、活跃订单 | `MatchingEngine` | 公平 `ReentrantLock` | 跨 run 保留账户/挂单；`resetHistory` 清成交/平仓 |
| `lastPrice`、`preClose`、价格带 | `MatchingEngine` | 同一把锁 | preClose 日切更新；黑天鹅只改 lastPrice |
| 当前 tick、事件监听器 | `SimulationMarket` | `volatile`/`CopyOnWriteArrayList`/`synchronized` 事件入口 | 每次 run 起点归零 |
| Agent 决策时钟、HALTED、错误计数、权益历史 | `Agent` | `synchronized` | `resetRuntimeState` 每次 run 清空 |
| 策略内部状态（冷却、网格档位、做市 requote、随机数） | 各 `TradingStrategy` | 各自实现 | **没有统一重置契约**（缺陷 DEF-004） |
| 价格历史、shuffle RNG、监听器失败标记 | `SimulationRunner` | 单线程；构造/run 起点重置 | 跨 run 部分重置 |
| CSV 文件 | `ConsoleApp` 的 writer | `CsvWriter` 同步 | **整个 Console 会话**，不是单次 run（缺陷 DEF-002） |

---

## 3. 接口契约、字段约束与超时

### 3.1 实际 CSV 契约（以当前 `CsvSchemas` 与 writer 为准）

| 文件 | 实际列数 | 实际表头 | 兼容性 |
| --- | --- | --- | --- |
| `trades.csv` | **19** | `sequence,tradeId,time,symbol,price,quantity,notional,commission,stampTax,transferFee,buyer,seller,buyOrderId,sellOrderId,buyerCommission,sellerCommission,buyerTransferFee,sellerTransferFee,sellerStampTax` | 前 14 列是旧契约，后 5 列为新增；**README 只写了 14 列**（DEF-005） |
| `orders.csv` | 12 | `time,event,orderId,trader,symbol,side,price,quantity,filled,remaining,status,rationale` | 前 11 列不变，末尾追加 `rationale`；被拒提交也占 `orderId` |
| `leaderboard.csv` | 16 | 旧 8 列 + `maxDrawdown,sharpeRatio,winRate,turnoverRate,closedTradeCount,totalErrors,consecutiveErrors,agentStatus` | 旧列顺序不变 |
| `events.csv` | 5 | `tick,eventType,symbol,changePercent,appliedPercent` | 旧 4 列前缀保留，`changePercent` 是请求幅度 |
| `agent_errors_<runId>.csv` | 7 | `tick,agent,exceptionType,message,consecutiveErrors,totalErrors,halted` | 新文件 |
| `market_snapshot_<runId>.csv` | 6 | `tick,timestamp,symbol,lastPrice,totalCash,totalPositionQty` | 新文件，长表 |
| `equity_curve_<runId>.csv` | 6 | `tick,timestamp,totalCash,totalMarketValue,totalEquity,totalPositionQty` | 新文件，每 tick 一行 |

**关键字段约束**

- 价格：0.01 的整数倍；必须落在当日 `preClose ± 10%`（ST ±5%）内。
- 买入数量：100 的整数倍；卖出数量 ≥ 1（允许零股）。
- `rationale`：`key=value;...;detail=...`，整个字段最多 500 字符；拒绝行追加 `status/reason/message`。
- `agent_errors.message`：最多 300 字符；逗号/引号/换行按 RFC 4180 转义。
- `fee.*`：`[0, 1)`；`simulation.ticks.per.day >= 1`；`metrics.annualizationFactor [1,10000]`；`market.snapshot.interval >= 0`；`blackswan.change.percent > -100` 且 ≠ 0；tick ≥ 1。
- `SimulationMarket.triggerBlackSwan` 返回**第一个**事件，但会向监听器广播**每个受影响标的**；`events.csv` 按标的逐行。
- `applyPriceShock` 的 `appliedPercent` 以**冲击前 lastPrice** 为基准，不是 preClose；这会导致“请求 -20%、跌停 -10%”时出现 -10.09% 之类的值（见 DEF-007）。

### 3.2 Java 接口/回调

| 接口 | 关键方法 | 来源迭代 | 异常边界 |
| --- | --- | --- | --- |
| `TradingStrategy` | `decide`, `decideAll`, `shouldCancelOwnOrders` | I2/I3C | 由 runner 的 per-agent 隔离捕获 |
| `MatchingEngineListener` | `onOrderAccepted/Trade/Cancelled/Rejected/PriceChanged` | I1/I4A | **引擎通知未统一隔离**（风险） |
| `MarketEventListener` | `onEvent(MarketEvent)` | I2 | **未隔离**（DEF-003） |
| `AgentErrorListener` | `onAgentError` | I4B | runner 已捕获 listener 异常 |
| `MarketSnapshotListener` | `onSnapshot` | I4B | runner 已捕获 |
| `EquityCurveListener` | `onEquityCurve` | I4C | runner 已捕获 |
| `SimulationCallback` | `onTick/onDayRollover/onFinished` | I1/I2 | runner 未隔离回调异常 |

### 3.3 错误码与透传

`TradingException.Reason`：`UNKNOWN_TRADER`, `UNKNOWN_SYMBOL`, `INVALID_PRICE`, `INVALID_QUANTITY`, `PRICE_LIMIT_EXCEEDED`, `INSUFFICIENT_CASH`, `INSUFFICIENT_SHARES`, `ORDER_NOT_FOUND`, `ORDER_NOT_OWNED`, `ORDER_NOT_ACTIVE`, `DUPLICATE_TRADER`, `INVALID_ARGUMENT`。

- 拒绝单：`MatchingEngine` 生成 `OrderRejection` → `CsvOrderRecorder.onOrderRejected` → `orders.csv`（`event=REJECTED`，`rationale` 含 `status=REJECTED;reason=...`）。
- 策略拒单：runner 捕获 `TradingException`，Decision 详情带 `Reason`；不改变 Agent 健康状态。
- 策略异常：runner 捕获 `Exception` → `agent_errors.csv` + HALTED；**不会**把异常抛给调用方。
- 事件监听器异常：**会**抛给 `SimulationRunner.run`（DEF-003）。
- 引擎监听器异常（accepted/trade/cancelled/rejected）：会从 `submitLimitOrder`/`cancelOrder` 抛出，可能被 runner 当成策略失败（风险）。

### 3.4 超时/重试阈值

| 项 | 默认/约束 | 说明 |
| --- | --- | --- |
| 每 Agent 决策间隔 | `1,2,3` tick | 不是墙钟；无超时/重试 |
| 风控冷却/窗口 | 2 tick / 10 tick | 只按 tick |
| 市场快照采样 | 每 10 tick | `tick % interval == 0` |
| 模拟步间隔 | `simulation.delay.ms=250` | `Thread.sleep`，可中断 |
| 日切长度 | 20 tick | 非完整日不日切 |
| **LLM HTTP 超时/重试** | **不存在** | 当前只有 `toLlmSnapshot()` 快照，没有 HttpClient/接口/重试；相关验收 BLOCKED |

### 3.5 超时/重试验收结论

**BLOCKED**：当前代码没有 LLM/HTTP 调用、没有 endpoint、没有 timeout/retry 配置，也没有可 mock 的网络层。无法验证“超时重试”链路；需要补充接口契约（见 §11）。

---

## 4. 验收测试清单与结果

| ID | 场景 | 前置条件 | 操作 | 预期/判定 | 结果 |
| --- | --- | --- | --- | --- | --- |
| IT-01 | 全链路正向 | 2 股票、2 Agent、黑天鹅、快照、费用 | `ConfigLoader → MarketBootstrap → SimulationRunner.run(12)`，挂全部 writer | 12 tick；所有 CSV 表头/行数/费用列一致；事件在 tick 5；leaderboard 16 列 | **PASS** |
| IT-02 | 策略异常隔离 | 一个抛异常 Agent + 一个正常 Agent | run 4 tick，挂 `CsvAgentErrorRecorder` | 异常 Agent HALTED，正常 Agent 不受影响；3 条错误行，第 3 行 halted=true | **PASS** |
| IT-03 | 黑天鹅逐标的 | 2 股票、计划 tick 2 全市场 -30% | run 2 tick，挂事件 CSV | 2 行事件；preClose 不变；跌停截断 | **PASS** |
| IT-04 | 日切撤单/T+1 | 1 Agent 持续挂 90 买、ticksPerDay=2 | run 2 tick | 活跃单 0、冻结释放、T+1=0、preClose 不变 | **PASS** |
| IT-05 | 脏数据回滚 | 已有旧表头 `orders.csv` | `new CsvOrderRecorder(file,true)` | 抛 `IOException`，原文件字节不变 | **PASS** |
| IT-06 | 自成交平仓成本 | 100 股成本 50，自成交 100@100 | 引擎直接撮合，读 `ClosedTrade` | entry=50，realizedPnl=5000 | **FAIL（DEF-001）**：entry=75，pnl=2500 |
| IT-07 | 事件监听器异常隔离 | 计划 tick 1 黑天鹅 + 抛异常 listener | `runner.run(1)` | 本 tick 继续，其他 listener 继续 | **FAIL（DEF-003）**：`IllegalStateException` 直接抛出 |
| IT-08 | 二次运行策略状态 | 风控 Agent 首轮成交、cooldown=5 | 同一 runner 连续 run 两次 | 第二轮可继续成交 | **FAIL（DEF-004）**：第二轮 trades=0，trackedFills=1 |
| IT-09 | 二次运行 CSV 一致性 | 同一 Console 会话连续模拟两次 | 菜单 8 两次 | `equity_curve` tick 严格递增、行可归属到 run | **FAIL（DEF-002）**： ticks `[1,2,3,1,2,3]` |
| IT-10 | 费用列对账 | 1 笔佣金产生 6.006 的成交 | 写 `trades.csv` 后核对 | 聚合佣金 = 买方 + 卖方（到分） | **FAIL（DEF-005）**：6.01 vs 3.00+3.00 |
| IT-11 | CSV 契约/版本 | 当前代码 + README/4A 文档 | 对比 `CsvSchemas.TRADES` 与文档 | 文档 14 列 = 实际 19 列；版本说明一致 | **FAIL（DEF-006）** |
| IT-12 | 超时/重试 | 需要 HTTP/LLM 客户端 | 注入超时/500/乱码 | 有超时阈值、重试、降级 | **BLOCKED**（无该层） |
| IT-13 | 并发撮合 | 4 线程各 100 单 | `ConcurrencyTest` | 现金/股票守恒、余额非负 | **PASS**（原有测试） |
| IT-14 | 订单拒绝/审计 | 非法价格/数量/资金 | 提交非法单 | `orders.csv` 有 REJECTED、reason；账户/订单簿不变 | **PASS**（原有测试 + 实跑） |
| IT-15 | 紧凑 LLM 快照 | compact=true、持仓/挂单/涨幅榜 | 构造 Context 调 `toLlmSnapshot` | scope=FILTERED，标的为并集，字段有限 | **PASS**（原有 `SimulationEnhancementTest`） |
| IT-16 | 指标/排行榜 | 完整 run | `Leaderboard.rank` / `leaderboard.csv` | 16 列、有限值、HALTED 状态 | **PASS**（原有测试 + IT-01） |

### 4.1 新增验收测试文件

- `src/test/java/com/trading/integration/IterationChainAcceptanceTest.java`（5 个，默认运行，全部通过）
- `src/test/java/com/trading/integration/CrossIterationProbeTest.java`（5 个缺陷探针，默认跳过；`-Dintegration.defects=true` 开启）

### 4.2 默认全量结果

```text
Tests run: 206, Failures: 0, Errors: 0, Skipped: 5
BUILD SUCCESS
```

> 196 个原有用例 + 5 个新增验收 = 201 个通过；5 个缺陷探针因系统性缺陷默认跳过。

### 4.3 缺陷探针结果

```text
-Dintegration.defects=true -Dtest=CrossIterationProbeTest
Tests run: 5, Failures: 4, Errors: 1, Skipped: 0
  selfTradeClosedPnlUsesPreTradeCost        expected 50.0 but was 75.0
  throwingEventListenerDoesNotAbortRun      IllegalStateException: listener boom
  riskCooldownDoesNotLeakAcrossRuns         expected 1 but was 0
  equityCurveTicksAreStrictlyIncreasing...  ticks [1,2,3,1,2,3]
  csvFeeColumnsReconcileExactly             expected 6.01 but was 6.0
```

---

## 5. 缺陷清单（按严重等级）

> 分级：P1 = 阻塞验收/数据错误；P2 = 需在本迭代修正；P3 = 契约/文档/精度问题。
> “归属”按“新增逻辑 / 历史遗留 / 跨迭代兼容”区分。

**分层结论**：主链路的纯单迭代功能未发现新的硬错误；下面的 P1/P2 主要是**跨迭代叠加**后暴露的契约/状态问题。DEF-003/DEF-007 带有历史迭代设计遗留，DEF-002/004/006 是 I4 输出/隔离能力接入后与 I2/I3 状态叠加产生的问题。

| ID | 类型判定 | 归属迭代 |
| --- | --- | --- |
| DEF-001 | 跨迭代组合 bug（I1 自成交 + I3A 平均成本 + I4C 平仓） | I1/I3A/I4C |
| DEF-002 | 跨迭代状态/持久化契约冲突 | I4C + I4A/I4B + Console |
| DEF-003 | 历史 I2 事件总线设计遗留，被 I4 事件落盘/UI 放大 | I2 + I4 |
| DEF-004 | 跨迭代状态契约缺失（有状态策略 vs 运行隔离） | I3A/3C + I4C |
| DEF-005 | 跨迭代数据精度契约 | I1 + I3A + I4A |
| DEF-006 | 跨迭代字段新增未升版本/未同步文档 | I3A + I4A |
| DEF-007 | 历史 I2/I3 事件语义歧义 | I2/I3 |
| DEF-008 | 文档漂移 | I4 文档 |

### DEF-001（P1）自成交平仓成本使用了“成交后”加权成本

- **现象**：账户 100 股成本 50，自成交 100 股 @100；`ClosedTrade.entryPrice=75`、`realizedPnl=2500`；正确应为 entry=50、pnl=5000。胜率、排行榜、风险止损和报告全部受影响。
- **复现**：
  ```bash
  mvn -Dintegration.defects=true -Dtest=CrossIterationProbeTest#selfTradeClosedPnlUsesPreTradeCost test
  ```
- **根因**：`MatchingEngine.execute` 先执行买方 `addBoughtShares(..., unitCost)`，之后才读取 `seller.getAverageCost`。自成交时买卖是同一个 `Account`，买方加仓已经把平均成本从 50 混合成 75。
- **归属**：**跨迭代**——I1 允许自成交 + I3A 引入平均成本 + I4C 用 `ClosedTrade` 计算胜率；不是单一策略 bug。
- **修复建议**：
  1. 在 `execute` 最前面（任何账户变更前）快照 `double sellerAverageCost = seller.getAverageCost(symbol);`；
  2. 自成交时也不要重新读取；
  3. 保留 `sellerFee` 用本笔成交的卖方费用。
- **回归**：启用探针；`ClosedTradeTest`、`MetricsCalculatorTest`、`LeaderboardMetricsTest`、全量 206。
- **代码位置**：`MatchingEngine.java:547-561`。

### DEF-002（P1）同一 Console 会话二次运行：CSV 追加但 tick 从 1 重新开始

- **现象**：菜单 8 连续跑两次 3 tick，`equity_curve` 为 `1,2,3,1,2,3`；`trades.csv` 同时包含两次 run 的成交；`orders.csv` 订单 id 跨 run 继续；`leaderboard`/内存指标只反映第二轮。CSV 无法按 tick/run 归属，二次运行时 `market_snapshot`、`agent_errors` 也会出现重复 tick。
- **复现**：
  ```text
  启动 ConsoleApp → 输入 8、3、0 → 再输入 8、3、0 → 查看 data/run_*/equity_curve_*.csv
  ```
- **根因**：
  - `SimulationRunner.run` 每次调用 `resetRunState()`，`Agent`/引擎历史清零、`market.currentTick` 归零；
  - `ConsoleApp` 只在构造时打开一次 writer，`CsvEquityCurveWriter`/`CsvMarketSnapshotWriter`/`CsvAgentErrorRecorder` 使用 append；没有 run 标识或 tick 偏移；
  - `trades.csv`/`orders.csv` 是 session 级文件，和 per-run 的 leaderboard/指标口径不一致。
- **归属**：**跨迭代**——I4C 的运行隔离 + I4A/B 的会话级 CSV + Console 单例 writer。
- **修复建议**（二选一，必须明确口径）：
  1. **推荐**：每次 run 使用独立目录/文件名（`run_<session>/r1/...` 或 `equity_curve_<runId>.csv` 的 runId 包含 run 序号），并生成 manifest；
  2. 或让 CSV 记录 `runId` 列，`resetRunState` 时重置 writer 或写入 run 分隔行；同时保证 leaderboard 与 trades 同一 run。
- **回归**：启用探针；Console 双 run 脚本；检查 tick 单调、每个 run 行数、leaderboard 与 trades 一致。
- **代码位置**：`SimulationRunner.java:129,180-194`；`ConsoleApp.java:87-128`；`CsvEquityCurveWriter.java:40-57`。

### DEF-003（P1）事件监听器抛异常会中断整个 tick / 整次 run

- **现象**：计划 tick 1 黑天鹅 + 一个抛 `IllegalStateException` 的 `MarketEventListener`，`runner.run(1)` 直接抛出 `listener boom`，后续监听器和本 tick 的 agent 决策都不执行。
- **复现**：
  ```bash
  mvn -Dintegration.defects=true -Dtest=CrossIterationProbeTest#throwingEventListenerDoesNotAbortRun test
  ```
- **根因**：`SimulationMarket.fire` 直接 `listener.onEvent(event)`，没有 try/catch；`SimulationRunner.applyScheduledBlackSwan` 在 per-agent 隔离之外。
- **归属**：**跨迭代**——I2 的事件总线 + I4 的 runner/CSV/UI 监听器接入；不是单个监听器实现问题。
- **修复建议**：
  1. `fire` 对每个 listener 捕获 `RuntimeException`，记录一次 `WARNING`（含 listener 类名），继续下一个；
  2. 可选：把失败计数暴露为指标/健康状态；
  3. 同样审视 `MatchingEngine.notifyAccepted/notifyTrades/notifyRejected`，避免引擎监听器异常反向破坏 `submitLimitOrder`。
- **回归**：启用探针；新增“坏 listener + 好 listener 都收到/不中断”测试。
- **代码位置**：`SimulationMarket.java:206-210`；`SimulationRunner.java:500-505`。

### DEF-004（P2）跨运行策略状态泄漏：风控冷却/做市 requote/网格基准

- **现象**：同一 runner 第二次 run，风控 Agent 首轮成交后 `fillTicks=1`、`lastFillTick=1` 保留；第二轮 tick 1 被 cooldown 拦截，`second trade count=0`。类似地，`MarketMakerStrategy.lastRequoteTick`、`GridStrategy.grids/lastTradedLevel/pendingByOrderId`、`RandomStrategy` 的 RNG 都不在 `Agent.resetRuntimeState()` 中重置。
- **复现**：
  ```bash
  mvn -Dintegration.defects=true -Dtest=CrossIterationProbeTest#riskCooldownDoesNotLeakAcrossRuns test
  ```
- **根因**：`Agent.resetRuntimeState` 只清 Agent 字段（status/errors/equity/lastDecide），没有策略重置契约；`RiskControlWrapper`、`MarketMakerStrategy`、`GridStrategy` 都是有状态对象。
- **归属**：**跨迭代**——I3A/3C 有状态策略 + I4C 运行隔离；不是单个策略的单测问题。
- **修复建议**：
  1. 在 `TradingStrategy` 增加 `default void resetRuntimeState() {}`；
  2. `RiskControlWrapper` 清 `fillTicks/lastFillTick/lastSeenTick`，并转发 delegate；
  3. `MarketMakerStrategy` 清 `lastRequoteTick`；
  4. `GridStrategy` 清 `grids/pendingByOrderId`；
  5. `RandomStrategy` 重新播种（保存 seed），Momentum 无状态；
  6. `Agent.resetRuntimeState()` 或 runner 统一调用。
- **回归**：启用探针；`RiskControlWrapperTest`、`GridStrategyTest`、`MarketMakerStrategyTest`、`SimulationRunIsolationTest` 增加“二轮状态”用例。
- **代码位置**：`Agent.java:200-207`；`RiskControlWrapper.java:78-84,145-148`；`MarketMakerStrategy.java:52`；`GridStrategy.java:56-57`。

### DEF-005（P3）`trades.csv` 聚合费用与逐边费用独立四舍五入，无法分毫对账

- **现象**：佣金原始总额 6.006 → 聚合列 `6.01`；逐边 3.003 → `3.00` + `3.00` = `6.00`；差 1 分。过户费同理。
- **复现**：
  ```bash
  mvn -Dintegration.defects=true -Dtest=CrossIterationProbeTest#csvFeeColumnsReconcileExactly test
  ```
- **根因**：`CsvTradeRecorder` 对每个字段分别 `CsvSupport.money()`（`%.2f`）；聚合值来自总 notional，逐边值来自各自 notional，独立取整。
- **归属**：**跨迭代**——I1 聚合费用 + I3A 逐边字段 + I4A CSV v4 格式化。
- **修复建议**：逐边列输出 3 位以上精度；或由“已取整的逐边”反算聚合；或统一用 `long` 分。必须明确财务对账口径。
- **回归**：探针；`CsvPersistenceTest` 增加“聚合=逐边”用例。
- **代码位置**：`CsvTradeRecorder.java:41-60`；`CsvSchemas.TRADES:48-53`。

### DEF-006（P2）CSV 契约版本/文档与实际 `trades.csv` 不一致

- **现象**：`CsvSchemas.TRADES` 实际 19 列；README 第 477 行仍写 14 列；`docs/iteration-4A` 第 132 行写“`trades.csv` 列顺序未变”；`SCHEMA_VERSION` 仍为 4。严格按表头校验的下游会失败。
- **根因**：I3A/后续加入逐边费用字段，I4A 冻结 v4 契约时未更新 trades 的版本/文档；README 输出树也只列了 4 类文件（缺 `agent_errors/market_snapshot/equity_curve`）。
- **归属**：**跨迭代契约/文档**——I1 成交列 + I3A 逐边字段 + I4A 版本冻结。
- **兼容风险**：`CsvWriter` 在 append 模式会严格校验表头；旧的 14 列 `trades.csv`（以及旧 11 列 orders / 旧 8 列 leaderboard / 旧 4 列 events）**不能直接追加**，会抛 `IOException`。这是“防止写坏文件”的安全行为，但升级/续写必须提供迁移或新文件策略。
- **修复建议**：
  1. 确认 canonical schema 是 19 列还是 14 列；
  2. 若是 19，`SCHEMA_VERSION=5`（或单独的 `TRADES_SCHEMA_VERSION`），更新 README、I4A 文档、表头契约测试；
  3. 若坚持 14，删掉逐边列，把逐边明细放到单独文件；
  4. 更新 README 输出文件树/测试数；
  5. 提供旧文件迁移说明：推荐每次运行新建目录/文件，不做原地 append。
- **回归**：`CsvSchemas` 表头测试；append 兼容测试；文档对比检查。
- **代码位置**：`CsvSchemas.java:23,48-53`；`README.md:477`；`docs/iteration-4A-csv-contract-params.md:132`。

### DEF-007（P3）`appliedPercent` 以 lastPrice 而非 preClose 为基准

- **现象**：AAPL preClose=100、冲击前 lastPrice 可能已变为 100.10；请求 -20% 被跌停 90 截断，`events.csv` 的 appliedPercent 为 `-10.0899`，而文档示例期待 `-10.0000`。用户会误以为“跌停幅度不是 10%”。
- **根因**：`MatchingEngine.applyPriceShock` 用 `(newPrice - previousLastPrice) / previousLastPrice` 计算 applied。
- **归属**：I2/I3 事件语义；不是撮合 bug，但与 I4 的逐标的实际幅度契约有歧义。
- **修复建议**：明确 applied 口径；若面向“涨跌停幅度”，改为 `(newPrice - preClose)/preClose`；若面向“本次冲击实际价格变化”，保留并补 `previousPrice` 字段/文档。
- **回归**：事件测试覆盖 preClose=100、lastPrice≠100 的场景。

### DEF-008（P3）文档/测试基线漂移

- README 第 49/436/503 行仍写 196 个用例；当前默认是 201 通过 + 5 跳过。
- README 输出树只列 `orders/trades/events/leaderboard`，未列 3 个新文件；第 504 行“四类 CSV”也不准确。
- `docs/iteration-4A` 与 README 对 `trades.csv` 的描述落后于代码。
- **归属**：文档问题，不是运行时 bug；但会影响验收/下游集成。
- **修复**：在修复 DEF-006 时一并更新。

---

## 6. 跨迭代兼容性矩阵

| 契约 | 迭代来源 | 变更 | 兼容性判断 | 处理 |
| --- | --- | --- | --- | --- |
| `AppConfig` 构造器 | I1→I2/3/4 | 多次新增重载，旧签名保留 | 源码兼容 | 无需改 |
| `AgentConfig` 构造器 | I1→I2/3A/4A/4B | 新增间隔/风控/参数/错误阈值；旧构造器默认 | 源码兼容 | 无需改 |
| `TradingStrategy` | I2/I3C/I4 | 新增 `decideAll`、`shouldCancelOwnOrders` 默认方法 | 源码/二进制兼容 | 新增 `resetRuntimeState` 默认方法即可修 DEF-004 |
| `MatchingEngineListener` | I1/I4A | 新增 `onOrderRejected` 默认方法 | 兼容 | 建议隔离异常 |
| `MatchingEngine.submitLimitOrder` | I1/I4A | 新增 rationale 重载；旧签名保留；拒绝也占 id | 兼容但 id 语义变化 | 文档明确 |
| `Trade` | I1/I3A | 新增聚合+逐边费用字段；旧构造器保留 | 源码兼容；CSV 表头不兼容 | 升 schema 版本 |
| `LeaderboardRow` | I1/I4C | 新增 8 字段；旧构造器保留 | 源码兼容；CSV 16 列 | 旧列顺序保持 |
| `MarketEvent` | I2/I4 | 新增 requested/applied；`getChangePercent` 兼容 | 兼容 | 明确 applied 口径 |
| `orders.csv` | I1/I4A | 末尾加 `rationale` | 前 11 列兼容 | 严格表头需更新 |
| `trades.csv` | I1/I3A | 末尾加 5 列逐边费用 | 前 14 列兼容，**表头严格不兼容** | DEF-005/006 |
| `leaderboard.csv` | I1/I4C | 末尾加 8 列 | 前 8 列兼容 | 严格表头需更新 |
| `events.csv` | I2/I4 | 4→5 列，按标的分行 | 前缀兼容；行数语义变化 | 下游需适配 |
| `market_snapshot/equity_curve` | I4B/I4C | 新文件 | 新契约 | 无旧兼容 |
| `SimulationRunner.run` | I4C | 每次 run 重置引擎/Agent 历史，但保留账户/挂单 | **语义变化** | 明确是否允许同 runner 双 run |
| 策略状态 | I3A/3C | 有状态对象跨 run 保留 | **不兼容** | DEF-004 |

---

## 7. 跨迭代典型问题排查记录

| 类别 | 检查点 | 结果 |
| --- | --- | --- |
| 接口契约不兼容 | `trades.csv` 14→19、`events.csv` 4→5、`leaderboard` 8→16 | **发现 DEF-006**；其余为前缀追加 |
| 字段新增/删除 | `Trade` 聚合/逐边、`Order.rationale`、`Agent` 错误字段 | 未发现删除；`trades` 文档未同步 |
| 类型不匹配 | CSV 数值/时间格式、`Map<String,Object>` LLM 快照、枚举 `Agent.Status` | 全量编译/测试通过；未发现 |
| 状态不同步 | 二次 run 的内存历史 vs CSV、策略状态 vs Agent 重置 | **发现 DEF-002/004** |
| 回调丢失 | 事件 listener 抛异常、引擎 listener 抛异常、`SimulationCallback` 抛异常 | **发现 DEF-003**；引擎/回调仍有风险 |
| 事务断裂 | 引擎成交原子性、CSV 写失败、订单拒绝 | 引擎原子性通过；CSV 失败只告警，会留下不完整审计（风险） |
| 缓存不一致 | `StrategyContext` 快照、`SimulationConfig` 缓存、`priceHistory` | 主链路一致；策略内部状态跨 run 不一致（DEF-004） |
| 错误码透传 | `TradingException.Reason`→`OrderRejection`→CSV/Decision | 正常；listener 异常会覆盖原异常（风险） |
| 循环调用 | 事件总线重入、listener 回调引擎、风控转发 | 未观察到实际循环；`triggerBlackSwan` 持有 market 锁回调，存在重入风险 |
| 资源抢占 | 引擎单锁、CSV synchronized、market synchronized | `ConcurrencyTest` 通过；无超时/背压（风险） |

---

## 8. 风险点清单

| 风险 | 级别 | 影响 | 兜底/建议 |
| --- | --- | --- | --- |
| DEF-001 自成交平仓成本 | P1 | 胜率/排行榜/报告错误 | 修 `execute` 成本快照；报告注明自成交口径 |
| DEF-002 二次运行 CSV 混写 | P1 | 审计/图表/对账不可用 | 每 run 独立文件或 runId；禁止同会话直接双 run |
| DEF-003 事件 listener 异常 | P1 | 黑天鹅 tick 直接中断 | 逐 listener try/catch；关键路径只保留可靠 writer |
| DEF-004 策略状态跨 run | P2 | 第二轮冷却/网格/requote 错误 | 增加 `resetRuntimeState` 契约 |
| DEF-005/006 契约与精度 | P2/P3 | 下游解析/对账差 1 分 | 冻结 schema、升版本、统一分精度 |
| 无 LLM HTTP 超时/重试 | P1（若验收要求） | 无法验证“超时重试/降级” | 补 HttpClient/JSON/超时/重试/fallback；当前只有快照 |
| CSV 写失败只告警 | P2 | 成交存在但日志缺失 | 监控 writer 失败计数；关键审计用独立进程/落盘队列 |
| 单线程 runner + 单引擎锁 | P2 | 大规模/多 Agent 吞吐受限 | 保持单线程正确性；压测后再分段锁 |
| 无 git/PR 历史 | P2（课程要求） | 无法核查提交/PR/AI 归属 | 初始化 git，按 §11 课程要求补 PR |
| 文档漂移 | P3 | 验收/下游误读 | 修 DEF-006/008 |

---

## 9. 调试辅助指令（可直接下发给对应 Agent）

### 9.0 日志埋点与变量快照清单

| 缺陷 | 建议埋点 | 变量快照 |
| --- | --- | --- |
| DEF-001 | `MatchingEngine.execute` 入口/出口各一行：`tradeId`, `buyer`, `seller`, `symbol`, `qty`, `buyOrder.price`, `sellOrder.price` | 交易前 `seller.getAverageCost(symbol)`、`seller.getTotalShares(symbol)`；买方加仓后 `buyer.getAverageCosts()`；`ClosedTrade.entryPrice/realizedPnl` |
| DEF-002 | `SimulationRunner.resetRunState` 打印 run 序号、`market.currentTick`、`engine.getTradeCount()`；每个 writer 打印目标文件与当前 tick | 同一次 Console 会话的 `equity_curve` 全部 tick、`trades.csv` 全部行、`leaderboard` 当前 run 的 metrics |
| DEF-003 | `SimulationMarket.fire` 打印 `event`, listener 类名、异常类/消息/堆栈；成功/失败 listener 数 | 事件前 `market.getCurrentTick()`、`engine.getLastPrices()`；事件后 lastPrice/preClose |
| DEF-004 | `Agent.resetRuntimeState` 打印 agent、strategy 类；策略 `decideAll` 打印 `tick`, `fillTicks.size`, `lastFillTick` | `RiskControlWrapper.getTrackedFillCount()`、`MarketMakerStrategy.lastRequoteTick`、`GridStrategy` 的 grid base/lastTradedLevel（需临时 debug getter） |
| DEF-005/006 | `CsvTradeRecorder` 打印聚合/逐边原始 double 与格式化字符串；`CsvSchemas.TRADES` 与 README 表头对比 | 原始 `Trade.getCommission()/getBuyerCommission()/getSellerCommission()`、`getTransferFee()`；文件表头第一行 |

### Prompt A：修 DEF-001（引擎成本基准）

```text
【角色】Java 撮合引擎修复 Agent
【范围】只允许改 com.trading.engine.MatchingEngine#execute 及其必要测试；不要改 while 主循环、费用公式、涨跌停、T+1。
【现象】账户 100 股成本 50，自成交 100@100 后 ClosedTrade.entryPrice=75、realizedPnl=2500；应为 50/5000。
【复现】把 CrossIterationProbeTest#selfTradeClosedPnlUsesPreTradeCost 的 @EnabledIfSystemProperty 临时打开，或运行：
  mvn -Dintegration.defects=true -Dtest=CrossIterationProbeTest#selfTradeClosedPnlUsesPreTradeCost test
【定位】MatchingEngine.java 547-561：先 buyer.addBoughtShares 再读 seller.getAverageCost；自成交时同一 Account 成本被混合。
【要求】
1. 在 execute 一开始、任何账户变更前快照卖方平均成本；
2. 保证非自成交、部分成交、带费用场景不变；
3. 用 System.out/断点记录 sellerAverageCostBefore、buyerUnitCost、closedTrade；
4. 输出 diff + 运行 ClosedTradeTest、MetricsCalculatorTest、全量 206 测试。
【验收】探针 PASS；原 196 用例全 PASS；无新增警告。
```

### Prompt B：修 DEF-002（CSV 运行隔离）

```text
【角色】Runner/CSV 集成修复 Agent
【范围】SimulationRunner / ConsoleApp / CsvEquityCurveWriter / CsvMarketSnapshotWriter / CsvAgentErrorRecorder / CsvTradeRecorder；不要改策略和撮合。
【现象】同一 Console 会话跑两次 3 tick，equity_curve 出现 tick [1,2,3,1,2,3]；trades/orders 混合两次 run，leaderboard 只反映第二次。
【复现】启动 ConsoleApp，输入 8/3/0 两次，检查 data/run_*/equity_curve_*.csv。
【决策要求】先确认“会话级日志”还是“run 级日志”：
  A. 推荐：每次 run 独立子目录/文件，文件名含 run 序号，leaderboard 与 trades 同 run；
  B. 或 CSV 增加 runId 列/分隔行，不允许重复 tick 无标识。
【要求】不要只改 writer 的 append 开关导致第一次 run 数据丢失；给出旧数据迁移说明；补充双 run 验收测试。
【验收】tick 严格递增；每个 run 行数正确；leaderboard 与 trades 同 run；全量测试 PASS。
```

### Prompt C：修 DEF-003（事件总线隔离）

```text
【角色】事件总线/仿真稳健性 Agent
【范围】SimulationMarket#fire/triggerBlackSwan/applyMacroShock；可选 MatchingEngine notify*。
【现象】tick 1 黑天鹅 + 抛异常 listener，runner.run(1) 直接抛 IllegalStateException，tick 中断。
【复现】mvn -Dintegration.defects=true -Dtest=CrossIterationProbeTest#throwingEventListenerDoesNotAbortRun test
【要求】
1. 每个 listener 单独 try/catch(RuntimeException)，打印一次含 listener 类名的 WARNING；
2. 继续调用后续 listener 和本 tick agent 决策；
3. 增加“坏 listener + 好 listener 都收到”的测试；
4. 评估是否同样隔离 MatchingEngineListener；若是，保证 TradingException 原错误码不被覆盖。
【验收】探针 PASS；原有事件/CSV/控制台测试全 PASS。
```

### Prompt D：修 DEF-004（策略运行态重置）

```text
【角色】策略生命周期 Agent
【范围】TradingStrategy、RiskControlWrapper、GridStrategy、MarketMakerStrategy、RandomStrategy、Agent、SimulationRunner；不要改策略交易语义。
【现象】同一 runner 第二轮：风控 cooldown 仍拦截；做市 requote/网格 base/pending/Random RNG 跨 run 保留。
【复现】mvn -Dintegration.defects=true -Dtest=CrossIterationProbeTest#riskCooldownDoesNotLeakAcrossRuns test
【要求】
1. 增加 default void resetRuntimeState()（或 Resettable 接口）；
2. RiskControlWrapper 清 fillTicks/lastFillTick/lastSeenTick，并转发 delegate；
3. MarketMaker 清 lastRequoteTick；Grid 清 grids/pendingByOrderId；Random 重新播种；
4. Agent.resetRuntimeState 或 runner 统一调用；
5. 说明“账户/持仓/挂单保留、策略内部状态重置”的语义。
【验收】探针 PASS；RiskControlWrapper/Grid/MarketMaker/SimulationRunIsolation 全 PASS。
```

### Prompt E：修 DEF-005/006（CSV 契约与费用精度）

```text
【角色】CSV 契约 Agent
【范围】CsvSchemas、CsvTradeRecorder、Trade、README、docs/iteration-4A、CsvPersistenceTest。
【现象】实际 trades.csv 19 列，README 写 14 列；SCHEMA_VERSION=4；聚合佣金 6.01 vs 逐边 3.00+3.00=6.00。
【要求】
1. 先确认 canonical 19 列；若确认，升 SCHEMA_VERSION/TRADES_SCHEMA_VERSION 并更新全部文档；
2. 逐边列提高精度（>=3 位）或由逐边反算聚合，保证到分对账；
3. 保留前 14 列顺序；新增列只追加；
4. 补 header 严格校验测试与聚合=逐边测试；
5. 更新 README 输出树/测试数。
【验收】CsvPersistenceTest/CsvWriterTest 全 PASS；探针 PASS；下游示例解析通过。
```

---

## 10. 回归测试集与一键执行

### 10.1 默认回归（当前绿）

```bash
mvn -B -ntp -Dmaven.repo.local=..\.m2repo test
```

预期：

```text
Tests run: 206, Failures: 0, Errors: 0, Skipped: 5
```

### 10.2 缺陷门禁（修完后必须绿）

```bash
mvn -B -ntp -Dmaven.repo.local=..\.m2repo \
    -Dintegration.defects=true \
    -Dtest=CrossIterationProbeTest test
```

当前基线（修复前）：

```text
Tests run: 5, Failures: 4, Errors: 1
```

修复后预期：

```text
Tests run: 5, Failures: 0, Errors: 0
```

### 10.3 受影响链路与测试映射

| 受影响链路 | 必跑测试 |
| --- | --- |
| 自成交/成本/胜率/排行榜 | `CrossIterationProbeTest#selfTrade...`、`ClosedTradeTest`、`MetricsCalculatorTest`、`LeaderboardMetricsTest` |
| 二次运行/CSV | `CrossIterationProbeTest#equityCurve...`、`SimulationRunIsolationTest`、`CsvEquityCurveWriterTest`、`ConsoleSessionFileTest` |
| 事件总线/黑天鹅 | `CrossIterationProbeTest#throwingEventListener...`、`SimulationEnhancementTest`、`CsvEventRecorderTest` |
| 策略状态/风控 | `CrossIterationProbeTest#riskCooldown...`、`RiskControlWrapperTest`、`GridStrategyTest`、`MarketMakerStrategyTest` |
| CSV 契约/费用 | `CrossIterationProbeTest#csvFeeColumns...`、`CsvPersistenceTest`、`CsvWriterTest` |
| 全链路 | `IterationChainAcceptanceTest`、`SimulationRunnerTest`、`AgentErrorIsolationTest` |

### 10.4 一键脚本

`tools/run-regression.ps1`：

```powershell
# 默认：全量测试 + 缺陷门禁 + 打包后 CLI 冒烟
powershell -NoProfile -ExecutionPolicy Bypass -File tools\run-regression.ps1

# 只跑缺陷门禁
powershell -NoProfile -ExecutionPolicy Bypass -File tools\run-regression.ps1 -DefectsOnly

# 当前已知缺陷未修时，跳过门禁只跑绿基线
powershell -NoProfile -ExecutionPolicy Bypass -File tools\run-regression.ps1 -SkipDefects
```

脚本参数：

- `-JavaHome`：默认 `D:\JAVA\JDK-17`
- `-Maven`：默认 IDEA bundled maven 的 `mvn.cmd`
- `-Repo`：默认项目上一级 `.m2repo`

**Gate 通过标准**：默认 206/0/0/5 skipped（修复后 206/0/0/0）且缺陷门禁 5/0/0，CLI `--simulate` 退出码 0。

---

## 11. 需要补充的信息清单

1. **迭代 2–4 的正式验收记录/接口变更单**：现有 `docs/iteration-*` 是开发说明，不是评审通过的契约；需要确认 `trades.csv` 以 14 列还是 19 列为 canonical。
2. **LLM/HTTP 契约**：当前没有 endpoint、请求体、超时（建议 5s）、重试次数（建议 2）、降级策略（HOLD/Random）；如果“超时重试”是验收项，需要先补实现或明确为不在本轮范围。
3. **多 run 语义**：同一 Console 会话的两次模拟，是“同一会话累计日志”还是“两次独立实验”？决定 DEF-002 的修法。
4. **策略状态跨 run 语义**：冷却、网格基准、做市 requote、随机种子是否应重置？建议重置，但需产品确认。
5. **`appliedPercent` 口径**：相对 preClose 还是相对冲击前 lastPrice？
6. **`SCHEMA_VERSION` 规则**：新增列是否必须升版本？当前 19 列仍标 v4。
7. **git/PR 记录**：当前目录没有 `.git`，无法核查课程要求的提交历史/PR/AI 归属；需要初始化仓库或提供远程 URL。
8. **是否需要 Web/HTTP API**：当前“API/消息交互”仅为进程内 Java 接口 + 事件总线；若验收要求 REST/WebSocket，需要额外实现与测试。

---

## 12. 最终验收建议

1. 先修 **DEF-001/002/003**，再跑缺陷门禁；这三项直接影响数据正确性与运行稳定性。
2. 同批修 **DEF-004/006**，保证二次运行和外部 CSV 消费可用。
3. **DEF-005/007/008** 作为 P3 在同一 PR 收尾，避免下游对账/文档问题。
4. 修复后把 5 个探针作为永久回归门禁；`mvn test` + `-Dintegration.defects=true` 双绿才算通过。
5. 如果本轮必须交付“无 LLM 超时/重试”的版本，请在验收说明中明确该项为 **NOT IMPLEMENTED / OUT OF SCOPE**，不要标记为通过。
