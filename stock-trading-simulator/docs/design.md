# 系统设计说明（阶段一 + A 股规则 + 仿真增强）

本文档说明**阶段一核心业务**、**迭代一 A 股规则**与**迭代二仿真引擎增强**的架构、撮合流程、资金模型、
并发设计与扩展点。UML 图使用 Mermaid 编写，GitHub、IntelliJ Markdown 预览均可直接渲染。

- A 股规则变更见 [iteration-1-a-share-rules.md](iteration-1-a-share-rules.md)
- 决策间隔、黑天鹅事件与统一上下文见 [iteration-2-simulation-engine.md](iteration-2-simulation-engine.md)
- 单 Agent 撤单、全市场 Context、涨跌停内冲击见 [iteration-3-agent-context-blackswan.md](iteration-3-agent-context-blackswan.md)
- 事件逐标的落盘与 LLM 快照裁剪见 [iteration-4-llm-snapshot-events.md](iteration-4-llm-snapshot-events.md)

---

## 1. 范围

| 层 | 本阶段内容 | 阶段二计划 |
| --- | --- | --- |
| 表现层 | 控制台菜单、引导演示、逐 tick 播报、日切与事件播报 | JavaFX（深度图、K 线、持仓表、订单录入、事件按钮） |
| 业务层 | 撮合、订单簿、账户、策略、模拟循环、排行榜、涨跌停、整手、T+1、日切、费用、决策间隔、黑天鹅/宏观冲击 | 市价单、集合竞价、停牌 |
| 数据层 | CSV（订单/成交/事件/排行榜）、`config.properties` | 历史行情缓存、数据库、WebSocket 推送 |
| 智能体 | 随机策略、双均线动量策略、运行时间隔与撤单开关 | LLM 策略（DeepSeek）+ 多性格 + 记忆 |

设计目标：**确定性、可测试、可替换 UI、低 token 上下文**。

---

## 2. 分层架构

```mermaid
flowchart TD
    subgraph UI[表现层]
        CONSOLE[ui.console.ConsoleApp]
        DEMO[simulation.DemoScenario]
    end

    subgraph CORE[业务层]
        RUNNER[simulation.SimulationRunner]
        MARKET[simulation.SimulationMarket]
        AGENT[simulation.Agent]
        SIMCONFIG[simulation.SimulationConfig]
        STRATEGY[strategy.TradingStrategy<br/>Random / Momentum]
        ENGINE[engine.MatchingEngine]
        BOOK[engine.OrderBook]
        ACCOUNT[model.Account]
        LEADER[simulation.Leaderboard]
        EVENTBUS[event.MarketEventListener]
    end

    subgraph DATA[数据层]
        CONFIG[config.ConfigLoader]
        CSV[io.CsvTradeRecorder / CsvOrderRecorder / CsvEventRecorder / CsvReportWriter]
    end

    CONSOLE --> MARKET
    CONSOLE --> RUNNER
    CONSOLE --> LEADER
    CONSOLE --> CSV
    DEMO --> MARKET
    MARKET --> ENGINE
    RUNNER --> SIMCONFIG
    RUNNER --> AGENT
    AGENT --> STRATEGY
    RUNNER --> ENGINE
    MARKET --> EVENTBUS
    EVENTBUS --> CSV
    ENGINE --> BOOK
    ENGINE --> ACCOUNT
    ENGINE -. 成交监听器 .-> CSV
    CONFIG --> MARKET
```

**依赖方向**：`ui → simulation → engine → model`；`engine` 不依赖 `ui`，也不产生任何控制台输出。
这是阶段二能够"只换表现层、不动业务层"的前提。

---

## 3. 核心类图

```mermaid
classDiagram
    class MatchingEngine {
        -Map~String, OrderBook~ books
        -Map~String, Account~ accounts
        -Map~String, Double~ lastPrices
        -Map~String, Double~ preClosePrices
        -Set~String~ stSymbols
        -FeeSchedule feeSchedule
        -List~Trade~ trades
        -Map~Long, Order~ activeOrders
        -ReentrantLock lock
        +submitLimitOrder(traderId, symbol, side, price, qty) Order
        +cancelOrder(orderId, traderId) boolean
        +rolloverDay() int
        +getPriceBand(symbol) PriceBand
        +getMarketDepth(symbol, levels) MarketDepth
        +getAccounts() List
        +addListener(listener)
    }

    class OrderBook {
        -PriorityQueue~Order~ bids
        -PriorityQueue~Order~ asks
        -Map~Long, Order~ ordersById
        +add(order)
        +pollBest(side) Order
        +peekBest(side) Order
        +getDepth(side, levels) List
    }

    class Order {
        -long id
        -String traderId
        -String symbol
        -Side side
        -double price
        -int quantity
        -int filledQuantity
        -long sequence
        -OrderStatus status
        +fill(qty)
        +cancel()
        +getRemainingQuantity() int
    }

    class Trade {
        -long id
        -long sequence
        -String symbol
        -double price
        -int quantity
        -String buyerId
        -String sellerId
        -long buyOrderId
        -long sellOrderId
        -double commission
        -double stampTax
        -double transferFee
        -LocalDateTime timestamp
    }

    class Account {
        -double availableCash
        -double frozenCash
        -Map~String, Integer~ availableShares
        -Map~String, Integer~ frozenShares
        -Map~String, Integer~ todayBoughtShares
        +reserveCash(amount)
        +settleBuy(reserved, paid)
        +reserveShares(symbol, qty)
        +settleSell(symbol, qty, received)
        +addBoughtShares(symbol, qty)
        +applyDayRollover()
        +getEquity(prices) double
    }

    class PriceBand {
        -String symbol
        -double preClose
        -double limitUp
        -double limitDown
        -boolean st
    }

    class FeeSchedule {
        -double commissionRate
        -double stampTaxRate
        -double transferFeeRate
        +buyerFee(notional) double
        +sellerFee(notional) double
    }

    class TradingStrategy {
        <<interface>>
        +getName() String
        +decide(context) OrderIntent
    }

    class RandomStrategy
    class MomentumStrategy
    class StrategyContext
    class OrderIntent

    MatchingEngine "1" *-- "many" OrderBook : owns
    MatchingEngine "1" *-- "many" Account : owns
    MatchingEngine "1" o-- "many" Trade : records
    OrderBook "1" o-- "many" Order : queues
    Order "1" --> "1" Side
    TradingStrategy <|.. RandomStrategy
    TradingStrategy <|.. MomentumStrategy
    TradingStrategy ..> StrategyContext : reads
    TradingStrategy ..> OrderIntent : returns
    SimulationRunner ..> MatchingEngine : submits
    SimulationRunner ..> TradingStrategy : asks
```

---

## 4. 一次下单的时序

```mermaid
sequenceDiagram
    autonumber
    participant UI as ConsoleApp / Runner
    participant E as MatchingEngine
    participant A as Account
    participant B as OrderBook
    participant L as Listener (CSV)

    UI->>E: submitLimitOrder(trader, symbol, side, price, qty)
    E->>E: lock()
    E->>E: validate trader/symbol/price/qty + buy lot + price band
    alt BUY
        E->>A: reserveCash(price × qty × (1 + commission + transfer))
    else SELL
        E->>A: reserveShares(symbol, qty)  (available only, T+1 excluded)
    end
    E->>E: new Order(sequence++)

    loop while best opposite price crosses
        E->>B: peekBest(oppositeSide)
        E->>B: pollBest(oppositeSide)
        E->>A: settleBuy(reserved, notional + buyerFee)
        E->>A: settleSell(symbol, qty, notional - sellerFee)
        E->>E: fill both orders, record Trade with fees, update lastPrice
        E->>B: re-add resting order if partially filled
    end

    opt incoming has remainder
        E->>B: add(incoming)
    end
    E->>E: unlock()
    E-->>UI: Order (status, filled, remaining)
    E->>L: onOrderAccepted(order), onTrade(trade)...
```

**关键点**

1. 冻结发生在撮合之前，失败则整体拒绝（`TradingException`），不会出现"扣了钱没成交"。
2. 买单冻结额包含佣金与过户费；T+1 股票不在 `availableShares` 中，卖单无法冻结。
3. 成交价取**挂单方价格**：买单限价 176.50 撞上 176.00 的卖单，成交价是 176.00，买方享受 0.50 的价格改善。
4. 自成交不再过滤：同一交易员的买卖单可以互相成交（A 股规则）。
5. 监听器在 `unlock()` 之后调用，回调里可以安全地读取引擎（打印、写 CSV、刷新界面）。

---

## 5. 订单状态机

```mermaid
stateDiagram-v2
    [*] --> NEW: 提交并通过校验（已冻结）
    NEW --> FILLED: 一次全部成交
    NEW --> PARTIALLY_FILLED: 部分成交
    PARTIALLY_FILLED --> PARTIALLY_FILLED: 继续部分成交
    PARTIALLY_FILLED --> FILLED: 剩余全部成交
    NEW --> CANCELLED: 撤单（释放冻结）
    PARTIALLY_FILLED --> CANCELLED: 撤单（释放剩余冻结）
    FILLED --> [*]
    CANCELLED --> [*]
```

不变量：`filledQuantity + remainingQuantity == quantity` 在所有状态下都成立。

---

## 6. 资金、持仓与 A 股规则

### 6.1 三桶模型

每个账户把股票分为**可用（available）**、**冻结（frozen）**、**T+1 当日买入（todayBought）**三桶，
现金分为**可用**与**冻结**两桶：

```text
totalCash   = availableCash + frozenCash
totalShares = availableShares[symbol] + frozenShares[symbol] + todayBoughtShares[symbol]
```

- 卖单只能冻结 `availableShares`；`todayBoughtShares` 当日不可卖。
- 净值计入全部三桶股票，因为 T+1 股票仍然是持有人的资产。

### 6.2 冻结与结算

| 动作 | 买 | 卖 |
| --- | --- | --- |
| 下单 | 冻结 `limitPrice × qty × (1 + commissionRate + transferRate)` | 冻结 `qty` 股（仅 available） |
| 成交 u 股 @ p | `frozenCash -= limitPrice×u×factor`<br/>`availableCash += reserved - (p×u + buyerFee)`<br/>T+1 持仓 += u | `frozenShares -= u`<br/>`availableCash += p×u - sellerFee` |
| 撤单 / 日切 | 释放剩余 `limitPrice × remaining × factor` | 释放剩余 `remaining` 股 |

其中：

```text
buyerFee  = notional × (commissionRate + transferRate)
sellerFee = notional × (commissionRate + stampTaxRate + transferRate)
factor    = 1 + commissionRate + transferRate
```

**为什么必须冻结？**
初版代码只在下单时做一次余额检查，然后允许挂单。交易员有 100 元时可以在 90 元挂两张买单，
真正成交时才发现钱不够，只能跳过成交，破坏市场公平。冻结后，可用余额在挂单瞬间减少，
第二张单会被直接拒绝。T+1 则保证"当天买入的股票不能当天卖出"。

### 6.3 数值示例

`Human_2` 以 176.00 卖出 100 股，`AI_1` 以 176.50 买入 200 股，佣金 0.03%、印花税 0.05%、过户费 0.001%：

1. `Human_2` 冻结 100 股。
2. `AI_1` 冻结 `200 × 176.50 × 1.00031 = 35,310.94` 元。
3. 第一笔成交 100 股 @ 176.00：
   - `notional = 17,600`
   - 买方费用 = `17,600 × 0.00031 = 5.456`
   - 卖方费用 = `17,600 × (0.0003 + 0.0005 + 0.00001) = 14.256`
   - 买方从冻结中扣 `17,650 × 1.00031 = 17,655.4715`，其中 `17,605.456` 是实际支付，
     `50.0155` 退回可用现金；剩余冻结 `17,655.4715` 对应未成交的 100 股挂单
   - 卖方收到 `17,585.744`
4. `AI_1` 剩余 100 股挂单继续冻结；`Human_2` 的卖单已全部成交。

### 6.4 T+1 与日切

| 时点 | 动作 |
| --- | --- |
| 买入成交 | `todayBoughtShares[symbol] += u` |
| 日切（每 `simulation.ticks.per.day` 个 tick） | ① 撤销全部活跃委托，释放冻结现金/股票；② `todayBoughtShares` 并入 `availableShares`；③ `preClose = lastPrice` |

- 日切在每 N tick 的最后一个 tick 之后执行；模拟结束时若正好跑满整日，也会日切。
- 日切撤单通过监听器写入 `orders.csv`（事件 `CANCELLED`）。
- `preClose` 决定次日涨跌停：普通股票 ±10%，ST 股票 ±5%，价格按分四舍五入。

### 6.5 守恒性

不含费用时：

```text
买方现金净减少 = 卖方现金净增加 = tradePrice × quantity
买方股票净增加 = 卖方股票净减少 = quantity
```

含费用时：

```text
Σ现金减少量 = Σ(commission + stampTax + transferFee)
Σ股票保持不变
```

`ConcurrencyTest` 用零费率引擎断言 Σ现金 与 Σ股票 恒定；
`SimulationRunnerTest` 断言 `交易前现金 - 交易后现金 == Σ费用`。

### 6.6 整手与涨跌停

```text
BUY  quantity % 100 == 0，否则 INVALID_QUANTITY
SELL quantity >= 1 即可（允许零股）

limitUp   = roundToCent(preClose × (1 + 10% 或 5%))
limitDown = roundToCent(preClose × (1 - 10% 或 5%))
```

委托价必须在 `[limitDown, limitUp]` 内，否则抛 `PRICE_LIMIT_EXCEEDED`。

---

## 7. 并发模型

阶段一模拟循环是单线程的，但引擎已按多线程环境设计：

```mermaid
flowchart LR
    T1[Agent thread 1] --> L
    T2[Agent thread 2] --> L
    T3[Timer thread] --> L
    L{{Fair ReentrantLock}} --> S1[撮合]
    L --> S2[账户更新]
    L --> S3[成交记录]
    S1 --> SNAP[不可变快照<br/>MarketDepth / List.copyOf]
    SNAP --> GUI[GUI / 监听器]
```

| 机制 | 位置 | 说明 |
| --- | --- | --- |
| **公平锁** | `MatchingEngine.lock` | 避免高频 agent 饿死其他 agent；整个撮合是原子步骤 |
| **账户级同步** | `Account` 所有方法 | GUI 线程可随时读余额，不会读到中间态 |
| **锁外回调** | `notifyAccepted / notifyTrades` | 监听器不会与引擎死锁；CSV 写入不阻塞撮合太久 |
| **不可变快照** | `MarketDepth`、`List.copyOf` | 读取方拿不到内部集合，杜绝并发修改异常 |
| **防御性释放** | `submitLimitOrder` catch 分支 | 撮合内部异常时释放剩余冻结，避免账户被永久锁死 |

**性能取舍**：单锁串行化的吞吐量足以支撑每秒数千笔教学级撮合；
若未来要做高频撮合，可改为"按 symbol 分段锁 + 单一成交序号"，但会显著增加复杂度。

---

## 8. 不变量与测试映射

| 编号 | 不变量 | 验证方式 |
| --- | --- | --- |
| I1 | 零费率时 Σ 现金恒定；含费用时 Σ现金减少量 = Σ费用 | `ConcurrencyTest`、`SimulationRunnerTest` |
| I2 | Σ 股票恒定（含可用/冻结/T+1） | `ConcurrencyTest` |
| I3 | `filled + remaining == quantity` | `MatchingEngineTest.partialFill...` |
| I4 | 总资源 = 可用 + 冻结 + T+1 | `AccountTest`、`MatchingEngineTest` |
| I5 | 可用/冻结余额永不为负 | `ConcurrencyTest`、`AccountTest` |
| I6 | 只有 `买价 ≥ 卖价` 才成交 | `MatchingEngineTest.fullyMatches...` |
| I7 | 成交价等于挂单方限价 | `fullyMatchesAtRestingPrice`、`DemoScenario` |
| I8 | 同价先到先成交 | `priceThenTimePriority` |
| I9 | 允许自成交，且 T+1 持仓正确 | `selfTradeIsAllowed` |
| I10 | 冻结能阻止重复使用同一笔钱 | `frozenCashPreventsOverCommitment` |
| I11 | 委托价必须在当日涨跌停内 | `priceLimitRejectsOrdersOutsideBand`、`stStockUsesFivePercentBand` |
| I12 | 买单是 100 股整数倍，卖单可为零股 | `buyLotIsEnforcedButOddLotSellIsAllowed` |
| I13 | 当日买入不可卖，日切后可卖 | `t1SharesCannotBeSoldUntilRollover` |
| I14 | 日切撤单并释放冻结、更新 preClose | `rolloverCancels...`、`rolloverReleasesBothSides`、`priceBandFollowsPreviousCloseAfterRollover` |
| I15 | 事件 CSV 逐标的记录 tick/type/symbol/requested/applied | `CsvEventRecorderTest` |
| I16 | 上下文 ≤3 档盘口、≤8 个价格；LLM 快照默认全市场，compact 时裁剪 | `SimulationEnhancementTest.llmSnapshotIsCompact`、`compactSnapshotFiltersSymbols` |
| I17 | 跳过决策不撤单；单 Agent 撤单只影响本人 | `SimulationEnhancementTest` |
| I18 | 黑天鹅不修改 preClose，冲击价被截断在当日涨跌停内 | `priceShockKeepsOrderBook`、`priceShockClampsToDailyLimit` |

---

## 9. 关键设计取舍

| 决策 | 选择 | 理由 / 代价 |
| --- | --- | --- |
| 订单簿结构 | 两条 `PriorityQueue` | 课程规格明确要求；`O(log n)` 取最优价，`O(n)` 撤单在教学规模可接受。阶段二若需高频撤单可换 `TreeMap<price, Deque<Order>>` |
| 成交价 | 挂单价（被动方价格） | 与真实连续竞价一致，产生"价格改善"现象，便于演示 |
| 货币类型 | `double` | 教学项目、格式化到分；通过 0.01 tick 校验与测试控制误差。生产系统应用 `long` 分或 `BigDecimal` |
| 并发控制 | 单把公平锁 | 正确性优先；避免细粒度锁下的死锁与 ABA 问题 |
| 引擎输出 | 不打印，抛异常 + 监听器 | UI 可替换（控制台 → JavaFX → Web）；异常带 `Reason` 便于前端分支处理 |
| 初始持仓 | 按开盘价从现金扣除 | 保证初始净值 = 初始资金，收益率从 0 开始，排行榜公平 |
| 随机性 | 固定种子 + 每 tick 洗牌 | 可复现实验结果；洗牌消除"固定顺序先手优势" |
| 自成交 | 允许 | 对齐 A 股规则；删除原 `selfOrders` 旁路，撮合循环更简单 |
| 涨跌停 | 引擎维护 preClose，按 ±10%/±5% 校验 | 日切更新 preClose；价格按分四舍五入，ST 由 `SYMBOL.st` 配置 |
| 费用 | 比例费率、未取整入账 | 保证买方冻结额在多次部分成交时可加；CSV 显示两位小数 |
| T+1 | `todayBought` 桶 + 日切归并 | 卖出只能冻结 available；日切同时撤销全部挂单，模拟收盘 |

---

## 10. 阶段二扩展点

### 10.1 JavaFX 界面（不改引擎）

- **数据来源**：`engine.getMarketDepth(symbol, n)`、`engine.getAccounts()`、`engine.getTrades()`（全部线程安全）。
- **实时更新**：实现 `MatchingEngineListener`，在 `onTrade` 里 `Platform.runLater(...)` 刷新表格/图表。
- **下单**：直接调用 `engine.submitLimitOrder(...)`，捕获 `TradingException` 显示 `Reason`。
- **注意**：监听器在撮合线程被调用，UI 操作必须切回 JavaFX Application Thread。

### 10.2 多线程智能体

`SimulationRunner.run` 目前串行。改造方式：

1. 用 `ScheduledExecutorService` 每 N 秒触发一个 tick。
2. 每个 tick 把 agent 决策提交到线程池；`MatchingEngine` 已保证并发安全。
3. 若希望"同一 tick 内成交顺序可复现"，保留 `sequence` 并在提交前排序。
4. UI 侧用 `Platform.runLater` / 事件队列消费 `onTrade`。

### 10.3 LLM 策略

```java
public final class LlmStrategy implements TradingStrategy {
    public OrderIntent decide(StrategyContext context) {
        // 1. 组装 prompt：行情、盘口、现金、持仓、最近成交、历史决策
        // 2. HttpClient 调用（5s 超时）
        // 3. 解析 JSON：{"action":"BUY|SELL|HOLD","price":...,"quantity":...}
        // 4. 校验价格边界（context.getMaxBuyPrice / getMinSellPrice）
        // 5. 任何异常 -> 返回 OrderIntent.hold("LLM unavailable: ...")
    }
}
```

- 在 `StrategyFactory.create` 注册 `"llm"`，`config.properties` 写 `agent.ai.strategies=llm,...` 即可切换。
- `StrategyContext` 已提供**账户快照**、**全市场最新价/有限盘口/最近 8 个价格**，足够构造上下文。
- 建议的降级链：LLM → 动量策略 → HOLD；并用令牌桶做频率限制。
- 阶段二可给 `OrderIntent` 增加 `thought` 字段（已有 `rationale`），直接驱动"AI 心声播报"。

### 10.4 金融机制（迭代一已完成，后续扩展）

已实现：

- **涨跌停**：`PriceBand` + `MatchingEngine.preClosePrices`，普通 ±10%、ST ±5%
- **整手**：`TradingRules.BUY_LOT_SIZE = 100`，买单校验
- **手续费/印花税/过户费**：`FeeSchedule`，成交时扣减，`Trade` 与 CSV 记录
- **T+1 与日切**：`Account.todayBoughtShares`、`MatchingEngine.rolloverDay()`、`SimulationRunner` 调度
- **差异化决策间隔 / 决策前撤单**：`Agent` 常驻字段，tick 循环不读文件
- **黑天鹅 / 宏观冲击**：`SimulationMarket.triggerBlackSwan` / `applyMacroShock`，事件逐标的 5 列（请求/实际幅度）

仍待实现：

- **市价单**：新增 `OrderType`，以 `context.getMaxBuyPrice()` 冻结、立即吃单、剩余撤销（IOC）
- **集合竞价 / 停牌 / 多事件计划**：在日切与 tick 调度层扩展
- **最低 5 元佣金**：需订单级费用台账，避免逐笔最低收费破坏冻结可加性
- **JavaFX 事件按钮**：直接调用现有公开 API，无需改业务层

---

## 11. 已知限制

1. 仅支持限价单；无市价单、IOC/FOK、冰山单（下一迭代）。
2. 无集合竞价、停牌、退市整理等特殊交易阶段。
3. 佣金按成交额比例收取，未实现"最低 5 元"；费用未按分四舍五入入账。
4. 费用以双边合计记录在 `Trade` 中，未拆分买方/卖方明细。
5. 金额使用 `double`，通过 0.01 校验和测试控制误差，但不是分毫不差的定点会计。
6. 会话状态仅在内存；CSV 只写不读，暂不支持回放。
7. 只有控制台界面；图表、深度图在阶段二。
8. 排行榜只有收益率；夏普比率、最大回撤、胜率待补。
9. 单进程；未做持久化与断点恢复。
10. LLM 的 prompt 组装与 JSON 解析尚未实现；当前只提供 `toLlmSnapshot()` 的统一行情结构。
11. 黑天鹅配置支持旧单事件与 `blackswan.events` 多事件；截断告警为 stderr 一行，未接入结构化日志系统。
12. 事件 CSV 记录请求冲击幅度；截断后的实际幅度保存在 `PriceShockResult` 中，未新增 CSV 列以保持兼容。

---

## 12. 仿真引擎增强（迭代二/三）

### 12.1 启动时缓存

```text
ConfigLoader ──> AppConfig ──> AgentConfig(decideIntervalTick, cancelBeforeDecide)
                        └───> SimulationConfig(ticksPerDay, limits, plans, fees, seed)
MarketBootstrap ──> Agent(config, strategy) / SimulationMarket / MatchingEngine
```

`SimulationRunner` 构造时缓存 `SimulationConfig`、`List<Agent>`、`List<String> symbols`。
tick 循环只读这些内存对象；没有 properties 读取，也没有热更新入口。

### 12.2 决策节奏与撤单

```text
if (tick - agent.lastDecideTick >= agent.decideIntervalTick):
    agent.lastDecideTick = tick
    if agent.cancelBeforeDecide: cancel all active orders of this agent
    context = full-market compact snapshot
    intent = agent.strategy.decide(context)
else:
    decision = IDLE; resting orders remain in the book
```

- `decideIntervalTick` 就是 LLM 的天然限流，不需要额外 timer。
- 跳过决策时不构造上下文、不调用策略、不撤单。
- `cancelBeforeDecide` 来自单 Agent 配置，未配置时由 loader 用全局默认兜底。

### 12.3 黑天鹅 / 宏观冲击

```text
SimulationMarket.triggerBlackSwan(symbol, pct)
    -> MatchingEngine.applyPriceShock(symbol, pct)
       // lastPrice only; clamp to [limitDown, limitUp]; preClose unchanged
    -> PriceShockResult list (requested/applied/clamped)
    -> MarketEvent per symbol (requested pct, applied pct)
    -> listeners: CsvEventRecorder / Console / GUI
```

- `symbol == null` 表示全市场；`applyMacroShock(pct)` 固定全市场。
- 每个受影响标的单独一条事件，记录 requested/applied 幅度。
- preClose 当日固定，冲击最多到跌停/涨停，不修改 preClose。
- 不清理订单簿，挂单继续参与撮合；新委托继续走标准涨跌停校验。
- 自动事件在 `blackswan.tick` 的决策前触发；支持多条 `blackswan.events`，启动时一次缓存。
- 截断时只输出一行 warning。

### 12.4 统一全市场上下文

- `SimulationConfig.HISTORY_LIMIT = 8`，`DEPTH_LEVELS = 3`。
- 所有 Agent 看到同一份全市场公开行情；Random/Momentum/LLM 都可自主选股。
- `TradingStrategy.decideAll()` 支持一次决策提交多只标的的批量意图，默认兼容原有单 intent 策略。
- `StrategyContext` 不含完整订单簿、成交流水或日志。
- `toLlmSnapshot()` 默认返回全市场 `market` 映射，每只股票只含 last/change/limit/bestBid/bestAsk/最近 5 价，控制 token。
- `llm.snapshot.compact=true` 时只保留持仓、有挂单、涨幅榜前 N 标的；快照 `scope=FILTERED`，信息集被裁剪需在对比文档标注。
