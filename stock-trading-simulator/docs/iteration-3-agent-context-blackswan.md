# 迭代三：单 Agent 撤单、全市场统一 Context、涨跌停内黑天鹅（变更说明）

> **后续修订提示**：迭代四已调整事件日志与 LLM 快照开关：
> - `events.csv` 改为逐标的 5 列：`tick,eventType,symbol,changePercent,appliedPercent`；
> - 新增 `llm.snapshot.compact` / `llm.snapshot.top.gainers` 大标的场景裁剪开关；
> - 单 Agent 撤单继续使用扁平 key `agent.{AgentId}.cancelBeforeDecide`。
> 当前行为以 [iteration-4-llm-snapshot-events.md](iteration-4-llm-snapshot-events.md) 与代码为准。

> 对应需求：【全局通用约束 + 需求 1/2/3】
> 目标：降低 IO 与 LLM token 开销；统一所有 Agent 的信息集；让黑天鹅冲击严格服从 A 股当日涨跌停制度；保持撮合、费用、T+1、自成交、100 股整手等板块 1 规则不变。

---

## 1. 全局约束落实

| 约束 | 落实 |
| --- | --- |
| 配置只在初始化阶段解析 | `ConfigLoader` 一次解析为 `AppConfig` / `AgentConfig`；`MarketBootstrap` 生成 `Agent`、`SimulationConfig`；tick 循环不读 properties |
| 禁止 tick 内重复遍历标的/文件 | runner 构造时缓存 `List<String> symbols`、`List<Agent>`、`SimulationConfig` |
| LLM 快照只保留业务字段 | `toLlmSnapshot()` 只含账户关键值 + 每只股票 last/change/limit/bestBid/bestAsk/最近 5 价；不含多档盘口、成交/日志 |
| 精简日志 | 正常运行不输出新日志；黑天鹅被涨跌停截断时只输出一行 `WARNING` |
| 序列化兼容 | `trades.csv` 不变；`orders.csv` 在迭代 4A 末尾追加 `rationale`；迭代四起 `events.csv` 为逐标的 5 列（保留旧 4 列前缀） |
| 不改撮合/规则核心 | 未改 `match` 主循环、涨跌停校验、T+1、费用、自成交、100 股整手；仅扩展 `applyPriceShock` 的价格计算 |
| 可复现 | 默认配置不开启单 Agent 撤单差异与黑天鹅；同一 seed 的 agent 顺序、撮合、结算不变 |

---

## 2. 需求 1：单 Agent 撤单开关

### 2.1 配置

全局默认仍为：

```properties
strategy.cancel.before.decide=false
```

单个 Agent 可覆盖：

```properties
agent.Human_1.cancelBeforeDecide=true
agent.AI_1.cancelBeforeDecide=false
# 兼容别名
agent.Human_2.cancel.before.decide=true
```

- 未配置的 Agent 自动继承全局值，旧配置文件无需修改。
- 所有 `agent.<ID>.*` 覆盖在启动阶段解析，解析结果写入 `AgentConfig`，再由 `Agent` 缓存为 final 字段。
- 支持混合生态：同一仿真中可同时存在“每次决策清挂单”和“持续保留挂单”的交易者。

### 2.2 执行

- `SimulationRunner` 在决策 tick 读取 `Agent.isCancelBeforeDecide()`（内存字段）。
- true：撤销该 Agent 名下全部活跃挂单，再构造 Context 并调用策略。
- false：保留全部历史挂单，直接构造 Context 并调用策略。
- 跳过决策的 tick 不撤单、不调用策略。
- 撤单仍走原 `cancelOrder`，释放冻结、写 `orders.csv`。

---

## 3. 需求 2：全市场统一 Context

### 3.1 信息集

`StrategyContext` 对所有 Agent 提供同一份全市场公开行情：

- 全部股票的最新价 `getLastPrices()`；
- 每只股票的涨跌停区间 `getPriceBands()`；
- 每只股票的有限盘口 `getDepths()`（runner 上限 3 档/边）；
- 每只股票最近价格 `getPriceHistory()`（runner 上限 8 个）；
- 本 Agent 账户、可用持仓、活跃 orderId。

Random 策略继续随机选股；Momentum 继续按全市场动量选股；未来 LLM 可基于同一结构自主选择任意标的、组合交易。
`TradingStrategy` 新增向后兼容的 `decideAll(StrategyContext)` 批量钩子：
默认返回单个 `decide()` 结果，LLM/组合策略可覆盖它，在同一决策 tick 对多只标的分别下单。

### 3.2 LLM 快照

`toLlmSnapshot()` 不再只返回目标股票，而是返回全市场统一结构：

```json
{
  "agent": "AI_1",
  "tick": 12,
  "cash": 20454.0,
  "equity": 50000.0,
  "availableHoldings": {"AAPL": 100},
  "activeOrderIds": [3],
  "market": {
    "AAPL": {
      "last": 175.5,
      "changePercent": 0.0,
      "limitUp": 193.05,
      "limitDown": 157.95,
      "bestBid": 175.49,
      "bestAsk": 175.51,
      "recentPrices": [175.2, 175.3, 175.4, 175.5, 175.5]
    }
  }
}
```

- 覆盖全部标的，LLM 可自主选股。
- 裁剪掉多档 `bids/asks` 明细，只留最优买卖价与最近 5 个价格，控制 token。
- 结构对齐本地策略读取的 `lastPrices/depth/history`，LLM 侧解析代码可直接映射到同一套行情对象。

### 3.3 绩效对比说明

由于所有 Agent 都拥有全市场公开行情，绩效差异来自**选股、择时、挂单/撤单、仓位管理**等综合交易能力，而不是“谁能看到更多数据”。文档中的对比结论统一表述为综合交易能力对比。

---

## 4. 需求 3：黑天鹅服从当日涨跌停

### 4.1 规则

```text
preClose 当日固定，黑天鹅绝不修改；
limitDown = roundToCent(preClose × (1 - pct))，limitUp = roundToCent(preClose × (1 + pct))
pct = 10%（普通）/ 5%（ST，沿用现有 PriceBand）

target = lastPrice × (1 + shockPercent/100)
newPrice = clamp(target, limitDown, limitUp)   // 最多砸到跌停/拉到涨停
lastPrice = newPrice
```

- 冲击价不会突破当日涨跌停。
- 订单簿挂单不清理。
- 冲击完成后，新委托继续走原有 `submitLimitOrder` 涨跌停校验，无临时放行分支。
- 日切时 `preClose = 当日最后成交价` 的原有逻辑仍在，属于下一交易日准备。

### 4.2 多事件配置

旧语法继续兼容：

```properties
blackswan.tick=5
blackswan.symbol=TSLA
blackswan.change.percent=-8.0
```

新增可一次缓存多条：

```properties
blackswan.events=5:TSLA:-8,12:ALL:-3.0
```

- 启动时全部解析到 `AppConfig/SimulationConfig` 的 `List<BlackSwanPlan>`；
- tick 触发时只遍历内存列表，不读文件；
- 同一 tick 多条事件按配置顺序执行；
- symbol 为空/`ALL`/`*` 表示全市场。

### 4.3 截断提示

当请求幅度被涨跌停截断时，只输出一行简短告警，例如：

```text
WARNING: black-swan -20.00% clamped at daily limit for AAPL
```

事件 CSV 记录请求幅度，实际 applied 幅度可通过 `PriceShockResult.getAppliedPercent()` 读取。

---

## 5. 修改文件

| 文件 | 修改 |
| --- | --- |
| `config/AgentConfig.java` | 新增 `cancelBeforeDecide`（启动时解析并缓存） |
| `config/ConfigLoader.java` | 解析 `agent.<ID>.cancelBeforeDecide`（含别名）；多黑天鹅事件 `blackswan.events`；兜底全局开关 |
| `config/AppConfig.java` | 黑天鹅计划改为 `List<BlackSwanPlan>`；保留首个读取的兼容方法 |
| `config/BlackSwanPlan.java` | 不变（tick/symbol/percent 值对象） |
| `simulation/Agent.java` | 从 `AgentConfig` 读取撤单开关并缓存 |
| `simulation/MarketBootstrap.java` | 不再统一注入全局撤单标记 |
| `simulation/SimulationRunner.java` | 使用 Agent 自身标记；遍历多个黑天鹅计划；移除 target 参数 |
| `simulation/SimulationConfig.java` | 缓存黑天鹅计划列表 |
| `simulation/SimulationMarket.java` | 使用 `PriceShockResult`；截断告警（迭代四起事件逐标的） |
| `strategy/StrategyContext.java` | 移除 target-only 字段；`toLlmSnapshot` 改为全市场紧凑结构 |
| `strategy/TradingStrategy.java` | 新增 `decideAll()` 批量钩子（默认兼容单 intent） |
| `engine/MatchingEngine.java` | `applyPriceShock` 不修改 preClose，按当日 band 截断，返回 `List<PriceShockResult>` |
| `engine/PriceShockResult.java` | 新增：requested/applied/limit/clamped |
| `resources/config.properties` | 新增单 Agent 撤单示例与 `blackswan.events` 示例 |
| `ui/console/ConsoleApp.java` | 无需改结构；继续展示事件与 IDLE（编译适配） |

---

## 6. 测试更新

原有 48/62 个用例继续通过；新增/调整后共 **67** 个：

| 测试类 | 变更 |
| --- | --- |
| `ConfigLoaderTest` | 新增单 Agent 撤单覆盖（含别名、全局兜底）、多黑天鹅事件解析；黑天鹅断言改为列表 |
| `SimulationEnhancementTest` | 黑天鹅测试改为 preClose 固定 + 涨跌停截断；新增截断到跌停/涨停、冲击后仍走标准涨跌停校验、混合撤单开关、多标的一批下单；LLM 快照改为全市场结构 |
| `MatchingEngineTest` | 不受影响（未改撮合/规则核心） |
| `SimulationRunnerTest` | 默认配置下仍通过；同一 seed 结果可复现 |
| `CsvEventRecorderTest` | 迭代四起为 5 列（请求/实际幅度） |
| 其他 | `AccountTest`、`CsvPersistenceTest`、`ConcurrencyTest` 不变 |

验证：

```text
mvn clean verify
Tests run: 67, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

---

## 7. 假设与待确认

1. **ST 涨跌停**：黑天鹅截断复用现有 `PriceBand`，因此 ST 股按 ±5% 截断，普通股 ±10%。若要求所有股票统一 ±10%，需要改 `TradingRules`。
2. **事件日志幅度**：`events.csv` 记录请求冲击幅度（如 -20），截断后的实际幅度通过 `PriceShockResult` 与 warning 体现；若希望 CSV 记录实际幅度，可改为按标的逐行记录。
3. **全市场 LLM 快照体积**：当前只保留 best bid/ask 与最近 5 价，覆盖全部标的；若标的上百只，token 仍会膨胀，可增加“只返回有持仓/有挂单/涨幅榜前 N”的筛选策略。
4. **单 Agent 撤单配置语法**：当前使用 `agent.Human_1.cancelBeforeDecide`（Properties 无真正嵌套块）；如果你的“配置块”另有格式要求，可在 loader 增加对应解析。
