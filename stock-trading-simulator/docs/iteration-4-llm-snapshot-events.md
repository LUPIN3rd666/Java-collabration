# 迭代四：事件逐标的落盘 + LLM 快照裁剪开关（变更说明）

> 对应需求：【全局通用约束 + 补充 1/2/3/4】
> 目标：事件日志同时保留请求幅度与截断后的实际幅度；黑天鹅/宏观冲击按标的逐行记录；
> 全市场快照默认保持信息集对等，并为超大标的场景提供可配置裁剪开关。

---

## 1. 全局约束落实

| 约束 | 落实 |
| --- | --- |
| 配置只初始化一次 | 新开关 `llm.snapshot.*` 与既有配置一样由 `ConfigLoader` 启动时解析并缓存到 `AppConfig`/`SimulationConfig` |
| tick 内不读文件 | `SimulationConfig` 缓存 `LlmSnapshotOptions`；runner 只读内存 |
| LLM 快照只留业务字段 | 默认全市场；每只标的最多 last/change/limitUp/limitDown/bestBid/bestAsk/最近 5 价；compact 模式只保留需要的标的 |
| 精简日志 | 截断仍只输出一行 warning；事件按标的逐行落盘 |
| 序列化结构兼容 | `trades.csv` 不变；`orders.csv` 在迭代 4A 末尾追加 `rationale`；`events.csv` 按本次需求增加 `appliedPercent`，旧字段名 `changePercent` 改为拆分的 `requestedPercent`/`appliedPercent` |
| 不改板块 1 规则 | 未改撮合主循环、涨跌停校验、T+1、费用、自成交、100 股整手 |
| 可复现 | 默认 `llm.snapshot.compact=false`、黑天鹅关闭、单 Agent 撤单继承全局，原 seed 结果可复现 |

---

## 2. 补充 1：涨跌停边界

- 复用现有 `PriceBand`：普通股 ±10%、ST 股 ±5%。
- 未修改 `TradingRules`，未强制统一为 ±10%。
- 黑天鹅目标的截断继续使用 `PriceBand` 的 `limitUp/limitDown`。

---

## 3. 补充 2：events.csv 增加实际幅度并按标的逐行

### 3.1 新结构

```text
tick,eventType,symbol,changePercent,appliedPercent
5,BLACK_SWAN,AAPL,-30.0000,-10.0000
5,BLACK_SWAN,GOOGL,-30.0000,-10.0000
6,MACRO_SHOCK,AAPL,5.0000,5.0000
```

- `changePercent`：配置/API 传入的原始冲击幅度，沿用旧列名，用于溯源与向下兼容。
- `appliedPercent`：经当日涨跌停截断后实际生效的幅度。
- `symbol=null` 或 `ALL`：对每个受影响标的分行写入，不再写一行 `ALL`。
- 截断时仍输出一行简短 warning。

### 3.2 实现

- `MatchingEngine.applyPriceShock` 返回 `List<PriceShockResult>`（每个标的一条，含 requested/applied/clamped）。
- `SimulationMarket.triggerBlackSwan` / `applyMacroShock` 遍历结果，为每个标的创建 `MarketEvent(symbol, requested, applied)` 并广播。
- `MarketEvent` 新增 `requestedPercent`、`appliedPercent`；`getChangePercent()` 兼容返回 requested。
- `CsvEventRecorder` 写 5 列。

---

## 4. 补充 3：LLM 快照默认全市场 + 可配置裁剪

### 4.1 配置

```properties
# 默认 false：所有 Agent 看全市场，信息集对等
llm.snapshot.compact=false

# compact=true 时保留的涨幅榜前 N 标的
llm.snapshot.top.gainers=10
```

### 4.2 行为

- `false`：`toLlmSnapshot()` 的 `market` 覆盖全部标的，结构与此前全市场版本一致。
- `true`：保留以下标的的并集：
  1. 当前持仓标的（available + frozen + T+1）；
  2. 存在活跃挂单的标的；
  3. 相对固定 preClose 的涨幅榜前 N 标的。
- 快照增加 `scope` 字段：`ALL` / `FILTERED`，便于 LLM 侧识别信息集是否被裁剪。
- 每只标的仍只保留 last/change/limit/bestBid/bestAsk/最近 5 价，不输出多档盘口。
- **开关开启时信息集被裁剪，文档与实验结论必须注明**；默认关闭以保证对比公平。

### 4.3 结构对齐

`market` 是 `symbol -> quote` 的映射，与本地策略读取的 `lastPrices/depth/history` 一一对应；
LLM 解析代码可按 symbol 直接映射，不需要新的数据结构。

---

## 5. 补充 4：撤单扁平 key

继续使用：

```properties
agent.Human_1.cancelBeforeDecide=true
agent.AI_1.cancelBeforeDecide=false
```

不实现嵌套配置块解析；未配置的 Agent 继承 `strategy.cancel.before.decide` 全局默认。

---

## 6. 修改文件

| 文件 | 修改 |
| --- | --- |
| `event/MarketEvent.java` | 新增 requested/applied；兼容 `getChangePercent()` |
| `io/CsvEventRecorder.java` | 写 5 列，逐标的 |
| `simulation/SimulationMarket.java` | 黑天鹅/宏观冲击按 `PriceShockResult` 逐标的广播 |
| `strategy/LlmSnapshotOptions.java` | 新增：compact/topGainers 值对象 |
| `strategy/StrategyContext.java` | 新增 activeOrderSymbols、snapshotOptions；全市场/裁剪快照 |
| `strategy/TradingStrategy.java` | 保留 `decideAll()` 批量钩子 |
| `simulation/SimulationConfig.java` | 缓存 `LlmSnapshotOptions` |
| `config/AppConfig.java` | 新增 compact/topGainers 配置字段 |
| `config/ConfigLoader.java` | 解析 `llm.snapshot.*` |
| `simulation/SimulationRunner.java` | 传入活跃挂单标的与快照选项 |
| `resources/config.properties` | 新增 `llm.snapshot.*` |

---

## 7. 测试更新

| 测试类 | 变更 |
| --- | --- |
| `CsvEventRecorderTest` | 5 列表头；requested/applied 分别断言 |
| `SimulationEnhancementTest` | 逐标的黑天鹅事件；全市场快照 `scope=ALL`；compact 模式过滤到持仓+涨幅榜；多标的一批下单 |
| `ConfigLoaderTest` | 新增 `llm.snapshot.compact/top.gainers` 解析与非法值校验 |
| 其他 | 保持通过 |

验证：

```text
mvn clean verify
Tests run: 71, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

---

## 8. 待确认

1. `events.csv` 列名已从 `changePercent` 改为 `requestedPercent` + `appliedPercent`；若已有下游脚本读旧列，需要兼容映射。
2. compact 模式的“持仓”包含 available/frozen/T+1；若只想保留 available，可调整。
3. 涨幅榜按 `(last - preClose) / preClose` 计算；若希望按当日涨跌幅绝对值或成交额排序，可调整。
4. 全市场默认快照在标的非常多时仍可能 token 偏大；建议大标的场景启用 compact 并在报告中注明信息集裁剪。
