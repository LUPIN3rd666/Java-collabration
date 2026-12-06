# 迭代 4 批次 A：CSV v4 契约 + 可配置策略参数

> **2026-12-02 v5 修订**：本文件记录的 v4/14 列 `trades.csv` 已由
> [csv-contract-v5.md](csv-contract-v5.md) 取代。当前 `SCHEMA_VERSION=5`，
> `trades.csv` 为 19 列（追加 5 个逐边费用列，费用 6 位小数），
> 每次模拟写入独立 `run_N/` 目录。以下内容保留为批次 A 的历史说明。

> 状态：已完成并通过全部测试（169 个用例）。
> 范围：只做 CSV 契约冻结、订单 rationale/拒绝落盘、CSV 写入统一、`AgentConfig` 通用参数层、随机/动量策略参数化与启动校验；未重构 RSI、均值回归、网格、做市等既有策略。

---

## 1. 本批交付内容

| 编号 | 任务 | 结果 |
| --- | --- | --- |
| 1 | CSV schema 常量类 | `CsvSchemas`，`SCHEMA_VERSION=4`，冻结 orders / leaderboard / market_snapshot / equity_curve（另含 trades / events） |
| 2 | orders.csv 增加 rationale；拒绝落盘 | 旧 11 列顺序不变，`rationale` 为第 12 列；拒绝行 `event=REJECTED`、`status=REJECTED`，含原因 |
| 3 | 统一 CSV 写入工具 | `CsvWriter`：追加、header 只写一次、header 校验、RFC 4180 转义、flush、线程安全 |
| 4 | 扩展 AgentConfig | 全局 `strategy.*` + 单 agent `agent.<id>.strategy.*` 两层参数，`getInt/Double/Bool/StringParam` |
| 5 | 策略硬编码外置 | 动量：SMA 周期、买卖阈值、仓位比例、买入手数、卖出上限；随机：双边手数、无盘口偏离 |
| 6 | 默认值与启动校验 | `StrategyDefaults` 集中默认值；`StrategyFactory` 构造时校验，`MarketBootstrap` 失败即 `ConfigException` |
| 7 | 配置示例 | `docs/strategy-config-example.properties`；默认 `config.properties` 增加注释示例（默认行为不变） |
| 8 | 单元测试 | 新增 CSV 转义/追加、参数解析/优先级/非法值、策略参数、拒绝落盘、rationale 逗号/换行回读等测试 |

---

## 2. 新增文件

### 主代码

| 文件 | 作用 |
| --- | --- |
| `src/main/java/com/trading/io/CsvSchemas.java` | 唯一的 CSV 表头/列顺序来源，`SCHEMA_VERSION=4` |
| `src/main/java/com/trading/io/CsvWriter.java` | 统一 CSV 写入：转义、追加、header 只写一次、header 校验 |
| `src/main/java/com/trading/model/Rationale.java` | `key=value;...` 格式化/解析/转义/500 字符截断 |
| `src/main/java/com/trading/engine/OrderRejection.java` | 被拒提交的不可变审计记录 |
| `src/main/java/com/trading/strategy/StrategyDefaults.java` | 策略默认值与合法范围 |

### 配置与文档

| 文件 | 作用 |
| --- | --- |
| `docs/strategy-config-example.properties` | 可直接 `--config` 运行的完整示例（含 agent01 覆盖） |
| `docs/iteration-4A-csv-contract-params.md` | 本文件 |

### 测试

| 文件 | 覆盖点 |
| --- | --- |
| `src/test/java/com/trading/io/CsvWriterTest.java` | header 只写一次、追加、逗号/引号/换行/null、header 不匹配、列数不匹配、v4 契约 |
| `src/test/java/com/trading/io/CsvTestSupport.java` | 测试用最小 RFC 4180 解析器 |
| `src/test/java/com/trading/config/AgentConfigTest.java` | 全局/单 agent/调用方默认值优先级、类型解析、非法值、不可变 |
| `src/test/java/com/trading/config/StrategyParameterBootstrapTest.java` | 启动期非法参数失败（周期、short<long、解析失败、仓位比例） |
| `src/test/java/com/trading/strategy/StrategyConfigTest.java` | 默认行为保持、窗口/阈值/仓位比例生效、非法参数、历史上限 |
| `src/test/java/com/trading/model/RationaleTest.java` | 特殊字符往返、500 截断、追加时保留拒绝原因 |

---

## 3. 修改文件

### CSV / 模型 / 引擎

| 文件 | 修改 |
| --- | --- |
| `src/main/java/com/trading/io/CsvOrderRecorder.java` | 改用 `CsvWriter`；header 取自 `CsvSchemas.ORDERS`；新增 `onOrderRejected`；写入 `rationale`；支持追加构造 |
| `src/main/java/com/trading/io/CsvTradeRecorder.java` | 改用 `CsvWriter`；header 取自 `CsvSchemas.TRADES`（列不变） |
| `src/main/java/com/trading/io/CsvEventRecorder.java` | 改用 `CsvWriter`；header 取自 `CsvSchemas.EVENTS`（列不变） |
| `src/main/java/com/trading/io/CsvReportWriter.java` | 改用 `CsvWriter`；header 取自 `CsvSchemas.LEADERBOARD`（列不变） |
| `src/main/java/com/trading/io/CsvSupport.java` | 只保留金额/时间格式化；转义与写行迁入 `CsvWriter` |
| `src/main/java/com/trading/model/Order.java` | 新增 `rationale` 字段与构造重载；旧构造默认空串 |
| `src/main/java/com/trading/engine/MatchingEngineListener.java` | 新增 `onOrderRejected(OrderRejection)` |
| `src/main/java/com/trading/engine/MatchingEngine.java` | 每次提交分配唯一 id；新增带 rationale 的提交重载；拒绝时发事件；接受时持久化 rationale；`notifyRejected` |
| `src/main/java/com/trading/simulation/SimulationRunner.java` | 将策略意图包装成结构化 rationale（strategy/action/symbol/price/quantity/detail） |
| `src/main/java/com/trading/simulation/MarketBootstrap.java` | 捕获策略构造的 `IllegalArgumentException`，包装为带 agent id 的 `ConfigException` |
| `src/main/java/com/trading/ui/console/ConsoleApp.java` | 手工订单带 `source=console;...` rationale |

### 配置 / 策略

| 文件 | 修改 |
| --- | --- |
| `src/main/java/com/trading/config/AgentConfig.java` | 新增 global/local 两层 `Map<String,String>` 与有效合并；`getInt/Double/Bool/StringParam`；解析失败抛 `ConfigException` |
| `src/main/java/com/trading/config/ConfigLoader.java` | 一次扫描收集 `strategy.*` 与 `agent.<id>.strategy.*`；支持可选 `agent.human.ids` / `agent.ai.ids`；校验未知 agent id、重复 id、ids/count 不一致 |
| `src/main/java/com/trading/strategy/MomentumStrategy.java` | 去硬编码；构造注入 SMA 周期、买卖阈值、仓位比例、买入手数、卖出上限 |
| `src/main/java/com/trading/strategy/RandomStrategy.java` | 去硬编码；构造注入双边手数、无盘口偏离 |
| `src/main/java/com/trading/strategy/StrategyFactory.java` | 从 `AgentConfig` 读取参数并构造；动量历史上限取 `ma.long`；名称工厂调用仍用默认值 |
| `src/main/resources/config.properties` | 增加新参数注释示例与可选 agent ids 示例；**默认值保持旧行为** |

### 测试

| 文件 | 修改 |
| --- | --- |
| `src/test/java/com/trading/io/CsvPersistenceTest.java` | 订单 header 改为 v4 12 列；断言 rationale 非空；新增 REJECTED 行、逗号/换行 rationale 回读 |
| `src/test/java/com/trading/config/ConfigLoaderTest.java` | 新增通用参数全局/覆盖、agent ids、ids/count 不一致、重复 id、未知 id 覆盖 |

---

## 4. CSV v4 字段变更

### 4.1 `orders.csv`（12 列）

```text
time,event,orderId,trader,symbol,side,price,quantity,filled,remaining,status,rationale
```

- 前 11 列与旧版完全一致，**新列只追加在末尾**。
- `event`：`ACCEPTED` / `CANCELLED` / `REJECTED`。
- `rationale` 结构：`key=value;...;detail=<原文，截断到500>`；拒绝行在末尾追加 `status=REJECTED;reason=<TradingException.Reason>;message=<说明>`。
- 拒绝行：`filled=0`、`remaining=quantity`、`status=REJECTED`。
- `orderId` 是**提交序号**：被拒提交也占用一个 id；接受单的相对顺序不变。
- 每次提交（含被拒）占用唯一 `orderId`；接受/撤单/拒绝可按 id 关联。

### 4.2 `leaderboard.csv`（不变）

```text
rank,agent,type,strategy,cash,positionsValue,equity,returnPercent
```

### 4.3 批次 A 冻结、批次 B 才落地的文件

`market_snapshot.csv`（批次 B 最终 6 列）：

```text
tick,timestamp,symbol,lastPrice,totalCash,totalPositionQty
```

`equity_curve.csv`（批次 C 最终 6 列）：

```text
tick,timestamp,totalCash,totalMarketValue,totalEquity,totalPositionQty
```

> 批次 A 曾为 `market_snapshot.csv` 留过 9 列占位（bestBid/bestAsk 等），但当时明确“写入留到批次 B”，从未写出数据。批次 B 按任务要求替换为 6 列并在撮合估值后采样。`equity_curve.csv` 的批次 A 占位为按 agent 的 7 列；批次 C 按任务要求替换为聚合 6 列并每 tick 写入（同样此前未写出数据）。

### 4.4 未变化的文件

`trades.csv`、`events.csv` 的列顺序未变，只是表头改由 `CsvSchemas` 统一提供。

---

## 5. rationale 格式

### 5.1 结构

```text
key=value;key=value;detail=<原文>
```

- 值中的 `\`、`;`、`=` 用反斜杠转义；逗号、换行**保持原样**，交给 CSV 层加引号。
- 整个 field 最大 500 字符，超出硬截断；`detail` 保存策略原文（同样受 500 字符限制）。
- `Rationale.parse` 可反向解析；测试覆盖 `;`、`=`、`\`、逗号、换行。

### 5.2 已接受订单

```text
strategy=momentum;action=BUY;symbol=AAPL;price=175.50;quantity=300;detail=SMA3=...
```

### 5.3 被拒绝订单

```text
...;status=REJECTED;reason=INSUFFICIENT_CASH;message=Insufficient cash for ...
```

`Rationale.append` 在追加时会先缩短前半段，确保 `status`/`reason` 不会被 500 字符截断。

### 5.4 手工控制台订单

```text
source=console;trader=Human_1;symbol=AAPL;side=BUY;price=175.50;quantity=100;detail=manual order from the console
```

---

## 6. 配置示例

完整可运行文件：`docs/strategy-config-example.properties`。

```properties
strategy.ma.short=5
strategy.ma.long=20
strategy.buy.threshold=0.02
strategy.sell.threshold=-0.02
strategy.position.fraction=0.5
strategy.max.buy.lots=2
strategy.max.sell.quantity=200

strategy.random.max.buy.lots=2
strategy.random.max.sell.lots=2
strategy.random.no.book.deviation=0.001

# 不配置 ids 时仍是 Human_1 / AI_1；配置后 agent01 等名称生效
# 可选：显式 agent id，之后覆盖键使用这些 id
agent.human.ids=agent01,agent02
agent.ai.ids=agent03,agent04,agent05

agent.agent01.strategy.ma.short=3
agent.agent01.strategy.ma.long=10
agent.agent02.strategy.buy.threshold=0.05
agent.agent03.strategy.random.max.buy.lots=1
```

运行：

```bash
java -jar target/stock-trading-simulator.jar \
     --config docs/strategy-config-example.properties --simulate
```

---

## 7. 参数优先级与默认值

```text
agent.<id>.strategy.<key>   （最高）
        ↓ 覆盖
strategy.<key>              （全局默认）
        ↓ 缺失时
StrategyDefaults            （代码默认）
```

| 参数 | 默认值 | 合法范围 | 说明 |
| --- | --- | --- | --- |
| `ma.short` | `3` | `[1, 1000]` 且 `< ma.long` | 短均线周期 |
| `ma.long` | `8` | `(ma.short, 1000]` | 长均线周期 |
| `buy.threshold` | `0.005` | `(0, 100]` | 买入信号偏离（%，沿用原单位） |
| `sell.threshold` | `-0.005` | `[-100, 0)` | 卖出信号偏离（%） |
| `position.fraction` | `1.0` | `(0, 1]` | 按可买手数折算：`floor(affordableLots × fraction)`；默认 1.0 保持原行为 |
| `max.buy.lots` | `3` | `[1, 1000]` | 单次买入最大手数（1 手=100 股） |
| `max.sell.quantity` | `300` | `[1, 1000000]` | 单次卖出最大股数（允许零股） |
| `random.max.buy.lots` | `3` | `[1, 1000]` | 随机策略单次买入最大手数 |
| `random.max.sell.lots` | `3` | `[1, 1000]` | 随机策略单次卖出最大手数 |
| `random.no.book.deviation` | `0.001` | `(0, 1]` | 无盘口时相对最新价的报价偏离（0.1%） |

**默认行为保持不变**：
- 动量：SMA 3/8、阈值 ±0.005%、可买手数 100%、最多 3 手、卖出上限 300 股。
- 随机：每边最多 3 手、无盘口偏离 0.1%。
- 现有 131 个测试在改造后仍全部通过；新增测试进一步锁定默认值。

---

## 8. 启动校验

| 场景 | 行为 |
| --- | --- |
| 参数缺失 | 使用 `StrategyDefaults` |
| 数字/布尔格式错误 | `ConfigException`，消息含 agent id、键名、原值、来源（global/agent override） |
| `ma.short <= 0` | `ConfigException`（由 `MarketBootstrap` 包装） |
| `ma.short >= ma.long` | `ConfigException` |
| 阈值/仓位比例/手数越界 | `ConfigException` |
| `agent.<id>.strategy.*` 的 id 不存在 | `ConfigException`，列出已知 id |
| `agent.human.ids` 与 `agent.human.count` 数量不一致 | `ConfigException` |
| 重复 agent id | `ConfigException` |
| 追加写时 header 不一致 | `IOException`（不写入任何行） |

没有“静默回退”：只有键缺失才用默认值，键存在但非法就失败。

---

## 9. 测试

```bash
mvn test
```

结果：

```text
Tests run: 169, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

主要新增测试：

- `CsvWriterTest`：header 只写一次、追加、转义、header 不匹配、列数校验、v4 列契约。
- `AgentConfigTest`：全局/单 agent/默认值优先级、int/double/bool/string、非法值与来源、不可变。
- `StrategyConfigTest`：默认 3/8 与 300 股、窗口/阈值生效、`position.fraction=0.5` 按手数向下取整、现金不足 HOLD、非法参数、动量历史上限。
- `StrategyParameterBootstrapTest`：启动期失败与错误消息。
- `CsvPersistenceTest` 新增：REJECTED 行、rationale 逗号/换行回读、**超长 rationale 截断为 500**。
- `ConfigLoaderTest` 新增：`agent.human.ids=agent01` 名称生效、不配置时仍为 `Human_1`、无覆盖的第二个 agent 继承全局值。
- `RationaleTest`：特殊字符往返、500 截断、追加保留 reason。

**需要更新的既有测试**：

- `CsvPersistenceTest.orderLogRecordsLifecycle`：订单 header 由 11 列改为 v4 12 列，并断言 `rationale` 非空。
- 其余既有测试无需改断言；改造后全部通过。

---

## 10. 设计说明与已知限制

1. **兼容性**：`OrderIntent.getRationale()` 仍返回人类可读文本（现有 20+ 处断言不受影响）；CSV 落盘时由 `SimulationRunner`/`ConsoleApp` 包装为 `key=value;...`，原文进入 `detail`。
2. **两套参数层并存**：既有均值回归/RSI/网格/做市的 `StrategyParameters` 未改动；本批新增的通用 `Map<String,String>` 是增量层，专门服务可按 key 扩展的动量/随机参数。后续可把旧参数迁移到同一层。
3. **拒绝也占 id**：为了让 `orders.csv` 可审计，被拒提交也消耗一个唯一 `orderId`；接受订单的相对顺序不变，但绝对 id 可能因拒绝而后移。
4. **market_snapshot / equity_curve**：本批只冻结契约，未写数据；`market_snapshot` 写入留到批次 B，`equity_curve` 留到批次 C。
5. **position.fraction 的口径**：按“可买手数”折算（`floor(affordableLots × fraction)`），不是按总资产百分比；默认 1.0 与原行为一致。
6. **追加模式**：`CsvWriter` 会读取已有文件第一行校验 header；若旧版 `orders.csv`（11 列）被追加，会明确失败而不是写坏文件。

---

## 11. 运行验证

```text
java -jar target/stock-trading-simulator.jar \
     --config docs/strategy-config-example.properties --simulate
```

- 20 tick，4 笔成交，5 个 agent 的 id 为 `agent01..agent05`。
- 排行榜与净值正常。
- `orders.csv` 表头为 12 列，示例行：

```text
...,ACCEPTED,...,rationale
strategy=random;action=BUY;symbol=GOOGL;price=200.20;quantity=100;detail=random bullish quote on GOOGL
```

---

## 12. 批次 A 收尾口径（最终）

1. **rationale 落盘格式**：
   `key=value;...;detail=<策略原文，截断500>`；被拒提交追加
   `status=REJECTED;reason=<REJECT原因>;message=<说明>`。
2. **orderId**：是提交序号，被拒提交也占用；接受单的相对顺序不变，绝对 id 可能因拒绝后移。
3. **position.fraction**：按可买手数折算 `floor(affordableLots × fraction)`；默认 `1.0` 保持原行为，不引入 `position.targetRatio`。
4. **agent ids**：不配置时兼容 `Human_1..n` / `AI_1..n`；配置 `agent.human.ids=agent01` 后名称即为 `agent01`，示例覆盖键生效。

**明确不做**：本批不修改 `OrderIntent` 为 key=value，不修改 orderId 分配逻辑，不新增 `position.targetRatio`。

**遗留到后续批次**：

- **批次 B**：`market_snapshot.csv` 写入 + 异常隔离，统一在撮合估值后采样。
- **批次 C**：`equity_curve.csv` 每 tick 写入 + `MetricsCalculator` + Leaderboard 扩展。
