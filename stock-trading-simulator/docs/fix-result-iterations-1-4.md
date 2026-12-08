# 迭代 1–4 P1/P2 修复结果与最终绿线

> 日期：2026-12-02
> 依据：`docs/integration-test-report-iterations-1-4.md` 的 DEF-001～DEF-007 与 7 项确认决策
> 结论：**P1/P2 及约定的 P3 已修复，默认全量与 DefectsOnly 门禁均全绿**。

---

## 1. 最终基线

```text
mvn clean verify
Tests run: 206, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

```text
mvn -Dintegration.defects=true -Dtest=CrossIterationProbeTest test
Tests run: 5, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

- 196 个原有用例 + 5 个跨迭代验收 + 5 个缺陷回归探针 = **206 个全部通过**。
- 缺陷探针不再默认跳过；每次 `mvn test` 都会执行。
- `tools/run-regression.ps1` 默认全绿；`-DefectsOnly` 子集全绿。

---

## 2. 逐项修复结果

| 缺陷 | 状态 | 修复要点 | 回归 |
| --- | --- | --- | --- |
| DEF-001 自成交平仓成本 | ✅ 已修 | `MatchingEngine.execute` 在**任何账户变更前**快照 `sellerAverageCost`；自成交不再混入买方新增成本 | `CrossIterationProbeTest#selfTradeClosedPnlUsesPreTradeCost`：entry=50、pnl=5000 |
| DEF-002 二次运行 CSV 混合 | ✅ 已修 | 新增 `ConsoleCsvSession`；每次模拟写入独立 `session/run_N/`，关闭上一 run writer 后重开；手工日志留在会话根目录 | `CrossIterationProbeTest#consoleRunsWriteIndependentCsv`：run_1/run_2 各自 tick 1..N |
| DEF-003 事件监听器异常中断 | ✅ 已修 | `SimulationMarket.fire` 逐 listener try/catch，首个失败告警一次，继续后续 listener 与 tick；`setCurrentTick(0)` 重置告警标记 | `#throwingEventListenerDoesNotAbortRun`：坏 listener 后 run 仍完成 |
| DEF-004 策略状态跨 run 泄漏 | ✅ 已修 | `TradingStrategy.resetRuntimeState()` 默认方法；`Agent.resetRuntimeState()` 统一调用。`RiskControlWrapper` 清 fill/cooldown/lastSeenTick；`MarketMaker` 清 requote；`Grid` 清网格/pending；`Random` 重新播种 | `#riskCooldownDoesNotLeakAcrossRuns`：第二轮 trades=1、trackedFills 重置 |
| DEF-005 费用列 1 分对账差 | ✅ 已修 | `CsvSupport.fee` 以 6 位小数写全部费用列；聚合=逐边（原始精度） | `#csvFeeColumnsReconcileExactly`：6.006 = 3.003 + 3.003 |
| DEF-006 契约/版本漂移 | ✅ 已修 | `SCHEMA_VERSION=5`；`trades.csv` 19 列；README、`docs/csv-contract-v5.md`、4A/4B/4C 说明同步 | `CsvWriterTest` v5；`CsvPersistenceTest` 19 列/6 位 |
| DEF-007 appliedPercent 基准 | ✅ 已修 | `MatchingEngine.applyPriceShock` 改为 `(newPrice - preClose) / preClose` | `SimulationEnhancementTest`：lastPrice≠preClose 时 applied=+10/-10；`IterationChainAcceptanceTest` 精确 -10 |
| DEF-008 文档/测试基线 | ✅ 已修 | README 测试数 206、输出树、trades 19 列/v5、费用 6 位；新增 v5 契约文档 | 文档审查 |
| LLM 超时/重试 | ⏸ BLOCKED（按决策暂不处理） | 当前无 HTTP 客户端；保留现状 | N/A |
| Git 仓库核查 | ⏸ 忽略（按决策） | 当前无 `.git` | N/A |

---

## 3. 代码修改清单

### 主代码

| 文件 | 修改 |
| --- | --- |
| `engine/MatchingEngine.java` | 自成交前快照卖方平均成本；`appliedPercent` 改以 `preClose` 为基准 |
| `simulation/SimulationMarket.java` | 事件 listener 异常隔离；首错告警一次；tick 0 重置标记 |
| `strategy/TradingStrategy.java` | 新增 `resetRuntimeState()` 默认方法 |
| `simulation/Agent.java` | `resetRuntimeState()` 调用策略重置 |
| `strategy/RiskControlWrapper.java` | 重置 fillTicks/lastFillTick/lastSeenTick 并转发 delegate |
| `strategy/RandomStrategy.java` | 保存 seed，重置 RNG |
| `strategy/GridStrategy.java` | 清空 grids/pendingByOrderId |
| `strategy/MarketMakerStrategy.java` | 重置 lastRequoteTick |
| `ui/console/ConsoleApp.java` | 每次模拟创建独立 `run_N` 会话；手工/模拟 writer 分离；导出指向最近 run |
| `ui/console/ConsoleCsvSession.java` | **新增**：一次 run 的 writer 生命周期与 attach/detach |
| `io/CsvSupport.java` | 新增 `fee()`，6 位小数 |
| `io/CsvTradeRecorder.java` | 9 个费用列改用 6 位小数 |
| `io/CsvSchemas.java` | `SCHEMA_VERSION=5`，类注释更新 |

### 测试

| 文件 | 修改 |
| --- | --- |
| `CrossIterationProbeTest` | 5 个探针改为默认执行；DEF-002 改为真实 Console 双 run 回归 |
| `IterationChainAcceptanceTest` | 费用列改为 1e-6 对账；黑天鹅 applied 精确 -10 |
| `CsvPersistenceTest` | 费用列 6 位；19 列表头保持不变 |
| `CsvWriterTest` | v5 断言 |
| `SimulationEnhancementTest` | 增加 appliedPercent 以 preClose 为基准的断言 |

### 文档

- `README.md`：206 测试、v5、19 列、6 位费用、run_N 目录、输出树。
- `docs/csv-contract-v5.md`：**新增** v5 契约与迁移说明。
- `docs/iteration-4A/4B/4C`：加 v5 修订提示。
- `docs/regression-suite.md`：改为当前全绿基线。
- `docs/integration-test-report-iterations-1-4.md`：保留修复前审计快照，顶部标注修复结果。

---

## 4. 行为变化说明

1. **`trades.csv` 19 列、v5、费用 6 位小数**：前 14 列顺序不变；新实验使用新文件，旧 14 列文件不能原地 append（`CsvWriter` header 校验会拒绝）。
2. **每次模拟独立目录**：`data/run_<session>/run_1/`、`run_2/`；`equity_curve`/`market_snapshot`/`agent_errors` 不再跨 run 混写。
3. **事件 listener 异常不再中断 tick**：只告警一次，继续其他 listener。
4. **策略状态随 run 重置**：风控冷却、网格基准、做市 requote、随机种子均从新 run 起点开始。
5. **自成交平仓 PnL**：按成交前成本基准计算；胜率/排行榜/指标同步修正。
6. **`appliedPercent` 以 preClose 为基准**：跌停/涨停截断显示真实的 ±10%/±5%。

---

## 5. 未完成/不在本轮范围

- **LLM HTTP 超时、重试、降级**：当前只有 `toLlmSnapshot()` 快照，没有网络客户端；按 2026-12-02 决策暂不处理。
- **Git 仓库/PR 核查**：按决策忽略；当前目录无 `.git`。
- 未开始下一迭代（JavaFX、真实 LLM、WebSocket 等）。

---

## 6. 复验命令

```powershell
# 全量 + 缺陷门禁 + 打包 + CLI 冒烟
powershell -NoProfile -ExecutionPolicy Bypass -File tools\run-regression.ps1

# 仅缺陷门禁
powershell -NoProfile -ExecutionPolicy Bypass -File tools\run-regression.ps1 -DefectsOnly

# 仅全量 + 打包 + CLI
powershell -NoProfile -ExecutionPolicy Bypass -File tools\run-regression.ps1 -SkipDefects
```
