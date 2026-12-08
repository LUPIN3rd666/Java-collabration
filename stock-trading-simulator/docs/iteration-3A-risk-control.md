# 迭代 3-A：RiskControlWrapper 风控装饰器

> 对应需求：在任意 `TradingStrategy` 外层嵌套 `RiskControlWrapper`，实现总仓位上限、单票仓位上限、个股止损、频繁交易冷却；参数在启动阶段一次性加载进 `AgentConfig`。
>
> 本文只说明本次“改了什么、为什么这样改、哪些测试需要关注”。使用说明见 [README](../README.md)。

---

## 1. 结论速览

- 新增 **2 个主代码文件** + **1 个测试文件**，修改 **8 个已有主代码/资源文件**。
- 装饰器不侵入引擎、不修改 `RandomStrategy` / `MomentumStrategy`，通过 `StrategyFactory` 在启动时包装。
- 成本基准使用**加权平均成本（含买方手续费）**，由 `Account` 在成交时维护。
- 冷却按**仿真 tick** 计算，不依赖墙钟时间；因此 `--delay 0` 的快进模拟结果仍然确定、可复现。
- 全量测试：**91 个通过**（本次新增 11 个 `RiskControlWrapperTest`，并在已有测试类中补充 8 个用例）。

---

## 2. 新增文件

| 文件 | 作用 |
| --- | --- |
| `src/main/java/com/trading/config/RiskControlConfig.java` | 不可变风控参数对象；构造时校验百分比、冷却 tick、窗口大小；提供 `disabled()` 与 `withEnabled()`。 |
| `src/main/java/com/trading/strategy/RiskControlWrapper.java` | 实现 `TradingStrategy` + `MatchingEngineListener` 的装饰器；四条规则、批量意图处理、成交 tick 记录。 |
| `src/test/java/com/trading/strategy/RiskControlWrapperTest.java` | 11 个单元测试：两条仓位上限、卖出放行、批量累计、止损卖全部、T+1 锁定、已挂卖单原因区分、冷却、窗口限频、禁用透传、工厂包装。 |

---

## 3. 修改文件

| 文件 | 修改点 |
| --- | --- |
| `model/Account.java` | 新增 `averageCost` 映射与 `getAverageCost` / `getPositionCost` / `getAverageCosts`；新增 `addShares(symbol, qty, unitCost)` 与 `addBoughtShares(symbol, qty, unitCost)`；`settleSell` 在清仓时删除成本；`removeShares` 同步维护成本；`copy()` 复制成本。旧签名保留，避免破坏已有调用。 |
| `engine/MatchingEngine.java` | 初始持仓改为 `addShares(..., referencePrice)`；买入成交按 `(notional + buyerFee) / quantity` 记录单位成本，使止损参考价包含买方费用。 |
| `config/AgentConfig.java` | 新增 `RiskControlConfig riskConfig` 字段、8 参构造器、`getRiskConfig()` / `isRiskEnabled()`；旧构造器默认 `RiskControlConfig.disabled()`，完全向后兼容。 |
| `config/ConfigLoader.java` | 新增 `risk.*` 全局参数与 `agent.<id>.risk.*` 覆盖；新增 `risk(base)` 策略表达式解析；解析仍是启动时一次完成，tick 循环不读文件。 |
| `strategy/StrategyFactory.java` | 新增 `create(AgentConfig, seed, bound)`：按 `riskEnabled` 返回裸策略或 `RiskControlWrapper`；保留原 `create(String, ...)` 作为无风控入口。 |
| `simulation/MarketBootstrap.java` | 改用新的工厂方法；若策略是 `RiskControlWrapper`，注册为引擎监听器（冷却需要自己的成交事件）。 |
| `src/main/resources/config.properties` | 增加 `risk.*` 配置段和 `risk(...)` 示例；默认 `risk.enabled=false`，不改变既有仿真结果。 |
| `ui/console/ConsoleApp.java` | 被风控拦截时，在 tick 行下额外打印一行 `rationale`（只打印 `risk:` / `stop-loss` 前缀，普通 tick 行长度不变）。 |

---

## 4. 四条规则与优先级

处理顺序（前者优先）：

```text
止损（可覆盖子策略） > 冷却 > 总仓位上限 > 单票仓位上限 > 子策略原意图
```

### 4.1 止损

- 条件：`(lastPrice - averageCost) / averageCost * 100 <= -stopLossPercent`。
- 动作：卖出该标的**全部可卖**持仓，价格取最优买价；买盘为空时取最新价，并 `clampToBand` + `roundToCent`。
- T+1 锁定导致 `availableShares == 0` 时不能卖：返回 HOLD，rationale 写明 `stop-loss locked by T+1`，同时阻止子策略继续加仓。
- 止损在调用子策略之前执行，因此可以短路 LLM 调用，节省 token 与延迟。

### 4.2 频繁交易冷却

- 状态：`Deque<Integer> fillTicks`，最多保留 64 条，内存中维护，不写文件。
- 规则 A：`currentTick - lastFillTick < cooldownTicks` 时，拦截所有子策略订单。
- 规则 B：`fillTicks.size() >= maxFillsPerWindow`（窗口 `fillWindowTicks`）时，拦截所有子策略订单。
- 止损不受冷却限制。
- 成交 tick 由 `MatchingEngineListener.onTrade` 记录；`MarketBootstrap` 负责注册监听器。

### 4.3 总仓位上限

```text
equity            = Account.getEquity(lastPrices)
currentStockValue = equity - totalCash
notional          = intent.price × intent.quantity
postTotal         = currentStockValue + notional
limit             = equity × maxTotalPositionPercent / 100
```

`postTotal > limit` 时拦截。

### 4.4 单票仓位上限

```text
currentSymbolValue = account.getTotalShares(symbol) × lastPrice
postSymbol         = currentSymbolValue + notional
limit              = equity × maxSymbolPositionPercent / 100
```

`postSymbol > limit` 时拦截。

> 3-B 联调时发现并修复了一个缺口：仓位上限原先只算已成交持仓，没算**已挂未成交买单**，同一信号可连续挂单堆仓。现在 `StrategyContext` 额外携带最小的 `openBuyNotional` / `openBuyNotionalBySymbol`，上述 `currentStockValue` 和 `currentSymbolValue` 都包含这部分。详见 [iteration-3B-mean-reversion-rsi.md](iteration-3B-mean-reversion-rsi.md) 第 7 节。

### 4.5 批量意图

`TradingStrategy.decideAll` 可能一次返回多笔订单。装饰器按顺序处理，并在通过一笔 BUY 后把 notional 累加到投影值中，因此两笔“单独看都不超限”的买单合计超限时，第二笔会被拦截；SELL 会先从投影中扣减，为后续买单腾出空间。

---

## 5. 配置

### 5.1 全局参数

```properties
risk.enabled=false

risk.max.total.position.percent=80
risk.max.symbol.position.percent=30
risk.stop.loss.percent=8
risk.cooldown.ticks=2
risk.max.fills.per.window=4
risk.fill.window.ticks=10
```

| 键 | 含义 | 默认 |
| --- | --- | --- |
| `risk.enabled` | 是否给所有 agent 自动加风控 | `false` |
| `risk.max.total.position.percent` | 股票总市值 / 总资产上限 | `80` |
| `risk.max.symbol.position.percent` | 单票市值 / 总资产上限 | `30` |
| `risk.stop.loss.percent` | 浮亏阈值（0 表示关闭止损） | `8` |
| `risk.cooldown.ticks` | 成交后冷却 tick 数 | `2` |
| `risk.max.fills.per.window` | 窗口内最大成交笔数 | `4` |
| `risk.fill.window.ticks` | 成交统计窗口长度（tick） | `10` |

### 5.2 单独包装某个 agent

```properties
# 只给 AI_1 加风控，其他 agent 保持原样
agent.AI_1.risk.enabled=true

# 或者用表达式强制包装（优先级高于 agent.X.risk.enabled=false）
agent.human.strategies=risk(random),momentum
agent.ai.strategies=risk(momentum),risk(random),random
```

### 5.3 参数覆盖

```properties
risk.enabled=true
risk.stop.loss.percent=8

# 每个 agent 可单独覆盖任意参数
agent.AI_1.risk.enabled=true
agent.AI_1.risk.stop.loss.percent=5
agent.Human_1.risk.max.total.position.percent=60
```

解析在 `ConfigLoader` 启动阶段完成；`AgentConfig` 持有不可变的 `RiskControlConfig`，tick 循环只读内存对象。

---

## 6. 成本基准

- 方法：**加权平均成本**，按股计算。
- 买入：`newAvg = (oldAvg × heldBefore + fillPriceIncludingFees × qty) / (heldBefore + qty)`。
- 卖出：平均成本不变；清仓时删除条目。
- 买方费用（佣金 + 过户费）计入单位成本，因此止损参考价是**盈亏平衡价**，不是原始成交价。
- T+1 买入的股票参与成本计算（它们已经被拥有，只是暂不可卖）。
- 初始持仓（`endowShares`）以开盘价作为成本。

---

## 7. 线程安全与监听器

- `RiskControlWrapper` 的成交 tick 状态用 `synchronized` 保护；`lastSeenTick` 是 `volatile`。
- `onTrade` 在引擎释放锁之后被调用，内部不调用引擎，不会死锁。
- 装饰器只读取 `StrategyContext` 中的账户快照、最新价、盘口和价格带；没有新增全量订单簿或全市场数据注入。
- **注册要求**：`MarketBootstrap` 会自动把包装器注册为引擎监听器。若在测试或其他入口手工 `new RiskControlWrapper(...)`，需要自行 `engine.addListener(wrapper)`，否则冷却规则看不到成交。

---

## 8. 测试变更

### 8.1 新增

`RiskControlWrapperTest`（11 个）：

1. 总仓位上限拦截买入；
2. 单票仓位上限拦截买入；
3. 超限时卖出仍放行；
4. 批量买入累计检查；
5. 止损卖出全部可卖持仓且覆盖子策略；
6. T+1 锁定亏损仓位返回 HOLD；
7. 已有挂卖单时不误报为 T+1；
8. 成交后冷却拦截、到期释放；
9. 窗口内成交笔数超限暂停；
10. `risk.enabled=false` 透传；
11. `StrategyFactory` 包装后名称为 `risk(random)`。

### 8.2 需要更新的现有测试

| 测试类 | 更新内容 |
| --- | --- |
| `AccountTest` | 新增“平均成本随买卖变化 / 清仓删除 / 复制携带成本”用例；原有冻结、T+1、净值用例不受影响。 |
| `MatchingEngineTest` | 新增“成交记录平均成本（含买方费用）”用例；原有断言不变。 |
| `ConfigLoaderTest` | 新增“全局风控参数解析”“`risk(...)` 强制启用”“per-agent 覆盖”“非法百分比”“嵌套 risk 拒绝”用例；内置配置断言增加 `risk` 默认关闭。 |
| `SimulationRunnerTest` | 新增“启用风控的完整仿真”集成测试：包装器接入、运行完成、至少一条 `risk:` 拦截、现金只减少手续费。 |
| `SimulationEnhancementTest` | **无需修改**：`StrategyContext` 构造签名未变。 |
| `CsvPersistenceTest` / `CsvEventRecorderTest` / `ConcurrencyTest` | **无需修改**：CSV 字段与引擎接口未变。 |

### 8.3 运行

```bash
mvn test
```

当前结果：`Tests run: 91, Failures: 0, Errors: 0`。

---

## 9. 设计取舍与可优化点

1. **止损卖全部可卖持仓**：按本次确认实现。若希望卖 50% 或分批，可在 `RiskControlConfig` 增加 `stopLossSellFraction`，在 `stopLossIntents` 中按比例取整（注意卖出允许零股）。
2. **冷却拦截所有子策略订单**：按本次确认实现；若只想拦买入，可在 `decideAll` 的 `Action.BUY` 分支内调用冷却检查。
3. **冷却按 tick 而非墙钟**：保证快进模拟和单元测试确定性；若未来接实时 Web 仿真，可在 `SimulationRunner` 侧把 tick 换成真实时间戳，装饰器逻辑不变。
4. **成交 tick 归属**：`onTrade` 没有 tick 字段，使用 `lastSeenTick`（最近一次决策 tick）。如果挂单在两次决策之间成交，冷却会保守地多算 1 个 tick；对风控是安全方向。
5. **未加最小订单金额**：如果希望额外抑制“dust order”，可增加 `risk.min.order.notional`，在仓位检查前拦截小额订单。
6. **未加最大回撤/夏普**：属于组合绩效指标，不适合放在下单前装饰器里；建议放到 `Leaderboard` / 报告层。
7. **成本口径**：当前只维护平均成本，不维护已实现盈亏；若报告需要，可在 `Account` 增加 `realizedPnl`，在 `settleSell` 中按 `(sellPrice - averageCost) × qty` 累加。
8. **包装器只支持一层**：`risk(risk(...))` 被配置解析拒绝，避免同一仓位被重复限额。

---

## 10. 快速验证

```bash
# 全量测试
mvn test

# 用启用风控的配置跑 15 个 tick
java -jar target/stock-trading-simulator.jar --config risk-demo.properties --simulate
```

`risk-demo.properties` 示例：

```properties
stocks=AAPL
AAPL=100.00
simulation.steps=15
simulation.ticks.per.day=100
agent.human.count=1
agent.human.initial.balance=100000.00
agent.human.strategies=risk(random)
agent.ai.count=0
agent.initial.shares=AAPL:100
risk.enabled=true
risk.max.total.position.percent=50
risk.max.symbol.position.percent=20
risk.stop.loss.percent=5
risk.cooldown.ticks=2
risk.max.fills.per.window=3
risk.fill.window.ticks=5
output.directory=data-risk-test
```

控制台会把被拦截的意图显示为 `HOLD`；具体原因在 `OrderIntent.rationale` 中（`risk: ...` / `stop-loss ...`），测试直接断言这些字符串。
