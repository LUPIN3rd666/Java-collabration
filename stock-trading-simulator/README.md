# 多智能体连续竞价股票交易模拟系统（最终版）

> Java SE 17 · Maven · JUnit 5 · JavaFX 21 · Gson
> 连续竞价 · A 股规则 · 多智能体 · LLM 交易员 · 桌面端可视化

![JavaFX 行情视图](docs/images/gui-iteration6.png)

一个面向连续竞价机制的多智能体股票交易模拟系统：订单簿由买卖委托实时碰撞形成价格，交易员包含人工、规则策略、量化策略与 LLM 智能体；底层实现 A 股涨跌停、100 股整手、T+1、日切与交易费用，上层提供 JavaFX 桌面端、控制台、7 类 CSV 与完整指标。

---

## 目录

- [1. 项目概览](#1-项目概览)
- [2. 六次迭代](#2-六次迭代)
- [3. 最终版功能总览](#3-最终版功能总览)
- [4. 系统架构与目录结构](#4-系统架构与目录结构)
- [5. 快速开始](#5-快速开始)
- [6. 核心机制](#6-核心机制)
- [7. 配置说明](#7-配置说明)
- [8. 数据契约：CSV v5](#8-数据契约csv-v5)
- [9. 测试与质量](#9-测试与质量)
- [10. 工程亮点](#10-工程亮点)
- [11. 已知限制与后续路线](#11-已知限制与后续路线)
- [12. 文档索引](#12-文档索引)
- [13. AI 使用与学术诚信](#13-ai-使用与学术诚信)

---

## 1. 项目概览

### 1.1 项目定位

系统模拟一个连续竞价（continuous double auction）市场：

- **价格发现**：价格来自限价订单簿的买卖碰撞，不依赖外部行情源；
- **市场规则**：A 股涨跌停、整手、T+1、日切、佣金/印花税/过户费；
- **交易员生态**：人工、随机、动量、均值回归、RSI、网格、做市、LLM 同场竞争；
- **可观测性**：订单、成交、事件、错误、市场快照、权益曲线、排行榜全量落盘；
- **可交互性**：JavaFX 桌面端实时行情、K 线、盘口、排行榜、成交流水与运行日志。

### 1.2 最终版规模

| 指标 | 数值 |
| --- | --- |
| 主代码 | 156 个 Java 类，10 个包 |
| 测试 | 70 个测试文件，**328 个用例全绿** |
| 交易员 | **25 个**：Manual 5、Random 3、Momentum 3、MeanRev 3、Grid 3、RSI 3、LLM 5 |
| 策略 | Random、Momentum、MeanReversion、RSI、Grid、MarketMaker、LLM，可叠加风控装饰器 |
| 数据输出 | 7 类 CSV，CSV 契约 v5，每次 run 独立目录 |
| 界面 | JavaFX 21 + FXML + Canvas 自绘，控制台入口保留 |
| 外部能力 | DeepSeek / OpenAI 兼容 LLM 接口、东方财富热门股池 |

### 1.3 核心亮点

1. **真实规则而非简化玩具**：涨跌停、整手、T+1、日切、费用、自成交允许，全部进入引擎与账户模型。
2. **多智能体异构竞争**：25 个交易员、7 种类型、独立决策节奏、独立撤单策略、独立初始资金与持仓。
3. **LLM 真正参与交易**：异步请求、K 线触发、JSON 决策、超时/异常降级、连续失败熔断。
4. **风控装饰器**：总仓位、单票仓位、个股止损、成交冷却、窗口限频，可包装任意策略。
5. **桌面端可视化**：Canvas K 线/分时、成交量、权益、盘口、MA/MACD、十字光标、缩放平移。
6. **可对账的数据契约**：19 列成交、逐边费用、订单 rationale、拒绝落盘、权益曲线、排行榜指标。
7. **工程化质量**：分层架构、线程安全撮合、328 个测试、跨迭代回归、并发守恒、LLM 协议 mock。

---

## 2. 六次迭代

> 当前仓库的详细开发文档保留了 `iteration-1..9`、`3A-C`、`4A-C` 的原始批次编号。  
> 下面的“六次迭代”是面向最终交付的六个阶段，按主题与依赖关系合并；每节末尾给出对应详细文档。

### 2.0 迭代总览

| 迭代 | 主题 | 合并的原始批次 | 主要成果 |
| --- | --- | --- | --- |
| 一 | 工程化内核与连续竞价基础 | 初版单文件重构 | Maven 分层、撮合、账户、控制台、CSV、31 测试 |
| 二 | A 股真实交易规则 | `iteration-1` | 涨跌停、整手、T+1、日切、费用、自成交允许 |
| 三 | 多智能体仿真引擎与事件系统 | `iteration-2`、`iteration-3` | Agent 调度、黑天鹅、统一上下文、事件日志 |
| 四 | 策略体系、风控与可观测数据 | `3A-C`、`4`、`4A-C` | 6 类策略、风控装饰器、CSV v5、指标、HALTED |
| 五 | JavaFX 桌面端与图表 | `iteration-5`、`iteration-6` | 六视图、Canvas K 线、MA/MACD、日志与布局 |
| 六 | LLM 交易员、热门股池与最终交付 | `iteration-7`、`iteration-8`、`iteration-9` | LLM 交易员池、热股池、暂停、日志分类、成交流水 |

累计测试规模：**31 → 48 → 206 → 272 → 328**。  
每次迭代都保留前一阶段的撮合、费用、T+1 与 A 股规则不变量；迭代三之后不再改写撮合主循环。

---

### 迭代一：从单文件到工程化连续竞价内核

**起点**：初版为 478 行单文件，所有模型是静态内部类，无测试、无持久化、难以扩展。

**交付**：

- Maven 标准工程，按 `model / engine / strategy / simulation / io / config / ui` 分层；
- `OrderBook`：买盘/卖盘两条优先队列，价格优先、同价时间优先；
- `MatchingEngine`：限价单、部分成交、剩余挂单、被动价格成交、多股票独立订单簿；
- `Account`：现金、持仓、冻结、总资产、收益率；
- 限价单提交、撤单、控制台菜单、引导演示；
- 订单/成交 CSV、`config.properties` 配置；
- JUnit 5 测试，覆盖完全成交、部分成交、价格/时间优先、资金/持仓不足、冻结与撤单。

**关键跃迁**：

- 从“能跑的演示”变成“可测试、可扩展的工程”；
- 引擎不再依赖控制台输出，改为异常 + 监听器；
- 策略从写死的随机下单变成 `TradingStrategy` 接口。

**结果**：31 个用例通过，控制台与无界面模拟均可运行。

---

### 迭代二：A 股真实交易规则

**目标**：让撮合与账户层真正遵循 A 股连续竞价规则，而不是“美股式自由交易”。

**交付**：

- **允许自成交**：删除撮合循环中的自成交跳过逻辑，同一交易员可以与自己成交；
- **涨跌停**：每只股票维护 `preClose`，普通股 ±10%、ST 股 ±5%，超出直接 `PRICE_LIMIT_EXCEEDED`；
- **整手**：BUY 必须是 100 股整数倍，SELL 允许零股；
- **T+1**：`Account` 三桶 `available / frozen / todayBought`，买入进 T+1，当日不可卖；
- **日切**：每 `simulation.ticks.per.day` 个 tick 撤销全部活跃挂单、释放冻结、T+1 解禁、`preClose = 最新价`；
- **费用**：佣金双边、印花税仅卖方、过户费双边，`Trade` 记录费用并在结算时扣减现金；
- **配置**：`TSLA.st`、日切长度、三项费率。

**关键跃迁**：

- 从“理想市场”变成“规则市场”；
- 冻结资金/股票与 T+1 共同保证不会凭空透支或卖空；
- 费用进入成交、CSV、账户净值，形成可对账的会计闭环。

**结果**：48 个用例通过，包含涨跌停边界、日切撤单、T+1、费用与价格改善退款。

**详细文档**：[docs/iteration-1-a-share-rules.md](docs/iteration-1-a-share-rules.md)

---

### 迭代三：多智能体仿真引擎与事件系统

**目标**：让 25 个交易员以不同节奏、不同信息集参与同一市场，并支持外部冲击注入。

**交付**：

- `Agent` 运行时：策略、决策间隔、上次决策 tick、撤单开关；
- 每 Agent 独立 `decide.interval.ticks`，跳过决策时保留已有挂单；
- 单 Agent `cancelBeforeDecide` 覆盖全局默认；
- 黑天鹅 / 宏观冲击：`triggerBlackSwan`、`applyMacroShock`；
- 冲击价被截断在当日涨跌停内，`preClose` 全天固定，订单簿挂单保留；
- `events.csv` 按标的逐行记录请求幅度与实际生效幅度；
- 统一全市场 `StrategyContext`：最新价、涨跌停、3 档盘口、8 个价格历史、活跃 orderId；
- LLM 紧凑快照 `toLlmSnapshot()` 与 `llm.snapshot.compact` 裁剪开关；
- 多标的下单钩子 `decideAll()`；
- 配置只在启动阶段加载，tick 循环不读文件；
- 事件总线与监听器，供 CSV / GUI / 控制台消费。

**关键跃迁**：

- 从“所有 Agent 同一节奏”变成“差异化决策节奏”；
- 从“无外部冲击”变成“可配置黑天鹅/宏观事件”；
- 从“各自读行情”变成“统一公开信息集”，保证多智能体对比公平。

**详细文档**：
[docs/iteration-2-simulation-engine.md](docs/iteration-2-simulation-engine.md)、
[docs/iteration-3-agent-context-blackswan.md](docs/iteration-3-agent-context-blackswan.md)

---

### 迭代四：策略体系、风控与可观测数据

**目标**：把“多智能体”从几种固定策略扩展为可配置策略池，并补齐专业交易系统的风控与数据能力。

**交付**：

- 新增策略：
  - `MeanReversionStrategy`：价格偏离 SMA 时反向交易；
  - `RsiStrategy`：RSI 超买卖出、超卖买入；
  - `GridStrategy`：自适应网格，间距 = `clamp(max(3 ticks, ATR×1.0), 0.05%, 0.50%)`，挂单价贴 bestBid/bestAsk 内侧一档，并在 5 tick 未成交时重新报价；支持真实上下限；
  - `MarketMakerStrategy`：围绕最新价双边被动挂单，定期撤单重挂；
- `StrategyFactory` 注册与包装，支持 `risk(...)` 显式风控；
- 参数化：`strategy.*` 全局默认 + `agent.<id>.strategy.*` 单 Agent 覆盖；
- `RiskControlWrapper` 装饰器：总仓位、单票仓位、个股止损、成交冷却、窗口限频；
- CSV v5 契约：
  - `trades.csv` 19 列（含买卖逐边费用）；
  - `orders.csv` 追加 `rationale`，拒绝落盘 `REJECTED`；
  - `agent_errors`、`market_snapshot`、`equity_curve`；
  - `leaderboard` 16 列；
  - 每次 run 独立目录；
- 指标：最大回撤、夏普、胜率、换手率、平仓记录；
- 策略异常隔离：连续异常达到阈值后 `HALTED`，不影响其他 Agent；
- 运行态隔离：第二次 `run()` 清空成交、平仓、权益与错误状态，不累计上一轮；
- LLM 上下文协议预埋：全市场快照、compact 裁剪、逐标的事件日志。

**关键跃迁**：

- 从“两个策略”变成“6 类策略 + 风控装饰器”；
- 从“只看收益”变成“收益 + 风险 + 稳定性 + 交易行为”多指标；
- 从“屏幕上看看”变成“7 类 CSV 可对账、可回归、可复盘”。

**详细文档**：
[docs/iteration-3A-risk-control.md](docs/iteration-3A-risk-control.md)、
[docs/iteration-3B-mean-reversion-rsi.md](docs/iteration-3B-mean-reversion-rsi.md)、
[docs/iteration-3C-grid-market-maker.md](docs/iteration-3C-grid-market-maker.md)、
[docs/iteration-4-llm-snapshot-events.md](docs/iteration-4-llm-snapshot-events.md)、
[docs/iteration-4A-csv-contract-params.md](docs/iteration-4A-csv-contract-params.md)、
[docs/iteration-4B-agent-errors-market-snapshot.md](docs/iteration-4B-agent-errors-market-snapshot.md)、
[docs/iteration-4C-equity-metrics-leaderboard.md](docs/iteration-4C-equity-metrics-leaderboard.md)

---

### 迭代五：JavaFX 桌面端与图表可视化

**目标**：把控制台系统升级为可演示、可交互的桌面交易终端。

**交付**：

- JavaFX 21 + FXML + Canvas 自绘；
- 六个视图：主控、行情、手动交易、排行榜、控制面板、策略参数；
- 行情主图：分时阶梯线 / 标准蜡烛图；
- 成交量 VOL、Agent 资产净值、盘口深度三层布局；
- MA5/10/20、MACD（DIF/DEA/HIST）；
- 十字光标跨图同步、滚轮缩放、拖拽平移、双击复位、OHLCV tooltip；
- 200ms 刷新节流、200 Bar/点滑窗；
- 排行榜类型多选筛选、表头排序；
- 手动下单表单校验：MANUAL 权限、100 股倍数、0.01 tick；
- 策略参数表单、运行设置、日志 SplitPane、TraceId；
- 暗色主题、红涨绿跌、抗锯齿与指标配色。

![JavaFX 实时行情与盘口](docs/images/gui-live.png)

**关键跃迁**：

- 从“控制台文本”变成“实时桌面终端”；
- 图表数据模型与渲染分离，纯 Java 模型可单测；
- 交易、撮合、风控、CSV 核心逻辑保持不变，仅扩展表现层。

**详细文档**：
[docs/iteration-5-changes.md](docs/iteration-5-changes.md)、
[docs/iteration-6-changes.md](docs/iteration-6-changes.md)

---

### 迭代六：LLM 交易员、热门股池与最终交付

**目标**：让大模型成为真正的市场参与者，并完成最终可演示、可提交的交付形态。

**交付**：

- LLM 客户端：DeepSeek / OpenAI 兼容 `chat/completions`，异步请求不阻塞 tick；
- 决策协议：`BUY / SELL / CANCEL / WAIT`，JSON 解析、schema 校验；兼容 `qty` 别名；
- 每 Agent 独立配置：提示词模板、自定义补充、触发方式、5/15m K 线、最小间隔、失败阈值、模型；
- 五套模板：`steady / short-term / aggressive / risk-conservative / reversal`；
- 触发方式：`EVENT` 事件触发（1 分钟涨跌幅/盘口异动）+ 60 秒心跳复核、`TICK` 每 tick、`KLINE` K 线闭合；三者都受 60 秒硬冷却约束；
- 上下文：账户、持仓成本、可用/冻结/T+1、活跃挂单、最近成交、涨跌停、费用规则、MA5/10/20、5m/15m OHLCV；盘口摘要含 `IMB=买五量/卖五量`、`SPR=价差%`、`BQ/AQ`；
- 成交兜底：BUY 自动改价到卖一、SELL 改价到买一；价差 >1.5% 时跳过，避免为宽价差买单；
- 降级：超时/异常返回 `WAIT`；协议错误连续 3 次熔断，风控拦截单独计数（≥10 次才熔断）；
- 25 个交易员池：Manual 5、Random 3、Momentum 3、MeanRev 3、Grid 3、RSI 3、LLM 5；
- 热门股池：东方财富公开排行 + 固定备用池，失败自动回退；
- 暂停/继续：Runner 在 tick 间检查暂停标志，不重建 Market；
- 日志分类：行情 / 交易委托 / LLM 交互 / 报错 / 系统，可按级别与关键词过滤；
- 完整 tick 成交量：`onTickComplete` 在所有 Agent 结束后统一回填 bar；
- 成交流水面板：按股票 / Agent / 模拟日期筛选，UTF-8 CSV 导出；
- 安全：LLM Key 只放本地 gitignored `config.properties` 或环境变量，日志只显示掩码。

**关键跃迁**：

- 从“规则策略”扩展到“规则 + 量化 + LLM”异构交易员生态；
- 从“静态股票列表”扩展到“热门股 + 备用池”；
- 从“跑完结束”扩展到“暂停/继续、分类日志、成交流水、可导出”；
- 最终 328 个用例全绿，形成可演示、可复盘、可继续扩展的最终版。

**详细文档**：
[docs/iteration-7-changes.md](docs/iteration-7-changes.md)、
[docs/iteration-8-changes.md](docs/iteration-8-changes.md)、
[docs/iteration-9-trade-blotter.md](docs/iteration-9-trade-blotter.md)

---

### 2.7 六次迭代带来的关键跃迁

| 维度 | 初版 / 起点 | 最终版 |
| --- | --- | --- |
| 代码组织 | 478 行单文件、静态内部类 | 10 个包、156 个类，分层架构 |
| 市场规则 | 自由买卖、无涨跌停/T+1/费用 | A 股涨跌停、整手、T+1、日切、三项费用 |
| 交易员 | 固定 4 个账户、随机下单 | 25 个交易员、7 种类型、独立节奏与权限 |
| 策略 | 写死的随机逻辑 | 6 类可配置策略 + LLM + 风控装饰器 |
| 外部冲击 | 无 | 黑天鹅/宏观冲击，逐标的 events 日志 |
| 数据 | 无持久化 | 7 类 CSV、19 列成交、逐边费用、指标、排行榜 |
| 界面 | 控制台 | JavaFX 六视图、Canvas K 线、MA/MACD、成交流水 |
| 质量 | 无测试 | 328 个用例，含并发、跨迭代回归、LLM mock、CSV 契约 |
| 外部集成 | 无 | DeepSeek/OpenAI 兼容接口、热门股池 |

---

## 3. 最终版功能总览

### 3.1 市场机制

- 多股票独立订单簿，价格优先 + 时间优先；
- 限价单、部分成交、剩余挂单、撤单；
- 被动价格成交与价格改善；
- 普通股 ±10%、ST 股 ±5% 涨跌停；
- 买入 100 股整手，卖出允许零股；
- T+1 三桶与日切；
- 佣金、印花税、过户费；
- 允许自成交。

### 3.2 交易员与策略

| 类型 | 默认数量 / 启用方式 | 行为 |
| --- | --- | --- |
| MANUAL | 5 | 纯人工，Runner 不自动下单 |
| Random | 3 | 随机方向 + 盘口报价，提供噪声流动性 |
| Momentum | 3 | 双均线趋势跟踪 |
| MeanReversion | 3 | 偏离 SMA 反向交易 |
| RSI | 3 | 超买/超卖反转 |
| Grid | 3 | 自适应网格（ATR/跳数），贴盘口报价，定时重挂 |
| MarketMaker | 可选（策略配置） | 被动双边做市，定期撤单重挂；不计入默认 25 人池 |
| LLM | 5 | 大模型自主决策，支持 BUY/SELL/CANCEL/WAIT |

> 默认 25 人池 = MANUAL 5 + Random 3 + Momentum 3 + MeanRev 3 + Grid 3 + RSI 3 + LLM 5。  
> MarketMaker 通过策略列表中的 `risk(market-maker)`（StrategyFactory）显式启用，默认 25 人池不包含它。

### 3.3 LLM 能力

- DeepSeek / OpenAI 兼容接口；
- 5 套提示词模板 + 每 Agent 自定义补充；
- EVENT（默认）/ TICK / KLINE 三种触发，统一 60 秒冷却；
- 5m / 15m K 线聚合；
- 异步请求、单 Agent 单请求在途；
- 超时、乱码、非法 JSON 降级 WAIT；
- 连续失败/风控拦截 -> HALTED；
- 信号诊断：启动参数加 `-Dstrategy.debug.signals=true`，Grid 每 5 tick 打印 `last/base/step/ATR/level/bid/ask`，MeanRev 打印 `last/SMA/std/band/上下轨/z`；未触发时的 hold 原因也会给出“离阈值还差多少”。
- Prompt 与原始输出日志脱敏。

### 3.4 可视化

- 六个 JavaFX 视图；
- 分时 / K 线切换；
- 成交量、权益、盘口；
- MA5/10/20、MACD；
- 十字光标、缩放、平移、复位；
- 排行榜筛选/排序；
- 成交流水筛选/导出；
- 运行日志分类过滤与 SplitPane。

### 3.5 数据与质量

- CSV v5：7 类文件，每次 run 独立目录；
- 逐边费用、订单 rationale、拒绝原因；
- 最大回撤、夏普、胜率、换手率、平仓记录；
- 策略异常隔离与 HALTED；
- 运行态隔离，重复 run 不污染；
- 328 个测试，含并发、跨迭代、LLM 协议、CSV 契约、GUI 纯模型。

---

## 4. 系统架构与目录结构

### 4.1 分层架构

```text
┌─────────────────────────────────────────────────────────────┐
│ 表现层  ui.console / ui.javafx / ui.chart                    │
│ 控制台菜单、JavaFX 六视图、Canvas 图表、成交流水、日志        │
└───────────────────────────┬─────────────────────────────────┘
                            │
┌───────────────────────────▼─────────────────────────────────┐
│ 仿真层  simulation                                           │
│ SimulationRunner / SimulationMarket / Agent / DemoScenario   │
│ 调度、日切、暂停、事件、排行榜、运行态隔离                    │
└───────────────────────────┬─────────────────────────────────┘
                            │
┌───────────────────────────▼─────────────────────────────────┐
│ 策略层  strategy                                             │
│ Random / Momentum / MeanReversion / RSI / Grid / MarketMaker │
│ LLM / RiskControlWrapper / StrategyFactory                   │
└───────────────────────────┬─────────────────────────────────┘
                            │
┌───────────────────────────▼─────────────────────────────────┐
│ 引擎层  engine                                               │
│ MatchingEngine / OrderBook / PriceShockResult / 异常          │
│ 价格-时间优先、冻结、结算、费用、涨跌停、自成交               │
└───────────────────────────┬─────────────────────────────────┘
                            │
┌───────────────────────────▼─────────────────────────────────┐
│ 模型层  model                                                │
│ Account / Order / Trade / PriceBand / FeeSchedule / TradingRules │
└─────────────────────────────────────────────────────────────┘

横切：config（配置） · event（事件） · io（CSV） · llm（大模型） · metrics（指标）
```

**依赖方向**：`ui → simulation → strategy → engine → model`；`engine` 不依赖 UI，也不产生控制台输出。  
配置在启动时一次性解析，tick 循环只读内存对象；对外读取返回不可变快照。

### 4.2 包职责

| 包 | 职责 |
| --- | --- |
| `config` | `AppConfig`、`AgentConfig`、`ConfigLoader`、策略参数、风控配置、热股池配置 |
| `engine` | `MatchingEngine`、`OrderBook`、价格冲击、拒单原因、监听器 |
| `event` | 市场事件模型、事件类型、监听器 |
| `io` | CSV v5 写入、表头契约、转义、错误/快照/权益/排行榜 |
| `llm` | HTTP 客户端、Prompt 构建、JSON 解析、K 线聚合、遥测、LLM 策略 |
| `metrics` | 最大回撤、夏普、胜率、换手率、平仓记录 |
| `model` | 账户、订单、成交、价格笼子、费用、股票、交易员类型 |
| `simulation` | Runner、Market、Agent、日切、暂停、事件、排行榜、演示 |
| `strategy` | 策略接口、6 类策略、风控装饰器、上下文、工厂 |
| `ui` | `chart` 图表模型/渲染、`console` 控制台、`javafx` 桌面端 |

### 4.3 目录树

```text
stock-trading-simulator/
├── pom.xml
├── README.md
├── docs/
│   ├── design.md
│   ├── iteration-*.md
│   ├── csv-contract-v5.md
│   ├── regression-suite.md
│   └── images/
├── src/main/java/com/trading/
│   ├── Main.java
│   ├── config/  engine/  event/  io/  llm/  metrics/
│   ├── model/   simulation/  strategy/
│   └── ui/{chart,console,javafx}/
├── src/main/resources/
│   └── config.properties
└── src/test/java/com/trading/
    ├── engine/  simulation/  strategy/  io/  llm/
    ├── metrics/  config/  ui/  integration/
```

---

## 5. 快速开始

### 5.1 环境

| 组件 | 版本 |
| --- | --- |
| JDK | 17+ |
| Maven | 3.9+（IDEA Bundled Maven 即可） |
| JavaFX | 21.0.5（Maven 自动拉取） |
| 测试 | JUnit 5.10.2 |
| JSON | Gson 2.11.0 |

### 5.2 IntelliJ IDEA

1. `File` → `Open...`；
2. 选择 **`stock-trading-simulator/pom.xml`** → `Open as Project`；
3. 等待 Maven 导入完成；
4. `Project Structure` → SDK 选择 **17**；
5. 运行入口：
   - 桌面端：运行 `com.trading.ui.javafx.GuiLauncher`，或运行 Maven 目标 `javafx:run`；
   - 控制台：运行 `com.trading.Main`。

> 工作目录建议设为项目根目录（`$PROJECT_DIR$`），CSV 会写入 `data/`。

### 5.3 常用命令

```bash
# 全部测试
mvn test

# JavaFX 桌面端（推荐演示）
mvn javafx:run

# 打包控制台可执行 jar（JavaFX 不进入 fat jar）
mvn package

# 控制台 / 无界面
java -jar target/stock-trading-simulator.jar
java -jar target/stock-trading-simulator.jar --demo
java -jar target/stock-trading-simulator.jar --simulate --steps 100 --delay 200
java -jar target/stock-trading-simulator.jar --config docs/strategy-config-example.properties --simulate
```

> GUI 请使用 `mvn javafx:run` 或在 IDEA 中运行 `GuiLauncher`；直接 `java -jar` 只保证控制台入口可用。

### 5.4 LLM Key 配置

真实 Key 不写入仓库。二选一：

```bash
# 方式一：环境变量
set DEEPSEEK_API_KEY=你的Key
# 方式二：本地覆盖文件（已 gitignore）
# stock-trading-simulator/config.properties
llm.api.key=你的Key
llm.endpoint=https://api.deepseek.com/v1/chat/completions
llm.model=deepseek-chat
```

日志只显示 Key 掩码；运行配置导出时会剔除 Key。

### 5.5 热门股池

- 启动时从东方财富公开排行拉取热门 A 股，默认 10 只；
- 与固定备用池 `AAPL,GOOGL,TSLA` 合并；
- 网络失败自动回退备用池，不阻塞启动；
- 热门股初始持仓按预算挑选最便宜标的，避免“只有买方没有卖方”。

---

## 6. 核心机制

### 6.1 订单簿与撮合

- 买盘：价格高者优先；同价 `sequence` 小者优先；
- 卖盘：价格低者优先；同价先到者优先；
- 两条 `PriorityQueue` + `HashMap<orderId, Order>` 索引；
- 成交价取挂单方价格，主动方享受价格改善；
- 部分成交后剩余挂入本方订单簿，冻结资源保留；
- 撤单/日切释放剩余冻结。

### 6.2 A 股规则

| 规则 | 实现 |
| --- | --- |
| 涨跌停 | `preClose × (1 ± 10%)`；ST 股 `±5%`，按分四舍五入 |
| 整手 | BUY 数量必须是 100 的倍数；SELL 允许零股 |
| T+1 | `available / frozen / todayBought` 三桶 |
| 日切 | 每 N tick 撤销全部挂单、T+1 解禁、`preClose = 最新价` |
| 佣金 | 双边，成交额 × 费率 |
| 印花税 | 仅卖方 |
| 过户费 | 双边 |
| 自成交 | 允许 |
| 价格 tick | 0.01 元 |

### 6.3 账户与净值

```text
总资产 = 可用现金 + 冻结现金
       + Σ((可用持仓 + 冻结持仓 + T+1持仓) × 最新价)
收益率 = (总资产 - 初始资金) / 初始资金 × 100%
```

含费用时，全市场现金减少量等于全部成交费用之和；零费率时买卖现金守恒、股票数量守恒。

### 6.4 多智能体调度

- 每 Agent 独立决策间隔；
- 跳过决策的 tick 不撤单、不调用策略；
- `cancelBeforeDecide` 可全局默认、单 Agent 覆盖；
- MANUAL 交易员不自动下单；
- 暂停/继续在 tick 间检查，不重建 Market；
- 每次 `run()` 重置成交、平仓、权益与 Agent 错误状态。

### 6.5 黑天鹅与宏观冲击

- `triggerBlackSwan(symbol, pct)`、`applyMacroShock(pct)`；
- 只改最新价，`preClose` 全天固定；
- 冲击价被截断在当日涨跌停内；
- 订单簿挂单保留；
- `events.csv` 按标的逐行记录请求幅度与实际幅度；
- 支持单事件与多事件配置。

### 6.6 策略体系

| 策略 | 信号 | 特点 |
| --- | --- | --- |
| Random | 随机方向 + 盘口报价 | 噪声流动性、对照组 |
| Momentum | 快慢 SMA 交叉 | 趋势跟踪 |
| MeanReversion | 偏离固定窗口 SMA | 震荡高抛低吸 |
| RSI | Cutler RSI 超买/超卖 | 反转交易 |
| Grid | 基准价 + 网格档位 | 震荡网格，支持上下限 |
| MarketMaker | 双边被动报价 | 赚价差，定期撤单重挂 |
| LLM | Prompt + JSON 决策 | 自主选股、买卖、撤单、观望 |

### 6.7 风控装饰器

`RiskControlWrapper` 包装任意策略，按顺序检查：

1. 个股止损；
2. 成交冷却 / 窗口限频；
3. 总仓位上限；
4. 单票仓位上限；
5. 已挂未成交买单计入敞口；
6. 卖出始终放行。

### 6.8 LLM 决策链路

```text
K 线闭合 / tick 触发
  → 汇总账户、持仓、挂单、行情、MA、OHLCV
  → 选择模板 + 自定义补充
  → 异步 HTTP 请求
  → JSON 解析 / schema 校验
  → BUY / SELL / CANCEL / WAIT
  → 风控与交易规则校验
  → 提交撮合
  → 失败降级 WAIT / 连续失败 HALTED
```

### 6.9 并发与可复现

- `MatchingEngine` 使用公平 `ReentrantLock`，撮合、双方账户更新、成交记录是原子步骤；
- `Account` 方法 `synchronized`，UI 线程可安全读取；
- 监听器在锁外回调，避免死锁；
- 对外返回不可变快照；
- 固定随机种子 + tick 洗牌，结果可复现；
- 配置启动时加载，tick 内不读文件。

---

## 7. 配置说明

完整配置见 [`src/main/resources/config.properties`](src/main/resources/config.properties)；可运行示例见
[`docs/strategy-config-example.properties`](docs/strategy-config-example.properties)。

| 分组 | 关键配置 | 说明 |
| --- | --- | --- |
| 模拟 | `simulation.steps` / `.ticks.per.day` / `.seed` | 步数、日切长度、随机种子 |
| 股票池 | `stocks.hot.enabled` / `stocks.backup` | 热门股开关、备用池 |
| 交易员 | `trader.manual.count` 等 7 组 | 默认 5/3/3/3/3/3/5，共 25 |
| 初始资金 | `trader.<type>.initial.balance` | MANUAL 10 万，其余默认 5 万 |
| 初始持仓 | `agent.initial.shares` / `.hot.amount` / `.budget` / `.diversify` | 共享底仓、每只热门股金额、总预算、按 Agent 轮转子集 |
| A 股规则 | `TSLA.st` / `fee.*` | ST 标记、佣金/印花税/过户费 |
| 策略 | `strategy.*` / `agent.<id>.strategy.*` | 全局默认 + 单 Agent 覆盖 |
| 风控 | `risk.enabled` / `risk.*` | 总仓位、单票、止损、冷却、限频 |
| LLM | `llm.endpoint` / `.model` / `.trigger` | 接口、模型、触发方式 |
| LLM 个体 | `agent.LLM_n.strategy.llm.*` | 模板、周期、间隔、失败阈值 |
| 事件 | `blackswan.tick` / `blackswan.events` | 单事件/多事件 |
| 数据 | `market.snapshot.*` / `metrics.*` | 快照、年化因子、输出目录 |
| 界面 | `ui.chart.tick.minutes` | 1 tick 对应多少模拟分钟（仅展示） |

**优先级**：单 Agent `agent.<id>.*` > 全局 `strategy.* / risk.*` > 内置默认值。  
配置在启动时一次性解析，不支持运行时热更新。

---

## 8. 数据契约：CSV v5

每次启动创建 `data/run_yyyyMMdd_HHmmss/`，每次模拟在 `run_1/`、`run_2/` 下独立落盘。

| 文件 | 列数 | 内容 |
| --- | --- | --- |
| `trades.csv` | 19 | 成交、逐边费用（6 位小数）、买卖方、订单 id |
| `orders.csv` | 12 | 委托生命周期、`ACCEPTED / CANCELLED / REJECTED`、`rationale` |
| `events.csv` | 5 | 黑天鹅/宏观冲击，逐标的请求与实际幅度 |
| `agent_errors_<runId>.csv` | 7 | 策略异常、连续次数、HALTED 状态 |
| `market_snapshot_<runId>.csv` | 6 | 每 N tick 的市场快照长表 |
| `equity_curve_<runId>.csv` | 6 | 每 tick 的总现金/市值/权益/持仓量 |
| `leaderboard.csv` | 16 | 排名、收益、回撤、夏普、胜率、换手、状态 |

要点：

- `trades.csv` 前 14 列保持旧版顺序，后 5 列为逐边费用；
- `orders.csv` 的 `rationale` 统一为 `key=value;...;detail=...`，拒绝行带 `reason`；
- `maxDrawdown`、`winRate` 用小数（0.25 = 25%）；`sharpeRatio` 已年化；`turnoverRate = 成交金额 / 平均权益`；
- `totalCash` = 全部 Agent 可用 + 冻结现金；`totalPositionQty` = 可用 + 冻结 + T+1；
- CSV 契约版本 `CsvSchemas.SCHEMA_VERSION = 5`。

详见 [docs/csv-contract-v5.md](docs/csv-contract-v5.md)。

---

## 9. 测试与质量

```bash
mvn test
# Tests run: 328, Failures: 0, Errors: 0, Skipped: 0
```

| 领域 | 覆盖重点 |
| --- | --- |
| 引擎与 A 股 | 撮合、部分成交、价格/时间优先、涨跌停、整手、T+1、日切、费用、自成交、价格冲击 |
| 仿真与 Agent | 决策间隔、撤单开关、黑天鹅、统一上下文、暂停、跨 run 隔离、排行榜指标 |
| 策略与风控 | 6 类策略、参数覆盖、风控四规则、批量订单、T+1 止损、冷却限频 |
| CSV 与指标 | 7 类契约、19 列成交、rationale 转义/截断、权益曲线、回撤/夏普/胜率/换手 |
| LLM | Prompt、JSON 解析、异步/超时、失败熔断、协议端到端、风控拦截 |
| GUI 纯模型 | K 线聚合、MA/MACD、图表几何、排行榜筛选/排序、下单校验、运行设置 |
| 集成 | 配置→装配→runner→engine→7 类 CSV→排行榜全链路、跨迭代回归、并发守恒 |

测试分布与回归说明见 [docs/regression-suite.md](docs/regression-suite.md)、
[docs/integration-test-report-iterations-1-4.md](docs/integration-test-report-iterations-1-4.md)。

---

## 10. 工程亮点

| 维度 | 初版 | 最终版 |
| --- | --- | --- |
| 结构 | 单文件 478 行、静态内部类 | 10 个包、156 个类，分层架构 |
| 规则 | 自由买卖 | A 股涨跌停、整手、T+1、日切、费用、自成交 |
| 交易员 | 4 个固定账户 | 25 个交易员、7 种类型、独立节奏 |
| 策略 | 写死随机 | 6 类策略 + LLM + 风控装饰器 |
| 事件 | 无 | 黑天鹅/宏观冲击、逐标的 events |
| 数据 | 无持久化 | 7 类 CSV、19 列成交、指标、排行榜 |
| 界面 | 控制台 | JavaFX 六视图、Canvas K 线、MA/MACD、成交流水 |
| 测试 | 无 | 328 个用例，含并发、跨迭代、LLM mock、CSV 契约 |
| 外部集成 | 无 | DeepSeek/OpenAI 兼容接口、热门股池 |

设计模式与工程实践：

- **策略模式**：`TradingStrategy` + `StrategyFactory`；
- **装饰器模式**：`RiskControlWrapper` 包装任意策略；
- **观察者/事件总线**：撮合、事件、GUI、CSV 解耦；
- **不可变快照**：`MarketDepth`、`StrategyContext`、`List.copyOf`；
- **配置一次加载**：启动期校验，运行期只读；
- **契约测试**：CSV 表头、列数、6 位费用、回滚；
- **并发守恒**：零费率引擎下现金与股票总量不变。

---

## 11. 已知限制与后续路线

### 11.1 已知限制

1. **佣金无最低 5 元**：当前按成交额比例计费；最低佣金需要订单级费用台账。
2. **金额使用 `double`**：展示到分，但结算未按分严格四舍五入；长期高频模拟可能积累微小误差。
3. **T+1 日切时序**：日切在当日最后一个 tick 之后执行，严格 A 股可将解禁移到下一交易日首个 tick。
4. **仅支持限价单**：市价单、IOC/FOK、冰山单尚未实现。
5. **无集合竞价/停牌/退市整理**。
6. **tick 循环单线程**：引擎线程安全，但 Agent 决策未并行化。
7. **GUI 不进 fat jar**：JavaFX 通过 `javafx:run` 启动。
8. **LLM 依赖外部网络**：接口不可用时降级 WAIT，无法离线产生 LLM 决策。
9. **CSV 只写不读**：暂不支持回放/断点恢复。

### 11.2 后续路线

- 市价单、集合竞价、停牌；
- 多线程 Agent + 定时 tick；
- 订单级最低佣金、`BigDecimal` / `long` 分；
- T+1 日切边界修正；
- CSV 回放与数据库持久化；
- Sortino、Calmar、归因分析；
- 更丰富的 LLM 记忆与多轮反思。

---

## 12. 文档索引

| 主题 | 文档 |
| --- | --- |
| 系统设计 / UML / 流程 | [docs/design.md](docs/design.md) |
| 迭代二 A 股规则 | [docs/iteration-1-a-share-rules.md](docs/iteration-1-a-share-rules.md) |
| 迭代三 仿真引擎 | [docs/iteration-2-simulation-engine.md](docs/iteration-2-simulation-engine.md) |
| 迭代三 Agent/Context/黑天鹅 | [docs/iteration-3-agent-context-blackswan.md](docs/iteration-3-agent-context-blackswan.md) |
| 迭代四 风控装饰器 | [docs/iteration-3A-risk-control.md](docs/iteration-3A-risk-control.md) |
| 迭代四 均值回归/RSI | [docs/iteration-3B-mean-reversion-rsi.md](docs/iteration-3B-mean-reversion-rsi.md) |
| 迭代四 网格/做市 | [docs/iteration-3C-grid-market-maker.md](docs/iteration-3C-grid-market-maker.md) |
| 迭代四 LLM 快照/事件 | [docs/iteration-4-llm-snapshot-events.md](docs/iteration-4-llm-snapshot-events.md) |
| 迭代四 CSV 契约/参数 | [docs/iteration-4A-csv-contract-params.md](docs/iteration-4A-csv-contract-params.md) |
| 迭代四 异常隔离/快照 | [docs/iteration-4B-agent-errors-market-snapshot.md](docs/iteration-4B-agent-errors-market-snapshot.md) |
| 迭代四 权益/指标/排行榜 | [docs/iteration-4C-equity-metrics-leaderboard.md](docs/iteration-4C-equity-metrics-leaderboard.md) |
| 迭代五 JavaFX | [docs/iteration-5-changes.md](docs/iteration-5-changes.md) |
| 迭代五 图表与布局 | [docs/iteration-6-changes.md](docs/iteration-6-changes.md) |
| 迭代六 LLM 交易员 | [docs/iteration-7-changes.md](docs/iteration-7-changes.md) |
| 迭代六 热股池/暂停/日志 | [docs/iteration-8-changes.md](docs/iteration-8-changes.md) |
| 迭代六 成交流水 | [docs/iteration-9-trade-blotter.md](docs/iteration-9-trade-blotter.md) |
| CSV v5 契约 | [docs/csv-contract-v5.md](docs/csv-contract-v5.md) |
| 回归测试说明 | [docs/regression-suite.md](docs/regression-suite.md) |
| 迭代 1-4 集成报告 | [docs/integration-test-report-iterations-1-4.md](docs/integration-test-report-iterations-1-4.md) |
| 迭代 1-4 修复记录 | [docs/fix-result-iterations-1-4.md](docs/fix-result-iterations-1-4.md) |
| 策略参数示例 | [docs/strategy-config-example.properties](docs/strategy-config-example.properties) |

---

## 13. AI 使用与学术诚信

- 项目中 AI 辅助生成的代码、测试与文档，应在提交说明中标注 `[AI-Generated]` 并说明范围；
- 每位成员应能解释自己负责模块的设计、边界与测试；
- 合并前至少一名成员 review，重点检查线程安全、异常处理、撮合与费用逻辑；
- 不提交真实 LLM API Key、个人密钥或含密钥的运行配置；
- 运行配置导出、日志、README 均不得出现完整 Key。
