# 迭代 9：GUI 成交记录（成交流水）面板

> 本轮结果：**328 个测试全绿**（新增 2 个成交记录/CSV 用例）

## 1. 需求

1. 撮合成交后单独保存成交记录，不与普通运行日志混写。
2. GUI 面板与普通运行日志切换，**默认显示成交记录**；支持全部 / 股票 / Agent / 日期筛选。
3. 支持导出 CSV 成交流水。

## 2. 实现

### 2.1 数据采集

- `MarketDataCollector` 在 `onTick(tick, trades)` 中把每个 `Trade` 转成 `TradeRecord`，与图表数据使用同一个 tick 回调。
- `TradeRecord` 字段：`symbol`、`stockName`（热门股中文名；备用股回退为代码）、`tick`、`time`（模拟 ChartClock 日期时间）、`price`、`quantity`、`buyerId`、`sellerId`。
- 采集与普通 `UiLogService` 完全分离；成交不会出现在“运行日志”列表里。
- 内存上限 50,000 条，避免长时间运行无限增长；GUI 每 200ms 增量拉取，不重复复制整表。

### 2.2 GUI

`LogView.fxml` 改为 `TabPane`：

- **成交记录**（默认选中）：
  - 标的（代码 + 热门股名称）
  - Tick、成交时间、成交价、成交量、买方、卖方
  - 股票筛选：全部标的 / 单只股票
  - Agent 筛选：全部 Agent / 买方或卖方命中
  - 日期筛选：全部日期 / 具体日期
  - “导出 CSV”按钮，只导出当前筛选结果
- **运行日志**：保留原有级别、分类、关键词、日志导出。

### 2.3 CSV

`TradeRecordCsv` 输出 UTF-8：

```csv
symbol,stock_name,tick,time,price,quantity,buyer_agent,seller_agent
600410,华胜天成,1,2026-12-04 09:30:00,25.03,300,Random_1,Manual_1
```

这是用户导出的成交流水，**不改变**后端 `trades.csv` 的 19 列结构。

## 3. 修改文件

```
新增：
src/main/java/com/trading/ui/javafx/data/TradeRecord.java
src/main/java/com/trading/ui/javafx/data/TradeRecordCsv.java
src/test/java/com/trading/ui/javafx/data/TradeRecordCsvTest.java

修改：
src/main/java/com/trading/ui/javafx/data/MarketDataCollector.java
src/main/java/com/trading/ui/javafx/view/LogController.java
src/main/java/com/trading/ui/javafx/view/MainController.java
src/main/resources/fxml/LogView.fxml
src/main/java/com/trading/config/HotStockProvider.java  # nameOf()
```

## 4. 测试

- `TradeRecordCsvTest.rowFields`：字段、时间格式、买卖双方、Agent 命中。
- `TradeRecordCsvTest.exportsCsv`：CSV 表头/UTF-8/行内容。
- `TickCompleteHookTest` 增加 `MarketDataCollector` 采集一条成交的断言。

运行：

```powershell
mvn test
# Tests run: 328, Failures: 0, Errors: 0, Skipped: 0
```

## 5. 限制与可优化

1. 成交记录上限 50,000 条；超出后丢弃最旧记录，导出也只包含当前内存窗口。
2. 成交在 tick 回调后进入 GUI 缓冲，不是逐笔实时刷新；GUI 刷新周期 200ms。
3. 热门股中文名来自启动热门池缓存；备用池 AAPL/GOOGL/TSLA 没有中文名，显示代码。
4. 目前为 GUI 内存流水 + 手动导出；若需要自动落盘，可在 Run 启动时另开一个 GUI 流水 CSV writer（不改后端 `trades.csv`）。
5. 成交时间使用模拟 ChartClock，而不是真实墙钟；日期筛选也基于模拟日期。
