package com.trading.ui.console;

import com.trading.config.AppConfig;
import com.trading.engine.MatchingEngine;
import com.trading.engine.TradingException;
import com.trading.event.MarketEventListener;
import com.trading.io.CsvReportWriter;
import com.trading.model.Account;
import com.trading.model.DepthLevel;
import com.trading.model.MarketDepth;
import com.trading.model.Order;
import com.trading.model.PriceBand;
import com.trading.model.Rationale;
import com.trading.model.Side;
import com.trading.model.Trade;
import com.trading.simulation.Agent;
import com.trading.simulation.Decision;
import com.trading.simulation.DemoScenario;
import com.trading.simulation.Leaderboard;
import com.trading.simulation.LeaderboardRow;
import com.trading.simulation.SimulationMarket;
import com.trading.simulation.SimulationCallback;
import com.trading.simulation.SimulationReport;
import com.trading.simulation.SimulationRunner;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Interactive text interface.
 *
 * <p>The console owns the CSV session: every accepted order, cancellation and
 * execution is persisted while the session runs. It also exposes the guided
 * demo and the automatic simulation.</p>
 *
 * <p>The class only talks to {@link SimulationMarket} and
 * {@link MatchingEngine}; it never manipulates accounts or books directly, so a
 * JavaFX front end can later replace it without touching the business layer.</p>
 */
public final class ConsoleApp implements AutoCloseable {

    private static final int DEPTH_LEVELS = 10;
    private static final int RECENT_TRADE_LIMIT = 20;

    private final SimulationMarket market;
    private final MatchingEngine engine;
    private final AppConfig config;
    private final BufferedReader reader;
    private final PrintStream out;
    private final Path sessionDirectory;
    private final String sessionRunId;
    private final ConsoleCsvSession manualSession;
    private final MarketEventListener consoleEventPrinter;
    private final com.trading.llm.LlmTelemetry.Listener llmTelemetryPrinter;
    private Path lastRunDirectory;
    private int runCounter;

    public ConsoleApp(SimulationMarket market, InputStream in, PrintStream out) throws IOException {
        this.market = market;
        this.engine = market.getEngine();
        this.config = market.getConfig();
        this.reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        this.out = out;
        this.sessionDirectory = createSessionDirectory(config.getOutputDirectory());
        this.sessionRunId = sessionDirectory.getFileName().toString().replaceFirst("^run_", "");

        this.manualSession = ConsoleCsvSession.open(
                sessionDirectory, sessionRunId, engine, market, snapshotEnabled());
        this.manualSession.attach();

        this.consoleEventPrinter = event -> out.printf(Locale.US,
                "  [EVENT] tick %d %s %s requested %+.2f%% applied %+.2f%%%n",
                event.getTick(), event.getType(), event.getSymbol(),
                event.getRequestedPercent(), event.getAppliedPercent());
        market.addEventListener(consoleEventPrinter);

        com.trading.llm.LlmTelemetry telemetry = market.getLlmTelemetry();
        if (telemetry != null) {
            this.llmTelemetryPrinter = trace -> {
                String message = trace.getMessage();
                if (message.length() > 2_000) {
                    message = message.substring(0, 2_000) + "...";
                }
                out.printf(Locale.US, "  [LLM %s] tick %d %s: %s%n",
                        trace.getAgentId(), trace.getTick(), trace.getType(), message);
                out.flush();
            };
            telemetry.addListener(llmTelemetryPrinter);
        } else {
            this.llmTelemetryPrinter = null;
        }
    }

    private boolean snapshotEnabled() {
        return config.isMarketSnapshotEnabled() && config.getMarketSnapshotInterval() > 0;
    }

    // ------------------------------------------------------------------
    // Main loop
    // ------------------------------------------------------------------

    public void run() {
        printBanner();

        boolean running = true;
        while (running) {
            printMenu();
            String choice = readLine("Choose: ");
            if (choice == null) {
                out.println();
                break;
            }
            try {
                running = handle(choice.trim());
            } catch (RuntimeException ex) {
                out.println("Unexpected error: " + ex.getMessage());
            }
        }

        printLeaderboard();
    }

    private boolean handle(String choice) {
        switch (choice) {
            case "1" -> submitOrder();
            case "2" -> showOrderBook();
            case "3" -> showAccounts();
            case "4" -> showTrades();
            case "5" -> showPrices();
            case "6" -> {
                out.println();
                printLeaderboard();
            }
            case "7" -> DemoScenario.run(config, out);
            case "8" -> runSimulationMenu();
            case "9" -> cancelOrder();
            case "10" -> exportReport();
            case "11" -> triggerBlackSwanMenu();
            case "12" -> applyMacroShockMenu();
            case "0" -> {
                return false;
            }
            default -> out.println("Unknown choice: " + choice);
        }
        return true;
    }

    public void printBanner() {
        out.println();
        out.println("==================================================================");
        out.println("  MULTI-AGENT CONTINUOUS AUCTION STOCK TRADING SIMULATOR");
        out.println("==================================================================");
        out.println("  Config        : " + (config.getSourceFile() == null
                ? "bundled config.properties" : displayPath(config.getSourceFile())));
        out.println("  Symbols       : " + formatPrices(engine.getLastPrices()));
        out.println("  Agents        : " + formatAgents());
        out.println("  Day length    : " + config.getTicksPerDay() + " ticks per trading day");
        out.println("  CSV session   : " + displayPath(sessionDirectory));
        out.println("  Manual logs   : " + displayPath(manualSession.getDirectory()));
        out.println("  Event log     : " + displayPath(manualSession.getEventRecorder().getFile()));
        out.println("  Error log     : " + displayPath(manualSession.getAgentErrorRecorder().getFile()));
        out.println("  Equity curve  : " + displayPath(manualSession.getEquityCurveWriter().getFile()));
        if (manualSession.getMarketSnapshotWriter() != null) {
            out.println("  Snapshot log  : "
                    + displayPath(manualSession.getMarketSnapshotWriter().getFile())
                    + " (every " + config.getMarketSnapshotInterval() + " ticks)");
        } else {
            out.println("  Snapshot log  : disabled");
        }
        out.println("  Run logs      : each simulation writes its own " + displayPath(sessionDirectory)
                + "\\run_N\\ directory");
        out.println("  Tip           : enter 7 for a guided demo, 8 for a simulation.");
        out.println();
    }

    private void printMenu() {
        out.println();
        out.println("--- MENU -------------------------------------------");
        out.println(" 1) Submit a limit order");
        out.println(" 2) Show an order book");
        out.println(" 3) Show accounts and performance");
        out.println(" 4) Show trade history");
        out.println(" 5) Show market prices");
        out.println(" 6) Show leaderboard");
        out.println(" 7) Run the guided demo");
        out.println(" 8) Run an agent simulation");
        out.println(" 9) Cancel a resting order");
        out.println("10) Export the session report (CSV)");
        out.println("11) Trigger a black-swan event");
        out.println("12) Apply a macro / liquidity shock");
        out.println(" 0) Exit");
    }

    // ------------------------------------------------------------------
    // Commands
    // ------------------------------------------------------------------

    private void submitOrder() {
        out.println();
        out.println("-- Submit a limit order --");
        out.println("  agents: " + String.join(", ", market.getAgentIds()));

        String trader = readLine("  trader: ");
        if (trader == null) {
            return;
        }
        trader = trader.trim();
        if (engine.getAccount(trader) == null) {
            out.println("  ! unknown trader: " + trader);
            return;
        }

        String symbol = askSymbol();
        if (symbol == null) {
            return;
        }
        Side side = askSide();
        if (side == null) {
            return;
        }
        Double price = askDouble("  limit price: ");
        if (price == null) {
            return;
        }
        Integer quantity = askInt("  quantity (BUY: multiple of 100, SELL: odd lots allowed): ");
        if (quantity == null) {
            return;
        }

        try {
            Map<String, String> attributes = new LinkedHashMap<>();
            attributes.put("source", "console");
            attributes.put("trader", trader);
            attributes.put("symbol", symbol);
            attributes.put("side", side.name());
            attributes.put("price", String.format(Locale.US, "%.2f", price));
            attributes.put("quantity", String.valueOf(quantity));
            attributes.put("detail", "manual order from the console");

            Order order = engine.submitLimitOrder(trader, symbol, side, price, quantity,
                    Rationale.format(attributes));
            out.printf(Locale.US, "  accepted #%d %s %s %d @ %.2f%n",
                    order.getId(), order.getTraderId(), order.getSide(),
                    order.getQuantity(), order.getPrice());
            out.println("  status: " + order.getStatus()
                    + (order.getRemainingQuantity() > 0
                    ? ", resting quantity " + order.getRemainingQuantity() : ""));
        } catch (TradingException ex) {
            out.printf(Locale.US, "  rejected (%s): %s%n", ex.getReason(), ex.getMessage());
        }
    }

    private void showOrderBook() {
        out.println();
        String symbol = askSymbol();
        if (symbol == null) {
            return;
        }
        MarketDepth depth = engine.getMarketDepth(symbol, DEPTH_LEVELS);
        PriceBand band = engine.getPriceBand(symbol);

        out.printf(Locale.US, "%n%s order book, last price %s, preClose %s%n",
                symbol, money(depth.getLastPrice()), money(band.getPreClose()));
        out.printf(Locale.US, "  price band: %s - %s (%s, limit %.0f%%)%n",
                money(band.getLimitDown()), money(band.getLimitUp()),
                band.isSt() ? "ST" : "normal", band.getLimitPercent());

        List<DepthLevel> asks = depth.getAsks();
        if (asks.isEmpty()) {
            out.println("  ASKS  (empty)");
        } else {
            out.println("  ASKS  (best last)");
            for (int i = asks.size() - 1; i >= 0; i--) {
                printLevel("ask", asks.get(i));
            }
        }

        out.printf("  ------------------------- spread %s -------------------------%n",
                depth.hasBestBid() && depth.hasBestAsk() ? money(depth.getSpread()) : "n/a");

        List<DepthLevel> bids = depth.getBids();
        if (bids.isEmpty()) {
            out.println("  BIDS  (empty)");
        } else {
            out.println("  BIDS  (best first)");
            for (DepthLevel level : bids) {
                printLevel("bid", level);
            }
        }
    }

    private void printLevel(String label, DepthLevel level) {
        out.printf(Locale.US, "  %-3s %10s x %6d shares  (%d %s)%n",
                label, money(level.getPrice()), level.getQuantity(), level.getOrderCount(),
                level.getOrderCount() == 1 ? "order" : "orders");
    }

    private void showAccounts() {
        out.println();
        out.printf(Locale.US, "%-10s %-6s %-9s %14s %12s %14s %9s %6s%n",
                "AGENT", "TYPE", "STRATEGY", "CASH", "FROZEN", "EQUITY", "RETURN", "OPEN");
        Map<String, Double> prices = engine.getLastPrices();
        for (Account account : engine.getAccounts()) {
            String id = account.getTraderId();
            out.printf(Locale.US, "%-10s %-6s %-9s %14s %12s %14s %8.2f%% %6d%n",
                    id,
                    market.getAgentType(id),
                    market.getStrategy(id).getName(),
                    money(account.getAvailableCash()),
                    money(account.getFrozenCash()),
                    money(account.getEquity(prices)),
                    account.getReturnRate(prices),
                    engine.getActiveOrders(id).size());
            out.println("           holdings: " + formatHoldings(account));
        }
        out.println("  FROZEN is cash reserved by open buy orders;");
        out.println("  frozen shares appear as SYMBOL(frozen)=n;");
        out.println("  shares bought today appear as SYMBOL(T+1)=n and cannot be sold yet.");
    }

    private void showTrades() {
        out.println();
        List<Trade> trades = engine.getTrades();
        if (trades.isEmpty()) {
            out.println("No trades yet.");
            return;
        }
        int from = Math.max(0, trades.size() - RECENT_TRADE_LIMIT);
        out.printf(Locale.US, "Trade history (showing %d of %d):%n",
                trades.size() - from, trades.size());
        for (int i = from; i < trades.size(); i++) {
            out.println("  " + trades.get(i));
        }
    }

    private void showPrices() {
        out.println();
        out.printf(Locale.US, "%-6s %10s %10s %10s %10s %10s %10s %4s%n",
                "SYMBOL", "PRE-CLOSE", "LIMIT-DN", "LIMIT-UP", "LAST", "BEST BID", "BEST ASK", "ST");
        for (String symbol : market.getSymbols()) {
            MarketDepth depth = engine.getMarketDepth(symbol, 1);
            PriceBand band = engine.getPriceBand(symbol);
            out.printf(Locale.US, "%-6s %10s %10s %10s %10s %10s %10s %4s%n",
                    symbol,
                    money(band.getPreClose()),
                    money(band.getLimitDown()),
                    money(band.getLimitUp()),
                    money(depth.getLastPrice()),
                    depth.hasBestBid() ? money(depth.getBestBid()) : "-",
                    depth.hasBestAsk() ? money(depth.getBestAsk()) : "-",
                    band.isSt() ? "yes" : "no");
        }
    }

    private void printLeaderboard() {
        List<LeaderboardRow> rows = Leaderboard.rank(market);
        out.println();
        out.printf(Locale.US,
                "%-4s %-10s %-6s %-9s %13s %13s %8s %8s %8s %6s %7s %7s %7s %6s %9s %-6s%n",
                "RANK", "AGENT", "TYPE", "STRATEGY", "CASH", "EQUITY",
                "RETURN", "BENCH", "EXCESS", "FILLS", "MDD", "SHARPE", "TURN",
                "CLOSED", "ERR", "STATUS");
        for (LeaderboardRow row : rows) {
            String statusText = row.getAgentStatus() == Agent.Status.HALTED ? "HALTED"
                    : row.isTraded() ? "NORMAL" : "NO-FILL";
            out.printf(Locale.US,
                    "%-4d %-10s %-6s %-9s %13s %13s %7.2f%% %7.2f%% %7.2f%% %6d %6.2f%% "
                            + "%7.2f %6.2f%% %6d %4d/%-4d %-6s%n",
                    row.getRank(),
                    row.getAgentId(),
                    row.getAgentType(),
                    row.getStrategyName(),
                    money(row.getCash()),
                    money(row.getEquity()),
                    row.getReturnPercent(),
                    row.getBenchmarkReturnPercent(),
                    row.getExcessReturnPercent(),
                    row.getFillCount(),
                    row.getMaxDrawdown() * 100.0,
                    row.getSharpeRatio(),
                    row.getTurnoverRate(),
                    row.getClosedTradeCount(),
                    row.getTotalErrors(),
                    row.getConsecutiveErrors(),
                    statusText);
        }
    }

    private void cancelOrder() {
        out.println();
        out.println("-- Cancel a resting order --");
        String trader = readLine("  trader: ");
        if (trader == null) {
            return;
        }
        trader = trader.trim();

        List<Order> active = engine.getActiveOrders(trader);
        if (active.isEmpty()) {
            out.println("  no resting orders for " + trader);
            return;
        }
        out.println("  resting orders:");
        for (Order order : active) {
            out.printf(Locale.US, "    #%d %s %s %d remaining @ %.2f%n",
                    order.getId(), order.getSide(), order.getSymbol(),
                    order.getRemainingQuantity(), order.getPrice());
        }

        Long orderId = askLong("  order id to cancel: ");
        if (orderId == null) {
            return;
        }
        try {
            engine.cancelOrder(orderId, trader);
            out.println("  cancelled order #" + orderId);
        } catch (TradingException ex) {
            out.printf(Locale.US, "  cannot cancel (%s): %s%n", ex.getReason(), ex.getMessage());
        }
    }

    private void exportReport() {
        Path directory = lastRunDirectory != null ? lastRunDirectory : sessionDirectory;
        try {
            Path file = CsvReportWriter.writeLeaderboard(directory, Leaderboard.rank(market));
            out.println();
            out.println("  wrote " + displayPath(file));
            out.println("  trade log   " + displayPath(directory.resolve("trades.csv")));
            out.println("  order log   " + displayPath(directory.resolve("orders.csv")));
            out.println("  event log   " + displayPath(directory.resolve("events.csv")));
        } catch (IOException e) {
            out.println("  could not write the report: " + e.getMessage());
        }
    }

    private void triggerBlackSwanMenu() {
        out.println();
        out.println("-- Trigger a black-swan event --");
        out.println("  symbols: " + String.join(", ", market.getSymbols())
                + " (blank / ALL = every stock)");
        String raw = readLine("  symbol: ");
        if (raw == null) {
            return;
        }
        String symbol = raw.trim();
        if (symbol.isEmpty()
                || symbol.equalsIgnoreCase("ALL")
                || symbol.equals("*")) {
            symbol = null;
        } else {
            symbol = symbol.toUpperCase(Locale.ROOT);
            if (!engine.hasSymbol(symbol)) {
                out.println("  ! unknown symbol: " + symbol);
                return;
            }
        }

        Double change = askDouble("  price change percent (e.g. -8): ");
        if (change == null) {
            return;
        }
        try {
            market.triggerBlackSwan(symbol, change);
            out.println("  black-swan event broadcast.");
        } catch (TradingException ex) {
            out.printf(Locale.US, "  rejected (%s): %s%n", ex.getReason(), ex.getMessage());
        }
    }

    private void applyMacroShockMenu() {
        out.println();
        out.println("-- Apply a macro / liquidity shock to every stock --");
        Double change = askDouble("  price change percent (e.g. -3 or +2): ");
        if (change == null) {
            return;
        }
        try {
            market.applyMacroShock(change);
            out.println("  macro shock broadcast.");
        } catch (TradingException ex) {
            out.printf(Locale.US, "  rejected (%s): %s%n", ex.getReason(), ex.getMessage());
        }
    }

    // ------------------------------------------------------------------
    // Simulation
    // ------------------------------------------------------------------

    private void runSimulationMenu() {
        out.println();
        int steps = askIntOrDefault("  steps [" + config.getSimulationSteps() + "]: ",
                config.getSimulationSteps());
        long delay = askLongOrDefault("  delay ms [" + config.getTickDelayMillis() + "]: ",
                config.getTickDelayMillis());
        runSimulation(steps, delay);
    }

    /**
     * Runs {@code steps} simulation ticks and prints the progress and the
     * resulting ranking. Also used by the {@code --simulate} command line mode.
     */
    public void runSimulation(int steps, long delayMillis) {
        if (steps < 1) {
            out.println("  steps must be at least 1");
            return;
        }
        if (delayMillis < 0) {
            out.println("  delay must not be negative");
            return;
        }

        out.printf(Locale.US, "%nRunning %d ticks with %d agents (%s)...%n",
                steps, market.getAgentIds().size(),
                delayMillis > 0 ? delayMillis + " ms per tick" : "fast mode");

        // A simulation is an independent experiment: detach the manual session,
        // create a fresh run_N directory and fresh writers, then reattach the
        // manual session afterwards. No tick/trade row can leak across runs.
        manualSession.detach();
        ConsoleCsvSession runSession = null;
        try {
            runCounter++;
            Path runDirectory = sessionDirectory.resolve("run_" + runCounter);
            String runId = runDirectory.getFileName().toString();
            runSession = ConsoleCsvSession.open(
                    runDirectory, runId, engine, market, snapshotEnabled());
            runSession.attach();
            lastRunDirectory = runDirectory;
            out.println("  run logs      : " + displayPath(runDirectory));

            SimulationRunner runner = new SimulationRunner(
                    market,
                    runSession.getAgentErrorRecorder(),
                    runSession.getMarketSnapshotWriter(),
                    runSession.getEquityCurveWriter());
            try {
                SimulationReport report = runner.run(
                        steps, delayMillis, new PrintingCallback());
                printReport(report);
                out.println();
                printLeaderboard();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                out.println("Simulation interrupted.");
            }
        } catch (IOException e) {
            out.println("  could not create run CSV files: " + e.getMessage());
        } finally {
            if (runSession != null) {
                runSession.close();
            }
            manualSession.attach();
        }
    }

    private void printReport(SimulationReport report) {
        out.println();
        out.println("=== Simulation finished ===");
        out.printf(Locale.US, "  ticks      : %d/%d%n",
                report.getStepsCompleted(), report.getStepsRequested());
        out.printf(Locale.US, "  trades     : %d (%d shares)%n",
                report.getTradeCount(), report.getVolume());
        out.printf(Locale.US, "  fees paid  : %.2f%n", engine.getTotalFees());
        out.printf(Locale.US, "  day length : %d ticks%n", config.getTicksPerDay());
        out.printf(Locale.US, "  elapsed    : %.2f s%n", report.getElapsedMillis() / 1000.0);
        out.println("  final prices: " + formatPrices(report.getFinalPrices()));
    }

    /**
     * Prints one compact line per tick.
     */
    private final class PrintingCallback implements SimulationCallback {

        @Override
        public void onTick(int tick, int total, List<Decision> decisions, List<Trade> trades) {
            StringBuilder line = new StringBuilder();
            line.append(String.format(Locale.US, "[%3d/%3d] ", tick, total));

            for (Decision decision : decisions) {
                line.append(decision.getAgentId()).append(' ');
                if (decision.isSkipped()) {
                    line.append("IDLE  ");
                    continue;
                }
                if (decision.getIntent().isCancel()) {
                    line.append("CANCEL #").append(decision.getIntent().getOrderId());
                } else if (decision.getIntent().isOrder()) {
                    line.append(decision.getIntent().getAction()).append(' ')
                            .append(decision.getIntent().getSymbol()).append(' ')
                            .append(decision.getIntent().getQuantity()).append('@')
                            .append(String.format(Locale.US, "%.2f",
                                    decision.getIntent().getPrice()));
                } else {
                    line.append("HOLD");
                }
                if (!decision.isAccepted()) {
                    line.append("[REJECTED]");
                }
                line.append("  ");
            }

            if (!trades.isEmpty()) {
                line.append("trades=").append(trades.size());
            }
            out.println(line);

            // Risk rejections carry the rule and the numbers in the intent
            // rationale. Print them on their own compact line only when a rule
            // actually fired, so the normal ticker stays one line wide.
            for (Decision decision : decisions) {
                String rationale = decision.getIntent().getRationale();
                if (rationale.startsWith("risk:") || rationale.startsWith("stop-loss")) {
                    out.println("        " + decision.getAgentId() + ": " + rationale);
                }
            }
        }

        @Override
        public void onDayRollover(int tick, int day, int cancelledOrders) {
            out.printf(Locale.US,
                    "--- day %d closed at tick %d: %d resting order(s) cancelled, "
                            + "T+1 shares released ---%n",
                    day, tick, cancelledOrders);
        }
    }

    // ------------------------------------------------------------------
    // Input helpers
    // ------------------------------------------------------------------

    private String askSymbol() {
        out.println("  symbols: " + String.join(", ", market.getSymbols()));
        String symbol = readLine("  symbol: ");
        if (symbol == null) {
            return null;
        }
        symbol = symbol.trim().toUpperCase(Locale.ROOT);
        if (!engine.hasSymbol(symbol)) {
            out.println("  ! unknown symbol: " + symbol);
            return null;
        }
        return symbol;
    }

    private Side askSide() {
        String raw = readLine("  side BUY/SELL: ");
        if (raw == null) {
            return null;
        }
        try {
            return Side.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            out.println("  ! side must be BUY or SELL");
            return null;
        }
    }

    private String readLine(String prompt) {
        out.print(prompt);
        out.flush();
        try {
            return reader.readLine();
        } catch (IOException e) {
            return null;
        }
    }

    private Integer askInt(String prompt) {
        String raw = readLine(prompt);
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            out.println("  ! not a whole number: " + raw);
            return null;
        }
    }

    private Long askLong(String prompt) {
        String raw = readLine(prompt);
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException e) {
            out.println("  ! not a whole number: " + raw);
            return null;
        }
    }

    private Double askDouble(String prompt) {
        String raw = readLine(prompt);
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Double.parseDouble(raw.trim());
        } catch (NumberFormatException e) {
            out.println("  ! not a number: " + raw);
            return null;
        }
    }

    private int askIntOrDefault(String prompt, int fallback) {
        Integer value = askInt(prompt);
        return value == null ? fallback : value;
    }

    private long askLongOrDefault(String prompt, long fallback) {
        Long value = askLong(prompt);
        return value == null ? fallback : value;
    }

    // ------------------------------------------------------------------
    // Formatting
    // ------------------------------------------------------------------

    private String formatAgents() {
        StringBuilder builder = new StringBuilder();
        for (String agentId : market.getAgentIds()) {
            if (builder.length() > 0) {
                builder.append(", ");
            }
            builder.append(agentId)
                    .append('(').append(market.getAgentType(agentId)).append('/')
                    .append(market.getStrategy(agentId).getName()).append(')');
        }
        return builder.toString();
    }

    private static String formatPrices(Map<String, Double> prices) {
        StringBuilder builder = new StringBuilder();
        for (Map.Entry<String, Double> entry : prices.entrySet()) {
            if (builder.length() > 0) {
                builder.append("  ");
            }
            builder.append(entry.getKey()).append(' ').append(money(entry.getValue()));
        }
        return builder.toString();
    }

    private static String formatHoldings(Account account) {
        Map<String, Integer> available = new TreeMap<>(account.getAvailableHoldings());
        Map<String, Integer> frozen = new TreeMap<>(account.getFrozenHoldings());
        Map<String, Integer> todayBought = new TreeMap<>(account.getTodayBoughtHoldings());

        StringBuilder builder = new StringBuilder();
        for (Map.Entry<String, Integer> entry : available.entrySet()) {
            builder.append(entry.getKey()).append('=').append(entry.getValue()).append(' ');
        }
        for (Map.Entry<String, Integer> entry : frozen.entrySet()) {
            if (entry.getValue() > 0) {
                builder.append(entry.getKey()).append("(frozen)=")
                        .append(entry.getValue()).append(' ');
            }
        }
        for (Map.Entry<String, Integer> entry : todayBought.entrySet()) {
            if (entry.getValue() > 0) {
                builder.append(entry.getKey()).append("(T+1)=")
                        .append(entry.getValue()).append(' ');
            }
        }
        return builder.length() == 0 ? "(none)" : builder.toString().trim();
    }

    private static String money(double value) {
        return String.format(Locale.US, "%,.2f", value);
    }

    // ------------------------------------------------------------------
    // Session
    // ------------------------------------------------------------------

    private static Path createSessionDirectory(Path outputDirectory) throws IOException {
        String stamp = LocalDateTime.now()
                .format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));
        Path base = outputDirectory.toAbsolutePath().normalize();
        Path session = base.resolve("run_" + stamp);
        int suffix = 1;
        while (Files.exists(session)) {
            session = base.resolve("run_" + stamp + "_" + suffix++);
        }
        Files.createDirectories(session);
        return session;
    }

    @Override
    public void close() {
        market.removeEventListener(consoleEventPrinter);
        if (llmTelemetryPrinter != null && market.getLlmTelemetry() != null) {
            market.getLlmTelemetry().removeListener(llmTelemetryPrinter);
        }
        manualSession.close();
        out.println();
        out.println("Session data saved to " + displayPath(sessionDirectory));
    }

    /**
     * Prints paths relative to the working directory when possible. This keeps
     * the console readable and avoids encoding problems with non-ASCII parent
     * directories on Windows.
     */
    private static String displayPath(Path path) {
        Path workingDirectory = Path.of("").toAbsolutePath().normalize();
        Path absolute = path.toAbsolutePath().normalize();
        if (absolute.startsWith(workingDirectory)) {
            Path relative = workingDirectory.relativize(absolute);
            return relative.toString().isEmpty() ? "." : relative.toString();
        }
        return absolute.toString();
    }
}
