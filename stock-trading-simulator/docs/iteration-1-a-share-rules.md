# 迭代一：A 股真实规则底层改造（变更说明）

> 对应需求：【迭代板块 1：A 股真实规则底层改造】
> 目标：在**不改写 `MatchingEngine` 撮合 `while` 主循环结构**的前提下，补齐 A 股的价格笼子、整手、T+1、日切与交易费用规则。

---

## 1. 需求与实现位置对照

| # | 需求 | 实现位置 | 关键点 |
| --- | --- | --- | --- |
| 1 | 允许同一交易员自成交 | `MatchingEngine.match` | 删除原 `selfOrders` 跳过逻辑；保留原 `while` 循环、`peekBest → pollBest → execute` 结构 |
| 2 | 涨跌停校验 | `model/TradingRules`、`model/PriceBand`、`MatchingEngine.submitLimitOrder` | 每只股票维护 `preClosePrices`；普通 ±10%，ST ±5%；超出抛 `TradingException(PRICE_LIMIT_EXCEEDED)` |
| 2 | 单只股票 ST 配置 | `config.properties` 的 `TSLA.st=true`；`ConfigLoader.parseStStocks` | 默认 `false`；未知股票的 `.st` 配置直接报错，防止拼写错误静默生效 |
| 3 | 买入 100 股整数倍 | `MatchingEngine.requireBuyLot` | `BUY` 数量必须是 100 的倍数；`SELL` 允许零股（1、20、150 等） |
| 4 | T+1 持仓 | `model/Account.todayBoughtShares` | 买入成交进入 `todayBoughtShares`；`reserveShares` 只认 `availableShares`；净值仍计入 T+1 |
| 4 | 模拟交易日与日切 | `SimulationRunner`、`MatchingEngine.rolloverDay` | 每 `simulation.ticks.per.day` 个 tick 日切：撤全部活跃单、释放冻结、T+1 解禁、`preClose = 最新价` |
| 5 | 手续费/印花税/过户费 | `model/FeeSchedule`、`MatchingEngine.execute`、`model/Trade` | 佣金、过户费双边；印花税仅卖方；结算时从现金扣减 |

---

## 2. 修改/新增的文件

### 新增

| 文件 | 作用 |
| --- | --- |
| `model/TradingRules.java` | 100 股整手、±10%/±5%、分位取整、涨跌停价计算 |
| `model/PriceBand.java` | 单只股票当日价格笼子（preClose、limitUp、limitDown、ST 标记） |
| `model/FeeSchedule.java` | 佣金/印花税/过户费费率与买卖双方费用计算 |
| `docs/iteration-1-a-share-rules.md` | 本说明文件 |

### 修改

| 文件 | 修改内容 |
| --- | --- |
| `model/Account.java` | 新增 `todayBoughtShares` 桶、`addBoughtShares`、`applyDayRollover`；`getTotalShares`/`getEquity`/`copy`/`toString` 计入 T+1；`reserveShares` 提示 T+1 锁定 |
| `model/Trade.java` | 新增 `commission`、`stampTax`、`transferFee` 字段与 getter、`getTotalFees()` |
| `model/Order.java` | 移除已不再使用的 `getReservedCash()`（冻结额现在包含买方费用） |
| `engine/TradingException.java` | 新增 `Reason.PRICE_LIMIT_EXCEEDED` |
| `engine/MatchingEngine.java` | 新增 `preClosePrices`、`stSymbols`、`feeSchedule`；三参构造器；涨跌停/整手校验；删除自成交跳过；成交时计费；`rolloverDay()`；`getPriceBand(s)`、`getPreClosePrice`、`getTotalFees` |
| `config/AppConfig.java` | 新增 `stStocks`、`ticksPerDay`、`feeSchedule` |
| `config/ConfigLoader.java` | 解析 `SYMBOL.st`、`simulation.ticks.per.day`、三项费率；费率/ST 校验 |
| `resources/config.properties` | 新增 ST、日切长度、费率配置；初始持仓改为 100/50/20 股（保证演示可卖整手） |
| `simulation/MarketBootstrap.java` | 用 `stStocks + feeSchedule` 构造引擎 |
| `simulation/SimulationRunner.java` | 日切调度；上下文注入 `PriceBand` 与 `FeeSchedule` |
| `simulation/SimulationCallback.java` | 新增 `onDayRollover(tick, day, cancelledOrders)` |
| `simulation/DemoScenario.java` | 改为 100 股整手、T+1 展示、费用展示、部分成交演示 |
| `strategy/StrategyContext.java` | 新增盘口价格笼子、费率、`maxAffordableBuyLots`、`clampToBand` |
| `strategy/RandomStrategy.java` / `MomentumStrategy.java` | 买入按 100 股整手下单；报价优先吃对手价并夹在涨跌停内 |
| `ui/console/ConsoleApp.java` | 行情显示 preClose/涨跌停/ST；账户显示 T+1；日切播报；报告显示总费用 |
| `io/CsvTradeRecorder.java` | `trades.csv` 增加 `commission,stampTax,transferFee` 三列 |

---

## 3. 新增配置项

```properties
# 一个模拟交易日包含的 tick 数
simulation.ticks.per.day=20

# 单只股票是否 ST（默认 false）
TSLA.st=true

# 交易费用（成交额的比例）
fee.commission.rate=0.0003     # 佣金，双边
fee.stamp.tax.rate=0.0005      # 印花税，仅卖方
fee.transfer.rate=0.00001      # 过户费，双边
```

初始持仓同步调整为 `agent.initial.shares=AAPL:100,GOOGL:50,TSLA:20`，让每个账户有足够股票卖出一个 100 股整手。

---

## 4. 关键规则与公式

### 4.1 涨跌停

```text
limitUp   = roundToCent(preClose × (1 + pct))
limitDown = roundToCent(preClose × (1 - pct))
pct = 10% 普通股票；5% ST 股票
roundToCent 采用四舍五入到 0.01
```

- 初始 `preClose = 配置开盘价`。
- 日切时 `preClose = 当日最后成交价`（当日无成交则保持不变）。
- 委托价落在 `[limitDown, limitUp]` 内（含边界）才允许；否则抛 `PRICE_LIMIT_EXCEEDED`。
- 价格笼子只校验**限价委托**，本迭代尚未实现市价单。

### 4.2 整手

```text
BUY  quantity % 100 == 0，否则 INVALID_QUANTITY
SELL quantity >= 1 即可（允许零股）
```

### 4.3 T+1 与日切

| 时点 | 动作 |
| --- | --- |
| 买入成交 | `todayBoughtShares[symbol] += qty`，当日不可卖 |
| 卖出委托 | 只能冻结 `availableShares`；T+1 股票不参与冻结 |
| 日切（每 N tick） | ① 撤销全部活跃委托并释放冻结资金/股票；② `todayBoughtShares` 合并进 `availableShares`；③ `preClose = lastPrice` |

- 每 N 个 tick 的**最后一个 tick 结束后**日切；若总 tick 数不是 N 的整数倍，最后不足一天的部分不日切。
- 日切撤单会通过监听器写入 `orders.csv`（事件 `CANCELLED`）。

### 4.4 费用

对一笔成交额 `notional = price × quantity`：

```text
买方支付 = notional + commission(买方) + transferFee(买方)
卖方收到 = notional - commission(卖方) - stampTax(卖方) - transferFee(卖方)

commission   = notional × fee.commission.rate        （双边）
stampTax     = notional × fee.stamp.tax.rate          （仅卖方）
transferFee  = notional × fee.transfer.rate           （双边）
```

- 买单冻结现金 = `限价 × 数量 × (1 + commissionRate + transferRate)`，价格改善与费用差额在成交时退回。
- `Trade.commission` / `transferFee` 记录**双边合计**，`Trade.stampTax` 记录卖方印花税；`Trade.getTotalFees()` 为三者之和。
- 费用使用未取整的 `double` 参与现金结算，CSV/控制台显示到分。这样买方冻结额在多次部分成交时可精确相加；若每笔四舍五入到分，冻结余额可能差几分钱。

### 4.5 自成交

`match` 的 `while` 结构保持原样：

```java
while (incoming.getRemainingQuantity() > 0) {
    Order best = book.peekBest(opposite);
    if (best == null || !canMatch(incoming, best)) break;
    book.pollBest(opposite);
    execute(incoming, best, book, executed);
}
```

仅删除了原来的 `selfOrders` 分支与 `finally` 回填逻辑。

---

## 5. 受影响的原有单元测试（已同步调整）

| 测试类 | 调整原因 | 具体调整 |
| --- | --- | --- |
| `MatchingEngineTest` | 买入必须 100 股整手；T+1 使买入股票进入 `todayBoughtShares`；自成交改为允许 | 所有 BUY 数量改为 100 的倍数；`getAvailableShares` 断言改为 `getTodayBoughtShares`/`getTotalShares`；`selfTradeIsPrevented` 改为 `selfTradeIsAllowed`；资金/成交数量按 100 股重算 |
| `AccountTest` | Account 新增 T+1 桶 | 原股票冻结测试改用 100 股；新增 T+1 锁定/日切/净值/copy 测试 |
| `ConfigLoaderTest` | 配置新增 ST、日切、费率；初始持仓改为 100 股 | 更新内置配置断言；新增 ST/费率/ticksPerDay 校验用例 |
| `SimulationRunnerTest` | 成交会产生费用，现金不再完全守恒；日切会撤单并释放 T+1 | 改为断言 `cashBefore - cashAfter == 总费用`；断言跑满整日后 `todayBought = 0`；新增日切回调次数断言 |
| `ConcurrencyTest` | BUY 数量必须整手 | 委托数量改为 `100 × (1 + k % 3)`；增加 T+1 非负断言；继续使用零费率引擎保证现金守恒 |
| `CsvPersistenceTest` | `trades.csv` 新增费用列；BUY 整手 | 更新表头与列下标；成交数量改为 100；新增“费用列写入”用例 |

## 6. 新增测试

`MatchingEngineTest`：

- `selfTradeIsAllowed`：同一账户买卖 100 股，成交 1 笔，T+1 持仓正确
- `priceLimitRejectsOrdersOutsideBand`：普通股 ±10%，边界 110.00/90.00 允许，110.01/89.99 拒绝
- `stStockUsesFivePercentBand`：ST 股 105.00 允许、105.01 拒绝，band 为 95.00–105.00
- `priceBandFollowsPreviousCloseAfterRollover`：日切后 `preClose=105`，次日涨跌停 94.50–115.50
- `rolloverCancelsRestingOrdersAndReleasesCash`：日切撤单、释放冻结
- `rolloverReleasesBothSides`：带费用冻结的买单与冻结股票的卖单都在日切释放
- `t1SharesCannotBeSoldUntilRollover`：当日买入不能卖，日切后可卖
- `feesAreChargedToBothSides`：佣金/印花税/过户费金额、双方现金、`getTotalFees`
- `priceImprovementRefundsFeeInclusiveReserve`：限价 101 成交 100，买方按成交价+费用支付并退回差额
- `buyLotIsEnforcedButOddLotSellIsAllowed`：BUY 150 拒绝，SELL 150 允许

`CsvPersistenceTest`：

- `tradeLogContainsFees`：`6.00,5.00,0.20` 三列正确落盘

`AccountTest`：

- `t1SharesAreLockedUntilRollover`
- `equityIncludesT1Shares`
- 原 copy 用例覆盖 T+1 桶

`ConfigLoaderTest`：

- `stFlagAndDayLengthAreParsed`
- `unknownStSymbolIsRejected`
- `invalidFeeRateIsRejected`
- `malformedTicksPerDayIsRejected`

`SimulationRunnerTest`：

- `dayRolloverIsReported`：45 tick 在 20/40 触发两次日切

---

## 7. 验证结果

```text
mvn test
Tests run: 48, Failures: 0, Errors: 0, Skipped: 0
```

`mvn exec:java` / `java -jar` 验证：

- `--demo`：100 股整手、时间优先、价格改善、部分成交、T+1 冻结、费用展示均正常
- `--simulate --steps 60 --delay 0`：日切在第 20/40/60 tick 触发；60 tick 内 24 笔成交、1750 股、费用 343.11 元；无非法委托
- `trades.csv` 含 `commission,stampTax,transferFee`
- `orders.csv` 记录日切撤单的 `CANCELLED`

---

## 8. 设计假设与待确认事项

1. **佣金最低 5 元未实现**。当前佣金 = 成交额 × 费率，无最低收费。原因是部分成交时“每笔最低 5 元”会破坏买方冻结资金的可加性（100 股分 5 笔成交可能收 5×5 元）。若老师要求，可改为“按订单累计成交额计费”的订单级费用台账。
2. **费用未按分四舍五入参与现金结算**。`Trade` 中保存原始比例金额，CSV/控制台显示两位小数；现金是 `double` 精度。若要求严格到分，建议整体改用 `long` 分或 `BigDecimal`。
3. **`Trade` 的费用字段是双边合计**：`commission` = 买方 + 卖方，`transferFee` = 买方 + 卖方，`stampTax` = 卖方。若需要“买方费用/卖方费用”分列，可在 `Trade` 增加两个字段并扩展 CSV。
4. **日切在每 N tick 的最后一个 tick 后执行**，包括模拟的最后一个 tick；因此跑满整日后所有挂单都被撤销，T+1 全部解禁。
5. **ST 配置键为 `SYMBOL.st=true`**，未知股票使用该键会直接报错。
6. **涨跌停价四舍五入到分**（`Math.round` 半向上），与 A 股常见处理一致；若交易所对特例有不同舍入规则，可调整 `TradingRules.roundToCent`。
7. **本迭代未实现市价单**，因此价格笼子只拦截限价委托；市价单将在后续迭代以“按笼子边界冻结 + 立即成交/撤余”的方式实现。
