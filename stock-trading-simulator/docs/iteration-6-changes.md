# 迭代 6：图表与布局强化 —— 修改说明

> 基线：迭代 5 完成后的 **266 个测试全绿**。
> 本轮完成后：**272 个测试全绿**（原有 206 + 迭代 5 新增 60 + 迭代 6 新增 6）。
> 本轮**没有修改**交易、撮合、风控、费用、T+1、CSV v5、排行榜计算和日志服务等稳定逻辑；改动集中在 GUI、图表数据/渲染、运行参数和布局。

## 1. 最大 Tick 数量

### 行为

- `MainControlView` 顶部新增 `最大 Tick` 输入框，默认 **10000**，提示范围 `1 - 10000`。
- 启动 Run 时校验：
  - 必须是正整数；
  - 必须 `1 <= n <= 10000`；
  - 非法时输入框红框 + `Dialogs.warn`，不会启动 Run。
- 合法值写入 `RunSettings.steps`，经 `RunConfigService` 覆盖 `simulation.steps`，由 `SimulationRunner.run(steps, ...)` 作为终止条件。
- 进度分母使用 `RunSessionManager.getSteps()`，本次 Run 自定义多少就显示多少；状态栏也显示 `tick/steps`。
- `RunSettings.MAX_STEPS = 10000`；`AppContext` 初始 RunSettings 使用 10000；控制台参数弹窗继续复用同一个 `RunSettings` 校验。

### 关键文件

- `src/main/java/com/trading/ui/javafx/model/RunSettings.java`
- `src/main/java/com/trading/ui/javafx/AppContext.java`
- `src/main/java/com/trading/ui/javafx/view/MainControlController.java`
- `src/main/resources/fxml/MainControlView.fxml`

## 2. 主图：分时阶梯线与标准蜡烛图

- 分时（`ChartType.LINE`）不再用斜线连接相邻点，而是**阶梯价格线**：先水平保持上一 tick 的价格，再垂直跳到新价格。
- K 线（`ChartType.CANDLE`）：
  - 按所选周期聚合 OHLC（已有 `PriceChartDataModel`，本轮未改聚合规则）；
  - 阳线（`close >= open`）用红色实体，阴线用绿色实体；
  - 上下影线使用实线，不再出现短线/虚线；
  - 实体过小时绘制最小 1.2px 高度，避免完全不可见；
  - 所有 Canvas 绘制前清空 `LineDashes`，避免网格虚线状态污染蜡烛。
- 默认周期改为 **5min**：在 `1 tick = 1 模拟分钟` 的展示时间基下，1min Bar 只有一个 tick，OHLC 完全相同，视觉上只能是一条横线；5min 及以上才能看到正常实体和影线。1min 仍保留在周期下拉框中，属正常 OHLC 退化。

### 关键文件

- `src/main/java/com/trading/ui/chart/ChartRenderer.java`
- `src/main/java/com/trading/ui/chart/ChartTheme.java`
- `src/main/java/com/trading/ui/javafx/view/MarketController.java`

## 3. 三层布局、副图、图例与折叠

`MarketView.fxml` 从上到下：

1. **行情主图**：标题 `行情主图 · 标的 · 周期 · K线/分时`，价格 Canvas，主图十字光标。
2. **成交量 VOL**：独立标题、独立 0..maxVolume 坐标、柱状图、`收起/展开` 按钮。
3. **MACD（可选）**：独立标题、DIF/DEA/HIST 图例、独立坐标、`收起/展开` 按钮；由主图工具栏的 `MACD` 复选框整体开关。
4. **Agent 资产净值**：独立标题、独立坐标、交易员下拉选择器、`收起/展开` 按钮。

每个子图之间有 `Separator`；各自绘制坐标轴，不共享一个 GraphicsContext。资产曲线下拉框独立于“手动交易”页的交易员下拉框，可单独查看任意 Agent。

## 4. MA 与 MACD

新增纯 Java 指标层：

- `IndicatorCalculator`：
  - `sma(values, period)`；
  - MACD(12, 26, 9)：EMA12、EMA26、DIF、DEA、HIST=2*(DIF-DEA)；
  - 所有列表长度与 Bar 数一致，窗口不足的位置返回 `Double.NaN`。
- `IndicatorSeries`：不可变 MA5/10/20 + DIF/DEA/HIST。
- `PriceChartDataModel.snapshot()` 在数据层计算指标并放入 `ChartSnapshot`，UI 线程不聚合 K 线、不计算指标。
- `ChartRenderer`：
  - 主图叠加 MA5/MA10/MA20，复选框独立开关；
  - MACD 副图绘制零轴、红绿柱、DIF/DEA 线；
  - 遇到 `NaN` 或空列表直接跳过，不抛异常；MACD 数据不足时显示 `MACD 数据不足`。

## 5. 图表交互

- **滚轮缩放**：以鼠标所在 tick 为锚点缩放可视窗口，范围 5 tick 到全部数据；不直接重绘，等待统一的 200ms 刷新时钟。
- **拖拽平移**：按住主图左右拖动改变可视窗口；不直接重绘。
- **双击复位**：恢复自动跟随最新数据。
- **十字光标**：主图横向/纵向线，成交量/MACD/资产图同步纵向线；主图 tooltip 显示当前 Bar 的 `时间 O/H/L/收盘 V`。
- 新 Run / Reset 时自动恢复全量视图；缩放和平移只作用于当前图表视口，不修改数据窗口（仍由 `PriceChartDataModel` 的 200 Bar 滑窗控制）。

## 6. 右侧日志 SplitPane

`MainView.fxml` 改为：

```
BorderPane
├─ top: MainControlView
├─ center: 横向 SplitPane
│   ├─ 左：TabPane（行情/交易/排行榜/控制台）
│   └─ 右：纵向 SplitPane
│       ├─ 上：StrategyConfigView（仅 STRATEGY 显示）
│       └─ 下：LogView
└─ bottom: 状态栏
```

- `MainControlView` 增加常驻 `隐藏日志/显示日志` 按钮；`LogView` 头部也增加 `隐藏/显示` 按钮。
- 隐身后 `LogController.drain(...)` 仍由 `MainController` 每 200ms 调用，`UiLogService` 的队列继续进入 `all` 列表，**不丢日志**。
- 显示时按需恢复；隐藏且 STRATEGY 面板也不可见时，横向 `mainSplit` 分隔线移到最右，主内容区占满。
- 横向 `mainSplit` 可手动拖动改右栏宽度；右栏内部纵向 SplitPane 可调策略/日志高度。
- 重新显示时恢复默认右栏宽度；隐藏期间不重建 ListView，不丢筛选/搜索文本。

## 7. 美化与健壮性

- Canvas 使用 JavaFX 默认抗锯齿；网格线弱化（0.6px、低对比色、纵向虚线只用于网格）。
- 红涨绿跌；MA5/10/20 分别为黄/蓝/紫；MACD DIF 蓝、DEA 黄、柱红绿半透明。
- 所有指标计算对空/不足数据返回 NaN；渲染层跳过；MACD 空数据只显示提示。
- Canvas 尺寸绑定 `managed=false`，保留迭代 5 修复的 `NGCanvas` 防循环布局策略。
- 原有 200ms 单一时钟不变；滚轮/拖拽/复选框只改状态，不在事件回调中做高频 Canvas 重绘。

## 8. 文件清单

### 新增

- `src/main/java/com/trading/ui/chart/IndicatorCalculator.java`
- `src/main/java/com/trading/ui/chart/IndicatorSeries.java`
- `src/test/java/com/trading/ui/chart/IndicatorCalculatorTest.java`
- `docs/iteration-6-changes.md`
- `docs/images/gui-iteration6.png`（验收截图）

### 修改

- 图表：`ChartSnapshot.java`、`PriceChartDataModel.java`、`ChartRenderer.java`、`ChartTheme.java`
- 行情：`MarketView.fxml`、`MarketController.java`
- 主界面/日志：`MainView.fxml`、`MainController.java`、`LogView.fxml`、`LogController.java`
- 控制栏：`MainControlView.fxml`、`MainControlController.java`
- 运行参数：`RunSettings.java`、`AppContext.java`
- 样式：`css/dark.css`
- 测试：`PriceChartDataModelTest.java`（增加指标长度断言）、`RunSettingsTest.java`（增加上限测试）
- 文档/脚本：`README.md`、`tools/run-regression.ps1`

## 9. 单元测试更新

| 测试 | 数量 | 说明 |
| --- | ---: | --- |
| `IndicatorCalculatorTest` | **5** | SMA 窗口；MA/MACD 对齐；平价市场；数据不足 NaN；空输入 |
| `RunSettingsTest` | **+1** | `MAX_STEPS = 10000` 与超限拒绝 |
| `PriceChartDataModelTest` | 原 5 个保留，**修改断言** | 快照现在带指标，新增 MA5 长度断言 |
| 其余既有测试 | 266 | 除 `PriceChartDataModelTest` 增加一条指标长度断言外，0 修改 |

合计 **272 个**：206（迭代 1–4）+ 60（迭代 5）+ 6（迭代 6）。

## 10. 验收记录

- `mvn test`：**272 tests, 0 failures, 0 errors**。
- `mvn javafx:run` 启动成功；最大 Tick 默认 `10000`，进度条 `0/10000`。
- 临时 smoke 用 300 tick / delay 0 跑通：状态 `已完成`、`300/300`，5min K 线出现红/绿实体和上下影线，MA5/10/20、成交量、MACD DIF/DEA/HIST、资产曲线均正常绘制。
- `MACD 数据不足` 在少于 26 根 Bar 时显示，不崩溃。
- 日志隐藏/显示按钮和后台缓存链路已接入；隐藏期间 `drain()` 不停止。
- 交易、撤单、排行榜筛选排序、控制台日志未改动。

## 11. 已知限制 / 需要确认

1. **1min K 线**：当前展示时间基仍是 `1 tick = 1 模拟分钟`，所以 1min Bar 只有一个 tick，OHLC 相同，视觉上是一条横线；默认已改为 5min。若要求 1min 也有实体/影线，需要把图表 tick 改为秒级（例如 10s/tick，1min=6 tick），这会改变周期映射但不改后端 20 tick/日。
2. **缩放是 X 轴可视窗口缩放**，Y 轴仍按当前 200 Bar 窗口的极值自动缩放；若需要“只按可视区极值缩放 Y 轴”，需要把极值计算下移到数据层。
3. 日志面板仍是 UI 事件日志，不捕获后端 `System.err`；与迭代 5 一致。
4. LLM 仍只做类型占位，不调用大模型。
5. 没有接入外部行情源；标的仍来自配置。
