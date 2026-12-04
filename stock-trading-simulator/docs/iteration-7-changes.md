# 迭代七变更说明：LLM Trader Agent 与多类型交易员池

> 基线：迭代 6（272 个测试全绿）
> 本轮结果：**314 个测试全绿**（`mvn test`）
> 底层交易规则未改动：撮合主循环、涨跌停、T+1、费用、100 股整手、自成交校验保持原实现。

---

## 1. 本轮新增/修改了什么

### 1.1 交易员池（多类型、多实例）

新增按实验族配置的实例数量，不再只有 `agent.human` / `agent.ai` 两组：

```properties
trader.manual.count=5
trader.random.count=10
trader.momentum.count=2
trader.mean.reversion.count=2
trader.grid.count=2
trader.rsi.count=2
trader.llm.count=2
```

- 生成的 ID：`Manual_1..5`、`Random_1..10`、`Momentum_1..2`、`MeanRev_1..2`、`Grid_1..2`、`Rsi_1..2`、`LLM_1..2`。
- `MANUAL` 账户使用 `hold` 占位策略，**Runner 直接跳过自动决策**，只接受 GUI / 控制台手动委托。
- 每个族可单独覆盖 `initial.balance`、`decide.interval.ticks`、`initial.shares`；`agent.<id>.*` 覆盖仍然有效。
- 旧配置（只写 `agent.human.count` / `agent.ai.count`）继续可用：只要没有任何 `trader.*.count`，就走旧路径，保证旧测试和旧配置文件兼容。
- 新增 `TraderType`（MANUAL / RANDOM / MOMENTUM / MEAN_REVERSION / GRID / RSI / LLM / OTHER），用于排行榜“交易员类型”列和实验分组；`risk(...)` 包装会被拆开归类。
- 单日 tick 数默认从 20 改为 **300**（`simulation.ticks.per.day`），GUI 的“交易员池 / LLM 设置”可直接修改；20 仍用于快速回测。每个 Run 会按新值重建 `ChartClock`。

### 1.2 LLM 交易员（`com.trading.llm`）

| 类 | 作用 |
| --- | --- |
| `LlmConfig` | 全局配置（endpoint / key / model / prompt / trigger / timeout / 阈值），启动解析一次 |
| `LlmSettings` | 单 Agent 解析后的配置（支持 `agent.<id>.strategy.llm.*` 覆盖） |
| `LlmClient` / `HttpLlmClient` | JDK `HttpClient` 异步调用 OpenAI 兼容 `chat/completions`；共享连接池 |
| `DisabledLlmClient` | 无 API Key 时的降级客户端，只 WAIT、不计失败 |
| `LlmRequest` / `LlmDecision` / `LlmDecisionParser` | 请求对象、四种动作、严格 JSON 协议解析 |
| `LlmPromptBuilder` / `LlmPrompt` | 构造紧凑上下文：账户/成本/浮盈、活跃挂单、最近成交、规则、行情、MA、5m/15m K 线 |
| `LlmBarAggregator` / `LlmBar` | 按 tick 聚合 5m/15m OHLCV（成交量来自引擎逐标的 tick volume），计算 MA5/10/20 |
| `LlmTelemetry` | 线程安全事件总线：REQUEST / RAW_RESPONSE / PARSED / ERROR / HALT / NOTE |
| `LlmTradingStrategy` | 异步决策、单请求在途、超时/解析失败计数、CANCEL、阈值熔断、风控拦截计数 |
| `LlmServices` | 每个 Market 共享一个 Client + Telemetry；每个 Agent 独立 Strategy 实例 |
| `strategy.RiskBlockAware` | 风控装饰器向 LLM 回传“被拦截”，连续拦截同样触发 HALT |

**时序**：LLM 请求不阻塞 tick。`decideAll` 只在触发点（每 tick 或 K 线闭合）发起请求并立即返回 WAIT；HTTP 回调把解析后的决策放入 `pending`；**下一个决策 tick** 再把决策转成 `OrderIntent` 交给 Runner。所有交易员共享同一条模拟时间轴。

**协议**：BUY/SELL 的 `symbol` 为必填，且必须是当前 `market` 中的标的（配置的 `stocks` 列表）；不再有 `focusSymbol` 兜底。缺 symbol、未知 symbol 都按解析/校验失败计入失败。

**成交量**：`MatchingEngine` 在每笔成交后累加 `tickVolume[symbol]`，Runner 每 tick 开始时清零；`StrategyContext` 携带该快照，`LlmBar` 聚合到 5m/15m bar 的 `v` 字段，LLM prompt 使用该口径；GUI 现有成交量副图仍由逐 tick trades 汇总（同一批成交）。

**权限**：LLM 的 BUY / SELL 走 `MatchingEngine.submitLimitOrder`，和人工/策略完全同一套校验；CANCEL 生成 `OrderIntent.cancel(orderId)`，由 Runner 调 `engine.cancelOrder(orderId, agentId)`，引擎负责“只能撤自己的单”。

**风控/熔断**：
- 解析失败、API 失败、非法价格/数量/超涨跌停/资金不足/无持仓、CANCEL 非本人挂单：计入连续失败。
- 风控装饰器（`RiskControlWrapper`）拦截 LLM 的 BUY/SELL 时，通过 `RiskBlockAware` 回调同时增加 `consecutiveFailures` 与 `consecutiveRiskBlocks`；任一达到阈值都 HALT。
- 连续失败达到 `llm.max.consecutive.failures`（默认 3）→ 策略报告 halt，Runner 将 Agent 置为 HALTED，停止发起新请求。
- 无 Key 不算失败：Agent 保持 NORMAL、只观望，日志只提示一次。

### 1.3 CANCEL 意图

- `Action` 新增 `CANCEL`；`OrderIntent.cancel(orderId, reason)`。
- `isOrder()` 现在只对 BUY/SELL 为真；新增 `isCancel()`。
- Runner 统一分发 CANCEL，捕获 `TradingException`，失败只记录 Decision，不中断模拟。
- 控制台 tick 行支持 `CANCEL #id`；GUI 日志打印委托/撤单结果。

### 1.4 GUI

1. **排行榜**：新增“交易员类型”列（MANUAL / RANDOM / MOMENTUM / MEAN_REVERSION / GRID / RSI / LLM），`TableView` 表头点击排序；原“角色”列保留（人工/策略/LLM）。
2. **活跃挂单**：手动交易页的 TableView 改为展示**全部交易员**挂单，新增“交易员”归属列；撤销按钮仅在“选中行属于当前选中的 MANUAL 交易员”时可用；LLM/策略的挂单只能由自身逻辑撤销。
3. **配置面板**：控制台页新增“交易员池 / LLM 设置...”对话框：
   - 七类交易员数量；
   - API 地址、模型、系统提示词、触发方式（TICK/KLINE）、K 线周期（5/15）、最小间隔、连续失败阈值、最多 K 线数、是否记录 payload；
   - 单日 tick 数（默认 300，可改 20 快速回测）；
   - API Key（留空保持现有 Key）。
4. **日志**：`RunSession` 订阅 `LlmTelemetry`，控制台与 GUI 都会打印：输入 prompt（可关闭）、模型原始输出、解析结果、ORDER/CANCEL 结果、错误与熔断；普通日志保持精简。
5. **动态交易员池**：下一次 Run 使用新数量后，手动交易下拉与行情页资产曲线下拉会自动按新 Market 的 Agent 列表刷新（`AppContext.getTraderOptions()` 读当前 Market）。
6. **状态栏**：手动下单/撤单的 `TradingException` 以及 Runner 中任何被拒绝的 Decision（策略/LLM）都通过 `StatusMessageEvent` 显示在主窗口底部状态栏（8 秒），同时写日志；手动交易页保留校验标签。

### 1.5 配置与密钥

新增全局键（`src/main/resources/config.properties` 中有完整注释）：

```properties
llm.endpoint=https://api.deepseek.com/v1/chat/completions
llm.model=deepseek-chat
llm.api.key=            # 建议只写本地 config.properties
llm.temperature=0.3
llm.max.tokens=300
llm.timeout.ms=8000
llm.trigger=KLINE       # TICK | KLINE
llm.kline.minutes=5     # 5 | 15
llm.min.interval.ticks=1
llm.max.consecutive.failures=3
llm.log.payload=true
llm.max.bars=12

# 单日 tick 数：GUI 默认 300；快速回测可改 20
simulation.ticks.per.day=300
```

**密钥安全**：
- 仓库只跟踪 `src/main/resources/config.properties`（模板，Key 为空）。
- 项目根目录的 `config.properties` 是本地覆盖文件，已加入 `.gitignore`（`/config.properties`），只写 Key 和本机覆盖项。
- `ConfigLoader.loadDefault()` 先读 classpath 模板，再叠加本地根文件；`RunConfigService` 生成 GUI 运行配置前会**删除 `llm.api.key` 再落盘**，仅在内存中回填，避免密钥进入 `data/gui-config/run-*.properties`。
- `LlmConfig.maskedKey()` / `LocalConfigStore.maskedKey()` 只输出 `sk-****abcd`；日志从不打印完整 Key。

---

## 2. 改动文件清单

### 新增（main）

```text
model/TraderType.java
strategy/HoldStrategy.java
strategy/ActiveOrderView.java
strategy/RiskBlockAware.java
config/LocalConfigStore.java
ui/javafx/service/StatusMessageEvent.java
llm/LlmConfig.java
llm/LlmSettings.java
llm/LlmClient.java
llm/HttpLlmClient.java
llm/DisabledLlmClient.java
llm/LlmException.java
llm/LlmRequest.java
llm/LlmDecision.java
llm/LlmDecisionParser.java
llm/LlmProtocolException.java
llm/LlmBar.java
llm/LlmBarAggregator.java
llm/LlmPrompt.java
llm/LlmPromptBuilder.java
llm/LlmTelemetry.java
llm/LlmTradingStrategy.java
llm/LlmServices.java
```

### 修改（main）

| 文件 | 修改 |
| --- | --- |
| `model/TraderKind.java` | LLM 从“占位”改为真实自动交易角色 |
| `model/AgentConfig.java` | 新增 `getTraderType()` |
| `config/AppConfig.java` | 缓存 `LlmConfig` |
| `config/ConfigLoader.java` | `trader.<type>.count` 池解析、`llm.*` 解析、环境变量 Key、本地覆盖合并、`fromProperties` 公开 |
| `strategy/Action.java` | 新增 CANCEL |
| `strategy/OrderIntent.java` | CANCEL 工厂、`orderId`、`isCancel()` |
| `strategy/TradingStrategy.java` | 新增 `getHaltReason()` / `isHalted()` 默认方法 |
| `strategy/StrategyFactory.java` | 注册 `hold` / `llm`，新增 LLM 运行时参数 |
| `strategy/RiskControlWrapper.java` | 转发策略自身的 halt |
| `strategy/StrategyContext.java` | 活跃挂单明细、最近成交、LLM 快照字段；保留旧字段 |
| `simulation/Agent.java` | `halt(reason)` |
| `simulation/SimulationRunner.java` | 跳过 MANUAL、策略 halt 传播、CANCEL 分发、LLM 上下文 |
| `simulation/SimulationMarket.java` | 持有 `LlmServices`，暴露 Telemetry |
| `simulation/MarketBootstrap.java` | 创建共享 LLM runtime |
| `engine/MatchingEngine.java` | **仅新增只读查询** `getRecentTradesFor` 与逐标的 `tickVolume` 记账/清零（主撮合循环与风控规则未改） |
| `ui/console/ConsoleApp.java` | CANCEL 行、LLM 实时日志 |
| `ui/javafx/RunSession.java` | LLM Telemetry → 日志；委托/撤单结果日志 |
| `ui/javafx/view/MainController.java` | 状态栏订阅 `StatusMessageEvent` |
| `ui/javafx/RunSessionManager.java` | 每个 Run 按 `ticksPerDay` 重建 `ChartClock`，并把 EventBus 传入 RunSession |
| `ui/javafx/view/ControlController.java` | 交易员池 / LLM 设置对话框新增“每交易日 tick” |
| `ui/javafx/AppContext.java` | 交易员池动态刷新、当前 Market 的 AgentConfig |
| `ui/javafx/view/LeaderboardController.java` | 交易员类型列 |
| `ui/javafx/view/TradingController.java` | 全部挂单 + 归属列 + 撤单权限 |
| `ui/javafx/view/ControlController.java` | 交易员池 / LLM 设置对话框 |
| `ui/javafx/view/MarketController.java` | 资产曲线交易员下拉动态刷新 |
| `ui/javafx/model/TradingPolicy.java` | LLM 权限文案 |
| `ui/javafx/service/RunConfigService.java` | 本地覆盖合并、密钥不落盘 |
| `resources/config.properties` | 池配置、LLM 配置 |
| `resources/fxml/ControlView.fxml` / `TradingView.fxml` | 新按钮、挂单文案 |
| `.gitignore` | 忽略根 `config.properties` |

---

## 3. 单元测试：哪些需要更新、哪些新增

### 3.1 必须更新的既有测试（本轮的 9 处调整）

| 测试 | 原因 | 调整 |
| --- | --- | --- |
| `ConfigLoaderTest.bundledConfigurationIsComplete` | 默认池从 5 人变 25 人；默认日切 300 | 断言 25、`Manual_1` / `Random_1`、人工 5 / AI 20、默认 interval 全 1、ticksPerDay=300 |
| `TraderKindConfigTest` | 默认池包含真实 LLM 角色 | 断言 `Manual_*`→MANUAL、`LLM_*`→LLM、其余→STRATEGY |
| `SimulationRunnerTest.cashDecreasesOnlyByFees` | 排行榜人数变化 | 5 → 25 |
| `SimulationRunnerTest.historyLimitCoversStrategyWindows` | 默认池含 RSI(14) | 默认 history 从 8 → 15 |
| `SimulationRunnerTest.riskWrapperIsWiredIntoTheSimulation` | HUMAN 默认变 MANUAL 后不再自动交易 | 测试配置显式 `agent.human.trader.kind=STRATEGY` |
| `SimulationRunnerTest.strategyCanRequestCancelBeforeDecision` | 同上 | 测试 Agent 由 HUMAN 改为 AI |
| `SimulationEnhancementTest`（decision interval / cancel / context / multi-symbol / per-agent cancel） | 同上 | 测试 Agent 改为 AI（自动决策） |
| `SimulationEnhancementTest.llmSnapshotIsCompact` | LLM 快照新增账户/挂单/规则字段 | 大小上限 8 → 14，仍断言无盘口/无 priceHistory |
| `MarketDataCollectorTest` / `RunSessionTest` | 5 人 → 25 人；`AI_1` 不存在 | 改 25；资产曲线使用排行榜首个 Agent |
| `RunConfigServiceTest.buildsOverriddenConfig` | 旧键 `agent.human.initial.balance` 在池模式下无效 | 改 `trader.manual.initial.balance`；LLM 角色由池保证 |
| `RunConfigServiceTest.apiKeyIsNotPersisted`（新增） | 密钥安全 | 断言 Key 进入内存配置、生成文件不含 Key |
| `SimulationRunnerTest.cashDecreasesOnlyByFees` / `dayRolloverIsReported` | 默认日切 20 → 300 | 使用 `AppConfig.withTicksPerDay(20)` 保持原有 20 tick 日切断言 |

> 核心原因：MANUAL 语义从“人类账户也跑策略”改成“纯人工、Runner 跳过”，所以所有**期望自动决策**的测试 Agent 必须显式使用 AI/STRATEGY，否则会得到 0 个决策。

### 3.2 新增测试

| 测试类 | 覆盖 |
| --- | --- |
| `LlmDecisionParserTest` | WAIT / BUY / SELL / CANCEL、**symbol 必填**（缺失即拒绝）、markdown 围栏、缺字段/非法数量/前后缀文本 |
| `LlmBarAggregatorTest` | 5m/15m OHLCV、成交量累加、收盘 tick、MA 预热、重复 tick 幂等 |
| `TickVolumeTest` | 引擎逐标的 tick volume 聚合与清零 |
| `LlmPromptBuilderTest` | 上下文含持仓成本/浮盈、活跃挂单、规则、MA/K 线；无盘口 depth；prompt < 8k 字符 |
| `LlmTradingStrategyTest` | 异步下一 tick 生效、在途不重发、K 线触发、CANCEL 归属、非法 100 股整数倍、连续失败熔断、reset、无 Key 降级、缺 symbol 用焦点标的 |
| `LlmRiskBlockTest` | 连续 3 次风控拦截（仓位上限）触发 LLM HALT，验证 `RiskBlockAware` 回调 |
| `HttpLlmClientTest` | 真实 JDK HttpClient 请求/响应、Authorization 头、Key 不进入 body、HTTP 错误信息不含 Key、超时熔断 |
| `LlmHttpEndToEndTest` | 真实 loopback HTTP → HttpLlmClient → Runner → 引擎下单 |
| `LlmTraderIntegrationTest` | Mock LLM → 共享引擎下单，下一 tick 挂单成功 |
| `OrderCancelFlowTest` | Runner 分发 CANCEL；撤自己成功、撤他人被 `ORDER_NOT_OWNED` 拒绝 |
| `TraderPoolConfigTest` | 七类数量/ID/角色/策略、族级余额与间隔、旧配置回退、LLM 配置解析与 Key 脱敏、非法 trigger |
| `TraderTypeTest` | 七类映射、`risk(...)` 解包、未知策略 OTHER |
| `LocalConfigStoreTest` | Key 保存/读取/脱敏、多行提示词转义、合并已有值 |

### 3.3 测试结果

```text
Tests run: 314, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

---

## 4. 运行与联调

### 4.1 无 Key（默认）

```bash
mvn test
mvn javafx:run
```

LLM_1/LLM_2 会显示为 NORMAL，控制台只打印一次“未配置 API Key，仅观望”，不会熔断、不会产生委托。

### 4.2 配置真实 DeepSeek Key

把 Key 写到项目根的本地文件（不要提交）：

```properties
# config.properties（已 gitignore）
llm.api.key=sk-...
```

或在启动环境设置 `DEEPSEEK_API_KEY` / `LLM_API_KEY`。随后重启 GUI / 重新 Run：

```bash
mvn javafx:run
```

验证点：
1. 排行榜出现 `LLM` 类型、状态 NORMAL；
2. 日志出现 `[LLM LLM_1] REQUEST`、`RAW_RESPONSE`、`PARSED`；
3. 下一个 tick 出现 `BUY/SELL/CANCEL` 的 ACCEPTED/REJECTED；
4. 连续 3 次 API/解析失败后，LLM 行状态变为“熔断”；
5. 活动挂单表能看到 LLM 的 orderId、归属 `LLM_1`，且 LLM 只能撤自己的单。

**本机真实联调记录（2026-12-03）**：项目根 `config.properties` 写入真实 Key，`deepseek-chat`、KLINE 5 tick、2 个 LLM；12 tick 运行共 4 次请求，均返回 `{"action":"WAIT"}` 并被解析，日志无明文 Key。模型本轮选择观望；BUY/SELL/CANCEL 的真实执行路径由 loopback HTTP 端到端测试与 Mock 协议测试覆盖。

### 4.3 控制台

```bash
java -jar target/stock-trading-simulator.jar --simulate --steps 100 --delay 0
```

---

## 5. 兼容性与底层规则

- **未改动**：`MatchingEngine.submitValidated` 的涨跌停、100 股整手、T+1、费用、自成交校验；撮合循环；`rolloverDay`；账户结算。
- `MatchingEngine` 新增两个只读/记账能力：`getRecentTradesFor(traderId, limit)` 供 LLM 上下文；`tickVolume` 在每笔成交后累加、每 tick 由 Runner 清零，不参与任何撮合判断。
- CSV 表结构未变：`orders.csv`、`trades.csv`、`leaderboard.csv`、`market_snapshot.csv`、`equity_curve.csv`、`agent_errors.csv`。
- 旧配置（`agent.human` / `agent.ai`、`strategy.*`、`risk.*`）保持可用。
- 固定 `simulation.seed` 下，本地策略、撮合、结算可复现；真实 LLM 的返回本身具有外部不确定性，实验中应固定 prompt/温度并记录 `RAW_RESPONSE`。

---

## 6. 已知限制与待确认问题

1. **协议 symbol**：已按要求改为**必填**，并且必须是当前加载的 `stocks` 列表中的标的；缺 symbol/未知 symbol 直接计失败，不再有 focusSymbol 兜底。
2. **K 线成交量**：引擎已提供逐标的 tick volume，5m/15m bar 带 `v` 字段；GUI 行情页现有成交量副图仍由逐 tick trades 汇总（同一批成交，口径一致），LLM prompt 使用引擎 tick volume。
3. **风控与状态栏**：`RiskBlockAware` 已让风控拦截同步进入 LLM 失败/熔断计数；手动与 Runner 中的所有拒绝 Decision 都已推送状态栏并写日志（测试 `LlmRiskBlockTest`）。
4. **真实 DeepSeek 联调**：已用你提供的 Key 跑过 12 tick（2 个 LLM，KLINE 第 5/10 tick 触发），4 次请求均返回 `WAIT` 并被正确解析；日志无明文 Key。真实模型本轮没有主动 BUY/SELL/CANCEL，属于模型判断；协议/执行链路由 Mock、loopback HTTP 与真实 HTTP 失败/HALT 测试覆盖。
5. **单日 tick**：默认已改为 300；GUI“交易员池 / LLM 设置”可改，Run 会使用新值并重建对应 `ChartClock`；20 仍可用于快速回测。
6. **LLM 真实延迟与模拟时间轴**：默认 KLINE 触发（5 tick 一次），HTTP 在途时返回 WAIT；如果真实接口延迟大于 5 个 tick，决策会延后应用，但不会阻塞行情。可在配置面板调大 `llm.min.interval.ticks`。
7. **GUI 图表成交量**：目前仍由 `MarketDataCollector` 从 trades 汇总，未直接读取 `engine.getTickVolumes()`；两者来自同一批成交，数值一致。若后续要严格单源，可切换为引擎 tick volume。

---

## 7. 可优化点

- 用 `response_format: {"type":"json_object"}`（DeepSeek/OpenAI 支持时）替代“只输出 JSON”的软约束，降低解析失败率。
- 记录每次请求的 `prompt_tokens/completion_tokens`，在排行榜/日志中展示 token 成本。
- 对同一 tick 的多个 LLM Agent 复用同一份市场快照 JSON，进一步减少重复序列化开销。
- 给 `LlmTelemetry` 增加环形缓冲与独立文件日志，避免 GUI 日志过多。
- 把 LLM 的候选标的限制为“热门股 + 备用列表”的显式子集，而不是整个 `stocks`。
- 为真实 API 增加全局熔断器（所有 LLM 共用一个失败窗口），避免一次网络故障导致每个 Agent 各自打满阈值。
