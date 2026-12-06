# 迭代 5：JavaFX GUI 变更说明

> 本文档对应交付要求中的“额外一个文件说明修改增加了哪些部分、哪些单元测试需要更新”。
> 代码基线：迭代 1–4 的 206 个测试全绿；本轮完成后 **266 个测试全绿**。

---

## 1. 本轮目标与边界

| 项 | 决策 |
| --- | --- |
| 界面 | JavaFX 21 + FXML + Controller，顶层 `BorderPane` |
| K 线 | **Canvas 纯手绘**，禁止 `LineChart` 画 K 线；不引入 ECharts-Java / TilesFX |
| 数据层 | `ChartDataModel` 纯 Java，可单测；滑动窗口 + tick→Bar 聚合 + 极值 |
| 渲染层 | `ChartRenderer` 只做坐标映射和绘制，不做数据裁剪 |
| 刷新 | 唯一 UI 时钟 `AnimationTimer`，200 ms 节流；回调里不直接刷新 |
| 业务 | UI 只订阅/渲染/提交；撮合、风控、指标全部调用后端 |
| 交易员类型 | 后端新增 `TraderKind`（MANUAL/STRATEGY/LLM），保留 `AgentType` |
| 运行隔离 | 每次 Start/Reset 新建 `SimulationMarket`，不复用旧账户/订单/价格 |
| LLM | 仅 UI 类型占位，不调用 LLM API |
| 均线/MACD | 本轮不实现 |

---

## 2. 后端安全扩展（已获确认）

### 2.1 交易员类型 `TraderKind`

新增：

- `src/main/java/com/trading/model/TraderKind.java`
  - `MANUAL` / `STRATEGY` / `LLM`
  - `defaultFor(AgentType)`：`HUMAN -> MANUAL`，`AI -> STRATEGY`

修改：

| 文件 | 变更 |
| --- | --- |
| `config/AgentConfig.java` | 新增 `traderKind` 字段、新全参构造、`getTraderKind()`；旧构造自动兜底 |
| `config/ConfigLoader.java` | 新增 `agent.human.trader.kind` / `agent.ai.trader.kind` / `agent.<id>.trader.kind` 解析；非法值报 `ConfigException` |
| `simulation/Agent.java` | 新增 `getTraderKind()` |
| `simulation/SimulationMarket.java` | 新增 `getTraderKind(id)` / `getTraderKinds()` |
| `simulation/LeaderboardRow.java` | 新增 `traderKind` 字段、17 参构造与 `getTraderKind()`；旧 16 参构造保留并兜底 |
| `simulation/Leaderboard.java` | 排行榜行传入真实 `TraderKind` |

兼容性：

- 未配置任何 `trader.kind` 时，行为与迭代 4 完全一致（HUMAN/AI 的旧代码路径不变）。
- `AgentType` 未改，CSV 中旧 `type` 列仍为 HUMAN/AI；排行榜新增字段只在内存模型，CSV 契约不变。
- 可通过 `agent.AI_1.trader.kind=LLM` 在 UI 中演示 LLM 占位行（该 Agent 仍按原策略执行，因为本轮不调用 LLM；这是显式的展示占位）。

### 2.2 网格真实上下限

新增/修改：

| 文件 | 变更 |
| --- | --- |
| `config/StrategyParameters.java` | 新增 `gridLowerPercent` / `gridUpperPercent`；默认 `-100 / +100`（等价无额外限制）；13 参构造；旧 11 参构造保留 |
| `strategy/GridStrategy.java` | 新增 6 参构造；每 symbol 以首个观测价为基准，只在 `[base*(1+lower%), base*(1+upper%)]` 内报价；越界返回 HOLD |
| `strategy/StrategyFactory.java` | 创建 `GridStrategy` 时传入上下限 |
| `config/ConfigLoader.java` | 解析 `strategy.grid.lower.percent` / `strategy.grid.upper.percent`，支持 `agent.<id>.strategy.*` 覆盖 |
| `resources/config.properties` | 增加上述键与注释 |

语义说明：

- 上下限是**相对首个观测价（base）的百分比**，不是绝对价格；这样同一策略可跨 AAPL/GOOGL/TSLA 使用。
- 默认 ±100% 不会改变原有行为，仍由 `maxLevels` 限制档位。
- GUI 输入框标注“网格下限(%)/上限(%)”，并显示参考价区间；实际 base 在运行后由首个价格确定。

### 2.3 后端未改动的部分

撮合、风控、费用、T+1、涨跌停、CSV 持久化、runner 主链路、`trades.csv` 19 列/`SCHEMA_VERSION=5` 均未改动。
GUI 的 `RunSession` 通过现有 `SimulationRunner` / `MatchingEngine` / `Leaderboard` / `MarketDepth` API 工作。

---

## 3. GUI 代码清单

### 3.1 应用与生命周期

| 文件 | 作用 |
| --- | --- |
| `ui/javafx/GuiLauncher.java` | 非 `Application` 子类的启动器，规避 IDEA classpath 启动报错 |
| `ui/javafx/GuiApp.java` | 加载 `MainView.fxml`、CSS，按屏幕 visual bounds 自适应窗口 |
| `ui/javafx/AppContext.java` | 全局服务：配置、日志、EventBus、Run 管理器、线程池、当前交易员 |
| `ui/javafx/RunSession.java` | 一次独立实验：新 Market + runner + collector + 监听器生命周期 |
| `ui/javafx/RunSessionManager.java` | Start / Stop / Reset、TraceId、状态属性、后台 `Task` |
| `ui/javafx/data/MarketDataCollector.java` | 后台线程把 tick/成交/权益聚合成 `MarketUiSnapshot` |
| `ui/javafx/data/MarketUiSnapshot.java` | 不可变 UI 快照（行情、K 线、权益、盘口、排行榜、挂单） |

### 3.2 图表（严格分层）

| 文件 | 层 | 说明 |
| --- | --- | --- |
| `ui/chart/ChartPeriod.java` | 数据 | Tick / 1min / 5min / 15min / 1H |
| `ui/chart/ChartClock.java` | 数据 | tick → 展示时间；1 tick = 1 模拟分钟（可配） |
| `ui/chart/TickPoint.java` / `Candle.java` | 数据 | 不可变点/Bar |
| `ui/chart/ChartSnapshot.java` / `LineSnapshot.java` | 数据 | 窗口化快照，含极值 |
| `ui/chart/PriceChartDataModel.java` | 数据 | **OHLC 聚合 + 200 Bar/点滑窗 + 极值/最大成交量** |
| `ui/chart/EquityChartDataModel.java` | 数据 | 权益曲线按 Bar 末值聚合，200 点滑窗 |
| `ui/chart/ChartGeometry.java` | 坐标 | 纯 Java 像素映射、nice ticks；无 JavaFX |
| `ui/chart/ChartRenderer.java` | 渲染 | Canvas/GraphicsContext 绘制蜡烛、成交量、权益、深度、十字光标 |
| `ui/chart/ChartTheme.java` | 渲染 | 暗色主题、红涨绿跌 |

关键约束：

- `ChartDataModel` **没有** `javafx.*` import，JUnit 直接测试。
- `ChartRenderer` 不删/不排序/不聚合数据；只遍历 `ChartSnapshot` 绘制。
- `MarketDataCollector` 在 runner 回调线程（后台）调用；主线程只读取不可变快照。
- 所有 Canvas 重绘由 `MainController` 的 `AnimationTimer` 200ms 触发；鼠标移动只记录坐标，不直接重绘。

### 3.3 服务与模型

| 文件 | 作用 |
| --- | --- |
| `service/UiEventBus.java` + `SubscriptionBag.java` | UI 事件与监听器生命周期；关闭时从 bus 移除 |
| `service/UiLogService.java` / `LogEntry.java` / `LogLevel.java` | 后台日志队列 + 200ms 批量 drain + UTF-8 导出 |
| `service/RunConfigService.java` | 在基础 `config.properties` 上叠加 UI 覆盖，写临时文件后交给 `ConfigLoader` |
| `service/FxTasks.java` | `Task` 封装，手动下单/撤单/事件注入不在 FX 线程执行 |
| `service/Dialogs.java` | Alert 异常/确认封装 |
| `model/TraderKindPolicy`（`TradingPolicy.java`） | MANUAL 可交易、STRATEGY 可配参数、LLM 只读 |
| `model/TradeFormValidator.java` | 标的/方向/价格 0.01 tick/数量 >0 且 100 倍数 |
| `model/StrategyParameterForm.java` | 网格/冷却/初始资金校验与属性覆盖 |
| `model/LeaderboardFilterModel.java` | 交易员类型多选筛选 |
| `model/TraderSwitchModel.java` | 切换交易员 → 权限/标签/权益曲线 key 联动 |

### 3.4 FXML 结构

```text
MainView.fxml (BorderPane, MainController)
├── top:    MainControlView.fxml      # 启动/终止/重置、状态、TraceId、进度
├── center: TabPane
│   ├── 行情:  MarketView.fxml        # 主图 + 成交量 + 权益 + 盘口 + 十字光标
│   ├── 手动交易: TradingView.fxml    # 交易员选择、限价表单、活跃挂单、撤单
│   ├── 排行榜: LeaderboardView.fxml  # 类型多选筛选、可排序 TableView
│   └── 控制台: ControlView.fxml      # 黑天鹅、宏观冲击滑块、运行参数
├── right:  VBox
│   ├── StrategyConfigView.fxml       # 仅选中 STRATEGY 时 visible/managed
│   └── LogView.fxml                  # 搜索、等级过滤、导出
└── bottom: 状态栏（状态/tick/TraceId）
```

控制器：`MainController`、`MainControlController`、`MarketController`、`TradingController`、`LeaderboardController`、`ControlController`、`StrategyConfigController`、`LogController`。

样式：`src/main/resources/css/dark.css`（暗色，红涨绿跌）。

---

## 4. 运行生命周期与线程模型

```text
Start/Reset
  └─ RunSessionManager
       ├─ 丢弃旧 RunSession（移除 Market 监听器，关闭 collector 引用）
       ├─ RunConfigService.build(RunSettings)  -> 新 AppConfig
       ├─ MarketBootstrap.create(AppConfig)     -> 新 Market（账户/订单/价格全部重置）
       ├─ 新 MarketDataCollector + SimulationRunner
       ├─ TraceId = RUN-yyyyMMdd-HHmmss-XXXX
       └─ Task<SimulationReport> 在单线程 executor 执行 runner.run(...)

runner 线程（后台）
  └─ SimulationCallback.onTick
       └─ MarketDataCollector.onTick -> PriceChartDataModel / EquityChartDataModel
            └─ 每 200ms 或运行结束生成不可变 MarketUiSnapshot

FX Application Thread
  └─ MainController.AnimationTimer（200ms）
       ├─ drain UiLogService
       ├─ 读取 MarketUiSnapshot
       ├─ MarketController 用 ChartRenderer 重绘 Canvas
       ├─ Trading/Leaderboard/Strategy/Control 更新
       └─ MainControl/status 更新
```

- **运行隔离**：不再调用“只清历史”的 runner 重置，而是新建 Market；`SimulationRunner.run()` 仍在内部重置 agent 历史，形成双保险。
- **停止**：`Task.cancel(true)` + runner 的 `BooleanSupplier`，下一个 tick 前退出；状态 STOPPING → IDLE/FINISHED。
- **重置**：取消/关闭旧 session，重新构建预览 Market，清空图表（新 collector）。
- **TraceId**：每次 Start/Reset 生成；日志与状态栏展示。
- **节流**：唯一刷新入口是 200ms AnimationTimer；`onTrade`/`onTick` 不直接改 UI。

---

## 5. 功能对照

| 要求 | 实现 |
| --- | --- |
| 主控面板：启动/终止/重置、状态、TraceId | `MainControlView` + `MainControlController` + `RunSessionManager` |
| 日志 INFO/WARN/ERROR、搜索、等级过滤、导出 | `LogView`/`LogController`/`UiLogService` |
| 策略参数区仅 STRATEGY 可见、可编辑、前端校验 | `StrategyConfigView`/`StrategyConfigController`/`StrategyParameterForm` |
| 手动交易仅 MANUAL；标的/方向/限价/数量(100 倍数)；活跃挂单类型列；撤单 | `TradingView`/`TradingController`/`TradeFormValidator`/`TradingPolicy` |
| 排行榜：名称/类型/净值/收益率/回撤/夏普/状态；类型多选；表头排序 | `LeaderboardView`/`LeaderboardController`/`LeaderboardFilterModel` |
| 行情：分时↔K 线；周期 Tick/1min/5min/15min/1H；成交量；权益；盘口；十字光标 | `MarketView`/`MarketController`/`ChartDataModel`/`ChartRenderer` |
| 控制面板：黑天鹅、宏观冲击滑块、参数弹窗 | `ControlView`/`ControlController` |
| FXML + Controller（Main/Trading/Leaderboard/Market/Control） | 见 FXML 树 |
| 公共工具：配置/Alert/Task/EventBus 生命周期 | `RunConfigService`/`Dialogs`/`FxTasks`/`UiEventBus`/`SubscriptionBag` |
| 前端性能红线 | 200ms 节流；200 Bar/点滑窗；Reset 释放旧监听器 |
| 不修改后端业务/撮合/风控/CSV | 仅按确认新增 `TraderKind` 与网格上下限标签/参数 |

---

## 6. 单元测试（266 全绿）

原有 206 个测试全部保留并通过。新增 60 个：

| 测试类 | 用例数 | 覆盖 |
| --- | --- | --- |
| `ChartClockTest` | 3 | tick→时间、20 tick 日边界、周期可用性 |
| `PriceChartDataModelTest` | 5 | OHLC 聚合、Tick 线、15min 边界、200 滑窗、空模型 |
| `EquityChartDataModelTest` | 4 | Bar 末值、200 滑窗、极值、空模型 |
| `ChartGeometryTest` | 5 | x/y 映射、逆映射、平盘、nice ticks |
| `ChartDataModel` 相关合计 | **17** | |
| `TraderKindConfigTest` | 5 | 默认映射、单 agent 覆盖、组级覆盖、非法值、旧构造兜底 |
| `GridBoundsConfigTest` | 4 | 默认无界、解析、非法下限、倒置区间 |
| `GridStrategyTest` 新增 | 2 | 越界 HOLD、区间内成交 |
| `TradeFormValidatorTest` | 5 | MANUAL 权限、100 倍数、0.01 tick、必填 |
| `StrategyParameterFormTest` | 5 | 可见性、from config、非法值、属性覆盖、区间描述 |
| `LeaderboardFilterTest` | 4 | 默认全选、多选、空选、按 TraderKind 过滤 |
| `LeaderboardSortTest` | 2 | SortedList 按净值排序、刷新后保持排序 |
| `TraderSwitchTest` | 4 | MANUAL/STRATEGY/LLM 切换权限与标签、未知与清空 |
| `RunSettingsTest` | 3 | 默认值、非法步数/间隔、覆盖不可变 |
| UI 模型合计 | **23** | |
| `MarketDataCollectorTest` | 2 | 40 tick 图表/盘口/排行榜、预览市场 |
| `RunSessionTest` | 1 | 新 Market + runner + collector + 完成日志 |
| `RunConfigServiceTest` | 2 | 覆盖生成新 AppConfig、chart tick minutes |
| `UiEventBusTest` | 2 | 类型订阅、关闭移除、幂等 |
| `UiLogServiceTest` | 2 | drain/历史、UTF-8 导出 |
| 其他 | **9** | |
| **新增合计** | **60** | 206 + 60 = **266** |

> 说明：UI 行为测试采用纯模型（`TradingPolicy`、`TradeFormValidator`、`LeaderboardFilterModel`、`TraderSwitchModel`、`ChartDataModel`）完成，不依赖 JavaFX toolkit，CI 稳定；FXML 加载与实时渲染另做人工/截图验收（见第 8 节）。

---

## 7. 启动方式与依赖

### 依赖

```xml
<dependency>
  <groupId>org.openjfx</groupId>
  <artifactId>javafx-controls</artifactId>
  <version>21.0.5</version>
</dependency>
<dependency>
  <groupId>org.openjfx</groupId>
  <artifactId>javafx-fxml</artifactId>
  <version>21.0.5</version>
</dependency>
```

`javafx-maven-plugin 0.0.8`，主类 `com.trading.ui.javafx.GuiLauncher`。

### 启动

```bash
# GUI（推荐）
mvn javafx:run

# 或 IDEA 运行配置 "GUI"（.run/GUI.run.xml）
# 或 java -cp <deps> com.trading.ui.javafx.GuiLauncher
```

控制台/无界面仍可用：

```bash
java -jar target/stock-trading-simulator.jar --simulate --steps 100 --delay 200
java -jar target/stock-trading-simulator.jar --gui   # 需要 JavaFX 在 classpath，否则给出提示
```

> `--gui` 用反射加载 `GuiLauncher`，因此纯控制台 jar 不依赖 JavaFX 模块；GUI 请用 `mvn javafx:run` 或 IDEA。

---

## 8. 验证记录

- `mvn test`：**266 tests, 0 failures, 0 errors**。
- `mvn javafx:run`：窗口成功加载 FXML，标题 `多智能体连续竞价交易模拟器 · Iteration 5`。
- 实机 smoke（临时钩子调用真实 Start 路径）：
  - `state=RUNNING`
  - `tick=24 / 100`
  - `leaderboard=5`
  - `AAPL 1min bars=24`
- 截图：[docs/images/gui-live.png](images/gui-live.png)（界面含 K 线、成交量、权益、盘口、日志、TraceId）。
- 截图过程中发现并修复的真实问题：
  1. Canvas 直接绑定父容器宽高造成布局反馈，JavaFX `NGCanvas` 申请纹理 NPE → Canvas 改为 `managed=false`，只由绑定驱动尺寸。
  2. 200% DPI 下窗口按 logical bounds 过大 → 使用 `Screen.getVisualBounds()` 自适应，并给窗口最小尺寸。
  3. 顶栏 TraceId 重复、进度条被挤 → 去掉重复前缀、缩小进度条、行情工具条改 `FlowPane` 自动换行。
  4. `UiEventBus.Subscription.close()` 未从列表移除 → 已移除，满足“Reset 时注销旧监听器”。

---

## 9. 时间轴说明（回答 20 tick/day 疑问）

后端 `simulation.ticks.per.day=20` 是**交易日日切**：20 tick 后撤挂单、释放 T+1、preClose 前移。它不提供“分钟”信息。

GUI 的 K 线周期使用**纯展示时钟**：

- 默认 `ui.chart.tick.minutes=1`，即 **1 tick = 1 模拟分钟**；
- `Tick / 1min / 5min / 15min / 1H` 分别按 `1 / 1 / 5 / 15 / 60` 个 tick 聚合；
- 20 tick 的“模拟日”在图上相当于 20 分钟；1H Bar 会跨 3 个模拟日。这是演示压缩，不影响 T+1/preClose/撮合；
- 若把 `ui.chart.tick.minutes` 设为 12，20 tick 正好 240 分钟，但 1min/5min 周期将小于一个 tick，GUI 会自动隐藏这些周期（`ChartPeriod.isAvailable`）。

**修改量很小**：只新增 `ChartClock`/`ChartPeriod` 与聚合逻辑，未改后端日切。

---

## 10. 已知限制 / 未实现

1. LLM 仅 `TraderKind.LLM` 展示占位；默认没有 LLM Agent，配置 `agent.AI_1.trader.kind=LLM` 可展示（实际仍跑原策略）。
2. 本轮未实现均线 MA / MACD 副图；未实现 LLM 实际调用；未实现完整 OHLC 交互（缩放/平移暂未做）。
3. 选做的“启动时异步加载外部股票 + 本地 JSON 缓存/断网回退”未实现。
4. 网格上下限是相对 base 的百分比，不是绝对价格；GUI 标注了这一点。
5. 初始资金按 agent 类型分组覆盖（`agent.human.initial.balance` / `agent.ai.initial.balance`）；后端没有单 agent 初始资金键。
6. GUI 日志是 UI 侧采集（AgentError/MarketEvent/订单/校验/运行状态）；后端直接写 `System.err` 的内部警告不会进入日志面板。
7. 截图/UI 自动化测试未纳入 `mvn test`；纯模型测试覆盖行为，FXML 通过启动 smoke 验收。
