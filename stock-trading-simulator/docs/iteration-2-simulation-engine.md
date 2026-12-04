# 迭代二：仿真模拟引擎能力增强（变更说明）

> **后续修订提示**：迭代三已调整本文件的若干行为：
> - 撤单开关改为支持单 Agent 覆盖（见 `iteration-3-agent-context-blackswan.md`）；
> - 黑天鹅不再修改 `preClose`，冲击价被截断在当日涨跌停内；
> - LLM 快照改为全市场统一结构，不再只返回目标股票；
> - 支持 `blackswan.events` 多事件配置。
> 迭代四进一步：`events.csv` 改为逐标的 5 列（请求/实际幅度），新增 `llm.snapshot.compact` 大标的裁剪开关；
> 当前行为以 [iteration-4-llm-snapshot-events.md](iteration-4-llm-snapshot-events.md) 与代码为准。

> 对应需求：【迭代板块 2：仿真模拟引擎能力增强】
> 前提：A 股涨跌停、整手、T+1、日切、费用已完成；本次不改撮合核心逻辑。
> 目标：差异化决策节奏、黑天鹅/宏观冲击注入、可开关的决策前撤单、低 token 的策略上下文。

---

## 1. 硬约束与落实方式

| 硬约束 | 落实 |
| --- | --- |
| 配置只在启动阶段加载 | `ConfigLoader` 一次性解析为 `AppConfig` / `AgentConfig`；`MarketBootstrap` 生成运行时 `Agent` 与 `SimulationConfig` |
| tick 循环禁止读取配置文件/properties | `SimulationRunner` 构造时缓存 `SimulationConfig`、`List<Agent>`、`List<String> symbols`；循环只读这些内存对象 |
| 决策间隔、撤单开关常驻内存 | `Agent` 持有 `decideIntervalTick`、`lastDecideTick`、`cancelBeforeDecide`；启动时从全局配置写入 |
| 不支持运行时热更 | 没有重新加载入口；修改配置必须重启仿真 |
| LLM 上下文精简 | 盘口最多 3 档、价格历史最多 8 个；迭代三起 `toLlmSnapshot()` 输出全市场紧凑报价（best bid/ask + 最近 5 价），不再只返回目标股票 |
| 事件日志不夹带行情快照 | `events.csv` 只有 `tick,eventType,symbol,changePercent` 四列 |

---

## 2. 新增/修改文件

### 新增

| 文件 | 作用 |
| --- | --- |
| `simulation/Agent.java` | 运行时智能体：配置、策略、决策间隔、上次决策 tick、撤单开关 |
| `simulation/SimulationConfig.java` | 启动时缓存的仿真参数（日长、历史/盘口上限、黑天鹅计划、费率、随机种子） |
| `config/BlackSwanPlan.java` | 自动黑天鹅计划（tick、标的、涨跌幅） |
| `event/MarketEvent.java` | 事件值对象（tick、type、symbol、changePercent） |
| `event/MarketEventType.java` | `BLACK_SWAN` / `MACRO_SHOCK` |
| `event/MarketEventListener.java` | 事件监听器函数式接口，供 CSV / GUI 使用 |
| `io/CsvEventRecorder.java` | 四列事件 CSV |
| `docs/iteration-2-simulation-engine.md` | 本说明 |

### 修改

| 文件 | 修改内容 |
| --- | --- |
| `config/AgentConfig.java` | 新增 `decideIntervalTick` |
| `config/AppConfig.java` | 新增 `cancelBeforeDecide`、`BlackSwanPlan` |
| `config/ConfigLoader.java` | 解析每 agent 决策间隔、每 agent 覆盖项、撤单开关、黑天鹅计划 |
| `resources/config.properties` | 新增决策间隔、撤单开关、黑天鹅配置 |
| `simulation/MarketBootstrap.java` | 构建 `Agent` 时注入撤单开关，返回 `SimulationMarket` |
| `simulation/SimulationMarket.java` | Agent 运行时映射；`triggerBlackSwan` / `applyMacroShock`；事件总线；当前 tick |
| `simulation/SimulationRunner.java` | 决策间隔、跳过时保留挂单、决策前撤单、自动黑天鹅、缓存参数、紧凑上下文 |
| `simulation/Decision.java` | 新增 `skipped` 状态，区分 IDLE 与 HOLD/下单 |
| `strategy/StrategyContext.java` | 新增 `activeOrderIds`、`toLlmSnapshot()`、可用持仓/净值访问（迭代三改为全市场快照） |
| `engine/MatchingEngine.java` | `applyPriceShock(symbol, pct)`：迭代三起只改 lastPrice 并按涨跌停截断，挂单不动 |
| `ui/console/ConsoleApp.java` | 事件日志、事件播报、菜单 11/12、IDLE 显示 |

---

## 3. 新增配置

```properties
# 每个 agent 的独立决策间隔，按 Human_1..n / AI_1..n 顺序循环分配
agent.human.decide.interval.ticks=1,2
agent.ai.decide.interval.ticks=1,2,3

# 可选：覆盖单个 agent 的间隔
# agent.Human_1.decide.interval.ticks=4

# 决策前撤销本人全部活跃挂单（全局默认，启动时写入每个 Agent）
strategy.cancel.before.decide=false

# 自动黑天鹅事件；tick=0 关闭
blackswan.tick=0
blackswan.symbol=TSLA
blackswan.change.percent=-8.0
```

说明：

- `decideIntervalTick` 必须 ≥ 1；列表短于 agent 数量时循环复用。
- `blackswan.symbol` 留空、写 `ALL` 或 `*` 表示全市场。
- `blackswan.tick > 0` 时 `blackswan.change.percent` 不能为 0，且必须 > -100。
- `strategy.cancel.before.decide` 会在 `MarketBootstrap` 启动时复制到每个 `Agent`；之后不再读文件。

---

## 4. 机制说明

### 4.1 独立决策间隔

`Agent` 初始 `lastDecideTick = 0`。每个 tick：

```text
if (tick - lastDecideTick >= decideIntervalTick):
    lastDecideTick = tick
    可选：撤销本人全部活跃挂单
    构造 StrategyContext
    调用 strategy.decide()
else:
    跳过；不调用策略、不撤单
```

- 首次决策发生在 `tick == decideIntervalTick`。例如间隔 3 的 agent 在 tick 3、6、9... 决策。
- 跳过决策不会影响已有挂单；订单继续参与撮合。
- `decideIntervalTick` 同时就是 LLM 的限流：没有额外的 timer/限速文件。

### 4.2 决策前撤单

- 开关：`strategy.cancel.before.decide`。
- 决策 tick 上，runner 先 `engine.getActiveOrders(agentId)`，逐一 `cancelOrder`，再构造上下文并调用策略。
- 撤单失败（例如已被成交）会被忽略；撤单事件进入 `orders.csv`。
- `StrategyContext.getActiveOrderIds()` 返回决策时的活跃订单 id；开关开启时该列表通常为空，关闭时可看到旧单。

### 4.3 黑天鹅 / 宏观冲击

```java
MarketEvent triggerBlackSwan(String symbol, double priceChangePercent)
MarketEvent applyMacroShock(double priceChangePercent)
```

- `symbol == null` 表示全部股票；`applyMacroShock` 固定作用于全部股票。
- 引擎 `applyPriceShock` 只修改 `lastPrice`。**迭代三起不再修改 `preClose`**：preClose 当日固定，冲击价被截断在当日涨跌停内。
- 订单簿与所有挂单**不清理**，继续按原价格参与撮合。
- 自动事件：runner 在 `tick == blackswan.tick` 的**决策前**调用 `triggerBlackSwan`，使本 tick 的策略能看到跳空后的价格。
- 事件通过 `SimulationMarket` 广播；`ConsoleApp` 打印并写入 `events.csv`；GUI 可调用同一 API 并注册 `MarketEventListener`。

### 4.4 事件日志

```text
tick,eventType,symbol,changePercent
5,BLACK_SWAN,TSLA,-8.0000
6,MACRO_SHOCK,ALL,-3.0000
```

不记录价格快照、盘口、账户或订单明细。

### 4.5 低 token 上下文

- `SimulationConfig.HISTORY_LIMIT = 8`，`DEPTH_LEVELS = 3`；runner 只把这么多数据放进上下文。
- `StrategyContext` 仍然包含全市场的最新价（3 个数字）与每只股票的有限盘口/历史，供本地策略选标的；它不包含完整订单簿、成交流水或日志。
- **迭代三起** `toLlmSnapshot()` 改为全市场统一结构，每只股票输出：
  - `last`, `changePercent`, `limitUp`, `limitDown`
  - `bestBid`, `bestAsk`
  - 最近最多 5 个价格
- 不再输出多档 `bids/asks`、不再只聚焦单一目标股票；所有 Agent 信息集一致。

---

## 5. 测试变更

### 原有测试

| 测试类 | 调整 |
| --- | --- |
| `SimulationRunnerTest` | 原有 4 个用例保持通过；由于默认每 agent 间隔不同，成交笔数变化，但现金-费用守恒、日切、可复现断言不变 |
| `ConfigLoaderTest` | 内置配置断言新增每 agent 间隔（1,2 / 1,2,3）、撤单开关、黑天鹅默认关闭 |
| 其他撮合/账户/费用/CSV 测试 | 不受影响，继续通过 |

### 新增测试

| 测试类 / 用例 | 覆盖 |
| --- | --- |
| `SimulationEnhancementTest.decisionIntervalSkipsTicks` | 间隔 3 的 agent 只在 tick 3、6 调用策略 |
| `...skippedDecisionKeepsRestingOrder` | 跳过决策时挂单仍活跃 |
| `...cancelBeforeDecideRepricesOwnOrders` | 决策前撤旧单、下一 tick 只保留新单 |
| `...contextExposesOwnActiveOrderIds` | 上下文能读到自己的活跃 orderId |
| `...priceShockKeepsOrderBook` | 跳空后 lastPrice/preClose 关系、挂单保留、涨跌停截断 |
| `...marketBroadcastsEvents` | 黑天鹅/宏观事件字段与广播 |
| `...scheduledBlackSwanFires` | 配置 tick 自动触发 |
| `...llmSnapshotIsCompact` | 全市场快照、≤5 价格、无多档盘口字段 |
| `CsvEventRecorderTest.eventLogHasOnlyKeyFields` | 事件 CSV 四列 |
| `ConfigLoaderTest.*`（新增 5 个） | 间隔、覆盖项、非法间隔、撤单开关、黑天鹅配置 |

最终（迭代二完成时 62 个；迭代三后为 67 个）：

```text
Tests run: 67, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

---

## 6. 设计假设与待确认事项

1. **首次决策 tick**：`lastDecideTick` 初始为 0，因此间隔 3 的 agent 首次在 tick 3 决策。如果希望“所有 agent 在 tick 1 先决策一次”，把初始值改为 `1 - interval` 即可。
2. **黑天鹅的 preClose**：迭代三起 preClose 当日固定，冲击价截断到当日涨跌停；详见迭代三文档。
3. **撤单开关粒度**：迭代三起支持单 Agent 覆盖。当前全局默认仍作为未配置 Agent 的兜底。
4. **自动黑天鹅数量**：当前支持旧单事件和 `blackswan.events` 多事件，启动时全部缓存。
5. **目标股票选择**：迭代三起取消 target-only 视图，全部 Agent 共享全市场行情。
