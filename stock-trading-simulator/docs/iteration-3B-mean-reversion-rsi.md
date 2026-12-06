# 迭代 3-B：均值回归 MeanReversionStrategy + RSI 策略

> 对应需求：新增 `MeanReversionStrategy` 与 `RsiStrategy`，参数由 `AgentConfig` 在启动时一次性加载；两者都读取固定长度历史窗口，并可以被 `RiskControlWrapper` 包装。
>
> 使用说明见 [README](../README.md)。本文只说明改了什么、为什么这样改、哪些测试需要关注。

---

## 1. 结论速览

- 新增 **4 个主代码文件** + **4 个测试文件**。
- 修改 **8 个主代码/资源文件**（含一个联调时发现的风控缺口修复）。
- 两个策略都由 `StrategyFactory` 注册，`RiskControlWrapper` 无需任何改动即可包装。
- 历史窗口从固定 8 改为**按已配置策略动态计算**；没有新策略时仍保持 8，不增加既有 token/内存开销。
- 全量测试：**112 个通过**（本次新增 21 个用例）。

---

## 2. 新增文件

| 文件 | 作用 |
| --- | --- |
| `src/main/java/com/trading/config/StrategyParameters.java` | 不可变的均值回归/RSI 参数对象；构造时校验窗口、阈值、超买 > 超卖。 |
| `src/main/java/com/trading/strategy/MeanReversionStrategy.java` | 固定窗口 SMA 偏离策略；低于均值买入、高于均值卖出、区间内 HOLD。 |
| `src/main/java/com/trading/strategy/RsiStrategy.java` | 固定周期 RSI 策略；超买卖出、超卖买入、中间 HOLD。 |
| `src/main/java/com/trading/strategy/StrategySupport.java` | 两个新策略共用的报价/数量辅助方法（100 股整手、买卖方向、涨跌停裁剪）。 |
| `src/test/java/com/trading/strategy/StrategyTestSupport.java` | 单标的、固定盘口的测试上下文构造器。 |
| `src/test/java/com/trading/strategy/MeanReversionStrategyTest.java` | 6 个用例：买入、卖出、区间 HOLD、预热、资金不足、SMA 窗口公式。 |
| `src/test/java/com/trading/strategy/RsiStrategyTest.java` | 6 个用例：超买、超卖、中性、预热、RSI 已知值、资金不足。 |
| `src/test/java/com/trading/strategy/StrategyFactoryTest.java` | 4 个用例：工厂创建、风控包装、历史需求、可用列表。 |

---

## 3. 修改文件

| 文件 | 修改点 |
| --- | --- |
| `config/AgentConfig.java` | 新增 `StrategyParameters strategyParameters` 与 9 参构造器；旧构造器默认 `StrategyParameters.defaults()`，完全向后兼容。 |
| `config/ConfigLoader.java` | 解析全局 `strategy.*` 与 `agent.<ID>.strategy.*` 覆盖；启动时一次完成，tick 内不读文件。 |
| `strategy/StrategyFactory.java` | 注册 `mean-reversion`、`rsi`；把缓存参数传给策略；新增 `historyRequirement(AgentConfig)` 供 runner 计算历史上限。 |
| `simulation/SimulationConfig.java` | 历史上限从常量改为实例字段；`from()` 取所有 agent 中最长需求，最低仍为 8。 |
| `strategy/StrategyContext.java` | 新增**最小**的“已挂买单金额”快照：`openBuyNotional` 与按标的分组；旧构造器保留并默认 0。 |
| `simulation/SimulationRunner.java` | 构造上下文时汇总本人已挂买单的限价金额（只算 active buy orders）。 |
| `strategy/RiskControlWrapper.java` | 仓位投影把已挂买单计入，避免同一信号每 tick 继续堆仓；这是联调新策略时发现并修复的缺口。 |
| `src/main/resources/config.properties` | 新增 `strategy.*` 参数段、单 agent 覆盖示例、策略列表示例。 |

---

## 4. 策略语义

### 4.1 MeanReversionStrategy

```text
SMA       = 最近 window 个价格的算术平均
deviation = (lastPrice - SMA) / SMA × 100

deviation <= -threshold  -> BUY
deviation >= +threshold  -> SELL
否则                      -> HOLD
```

- 窗口必须 ≥ 2，阈值必须在 (0, 100) 内。
- 多标的时选择 `|deviation|` 最大的可执行信号。
- 买入按 100 股整手，最多 3 手；卖出最多 300 股，允许零股。
- 价格取对手方最优价，并经过策略边界、涨跌停、0.01 tick 裁剪。
- 历史不足时 HOLD，rationale：`warming up`。
- 有信号但买不起一手/没有可卖股票时 HOLD，rationale：`not actionable`。

### 4.2 RsiStrategy

采用**固定窗口 Cutler RSI**（对最近 `period` 个涨跌做简单平均），因此只需 `period + 1` 个价格，不依赖无界平滑状态：

```text
averageGain = 最近 period 个上涨幅度之和 / period
averageLoss = 最近 period 个下跌幅度之和 / period
RSI = 100 - 100 / (1 + averageGain / averageLoss)
```

- `averageLoss = 0` 且存在上涨 → RSI 100；无涨无跌 → RSI 50；无上涨有下跌 → RSI 0。
- `RSI >= overbought` 卖出；`RSI <= oversold` 买入；中间 HOLD。
- 多标的时选择超出阈值最多的可执行信号。
- 数量、价格、裁剪逻辑与均值回归一致。

> 如需 Wilder 平滑 RSI，可把 `calculateRsi` 换成 Wilder 递推；但那样需要更长的历史，且结果依赖窗口起点，固定窗口下 Cutler 形式更可复现。

---

## 5. 配置

### 5.1 参数

```properties
strategy.mean.reversion.window=10
strategy.mean.reversion.threshold.percent=2.0
strategy.rsi.period=14
strategy.rsi.overbought=70
strategy.rsi.oversold=30
```

| 键 | 默认 | 含义 |
| --- | --- | --- |
| `strategy.mean.reversion.window` | 10 | SMA 窗口价格数 |
| `strategy.mean.reversion.threshold.percent` | 2.0 | 相对 SMA 的偏离阈值（%） |
| `strategy.rsi.period` | 14 | RSI 涨跌周期数 |
| `strategy.rsi.overbought` | 70 | 超买阈值 |
| `strategy.rsi.oversold` | 30 | 超卖阈值 |

### 5.2 单 agent 覆盖

```properties
agent.AI_1.strategy.rsi.period=21
agent.Human_1.strategy.mean.reversion.window=20
agent.AI_2.strategy.rsi.overbought=80
```

### 5.3 策略列表

```properties
# 两个新策略可直接使用
agent.human.strategies=mean-reversion,rsi

# 也可以被风控包装
agent.ai.strategies=risk(mean-reversion),risk(rsi),random
```

`risk(...)` 语法由 3-A 已实现；`StrategyFactory` 会先创建新策略，再按 `risk.enabled` / `risk(...)` 决定是否包 `RiskControlWrapper`。

---

## 6. 历史窗口与 token/内存控制

原先 `SimulationConfig.HISTORY_LIMIT` 固定为 8，RSI(14) 需要 15 个价格、SMA(10) 需要 10 个，因此本次改为：

```text
historyLimit = max(8, max over agents of historyRequirement(agent))
mean-reversion -> window
rsi            -> period + 1
其他策略        -> 0
```

- 启动时计算一次，存在 `SimulationConfig` 里；tick 循环只读内存。
- 没有新策略时仍是 8，既有策略的上下文大小不变。
- 有 RSI(14) 时最多 15 个价格/标的，不是无界增长。
- 策略只读取 `context.getPriceHistory()`，自己不再维护第二份历史，避免重复内存。

---

## 7. 联调发现并修复的风控缺口

在真实仿真中，`RandomStrategy` 每 tick 都发出同方向买单时，`RiskControlWrapper` 只按**已成交持仓**计算仓位，没算**已挂未成交买单**，于是同一信号可以连续挂单堆到现金耗尽。

修复方式（最小快照，不灌全量订单簿）：

- `StrategyContext` 新增 `openBuyNotional` 与 `openBuyNotionalBySymbol`；
- `SimulationRunner` 从本人 active orders 汇总买单限价金额；
- `RiskControlWrapper` 的 `projectedTotal` / `projectedSymbol` 初始值包含这部分；
- 新增 `RiskControlWrapperTest.pendingBuysCountTowardCaps` 回归测试。

这样仓位上限才真正是“预判成交后”的口径。

---

## 8. 测试变更

### 8.1 新增

- `MeanReversionStrategyTest`（6）
- `RsiStrategyTest`（6）
- `StrategyFactoryTest`（4）
- `StrategyTestSupport`（测试辅助，不算用例）

### 8.2 已有测试更新

| 测试类 | 更新内容 |
| --- | --- |
| `ConfigLoaderTest` | +3：全局策略参数、单 agent 覆盖、RSI 阈值顺序校验；内置配置断言增加默认窗口/周期。 |
| `SimulationRunnerTest` | +1：均值回归 window=12 + RSI period=20 时历史上限为 21；默认配置仍为 8。 |
| `RiskControlWrapperTest` | +1：已挂买单计入仓位上限。 |
| `SimulationEnhancementTest` | **无需修改**：`StrategyContext` 旧构造器保留，默认无挂单敞口。 |
| `MatchingEngineTest` / `AccountTest` / CSV / 并发测试 | **无需修改**。 |

### 8.3 结果

```text
Tests run: 112, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

---

## 9. 设计取舍与可优化点

1. **RSI 公式**：当前是固定窗口 Cutler RSI。若课程/老师要求 Wilder RSI，可替换 `calculateRsi`，同时把历史需求从 `period + 1` 提高到“至少 period + 1，建议 2×period”以稳定平滑。
2. **未加“有挂单则跳过”**：新策略在未启用风控、且 `cancelBeforeDecide=false` 时，理论上可连续发同向单。现在风控已计入挂买敞口；如果不加风控，可在策略循环里用 `context.getActiveOrderSymbols()` 跳过已有挂单的标的。
3. **阈值参数**：RSI 使用独立的超买/超卖阈值，比对称阈值更灵活；均值回归只需一个偏离阈值。
4. **参数粒度**：`StrategyParameters` 为所有 agent 共享默认值，支持 `agent.<ID>.strategy.*` 覆盖；没有引入新的配置文件或运行时热更新。
5. **多标的候选**：两个策略都选“最强可执行信号”，并按 100 股整手/最多 3 手、最多卖 300 股执行；如需按波动率或仓位比例调仓，可后续扩展。
6. **策略名**：`mean-reversion`、`rsi`，在 `StrategyFactory.available()` 中可查。

---

## 10. 快速验证

```bash
mvn test

# 用两个新策略 + random 造市者跑 80 tick
java -jar target/stock-trading-simulator.jar --config strategy-demo.properties --simulate
```

示例配置：

```properties
stocks=AAPL,GOOGL,TSLA
AAPL=100.00
GOOGL=50.00
TSLA=25.00
simulation.steps=80
simulation.ticks.per.day=100
agent.human.count=1
agent.human.initial.balance=100000.00
agent.human.strategies=risk(mean-reversion)
agent.ai.count=2
agent.ai.initial.balance=50000.00
agent.ai.strategies=risk(rsi),random
agent.initial.shares=AAPL:100,GOOGL:50,TSLA:20
strategy.mean.reversion.window=12
strategy.mean.reversion.threshold.percent=0.5
strategy.rsi.period=14
strategy.rsi.overbought=60
strategy.rsi.oversold=40
risk.enabled=true
risk.max.total.position.percent=90
risk.max.symbol.position.percent=40
risk.stop.loss.percent=10
risk.cooldown.ticks=1
risk.max.fills.per.window=10
risk.fill.window.ticks=20
```

> 如果只配置均值回归 + RSI、没有 random/momentum 先制造价格波动，两者都会因为价格不动而一直 HOLD；这是策略特性，不是 bug。演示时建议保留一个 random 或加入黑天鹅/宏观冲击。
