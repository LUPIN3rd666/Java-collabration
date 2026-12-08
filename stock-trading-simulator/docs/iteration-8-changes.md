# 迭代 8 变更说明：A 股热门股池、LLM 个体配置、暂停与日志分类

> 本轮结果：**326 个测试全绿**（`mvn test`）
> 真实运行：启动拉取 10 只 A 股热门股 + 3 只备用股；`deepseek-chat` 真实调用返回 WAIT；GUI 启动冒烟通过。

---

## 1. 本轮目标与边界

在迭代 7 的多智能体连续竞价系统上，完成以下 8 组增强：

1. 标的显式拆分为“启动实时拉取的 A 股热门股池 + 固定备用股池”，下拉框和 LLM 合并使用。
2. 新增 `onTickComplete` 钩子，在整 tick 结束后统一回填完整成交量到 K 线。
3. 策略交易员默认数量统一为 3，默认 5 位 LLM 交易员。
4. LLM 支持每个交易员独立的提示词模板、触发方式、K 线周期、最小间隔、失败阈值、模型名称；共用 endpoint/key；内置 5 套模板并支持自定义补充。
5. 新增“暂停/继续”按钮，暂停只冻结 tick 时钟，终止才结束本轮。
6. 日志按行情、交易委托、LLM 交互、报错、系统分类，可分开筛选。
7. 分时/K 线改为两个独立按钮，点击直接切换，重复点击无副作用。
8. “每交易日 tick”从 LLM 弹窗移到顶部全局工具栏，对本轮整体生效。

**仍然未改**：`MatchingEngine` 的撮合循环、涨跌停、T+1、费用、自成交、100 股整手校验；CSV 列结构；固定随机种子的本地策略/撮合/结算路径。

---

## 2. 股票池：热门股 + 备用股

### 2.1 配置

```properties
# 热门股：启动时一次性拉取；失败自动回退备用池
stocks.hot.enabled=true
stocks.hot.url=https://push2.eastmoney.com/api/qt/clist/get?pn=1&pz=10&po=1&np=1&fltt=2&invt=2&fid=f6&fs=m:0+t:6,m:0+t:80,m:1+t:2,m:1+t:23&fields=f12,f14,f2
stocks.hot.limit=10
stocks.hot.timeout.ms=3000

# 固定备用池（旧配置键 stocks 仍兼容）
stocks.backup=AAPL,GOOGL,TSLA
AAPL=175.50
GOOGL=141.80
TSLA=245.30

# 给热门股一个可卖出的初始持仓；按价格从低到高、受预算限制
agent.initial.shares.hot=100
agent.initial.shares.hot.budget=10000.00
```

### 2.2 实现

- `HotStockFetcher`：JDK `HttpClient` 拉取东方财富公开排行接口，解析 `data.diff[].f12/f14/f2`（代码/名称/最新价），跳过停牌/非数字价格。
- `HotStockProvider`：进程级缓存，同一个 URL/limit 只请求一次；失败缓存空列表并回退，启动不会失败。重复的 `ConfigLoader` 调用不会重新访问网络。
- `ConfigLoader.parseStocks()`：先合并热门股，再合并备用股；备用池显式价格优先，重复代码不会重复。
- 热门股价格作为模拟初始价；`AAPL/GOOGL/TSLA` 仍保留，作为固定备用池。
- 下拉框、图表、LLM prompt 的 `market`、撮合引擎都使用同一个合并后的 `AppConfig.getStocks()`，因此 LLM 不能选择未加载的标的。
- 热门股默认初始持仓：只给“买得起”的最便宜热门股 100 股，单 agent 预算 `10000`，避免 50k 账户因 1500 元股票 × 100 股而无法启动；卖出侧不会完全为空。
- 测试隔离：Surefire 设置 `stocks.hot.enabled=false` 和 `config.local=false`，单测不访问外网、不读取开发者本地 Key。

### 2.3 真实结果

本机启动实测热门池为：

```
300502, 300308, 002281, 600410, 002261, 688256, 002384, 688825, 300750, 000988
```

与备用池合并后为 13 个标的；CLI 第 1 tick 已出现 `Random_1 BUY 600410`、`Random_2 BUY 002261`、`Random_3 BUY 688825` 等热门股委托。

### 2.4 可复现性说明

热门池是外部实时数据，跨天启动可能不同。需要严格复现实验时：

- 设置 `stocks.hot.enabled=false`，只用固定备用池；或
- 在热门池固定不变的前提下使用相同 `simulation.seed`。

本轮没有把热门列表写入缓存文件；这是后续可优化项（见第 12 节）。

---

## 3. K 线完整成交量的 `onTickComplete`

### 3.1 问题

迭代 7 中 LLM 在 `decideAll()` 内更新 bar，看到的是“该 Agent 决策之前”已发生的 tick volume；同一 tick 内不同 Agent 顺序不同，bar 成交量会不一致。

### 3.2 实现

- `TradingStrategy` 新增默认空实现：

```java
default void onTickComplete(int tick,
                            Map<String, Double> prices,
                            Map<String, Long> volumes) { }
```

- `SimulationRunner.tick()` 在**所有 Agent 决策、撮合、估值结束之后**调用每个 Agent 的 `onTickComplete`，传入引擎完整 `tickVolume` 和最新价。
- `LlmTradingStrategy.onTickComplete` 才调用 `LlmBarAggregator.update(...)`；`decideAll` 不再更新 bar。
- KLINE 触发改为：bar 在 tick 5 结束后闭合，**tick 6 的决策**使用已闭合的完整 5m bar 发起请求；因此 5m 决策比原来晚 1 tick，但所有 LLM 看到的成交量一致。
- `closedBarTick` / `lastKlineRequestBarTick` 防止同一根 bar 重复请求；`resetRuntimeState()` 清零。
- `LlmBar` 的 `v` 字段、prompt 的 5m/15m bar 都使用完整 tick volume；GUI 成交量副图仍由逐 tick trades 汇总（同一批成交）。

### 3.3 影响

- KLINE 5 的第一个请求由 tick 5 变为 tick 6；TICK 触发不变。
- 单元测试 `LlmTradingStrategyTest.klineTriggerWaitsForBarClose` 已改为 tick 1–5 调 `decideAll + onTickComplete`，tick 6 断言请求。
- 新增 `TickCompleteHookTest` 验证两个 Agent 在同一 tick 的钩子都收到完整 100 股成交量。

---

## 4. 默认交易员数量

```properties
trader.manual.count=5
trader.random.count=3
trader.momentum.count=3
trader.mean.reversion.count=3
trader.grid.count=3
trader.rsi.count=3
trader.llm.count=5
```

总数仍为 25：5 MANUAL + 5 个策略族 × 3 + 5 LLM。`Manual_*` 仍是纯人工，Runner 跳过自动决策。

---

## 5. LLM 个体配置与提示词模板

### 5.1 共用与独立

- **共用**：`llm.endpoint`、`llm.api.key`、`llm.timeout.ms`、`llm.temperature`、`llm.max.tokens` 等连接级参数。
- **每个 LLM 独立**：
  - `agent.LLM_n.strategy.llm.prompt.template`
  - `agent.LLM_n.strategy.llm.system.prompt`（自定义补充，追加在模板后）
  - `agent.LLM_n.strategy.llm.trigger`（TICK/KLINE）
  - `agent.LLM_n.strategy.llm.kline.minutes`（5/15）
  - `agent.LLM_n.strategy.llm.min.interval.ticks`
  - `agent.LLM_n.strategy.llm.max.consecutive.failures`
  - `agent.LLM_n.strategy.llm.model`

### 5.2 五套模板

| 模板名 | 角色 |
| --- | --- |
| `steady` | 稳健型，优先控制回撤 |
| `short-term` | 短线波段，量价信号 |
| `aggressive` | 激进趋势，跟随强势 |
| `risk-conservative` | 极度保守，保本第一 |
| `reversal` | 反转套利，超跌/量价背离 |

每个模板 = 通用 A 股/JSON 规则 + 该角色一句话；通用规则包含：

- T+1、限价、100 股整数倍、涨跌停、费用；
- 只输出 JSON，action 为 WAIT/BUY/SELL/CANCEL；
- `symbol` 必填且只能从标的列表选择；
- 区间下沿分批买、上沿分批卖，突破区间转 WAIT；
- 禁止解释/markdown。

默认 5 个 LLM 分别使用 `steady`、`short-term`、`aggressive`、`risk-conservative`、`reversal`；其中部分用 TICK、部分用 5m/15m KLINE，以展示独立配置。

### 5.3 GUI

- 控制台页新增 **“LLM 个体配置...”**。
- 选择 `LLM_n` 后可以设置：模板、自定义补充、触发方式、K 线周期、模型、最小间隔、连续失败阈值。
- 保存到本地 `config.properties`（gitignore）并写入本次 `RunSettings`，下一次 Run 生效。
- Key/endpoint 不在个体弹窗中重复填写；只显示共享说明。

### 5.4 减少 token / IO

- 模板在 `LlmSettings.from()` 启动时解析一次，运行期只拼接。
- 每个阶段只构造一次请求；没有逐 tick 重新读配置或遍历全部 agent 的配置文件。
- Prompt 仍只包含账户、持仓、活跃挂单、最近成交、市场、MA、有限条 bar；不传多档盘口。

---

## 6. 暂停/继续

### 6.1 Runner

`SimulationRunner.run(..., cancelled, paused)` 新增第 5 个参数：

- 每个 tick 前检查 `paused`；为 true 时每 50ms 等待，不推进 tick；
- `cancelled` 优先级高于暂停，终止可以打断等待；
- 暂停不会重建 Market、不会清空本轮进度，继续后从当前 tick 继续。

### 6.2 GUI

- 顶部工具栏：`启动 Run | 暂停/继续 | 终止当前 Run | 重置会话`。
- 新增 `RunState.PAUSED`，状态徽标显示“已暂停”（黄色）。
- `RunSessionManager.pause()/resume()/togglePause()`；暂停时 `currentTask` 仍存活。
- 暂停时“启动”禁用，“暂停”变为“继续”，“终止”仍可用；最大 Tick 和每日 tick 输入框在运行/暂停期间禁用，避免误改本轮参数。

### 6.3 测试

- 新增 `SimulationPauseTest`：暂停 150ms 时 `currentTick=0`，恢复后 5 tick 完成。

---

## 7. 日志分类

- 新增 `LogCategory`：`MARKET`（行情）、`TRADE`（交易委托）、`LLM`（LLM 交互）、`ERROR`（报错）、`SYSTEM`（系统）。
- `LogEntry` 增加 category；格式变为：
  `HH:mm:ss.SSS LEVEL [分类] [trace] message`
- `UiLogService` 增加 `info(category, msg)` / `warn(category, msg)` / `error(category, msg)`。
- `LogController` 新增“分类”下拉框，和级别、关键词过滤叠加。
- 归类示例：
  - 黑天鹅/日切/行情事件 → 行情；
  - 手动下单、撤单、Strategy/LLM 委托结果 → 交易委托；
  - LLM REQUEST / RAW_RESPONSE / PARSED / NOTE → LLM 交互；
  - 下单拒绝、Agent 异常、LLM ERROR/HALT、风控拒绝 → 报错。

日志缓冲仍为 2000 行；导出仍为 UTF-8 文本，不改变 CSV 任何列。

---

## 8. 分时/K 线独立按钮

- `MarketView.fxml` 的 `ToggleButton` 改为两个 `Button`，`onAction` 分别调用 `onShowLine()` / `onShowCandle()`。
- `MarketController` 用 `ChartType chartType` 保存当前模式；点击相同模式直接 `return`，不会把模式切没。
- 不再共享 `ToggleGroup`，不存在“再次点击取消选择”的翻转逻辑。
- 分时视图仍使用阶梯价格线，K 线仍使用 OHLC 蜡烛图；周期、MA、MACD、成交量逻辑不变。

---

## 9. “每交易日 tick”移动到顶部

- 从“交易员池 / LLM 设置”弹窗移除。
- 顶部工具栏新增“每交易日 tick”输入框（默认 300，范围 1–10000）。
- `RunSettings` 新增 `ticksPerDay` 字段；`RunConfigService` 在生成运行配置时写入 `simulation.ticks.per.day`。
- `RunSessionManager.clockFor(config)` 每个 Run 按新值重建 `ChartClock`，图表日切点同步。
- 暂停/运行期间输入框禁用；只影响下一次 Start（本轮启动时固定）。
- 20 仍可用于快速回测。

---

## 10. 修改文件

### 新增

```
src/main/java/com/trading/config/HotStock.java
src/main/java/com/trading/config/HotStockFetcher.java
src/main/java/com/trading/config/HotStockProvider.java
src/main/java/com/trading/llm/LlmPromptTemplates.java
src/main/java/com/trading/ui/javafx/service/LogCategory.java
```

### 主要修改

| 文件 | 变更 |
| --- | --- |
| `config.properties` | 热门/备用股票池、默认 3/5 数量、5 套 LLM 个体配置、热门股初始持仓 |
| `ConfigLoader` | 股票池合并、热门股回退、热门股初始持仓预算、未使用 LLM 档案容忍 |
| `TradingStrategy` | 新增 `onTickComplete` 默认钩子 |
| `SimulationRunner` | tick 结束回调完整成交量；暂停参数 |
| `LlmTradingStrategy` | bar 迁移到 `onTickComplete`；KLINE 下一 tick 请求；完整量 |
| `LlmSettings` | 模板 + 自定义补充解析 |
| `RunState` | 新增 `PAUSED` |
| `RunSessionManager` | pause/resume/toggle，Task 传暂停状态 |
| `RunSettings` | `ticksPerDay` 字段与范围校验 |
| `RunConfigService` | 写入 `simulation.ticks.per.day` |
| `MainControlView.fxml` / `MainControlController` | 暂停按钮、每日 tick 输入框 |
| `ControlView.fxml` / `ControlController` | 移除每日 tick；新增 LLM 个体配置弹窗 |
| `MarketView.fxml` / `MarketController` | 分时/K 线独立按钮，直接切换 |
| `LogEntry` / `UiLogService` / `LogView.fxml` / `LogController` | 日志分类与过滤 |
| `RunSession` | 日志分类、拒绝事件分类 |
| `TradingController` | 手动委托/撤单日志分类 |
| `dark.css` | 暂停状态徽标 |

---

## 11. 单元测试：新增/更新

### 11.1 新增（12 个用例）

| 测试 | 覆盖 |
| --- | --- |
| `HotStockConfigTest.parsesRows` | 东方财富 JSON 解析、停牌/空代码跳过 |
| `HotStockConfigTest.mergesPools` | 热门关闭时备用池价格 |
| `HotStockConfigTest.fetchesHotAndMerges` | 本地 HTTP 热门池 + 备用池合并 |
| `LlmPromptTemplatesTest.templatesContainCommonRules` | 5 套模板均含 A 股/JSON 规则 |
| `LlmPromptTemplatesTest.unknownTemplate` | 未知模板拒绝 |
| `LlmPromptTemplatesTest.perAgentTemplateAndCustomPrompt` | 模板 + 自定义补充 |
| `LlmPromptTemplatesTest.perAgentRuntimeSettings` | 每 Agent model/trigger/K线/间隔/阈值 |
| `SimulationPauseTest.pauseHoldsTheClock` | 暂停不推进、恢复完成 |
| `TickCompleteHookTest.hookSeesCompleteTickVolume` | 两 Agent 都收到完整 tick 量 |
| `UiLogServiceTest.categoryFilterData` | 日志分类与导出文本 |
| `RunSettingsTest.ticksPerDay` | 每日 tick 字段/覆盖 |
| `ConfigLoaderTest.unusedLlmProfilesAreIgnored` | 减少 LLM 数量时忽略 LLM_4/5 档案 |

### 11.2 更新

| 测试 | 原因/调整 |
| --- | --- |
| `ConfigLoaderTest.bundledConfigurationIsComplete` | 策略族 3、LLM 5；LLM_1=steady、LLM_5=reversal |
| `LlmTradingStrategyTest.klineTriggerWaitsForBarClose` | 5m bar 在 tick 5 结束闭合，tick 6 请求 |
| `RunSettingsTest.defaults` | 断言 `ticksPerDay` 来自配置 |
| `UiLogServiceTest` | 日志格式新增分类 |
| `MarketSnapshotRunnerTest` / `SimulationRunnerTest` / `IterationChainAcceptanceTest` | 测试 JVM 隔离热门池/本地 Key 后恢复原有时序断言 |
| `ConfigLoaderTest` 其他既有断言 | 默认池仍 25 人，未改变旧规则 |

### 11.3 测试隔离

`pom.xml` Surefire 增加：

```xml
<stocks.hot.enabled>false</stocks.hot.enabled>
<config.local>false</config.local>
```

- `stocks.hot.enabled=false`：单测不访问外网；
- `config.local=false`：单测不读取开发者根目录 `config.properties` 中的真实 DeepSeek Key 和本地覆盖，避免测试产生真实 API 调用。

运行：

```powershell
mvn test
# 结果：Tests run: 326, Failures: 0, Errors: 0, Skipped: 0
```

---

## 12. 兼容性、可复现性与限制

### 12.1 保持不变

- `MatchingEngine` 主撮合循环、涨跌停、T+1、费用、自成交、100 股校验未改。
- CSV 列结构未变；新增标的是数据行，不是新列。
- 旧 `stocks=` 配置仍兼容；只有没有 `stocks.backup` 时使用。
- 旧 `agent.human/agent.ai` 配置仍兼容。
- 本地策略、撮合、结算在固定 seed + 固定股票池（含热门池固定）下可复现。

### 12.2 限制

1. **热门池外部性**：东方财富接口不可用/限流时回退备用池；跨天热门股列表可能不同，因此严格复现应关闭热门池或固定缓存。当前未落盘缓存。
2. **热门股初始持仓**：只给预算内最便宜的热门股 100 股；高价热门股可能没有初始卖方，只有买方，可能出现“有价无市”。这是为了不让 50k 账户启动失败。
3. **KLINE 时点**：完整成交量要求 tick 结束后回填，因此 5m 决策顺延到下一个 tick（tick 6、11、…），不是原来的 tick 5。
4. **真实 LLM 行为**：本轮真实 DeepSeek 调用返回 `WAIT`；BUY/SELL/CANCEL 的执行链路由 Mock + loopback HTTP + 单测覆盖，未强制模型交易。
5. **GUI 成交量副图**：仍由 trades 汇总，未直接读 `engine.getTickVolumes()`；与 LLM prompt 同一批成交，但代码路径不同。
6. **暂停的边界**：暂停只在 tick 之间生效；如果暂停请求恰好发生在 tick 执行中，当前 tick 会完成。
7. **本地 Key**：根 `config.properties` 仍有真实 Key（gitignore、扫描无泄漏）；建议演示后轮换。
8. **备用池仍保留 AAPL/GOOGL/TSLA**：为了兼容旧配置和旧测试；热门池已经是 A 股列表。若要全 A 股备用池，只需把 `stocks.backup` 和价格行替换为 A 股代码（需要同步更新依赖 AAPL 的旧测试/演示数据）。
9. **板块涨跌停**：热门池可能包含创业板/科创板代码（300/688），但本轮按“不改 MatchingEngine 涨跌停规则”的约束仍使用统一的 ±10%（ST ±5%），未实现创业板/科创板 ±20%。如需严格板块规则，需要单独扩展规则层并补测试。

---

## 13. 可优化点

- 把热门列表缓存为 `data/hot-stocks.properties`，增加 `stocks.hot.refresh=false`，实现跨进程严格复现。
- 热门池按成交额/涨跌幅/价格过滤，或让用户选择“热门 Top N”。
- 将“可卖初始持仓”改为按账户资金动态分配，而不是统一预算。
- 为创业板/科创板增加 ±20% 板块规则（需要扩展规则层并保持主撮合循环不变）。
- 备用池切换为纯 A 股列表，并同步更新旧演示/测试中的 AAPL 假设。
- 日志分类加颜色标签；LLM 交互单独面板/环形缓冲。
- 暂停时允许修改本轮参数（目前只允许下一次 Run）。
- 将真实 LLM prompt/response 的 token 用量记录到排行榜或 CSV 追加列（需兼容旧列）。
- 给 LLM 增加全局失败熔断，避免一个网络故障让 5 个 Agent 各自打满阈值。

---

## 14. 运行验证

```powershell
cd stock-trading-simulator
mvn test
mvn javafx:run
java -jar target/stock-trading-simulator.jar --simulate --steps 3 --delay 1000
```

GUI 冒烟：窗口标题 `多智能体连续竞价交易模拟器 · Iteration 8`；顶部可见“暂停”“每交易日 tick”；行情页“分时”“K线”独立按钮；日志面板有“分类”下拉框。

真实 CLI 验证（2026-12-04）：启动拉取 10 只 A 股热门股，合并 3 只备用股；第 1 tick 出现热门股委托；LLM_2 在 tick 3 请求 DeepSeek 并返回 `{"action":"WAIT"}`；日志无明文 Key。
