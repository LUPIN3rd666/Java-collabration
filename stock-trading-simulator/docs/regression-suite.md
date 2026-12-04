# 迭代 1–4 回归测试集（修复后一键执行）

> 完整报告：[integration-test-report-iterations-1-4.md](integration-test-report-iterations-1-4.md)
> 修复结果：[fix-result-iterations-1-4.md](fix-result-iterations-1-4.md)
> 目标：修复 DEF-001～DEF-007 后，用同一组命令验证所有受影响链路。

---

## 1. 一键执行

在项目根目录 `stock-trading-simulator/` 下：

```powershell
# 全量 + 缺陷门禁 + 打包 + CLI 冒烟（当前应全绿）
powershell -NoProfile -ExecutionPolicy Bypass -File tools\run-regression.ps1

# 只跑缺陷门禁（5 个探针）
powershell -NoProfile -ExecutionPolicy Bypass -File tools\run-regression.ps1 -DefectsOnly

# 只跑全量 + 打包 + CLI（不重复跑缺陷门禁）
powershell -NoProfile -ExecutionPolicy Bypass -File tools\run-regression.ps1 -SkipDefects
```

默认参数：

- `-JavaHome D:\JAVA\JDK-17`
- `-Maven <IDEA bundled maven>\bin\mvn.cmd`
- `-Repo <项目上一级>\.m2repo`

也可直接使用 Maven：

```bash
# 1) 默认绿基线
mvn -B -ntp -Dmaven.repo.local=..\.m2repo test

# 2) 缺陷门禁（5 个探针，当前应全绿）
mvn -B -ntp -Dmaven.repo.local=..\.m2repo \
    -Dintegration.defects=true \
    -Dtest=CrossIterationProbeTest test

# 3) 打包 + CLI 冒烟
mvn -B -ntp -Dmaven.repo.local=..\.m2repo -DskipTests package
java -jar target/stock-trading-simulator.jar --simulate --steps 20 --delay 0
```

---

## 2. 通过标准

| 门禁 | 当前结果（修复后） | 要求 |
| --- | --- | --- |
| 默认全量 | 206 run / 0 fail / 0 skipped | 保持 0 fail / 0 skipped |
| 缺陷门禁 | 5 run / 0 fail / 0 error | 保持 0 fail / 0 error |
| CLI | `--simulate` 退出码 0 | 同左 |
| CSV | 19 列 / v5 / 6 位费用 | 见下 |

**当前默认全量结果**（2026-12-02 修复后）：

```text
Tests run: 206, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

**当前缺陷门禁结果**：

```text
Tests run: 5, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

---

## 3. 受影响链路 → 测试映射

| 链路/缺陷 | 必跑测试 |
| --- | --- |
| DEF-001 自成交成本 | `CrossIterationProbeTest#selfTradeClosedPnlUsesPreTradeCost`、`ClosedTradeTest`、`MetricsCalculatorTest`、`LeaderboardMetricsTest` |
| DEF-002 二次运行 CSV | `CrossIterationProbeTest#consoleRunsWriteIndependentCsv`、`SimulationRunIsolationTest`、`CsvEquityCurveWriterTest`、`ConsoleSessionFileTest` |
| DEF-003 事件监听器 | `CrossIterationProbeTest#throwingEventListenerDoesNotAbortRun`、`SimulationEnhancementTest`、`CsvEventRecorderTest` |
| DEF-004 策略状态 | `CrossIterationProbeTest#riskCooldownDoesNotLeakAcrossRuns`、`RiskControlWrapperTest`、`GridStrategyTest`、`MarketMakerStrategyTest` |
| DEF-005 费用对账 | `CrossIterationProbeTest#csvFeeColumnsReconcileExactly`、`CsvPersistenceTest`、`CsvWriterTest` |
| 全链路 | `IterationChainAcceptanceTest`、`SimulationRunnerTest`、`AgentErrorIsolationTest` |

---

## 4. 手工/CLI 补充验证

### 4.1 双 run CSV 检查（DEF-002）

```powershell
# 启动 Console App 后依次输入：
# 8 <steps> <delay> 0    -> 第一次模拟
# 8 <steps> <delay> 0    -> 第二次模拟
# 0
java -jar target/stock-trading-simulator.jar
```

检查 `data/run_*/run_1/equity_curve_*.csv` 与 `run_2/equity_curve_*.csv`：

- 每个 run 的 tick 都是 `1,2,3`；
- 会话根目录的 `equity_curve_<sessionId>.csv` 只有表头（手工会话）；
- 不存在 `1,2,3,1,2,3` 混写。

### 4.2 黑天鹅事件（DEF-007 口径）

```properties
blackswan.events=5:AAPL:-20
```

检查 `events.csv`：

- `changePercent=-20.0000`；
- `appliedPercent` 以 **preClose** 为基准，普通股应精确为 `-10.0000`（即使冲击前 lastPrice 已偏离 preClose）。

### 4.3 CSV 表头（DEF-006）

```powershell
Get-Content data\run_*\trades.csv -TotalCount 1
```

修复后应只有一个 canonical 表头；README/接口文档与 `CsvSchemas.TRADES` 完全一致；`SCHEMA_VERSION` 已对应。

---

## 5. 已锁定的回归断言

1. 自成交 100 股成本 50、成交价 100：`entryPrice=50`、`realizedPnl=5000`（含费用时按费用公式）。
2. 同一 runner 两次 run：第二轮交易不再被上一轮 cooldown 拦截。
3. 抛异常的事件 listener 不影响其他 listener 和本 tick agent。
4. 双 run 各自写入 `run_1/`、`run_2/`，tick 都从 1 开始且互不混合。
5. `trades.csv` 聚合费用 = 逐边费用之和（6 位小数下精确一致）。
6. CSV 表头与文档/版本号一致（19 列，v5）。
