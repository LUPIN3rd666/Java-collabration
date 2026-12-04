# 迭代 3-C：GridStrategy 网格策略 + MarketMakerStrategy 被动做市

> 对应需求：新增网格策略与被动做市策略，参数由 `AgentConfig` 启动时一次性加载；两者都可以被 `RiskControlWrapper` 包装。
>
> 使用说明见 [README](../README.md)。本文说明改了什么、策略语义、配置、边界情况与测试变更。

---

## 1. 结论速览

- 新增 **2 个主代码文件** + **2 个测试文件**，修改 **8 个主代码/资源文件**。
- 网格用 `MatchingEngineListener` 跟踪自己订单的 accepted/filled/cancelled 状态，按网格档位记录 `PENDING/FILLED`，避免重复挂单。
- 做市商新增 `TradingStrategy.shouldCancelOwnOrders(tick)` 钩子，由 runner 在决策前统一撤单，从而与全局 `strategy.cancel.before.decide` 开关兼容。
- 两个策略都可以写成 `risk(grid)` / `risk(market-maker)`，风控装饰器会转发监听器事件与撤单请求。
- 全量测试：**131 个通过**（本次新增 19 个用例）。

---

## 2. 新增文件

| 文件 | 作用 |
| --- | --- |
| `src/main/java/com/trading/strategy/GridStrategy.java` | 单标的单活跃单的步进网格，含每档位状态与监听器 |
| `src/main/java/com/trading/strategy/MarketMakerStrategy.java` | 围绕参考价的双边被动报价、定期 requote |
| `src/test/java/com/trading/strategy/GridStrategyTest.java` | 7 个用例：基准锁定、买入/卖出、去重、成交推进、撤单重试、越界、无持仓 |
| `src/test/java/com/trading/strategy/MarketMakerStrategyTest.java` | 6 个用例：双边报价、挂单等待、requote 间隔、全局撤单兼容、被动买价、单边资源 |

---

## 3. 修改文件

| 文件 | 修改点 |
| --- | --- |
| `strategy/TradingStrategy.java` | 新增默认方法 `shouldCancelOwnOrders(int tick)`，默认 `false`；装饰器应转发。 |
| `strategy/RiskControlWrapper.java` | 转发 `shouldCancelOwnOrders`；把 `onOrderAccepted/onTrade/onOrderCancelled/onPriceChanged` 转发给被包装的有状态策略（如 Grid）。 |
| `simulation/SimulationRunner.java` | 决策前撤单条件改为 `全局/单 agent 开关 OR 策略请求`；策略钩子异常被隔离，不拖垮 tick。 |
| `simulation/MarketBootstrap.java` | 若策略本身是 `MatchingEngineListener`（如未包装的 Grid），注册到引擎；包装时由 wrapper 转发。 |
| `config/StrategyParameters.java` | 新增网格/做市参数；旧 5 参构造器保留默认值，向后兼容。 |
| `config/ConfigLoader.java` | 解析 `strategy.grid.*` / `strategy.market.maker.*` 及 per-agent 覆盖。 |
| `strategy/StrategyFactory.java` | 注册 `grid`、`market-maker`，把 agentId 与参数传入构造器；风控包装逻辑不变。 |
| `src/main/resources/config.properties` | 新增网格/做市参数段与策略列表示例。 |

---

## 4. GridStrategy 语义

### 4.1 基准与档位

- 每个标的第一张决策时，把**首次观察到的 last price** 作为基准 `basePrice`，之后不再改变；
- `step = max(0.01, basePrice × gridStepPercent / 100)`；
- `level = floor((lastPrice - basePrice) / step)`；
- `lastTradedLevel` 初始为 0。

### 4.2 下单规则

```text
level < lastTradedLevel  -> 在 base + level×step 挂 BUY
level > lastTradedLevel  -> 在 base + level×step 挂 SELL
level == lastTradedLevel -> HOLD
|level| > maxLevels      -> HOLD（越界）
```

- 买价必须不高于最新价，且不等于/高于最优卖价；卖价必须不低于最新价，且不等于/低于最优买价；
- 买单 100 股整手，数量 `grid.quantity`；卖单同样数量，要求可卖持仓足够；
- 同一标的**同一时刻最多一张网格单**。这避免同一档位重复挂单/叠仓；
- 多标的时每个标的独立维护自己的基准、档位、pending 状态。

### 4.3 成交状态

`GridStrategy` 实现 `MatchingEngineListener`：

- `onOrderAccepted`：把 orderId 映射到 `(symbol, level)`，档位记为 `PENDING`；
- `onTrade`：把档位记为 `FILLED`，`lastTradedLevel` 推进到该档位；只有订单剩余为 0 才清除 pending；
- `onOrderCancelled`：清除 pending 与 PENDING 状态，`lastTradedLevel` 不变，允许下一 tick 重试；
- 订单被引擎拒绝时不会有 accepted 回调，策略下一 tick 可自然重试。

`MarketBootstrap` 会注册未包装的 GridStrategy；如果 Grid 被 `RiskControlWrapper` 包装，wrapper 会把事件转发给它。

---

## 5. MarketMakerStrategy 语义

### 5.1 双边报价

对每个没有活跃挂单的标的：

```text
reference = lastPrice
half      = spreadPercent / 200
bid       = reference × (1 - half)
ask       = reference × (1 + half)
```

- `spreadPercent` 是**总买卖价差**，例如 0.4 表示 bid/ask 各离参考价 0.2%；
- 价格经过涨跌停裁剪与 0.01 tick 取整；
- 买价必须低于最优卖价，卖价必须高于最优买价；否则跳过该符号，不主动吃单；
- 买单数量 `marketMaker.quantity`（100 股整数倍）；卖单数量取 `min(quantity, availableShares)`；
- 没有足够现金时跳过买边；没有可卖持仓时跳过卖边。

### 5.2 撤单与 requote

新增接口：

```java
default boolean shouldCancelOwnOrders(int tick) { return false; }
```

`MarketMakerStrategy` 每 `requoteTicks` 个决策 tick 返回 `true`；runner 在构建上下文前调用 `cancelActiveOrders`，因此策略看到的是“无活跃挂单”的上下文，然后重新报价。

兼容全局开关：

- `strategy.cancel.before.decide=true` 或 `agent.X.cancelBeforeDecide=true` 时，runner 每个决策 tick 都会撤单；
- 策略不需要知道是哪个开关触发的，只要看到 active orders 为空就会重新挂双边单；
- 此时 `requote.ticks` 实际上不再决定刷新频率，两者不冲突。

### 5.3 挂单等待

如果某标的已有活跃挂单，策略跳过该标的；不会每 tick 叠加一组报价。若两边都成交，下一 tick active 为空，会自然重新报价。

---

## 6. 配置

```properties
strategy.grid.step.percent=1.0
strategy.grid.quantity=100
strategy.grid.max.levels=5

strategy.market.maker.spread.percent=0.4
strategy.market.maker.quantity=100
strategy.market.maker.requote.ticks=3
```

| 键 | 默认 | 含义 |
| --- | --- | --- |
| `strategy.grid.step.percent` | 1.0 | 网格间距，基准价的百分比 |
| `strategy.grid.quantity` | 100 | 每格股数，必须是 100 的整数倍 |
| `strategy.grid.max.levels` | 5 | 相对基准的最大档位绝对值 |
| `strategy.market.maker.spread.percent` | 0.4 | 双边总价差（%） |
| `strategy.market.maker.quantity` | 100 | 每边股数，必须是 100 的整数倍 |
| `strategy.market.maker.requote.ticks` | 3 | 每多少决策 tick 强制撤单重挂；0 关闭 |

策略列表示例：

```properties
agent.human.strategies=grid
agent.ai.strategies=risk(market-maker),random
```

单 agent 覆盖：

```properties
agent.Human_1.strategy.grid.step.percent=0.5
agent.AI_1.strategy.market.maker.requote.ticks=1
```

---

## 7. 边界情况说明

### 7.1 单边行情下的网格风险

- **持续下跌**：网格会在每个更低的档位买入，持仓与现金消耗持续增加，直到 `maxLevels`、现金不足或风控仓位上限。价格不反弹时，账面浮亏会扩大。
- **持续上涨**：网格会逐档卖出，卖完后没有库存，可能踏空后续上涨；策略不会主动追涨。
- **跳空/快速跨档**：本实现是“步进网格”，价格一次跨多档时直接在当前档位挂一张单，不补挂被跳过的中间档位。若需要完整梯形网格，需要改成多档位批量铺单。
- **T+1**：当日买入的股票不能当日卖出；网格卖单会因 `availableShares` 不足而被跳过，并在 rationale 中说明。
- **全局撤单开关**：如果开启 `cancel.before.decide`，网格的挂单会在每个决策前被撤销；listener 会清掉 pending，但 `lastTradedLevel` 不变，因此可能在同一档位反复撤/挂，降低成交概率。建议网格不启用全局撤单，改用风控/仓位上限控制风险。

### 7.2 做市商与撤单开关的冲突

- 做市商需要“撤旧单 → 重新双边挂单”。本实现通过 `shouldCancelOwnOrders` 请求 runner 撤单，**撤单发生在决策前**，所以策略上下文里不会看到自己的旧单。
- 全局 `strategy.cancel.before.decide=true` 时，runner 每个决策 tick 都会撤单；做市商看到空 active 集合就会重新挂单，等价于“每 tick requote”。这不会产生重复报价，但会增加撤单/挂单频率。
- `requote.ticks=0` 时策略不主动请求撤单，只在全局开关或订单全部成交后重新报价。
- 若做市商被 `RiskControlWrapper` 包装，wrapper 会转发 `shouldCancelOwnOrders`；不要在外层再写一个不转发的装饰器，否则定期撤单会失效。

### 7.3 做市商的其他边界

- **只做被动流动性**：bid 被限制在最优卖价之下，ask 被限制在最优买价之上；若盘口过窄/价格带触顶触底导致无法双边报价，策略跳过该符号，不会主动吃单。
- **不能做空**：卖边只能使用已有可卖持仓；初始持仓不足或 T+1 锁定时，卖边缺失，变成单边买盘。
- **多标的**：默认对所有没有活跃挂单的标的报价；每个标的一对，仓位与现金风险由风控/仓位上限约束。
- **库存风险**：价格持续下跌时做市商会不断买入；价格持续上涨时不断卖出，可能过早清空库存。建议配合 `RiskControlWrapper` 的仓位上限/止损。

---

## 8. 测试变更

### 8.1 新增

- `GridStrategyTest`（7）
- `MarketMakerStrategyTest`（6）

### 8.2 已有测试更新

| 测试类 | 更新内容 |
| --- | --- |
| `ConfigLoaderTest` | +2：网格/做市参数解析；非法网格数量、非法做市价差拒绝。 |
| `SimulationRunnerTest` | +1：策略通过 `shouldCancelOwnOrders` 请求撤单，runner 在下一 tick 撤销旧单并重新下单。 |
| `StrategyFactoryTest` | +2：创建 grid/market-maker；两者都能被 `RiskControlWrapper` 包装。 |
| `RiskControlWrapperTest` | +1：wrapper 转发 `shouldCancelOwnOrders`。 |
| `SimulationEnhancementTest` / 引擎 / CSV / 账户 | **无需修改**；`TradingStrategy` 新方法是默认方法。 |

### 8.3 结果

```text
Tests run: 131, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

---

## 9. 设计取舍与可优化点

1. **单活跃网格单**：优先避免同一档位重复挂单和叠仓；代价是一次只走一格，跳档不补。若需要完整网格，可改成 `Map<Integer, PendingOrder>` 多档位并批量铺单。
2. **基准价来源**：当前锁定首次观察到的 last price，没有 `grid.base.price` 配置。若需要回测固定基准，可在 `StrategyParameters` 增加 per-symbol base price。
3. **做市商报价范围**：默认所有符号；如果只想做一只股票，可增加 `market.maker.symbol` 过滤。
4. **撤单钩子**：`shouldCancelOwnOrders` 只传 tick，不传 context；这是为了在构建上下文前决定是否撤单。若未来需要根据盘口动态 requote，可重载为 `(tick, context)`，但要在 runner 中调整调用顺序。
5. **监听器注册**：Grid 依赖 `MarketBootstrap` 注册；通过 `StrategyFactory.create(String name, ...)` 直接创建 Grid 时 agentId 为 `anonymous`，需要调用方自行注册监听器。生产入口应使用 `create(AgentConfig, ...)`。
6. **费用/滑点**：网格和做市都按挂单价成交，未额外建模排队延迟；实际成交价由引擎的被动定价规则决定。

---

## 10. 快速验证

```bash
mvn test

# 网格 + 做市 + random 造市者
java -jar target/stock-trading-simulator.jar --config grid-mm-demo.properties --simulate
```

示例配置：

```properties
stocks=AAPL,GOOGL
AAPL=100.00
GOOGL=50.00
simulation.steps=40
simulation.ticks.per.day=100
agent.human.count=1
agent.human.initial.balance=100000.00
agent.human.strategies=grid
agent.ai.count=2
agent.ai.initial.balance=100000.00
agent.ai.strategies=market-maker,random
agent.initial.shares=AAPL:100,GOOGL:100
strategy.grid.step.percent=1.0
strategy.grid.quantity=100
strategy.grid.max.levels=5
strategy.market.maker.spread.percent=0.4
strategy.market.maker.quantity=100
strategy.market.maker.requote.ticks=3
```

> 若只配置 grid + market-maker、没有 random/动量等先制造价格波动，网格会因为没有价格穿越而长期 HOLD；做市商也会因为没有对手方成交而保持报价。演示时建议保留一个 random 或加入黑天鹅事件。
