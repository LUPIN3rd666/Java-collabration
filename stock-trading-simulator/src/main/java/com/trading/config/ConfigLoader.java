package com.trading.config;

import com.trading.llm.LlmConfig;
import com.trading.model.AgentType;
import com.trading.model.TraderKind;
import com.trading.model.FeeSchedule;
import com.trading.model.Stock;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/**
 * Reads {@code config.properties} into an {@link AppConfig}.
 *
 * <p>Accepted keys (all optional except the stocks):</p>
 * <pre>
 * simulation.steps=100
 * simulation.delay.ms=250
 * simulation.speed=1.0
 * simulation.seed=42
 * simulation.price.bound.percent=2.0
 * simulation.ticks.per.day=20
 *
 * stocks=AAPL,GOOGL,TSLA
 * AAPL=175.50
 * GOOGL=141.80
 * TSLA=245.30
 * TSLA.st=true
 *
 * agent.human.count=2
 * agent.human.initial.balance=100000.00
 * agent.human.strategies=random,momentum
 * agent.human.decide.interval.ticks=1,2
 * agent.human.initial.shares=AAPL:100,GOOGL:50
 * agent.Human_1.cancelBeforeDecide=true
 *
 * agent.ai.count=3
 * agent.ai.initial.balance=50000.00
 * agent.ai.strategies=random,momentum,random
 * agent.ai.decide.interval.ticks=1,2,3
 *
 * agent.initial.shares=AAPL:100,GOOGL:50,TSLA:20
 *
 * strategy.cancel.before.decide=false
 *
 * blackswan.tick=0
 * blackswan.symbol=TSLA
 * blackswan.change.percent=-8.0
 * blackswan.events=5:TSLA:-8,12:ALL:-3.0
 *
 * llm.snapshot.compact=false
 * llm.snapshot.top.gainers=10
 *
 * fee.commission.rate=0.0003
 * fee.stamp.tax.rate=0.0005
 * fee.transfer.rate=0.00001
 *
 * risk.enabled=false
 * risk.max.total.position.percent=80
 * risk.max.symbol.position.percent=30
 * risk.stop.loss.percent=8
 * risk.cooldown.ticks=2
 * risk.max.fills.per.window=4
 * risk.fill.window.ticks=10
 *
 * strategy.mean.reversion.window=10
 * strategy.mean.reversion.threshold.percent=2.0
 * strategy.rsi.period=14
 * strategy.rsi.overbought=70
 * strategy.rsi.oversold=30
 * strategy.grid.step.percent=1.0
 * strategy.grid.quantity=100
 * strategy.grid.max.levels=5
 * strategy.grid.lower.percent=-5.0
 * strategy.grid.upper.percent=5.0
 * strategy.market.maker.spread.percent=0.4
 * strategy.market.maker.quantity=100
 * strategy.market.maker.requote.ticks=3
 * agent.AI_1.strategy.rsi.period=21
 *
 * agent.ai.strategies=risk(random),risk(momentum),random
 * agent.AI_1.risk.enabled=true
 * output.directory=data
 * </pre>
 */
public final class ConfigLoader {

    public static final String DEFAULT_RESOURCE = "/config.properties";

    private static final String KEY_STOCKS = "stocks";
    private static final String KEY_BACKUP_STOCKS = "stocks.backup";
    private static final String KEY_HOT_ENABLED = "stocks.hot.enabled";
    private static final String KEY_HOT_URL = "stocks.hot.url";
    private static final String KEY_HOT_LIMIT = "stocks.hot.limit";
    private static final String KEY_HOT_TIMEOUT = "stocks.hot.timeout.ms";
    private static final String DEFAULT_HOT_URL =
            "https://push2.eastmoney.com/api/qt/clist/get"
                    + "?pn=1&pz=10&po=1&np=1&fltt=2&invt=2&fid=f6"
                    + "&fs=m:0+t:6,m:0+t:80,m:1+t:2,m:1+t:23&fields=f12,f14,f2";
    private static final String KEY_SIM_STEPS = "simulation.steps";
    private static final String KEY_SIM_DELAY = "simulation.delay.ms";
    private static final String KEY_SIM_SPEED = "simulation.speed";
    private static final String KEY_SIM_SEED = "simulation.seed";
    private static final String KEY_PRICE_BOUND = "simulation.price.bound.percent";
    private static final String KEY_TICKS_PER_DAY = "simulation.ticks.per.day";
    private static final String KEY_OUTPUT_DIR = "output.directory";
    private static final String KEY_SHARED_SHARES = "agent.initial.shares";
    private static final String KEY_SHARED_HOT_AMOUNT = "agent.initial.shares.hot.amount";
    private static final String KEY_SHARED_HOT_BUDGET = "agent.initial.shares.hot.budget";
    private static final String KEY_DIVERSIFY = "agent.initial.shares.diversify";
    private static final String KEY_DIVERSIFY_FRACTION =
            "agent.initial.shares.diversify.fraction";
    private static final String KEY_COMMISSION_RATE = "fee.commission.rate";
    private static final String KEY_STAMP_TAX_RATE = "fee.stamp.tax.rate";
    private static final String KEY_TRANSFER_FEE_RATE = "fee.transfer.rate";
    private static final String KEY_CANCEL_BEFORE_DECIDE = "strategy.cancel.before.decide";
    private static final String KEY_MAX_CONSECUTIVE_ERRORS = "agent.maxConsecutiveErrors";
    private static final String KEY_BLACK_SWAN_TICK = "blackswan.tick";
    private static final String KEY_BLACK_SWAN_SYMBOL = "blackswan.symbol";
    private static final String KEY_BLACK_SWAN_CHANGE = "blackswan.change.percent";
    private static final String KEY_BLACK_SWAN_EVENTS = "blackswan.events";
    private static final String KEY_LLM_COMPACT = "llm.snapshot.compact";
    private static final String KEY_LLM_TOP_GAINERS = "llm.snapshot.top.gainers";
    private static final String KEY_MARKET_SNAPSHOT_ENABLED = "market.snapshot.enabled";
    private static final String KEY_MARKET_SNAPSHOT_INTERVAL = "market.snapshot.interval";
    private static final String KEY_METRICS_ANNUALIZATION = "metrics.annualizationFactor";
    private static final String DECIDE_INTERVAL_SUFFIX = ".decide.interval.ticks";
    private static final String ST_KEY_SUFFIX = ".st";
    private static final String RISK_KEY_PREFIX = "risk.";
    private static final String RISK_ENABLED = "enabled";
    private static final String RISK_MAX_TOTAL = "max.total.position.percent";
    private static final String RISK_MAX_SYMBOL = "max.symbol.position.percent";
    private static final String RISK_STOP_LOSS = "stop.loss.percent";
    private static final String RISK_COOLDOWN = "cooldown.ticks";
    private static final String RISK_MAX_FILLS = "max.fills.per.window";
    private static final String RISK_FILL_WINDOW = "fill.window.ticks";
    private static final String STRATEGY_KEY_PREFIX = "strategy.";
    private static final String AGENT_KEY_PREFIX = "agent.";
    private static final String AGENT_STRATEGY_INFIX = ".strategy.";
    private static final String AGENT_IDS_SUFFIX = ".ids";
    private static final String MEAN_WINDOW = "mean.reversion.window";
    private static final String MEAN_THRESHOLD = "mean.reversion.threshold.percent";
    private static final String RSI_PERIOD = "rsi.period";
    private static final String RSI_OVERBOUGHT = "rsi.overbought";
    private static final String RSI_OVERSOLD = "rsi.oversold";
    private static final String GRID_STEP = "grid.step.percent";
    private static final String GRID_QUANTITY = "grid.quantity";
    private static final String GRID_MAX_LEVELS = "grid.max.levels";
    private static final String GRID_LOWER_PERCENT = "grid.lower.percent";
    private static final String GRID_UPPER_PERCENT = "grid.upper.percent";
    private static final String MARKET_MAKER_SPREAD = "market.maker.spread.percent";
    private static final String MARKET_MAKER_QUANTITY = "market.maker.quantity";
    private static final String MARKET_MAKER_REQUOTE = "market.maker.requote.ticks";

    private ConfigLoader() {
    }

    /**
     * Loads the bundled {@code config.properties}, then overlays an optional
     * local {@code config.properties} in the working directory.
     *
     * <p>The local file is the gitignored place for secrets such as
     * {@code llm.api.key}; it may contain only the keys that differ from the
     * template. The overlay is read once at start-up.</p>
     */
    public static AppConfig loadDefault() {
        Properties properties = new Properties();
        try (InputStream input = ConfigLoader.class.getResourceAsStream(DEFAULT_RESOURCE)) {
            if (input == null) {
                throw new ConfigException("Bundled configuration not found on the classpath: "
                        + DEFAULT_RESOURCE);
            }
            try (Reader reader = new InputStreamReader(input, StandardCharsets.UTF_8)) {
                properties.putAll(readProperties(reader));
            }
        } catch (IOException e) {
            throw new ConfigException("Cannot read the bundled configuration", e);
        }

        Path local = Path.of("config.properties");
        Path source = null;
        if (!"false".equalsIgnoreCase(System.getProperty("config.local"))
                && Files.isRegularFile(local)) {
            try (Reader reader = Files.newBufferedReader(local, StandardCharsets.UTF_8)) {
                properties.putAll(readProperties(reader));
                source = local.toAbsolutePath().normalize();
            } catch (IOException e) {
                throw new ConfigException("Cannot read local configuration: " + local, e);
            }
        }
        return fromProperties(properties, source);
    }

    /**
     * Loads an external configuration file.
     */
    public static AppConfig load(Path file) {
        if (file == null || !Files.isRegularFile(file)) {
            throw new ConfigException("Configuration file not found: " + file);
        }
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            return fromProperties(readProperties(reader), file.toAbsolutePath().normalize());
        } catch (IOException e) {
            throw new ConfigException("Cannot read configuration file: " + file, e);
        }
    }

    /**
     * Reads a properties file, tolerating a UTF-8 byte order mark. Editors on
     * Windows (Notepad, Windows PowerShell 5) often add a BOM; without this
     * step the first key would silently become {@code \uFEFFstocks}.
     */
    private static Properties readProperties(Reader reader) throws IOException {
        StringBuilder text = new StringBuilder();
        char[] buffer = new char[4096];
        int read;
        while ((read = reader.read(buffer)) != -1) {
            text.append(buffer, 0, read);
        }
        String content = text.toString();
        if (!content.isEmpty() && content.charAt(0) == '\uFEFF') {
            content = content.substring(1);
        }
        Properties properties = new Properties();
        properties.load(new StringReader(content));
        return properties;
    }

    public static AppConfig fromProperties(Properties properties, Path source) {
        Map<String, Double> stocks = parseStocks(properties);
        Map<String, Integer> sharedShares = parseShares(
                properties.getProperty(KEY_SHARED_SHARES, ""));
        // Must run before stock details, black-swan plans and agent configs:
        // symbols that cannot be endowed are removed from the universe.
        addHotShares(properties, sharedShares, stocks);

        int steps = (int) parseLong(properties, KEY_SIM_STEPS, 100, 1, 1_000_000);
        long delay = parseLong(properties, KEY_SIM_DELAY, 0, 0, 3_600_000);
        double speed = parseDouble(properties, KEY_SIM_SPEED, 1.0);
        long seed = parseLong(properties, KEY_SIM_SEED, 42, Long.MIN_VALUE, Long.MAX_VALUE);
        double priceBound = parseDouble(properties, KEY_PRICE_BOUND, 2.0);
        int ticksPerDay = (int) parseLong(properties, KEY_TICKS_PER_DAY, 20, 1, 100_000);

        if (!(speed > 0) || !Double.isFinite(speed)) {
            throw new ConfigException(KEY_SIM_SPEED + " must be positive: " + speed);
        }
        if (!(priceBound > 0) || priceBound > 100) {
            throw new ConfigException(KEY_PRICE_BOUND + " must be in (0, 100]: " + priceBound);
        }

        Set<String> stStocks = new LinkedHashSet<>();
        Map<String, Stock> stockDetails = parseStockDetails(properties, stocks);
        for (Stock stock : stockDetails.values()) {
            if (stock.isST()) {
                stStocks.add(stock.getSymbol());
            }
        }
        FeeSchedule feeSchedule = parseFeeSchedule(properties);
        boolean cancelBeforeDecide = parseBoolean(
                properties.getProperty(KEY_CANCEL_BEFORE_DECIDE, "false"),
                KEY_CANCEL_BEFORE_DECIDE);
        int maxConsecutiveErrors = (int) parseLong(
                properties, KEY_MAX_CONSECUTIVE_ERRORS,
                AgentConfig.DEFAULT_MAX_CONSECUTIVE_ERRORS, 1, 1000);
        List<BlackSwanPlan> blackSwanPlans = parseBlackSwanPlans(properties, stocks);
        boolean compactLlmSnapshot = parseBoolean(
                properties.getProperty(KEY_LLM_COMPACT, "false"), KEY_LLM_COMPACT);
        int llmTopGainers = (int) parseLong(
                properties, KEY_LLM_TOP_GAINERS, 10, 1, 1_000);
        boolean marketSnapshotEnabled = parseBoolean(
                properties.getProperty(KEY_MARKET_SNAPSHOT_ENABLED, "true"),
                KEY_MARKET_SNAPSHOT_ENABLED);
        int marketSnapshotInterval = (int) parseLong(
                properties, KEY_MARKET_SNAPSHOT_INTERVAL, 10, 0, 1_000_000);
        int metricsAnnualizationFactor = (int) parseLong(
                properties, KEY_METRICS_ANNUALIZATION, 252, 1, 10_000);
        LlmConfig llmConfig = parseLlmConfig(properties);
        Path output = Path.of(properties.getProperty(KEY_OUTPUT_DIR, "data").trim());

        RiskControlConfig globalRisk = parseRiskConfig(
                properties, "", RiskControlConfig.disabled());
        StrategyParameters globalStrategyParameters = parseStrategyParameters(
                properties, "", StrategyParameters.defaults());

        // Generic parameter layer, collected in one pass over the property names:
        // strategy.* are global defaults, agent.<id>.strategy.* are overrides.
        Map<String, String> globalStrategyParams = collectGlobalStrategyParams(properties);
        Map<String, Map<String, String>> agentStrategyParams =
                collectAgentStrategyParams(properties);

        List<AgentConfig> agents = new ArrayList<>();
        if (usesTraderPool(properties)) {
            agents.addAll(parseTraderPool(properties, sharedShares, stocks,
                    cancelBeforeDecide, globalRisk, globalStrategyParameters,
                    globalStrategyParams, agentStrategyParams, maxConsecutiveErrors));
        } else {
            agents.addAll(parseAgents(properties, "agent.human", AgentType.HUMAN,
                    "Human", sharedShares, stocks, cancelBeforeDecide, globalRisk,
                    globalStrategyParameters, globalStrategyParams, agentStrategyParams,
                    maxConsecutiveErrors));
            agents.addAll(parseAgents(properties, "agent.ai", AgentType.AI,
                    "AI", sharedShares, stocks, cancelBeforeDecide, globalRisk,
                    globalStrategyParameters, globalStrategyParams, agentStrategyParams,
                    maxConsecutiveErrors));
        }

        if (agents.isEmpty()) {
            throw new ConfigException("At least one agent must be configured "
                    + "(agent.human.count / agent.ai.count, agent.*.ids "
                    + "or trader.<type>.count).");
        }

        validateUniqueAgentIds(agents);
        validateAgentStrategyParamOwners(agents, agentStrategyParams);

        return new AppConfig(stocks, stStocks, agents, steps, ticksPerDay, delay,
                speed, priceBound, feeSchedule, cancelBeforeDecide, blackSwanPlans,
                compactLlmSnapshot, llmTopGainers, seed, output, source,
                marketSnapshotEnabled, marketSnapshotInterval, metricsAnnualizationFactor,
                llmConfig);
    }

    /**
     * @return whether any {@code trader.<type>.count} key is present
     */
    private static boolean usesTraderPool(Properties properties) {
        for (String name : properties.stringPropertyNames()) {
            if (name.startsWith("trader.") && name.endsWith(".count")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Parses the iteration-7 trader pool.
     *
     * <p>Each family has its own count, balance and decision interval. Families
     * not mentioned get count 0, so a partial configuration never spawns
     * surprise agents. Agent ids are {@code Manual_1..}, {@code Random_1..},
     * {@code Momentum_1..}, {@code MeanRev_1..}, {@code Grid_1..},
     * {@code Rsi_1..} and {@code LLM_1..}; per-agent overrides keep using
     * {@code agent.<id>.*}.</p>
     */
    private static List<AgentConfig> parseTraderPool(Properties properties,
                                                     Map<String, Integer> sharedShares,
                                                     Map<String, Double> stocks,
                                                     boolean cancelBeforeDecide,
                                                     RiskControlConfig globalRisk,
                                                     StrategyParameters globalStrategyParameters,
                                                     Map<String, String> globalStrategyParams,
                                                     Map<String, Map<String, String>> agentParams,
                                                     int globalMaxConsecutiveErrors) {
        List<AgentConfig> agents = new ArrayList<>();
        agents.addAll(parsePoolGroup(properties, "manual", "Manual", AgentType.HUMAN,
                TraderKind.MANUAL, "hold", 100_000.00, sharedShares, stocks,
                cancelBeforeDecide, globalRisk, globalStrategyParameters,
                globalStrategyParams, agentParams, globalMaxConsecutiveErrors));
        agents.addAll(parsePoolGroup(properties, "random", "Random", AgentType.AI,
                TraderKind.STRATEGY, "random", 50_000.00, sharedShares, stocks,
                cancelBeforeDecide, globalRisk, globalStrategyParameters,
                globalStrategyParams, agentParams, globalMaxConsecutiveErrors));
        agents.addAll(parsePoolGroup(properties, "momentum", "Momentum", AgentType.AI,
                TraderKind.STRATEGY, "momentum", 50_000.00, sharedShares, stocks,
                cancelBeforeDecide, globalRisk, globalStrategyParameters,
                globalStrategyParams, agentParams, globalMaxConsecutiveErrors));
        agents.addAll(parsePoolGroup(properties, "mean.reversion", "MeanRev", AgentType.AI,
                TraderKind.STRATEGY, "mean-reversion", 50_000.00, sharedShares, stocks,
                cancelBeforeDecide, globalRisk, globalStrategyParameters,
                globalStrategyParams, agentParams, globalMaxConsecutiveErrors));
        agents.addAll(parsePoolGroup(properties, "grid", "Grid", AgentType.AI,
                TraderKind.STRATEGY, "grid", 50_000.00, sharedShares, stocks,
                cancelBeforeDecide, globalRisk, globalStrategyParameters,
                globalStrategyParams, agentParams, globalMaxConsecutiveErrors));
        agents.addAll(parsePoolGroup(properties, "rsi", "Rsi", AgentType.AI,
                TraderKind.STRATEGY, "rsi", 50_000.00, sharedShares, stocks,
                cancelBeforeDecide, globalRisk, globalStrategyParameters,
                globalStrategyParams, agentParams, globalMaxConsecutiveErrors));
        agents.addAll(parsePoolGroup(properties, "llm", "LLM", AgentType.AI,
                TraderKind.LLM, "llm", 50_000.00, sharedShares, stocks,
                cancelBeforeDecide, globalRisk, globalStrategyParameters,
                globalStrategyParams, agentParams, globalMaxConsecutiveErrors));
        return agents;
    }

    private static List<AgentConfig> parsePoolGroup(Properties properties, String poolKey,
                                                    String idPrefix, AgentType type,
                                                    TraderKind kind, String strategy,
                                                    double defaultBalance,
                                                    Map<String, Integer> sharedShares,
                                                    Map<String, Double> stocks,
                                                    boolean defaultCancelBeforeDecide,
                                                    RiskControlConfig globalRisk,
                                                    StrategyParameters globalStrategyParameters,
                                                    Map<String, String> globalStrategyParams,
                                                    Map<String, Map<String, String>> agentParams,
                                                    int globalMaxConsecutiveErrors) {
        String prefix = "trader." + poolKey;
        int count = (int) parseLong(properties, prefix + ".count", 0, 0, 1000);
        if (count == 0) {
            return List.of();
        }

        double balance = parseDouble(properties, prefix + ".initial.balance", defaultBalance);
        if (!(balance > 0)) {
            throw new ConfigException(prefix + ".initial.balance must be positive: " + balance);
        }

        List<Integer> intervals = parseIntList(
                properties.getProperty(prefix + DECIDE_INTERVAL_SUFFIX, "1"),
                prefix + DECIDE_INTERVAL_SUFFIX);

        String sharesKey = prefix + ".initial.shares";
        Map<String, Integer> shares = properties.containsKey(sharesKey)
                ? parseShares(properties.getProperty(sharesKey))
                : sharedShares;

        for (String symbol : shares.keySet()) {
            if (!stocks.containsKey(symbol)) {
                throw new ConfigException("Initial holding references unknown stock: " + symbol);
            }
        }
        double holdingsCost = 0.0;
        for (Map.Entry<String, Integer> entry : shares.entrySet()) {
            holdingsCost += stocks.get(entry.getKey()) * entry.getValue();
        }
        if (holdingsCost > balance) {
            throw new ConfigException(prefix + ".initial.shares costs " + holdingsCost
                    + " but the initial balance is only " + balance);
        }

        List<AgentConfig> agents = new ArrayList<>(count);
        for (int i = 1; i <= count; i++) {
            String id = idPrefix + '_' + i;
            int interval = intervals.get((i - 1) % intervals.size());

            String intervalKey = "agent." + id + DECIDE_INTERVAL_SUFFIX;
            if (properties.containsKey(intervalKey)) {
                interval = parseIntList(properties.getProperty(intervalKey), intervalKey).get(0);
            }

            boolean cancelBeforeDecide = defaultCancelBeforeDecide;
            String cancelKey = "agent." + id + ".cancelBeforeDecide";
            if (!properties.containsKey(cancelKey)) {
                cancelKey = "agent." + id + ".cancel.before.decide";
            }
            if (properties.containsKey(cancelKey)) {
                cancelBeforeDecide = parseBoolean(properties.getProperty(cancelKey), cancelKey);
            }

            RiskControlConfig risk = parseRiskConfig(properties, "agent." + id + ".", globalRisk);
            StrategyParameters strategyParameters = parseStrategyParameters(
                    properties, "agent." + id + ".", globalStrategyParameters);

            int maxConsecutiveErrors = globalMaxConsecutiveErrors;
            String maxErrorsKey = "agent." + id + ".maxConsecutiveErrors";
            if (properties.containsKey(maxErrorsKey)) {
                maxConsecutiveErrors = (int) parseLong(
                        properties, maxErrorsKey, globalMaxConsecutiveErrors, 1, 1000);
            }

            agents.add(new AgentConfig(id, type, balance,
                    diversifiedShares(properties, shares, i - 1, count, kind),
                    strategy, interval,
                    cancelBeforeDecide, risk, strategyParameters, globalStrategyParams,
                    agentParams.getOrDefault(id, Map.of()), maxConsecutiveErrors, kind));
        }
        return agents;
    }

    /**
     * Parses the global LLM settings. The API key may come from
     * {@code llm.api.key} (local gitignored override) or, when blank, from the
     * {@code DEEPSEEK_API_KEY} / {@code LLM_API_KEY} environment variables.
     */
    private static LlmConfig parseLlmConfig(Properties properties) {
        String provider = properties.getProperty("llm.provider", "custom").trim()
                .toLowerCase(Locale.ROOT);
        String endpoint;
        String model;
        switch (provider) {
            case "siliconflow" -> {
                endpoint = LlmConfig.SILICONFLOW_ENDPOINT;
                model = LlmConfig.SILICONFLOW_MODEL;
            }
            case "openrouter" -> {
                endpoint = LlmConfig.OPENROUTER_ENDPOINT;
                model = LlmConfig.OPENROUTER_MODEL;
            }
            case "ollama" -> {
                endpoint = LlmConfig.OLLAMA_ENDPOINT;
                model = LlmConfig.OLLAMA_MODEL;
            }
            case "deepseek" -> {
                endpoint = LlmConfig.DEFAULT_ENDPOINT;
                model = LlmConfig.DEFAULT_MODEL;
            }
            case "custom" -> {
                endpoint = properties.getProperty("llm.endpoint",
                        LlmConfig.DEFAULT_ENDPOINT).trim();
                model = properties.getProperty("llm.model", LlmConfig.DEFAULT_MODEL).trim();
            }
            default -> throw new ConfigException("llm.provider must be "
                    + "custom/deepseek/siliconflow/openrouter/ollama: " + provider);
        }

        String apiKey = properties.getProperty("llm.api.key", "").trim();
        if (apiKey.isEmpty()) {
            apiKey = firstNonBlank(providerEnvKey(provider),
                    System.getenv("LLM_API_KEY"),
                    System.getenv("DEEPSEEK_API_KEY"), "");
        }
        String prompt = properties.getProperty("llm.system.prompt",
                LlmConfig.DEFAULT_SYSTEM_PROMPT);
        double temperature = parseDouble(properties, "llm.temperature", 0.2);
        int maxTokens = (int) parseLong(properties, "llm.max.tokens", 120, 32, 8192);
        long timeout = parseLong(properties, "llm.timeout.ms", 8000, 500, 120_000);
        String triggerName = properties.getProperty("llm.trigger", "EVENT").trim();
        LlmConfig.Trigger trigger;
        try {
            trigger = LlmConfig.Trigger.valueOf(triggerName.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new ConfigException(
                    "llm.trigger must be EVENT, TICK or KLINE: " + triggerName);
        }
        int klineMinutes = (int) parseLong(properties, "llm.kline.minutes", 5, 5, 15);
        int minInterval = (int) parseLong(properties, "llm.min.interval.ticks", 1, 1, 1000);
        int maxFailures = (int) parseLong(
                properties, "llm.max.consecutive.failures", 3, 1, 100);
        boolean logPayload = parseBoolean(
                properties.getProperty("llm.log.payload", "false"), "llm.log.payload");
        int maxBars = (int) parseLong(properties, "llm.max.bars", 3, 1, 60);
        // Cost guard: production runs never ask an agent more than once a
        // minute, even if the tick loop itself is much faster.
        int minIntervalSeconds = (int) parseLong(
                properties, "llm.min.interval.seconds", 60, 60, 3_600);
        double eventChangePercent = parseDouble(
                properties, "llm.event.price.change.percent", 0.6);
        double eventImbalanceRatio = parseDouble(
                properties, "llm.event.book.imbalance.ratio", 5.0);
        int eventMinDepth = (int) parseLong(
                properties, "llm.event.book.min.depth", 200, 0, 1_000_000);
        int maxSymbols = (int) parseLong(
                properties, "llm.prompt.max.symbols", 6, 1, 50);
        int eventHeartbeat = (int) parseLong(
                properties, "llm.event.heartbeat.seconds", 60, 0, 86_400);
        double eventSpread = parseDouble(
                properties, "llm.event.spread.percent", 1.5);
        return new LlmConfig(endpoint, apiKey, model, prompt, temperature, maxTokens,
                timeout, trigger, klineMinutes, minInterval, maxFailures, logPayload, maxBars,
                minIntervalSeconds, eventChangePercent, eventImbalanceRatio,
                eventMinDepth, maxSymbols, eventHeartbeat, eventSpread);
    }

    private static String providerEnvKey(String provider) {
        return switch (provider) {
            case "siliconflow" -> System.getenv("SILICONFLOW_API_KEY");
            case "openrouter" -> System.getenv("OPENROUTER_API_KEY");
            case "ollama" -> "";
            default -> System.getenv("DEEPSEEK_API_KEY");
        };
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return "";
    }

    /**
     * Builds the start-up stock universe and applies the optional
     * {@code SYMBOL.st=true} flags to the corresponding {@link Stock} instances.
     *
     * <p>This is the only place that reads the ST flags. The engine later
     * receives an immutable set of ST symbols derived from these objects, so
     * order validation never reads {@code config.properties} again. A flag on an
     * unknown symbol is rejected so that a typo cannot silently disable the 5%
     * band.</p>
     */
    private static Map<String, Stock> parseStockDetails(Properties properties,
                                                        Map<String, Double> prices) {
        Map<String, Stock> details = new LinkedHashMap<>();
        for (Map.Entry<String, Double> entry : prices.entrySet()) {
            details.put(entry.getKey(), new Stock(entry.getKey(), entry.getValue()));
        }
        for (String name : properties.stringPropertyNames()) {
            if (!name.endsWith(ST_KEY_SUFFIX)) {
                continue;
            }
            String symbol = name.substring(0, name.length() - ST_KEY_SUFFIX.length())
                    .trim().toUpperCase(Locale.ROOT);
            Stock stock = details.get(symbol);
            if (stock == null) {
                throw new ConfigException("Property '" + name
                        + "' refers to an unknown stock: " + symbol);
            }
            stock.setST(parseBoolean(properties.getProperty(name), name));
        }
        return details;
    }

    private static FeeSchedule parseFeeSchedule(Properties properties) {
        double commission = parseDouble(properties, KEY_COMMISSION_RATE, 0.0003);
        double stampTax = parseDouble(properties, KEY_STAMP_TAX_RATE, 0.0005);
        double transfer = parseDouble(properties, KEY_TRANSFER_FEE_RATE, 0.00001);
        try {
            return new FeeSchedule(commission, stampTax, transfer);
        } catch (IllegalArgumentException e) {
            throw new ConfigException("Invalid fee configuration: " + e.getMessage(), e);
        }
    }

    /**
     * Reads all automatic black-swan events once at start-up.
     *
     * <p>Two syntaxes are supported and may be combined:</p>
     * <ul>
     *   <li>legacy: {@code blackswan.tick / symbol / change.percent};</li>
     *   <li>list: {@code blackswan.events=5:TSLA:-8,12:ALL:-3}.</li>
     * </ul>
     * A tick of 0 disables the legacy single event; an empty, {@code ALL} or
     * {@code *} symbol means the whole market.
     */
    private static List<BlackSwanPlan> parseBlackSwanPlans(Properties properties,
                                                           Map<String, Double> stocks) {
        List<BlackSwanPlan> plans = new ArrayList<>();

        int tick = (int) parseLong(properties, KEY_BLACK_SWAN_TICK, 0, 0, 1_000_000);
        if (tick > 0) {
            String symbol = parseBlackSwanSymbol(
                    properties.getProperty(KEY_BLACK_SWAN_SYMBOL, ""), stocks,
                    KEY_BLACK_SWAN_SYMBOL);
            double changePercent = parseDouble(properties, KEY_BLACK_SWAN_CHANGE, 0.0);
            plans.add(buildBlackSwanPlan(tick, symbol, changePercent, KEY_BLACK_SWAN_CHANGE));
        }

        String rawEvents = properties.getProperty(KEY_BLACK_SWAN_EVENTS, "").trim();
        if (!rawEvents.isEmpty()) {
            for (String rawToken : rawEvents.split(",")) {
                String token = rawToken.trim();
                if (token.isEmpty()) {
                    continue;
                }
                String[] parts = token.split(":", -1);
                if (parts.length != 3) {
                    throw new ConfigException("Property '" + KEY_BLACK_SWAN_EVENTS
                            + "' expects tick:symbol:percent entries, got: " + token);
                }
                int eventTick = parsePositiveInt(parts[0].trim(), KEY_BLACK_SWAN_EVENTS);
                String symbol = parseBlackSwanSymbol(parts[1], stocks, KEY_BLACK_SWAN_EVENTS);
                double changePercent = parseDoubleValue(parts[2].trim(), KEY_BLACK_SWAN_EVENTS);
                plans.add(buildBlackSwanPlan(eventTick, symbol, changePercent,
                        KEY_BLACK_SWAN_EVENTS));
            }
        }

        return List.copyOf(plans);
    }

    private static String parseBlackSwanSymbol(String raw, Map<String, Double> stocks,
                                               String key) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty() || value.equals("*")) {
            return null;
        }
        String normalized = value.toUpperCase(Locale.ROOT);
        if (normalized.equals("ALL")) {
            return null;
        }
        if (!stocks.containsKey(normalized)) {
            throw new ConfigException(key + " refers to an unknown stock: " + normalized);
        }
        return normalized;
    }

    private static BlackSwanPlan buildBlackSwanPlan(int tick, String symbol,
                                                    double changePercent, String key) {
        try {
            return new BlackSwanPlan(tick, symbol, changePercent);
        } catch (IllegalArgumentException e) {
            throw new ConfigException("Invalid black-swan configuration (" + key + "): "
                    + e.getMessage(), e);
        }
    }

    private static int parsePositiveInt(String raw, String key) {
        try {
            int value = Integer.parseInt(raw);
            if (value < 1) {
                throw new NumberFormatException();
            }
            return value;
        } catch (NumberFormatException e) {
            throw new ConfigException("Property '" + key
                    + "' expects a positive integer, got: " + raw);
        }
    }

    private static double parseDoubleValue(String raw, String key) {
        try {
            return Double.parseDouble(raw);
        } catch (NumberFormatException e) {
            throw new ConfigException("Property '" + key
                    + "' expects a number, got: " + raw);
        }
    }

    private static boolean parseBoolean(String raw, String key) {
        String value = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        return switch (value) {
            case "true", "1", "yes", "y", "on" -> true;
            case "false", "0", "no", "n", "off" -> false;
            default -> throw new ConfigException(
                    "Property '" + key + "' is not a boolean: " + raw);
        };
    }

    /**
     * Parses a trading-desk role. Missing or blank keys keep the fallback.
     *
     * @param key {@code agent.human.trader.kind} or {@code agent.<id>.trader.kind}
     */
    private static TraderKind parseTraderKind(Properties properties, String key,
                                              TraderKind fallback) {
        String raw = properties.getProperty(key);
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            return TraderKind.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new ConfigException("Property '" + key
                    + "' must be one of MANUAL, STRATEGY, LLM: " + raw);
        }
    }

    private static Map<String, Double> parseStocks(Properties properties) {
        String list = properties.getProperty(KEY_BACKUP_STOCKS,
                properties.getProperty(KEY_STOCKS, "")).trim();
        if (list.isEmpty()) {
            throw new ConfigException("Missing property '" + KEY_BACKUP_STOCKS
                    + "' (or legacy '" + KEY_STOCKS + "').");
        }

        Map<String, Double> backup = new LinkedHashMap<>();
        for (String rawSymbol : list.split(",")) {
            String symbol = rawSymbol.trim().toUpperCase(Locale.ROOT);
            if (symbol.isEmpty()) {
                continue;
            }
            if (backup.containsKey(symbol)) {
                throw new ConfigException("Duplicate stock in '" + KEY_BACKUP_STOCKS + "': " + symbol);
            }
            backup.put(symbol, parseStockPrice(properties, symbol, KEY_BACKUP_STOCKS));
        }
        if (backup.isEmpty()) {
            throw new ConfigException("No valid backup stock configured.");
        }

        Map<String, Double> merged = new LinkedHashMap<>();
        if (isHotListEnabled(properties)) {
            for (HotStock hot : loadHotStocks(properties)) {
                // The explicit backup price wins if a symbol appears in both
                // pools; hot entries fill the rest of the universe.
                merged.putIfAbsent(hot.getSymbol(), hot.getPrice());
            }
        }
        merged.putAll(backup);
        if (merged.isEmpty()) {
            throw new ConfigException("No valid stock configured.");
        }
        return merged;
    }

    /**
     * Loads the hot list once per process (provider cache); an empty list means
     * the caller must fall back to the fixed backup pool.
     */
    private static java.util.List<HotStock> loadHotStocks(Properties properties) {
        if (!isHotListEnabled(properties)) {
            return java.util.List.of();
        }
        int limit = (int) parseLong(properties, KEY_HOT_LIMIT, 10, 1, 100);
        long timeout = parseLong(properties, KEY_HOT_TIMEOUT, 3_000, 200, 30_000);
        String url = properties.getProperty(KEY_HOT_URL, DEFAULT_HOT_URL).trim();
        if (url.isEmpty()) {
            return java.util.List.of();
        }
        return HotStockProvider.load(url, limit, timeout);
    }

    /**
     * Gives every agent a deterministic position in the fetched hot symbols, so
     * the merged universe has sellers instead of only buyers.
     *
     * <p>Each symbol gets a fixed cash amount ({@code hot.amount}); the quantity
     * is rounded down to whole 100-share lots. A symbol whose one lot costs more
     * than the per-symbol amount cannot be traded at all in this market, so it
     * is removed from the universe instead of producing a one-sided book that
     * never fills.</p>
     */
    private static void addHotShares(Properties properties, Map<String, Integer> shares,
                                     Map<String, Double> stocks) {
        if (!isHotListEnabled(properties)) {
            return;
        }
        double amount = parseDouble(properties, KEY_SHARED_HOT_AMOUNT, 5_000.00);
        if (!(amount > 0) || !Double.isFinite(amount)) {
            throw new ConfigException(KEY_SHARED_HOT_AMOUNT + " must be positive: " + amount);
        }
        double budget = parseDouble(properties, KEY_SHARED_HOT_BUDGET, 18_000.00);
        if (!(budget > 0) || !Double.isFinite(budget)) {
            throw new ConfigException(KEY_SHARED_HOT_BUDGET + " must be positive: " + budget);
        }
        java.util.List<HotStock> hot = new java.util.ArrayList<>(loadHotStocks(properties));
        hot.sort(java.util.Comparator.comparingDouble(HotStock::getPrice));
        double spent = 0.0;
        List<String> removed = new java.util.ArrayList<>();
        for (HotStock stock : hot) {
            double price = stock.getPrice();
            int quantity = (int) (Math.floor(amount / price / 100.0) * 100.0);
            if (quantity < 100) {
                removed.add(stock.getSymbol());
                continue;
            }
            double cost = price * quantity;
            if (spent + cost > budget + 1e-9) {
                // No budget left for a full lot: the symbol would be a dead
                // one-sided book, so drop it from the universe.
                removed.add(stock.getSymbol());
                continue;
            }
            shares.putIfAbsent(stock.getSymbol(), quantity);
            spent += cost;
        }
        for (String symbol : removed) {
            stocks.remove(symbol);
        }
        if (!removed.isEmpty()) {
            System.err.println("INFO: removed symbols with no affordable lot (no inventory): "
                    + String.join(", ", removed));
        }
    }

    /**
     * Gives each non-manual agent a different, deterministic subset of the shared
     * opening basket.
     *
     * <p>A rotation (rather than independent random draws) guarantees that every
     * symbol still has at least one holder across the population, which keeps the
     * sell side alive. Manual traders keep the full basket as a control group.</p>
     */
    private static Map<String, Integer> diversifiedShares(Properties properties,
                                                          Map<String, Integer> base,
                                                          int index, int count,
                                                          TraderKind kind) {
        if (kind == TraderKind.MANUAL || base.size() <= 1) {
            return base;
        }
        boolean enabled = parseBoolean(
                properties.getProperty(KEY_DIVERSIFY, "true"), KEY_DIVERSIFY);
        double fraction = parseDouble(properties, KEY_DIVERSIFY_FRACTION, 0.7);
        if (!enabled || fraction >= 1.0) {
            return base;
        }
        if (fraction < 0.2 || !Double.isFinite(fraction)) {
            fraction = 0.2;
        }
        List<String> symbols = new ArrayList<>(base.keySet());
        Collections.sort(symbols);
        int keep = Math.max(1, (int) Math.ceil(symbols.size() * fraction));
        int offset = (int) (((long) index * symbols.size()) / Math.max(1, count));
        Map<String, Integer> subset = new LinkedHashMap<>();
        for (int i = 0; i < keep; i++) {
            String symbol = symbols.get((offset + i) % symbols.size());
            subset.put(symbol, base.get(symbol));
        }
        return subset;
    }

    private static double parseStockPrice(Properties properties, String symbol, String sourceKey) {
        String rawPrice = properties.getProperty(symbol);
        if (rawPrice == null) {
            throw new ConfigException("Missing initial price for stock " + symbol
                    + " in '" + sourceKey + "' (add a line '" + symbol + "=100.00').");
        }
        double price;
        try {
            price = Double.parseDouble(rawPrice.trim());
        } catch (NumberFormatException e) {
            throw new ConfigException("Invalid price for " + symbol + ": " + rawPrice);
        }
        if (!(price > 0) || !Double.isFinite(price)) {
            throw new ConfigException("Price for " + symbol + " must be positive: " + price);
        }
        return price;
    }

    /**
     * System property {@code stocks.hot.enabled} overrides the file, which lets
     * deterministic unit tests disable the external fetch without changing the
     * shipped configuration.
     */
    private static boolean isHotListEnabled(Properties properties) {
        String systemOverride = System.getProperty(KEY_HOT_ENABLED);
        String raw = systemOverride != null
                ? systemOverride
                : properties.getProperty(KEY_HOT_ENABLED, "true");
        return parseBoolean(raw, KEY_HOT_ENABLED);
    }

    private static List<AgentConfig> parseAgents(Properties properties, String prefix,
                                                 AgentType type, String idPrefix,
                                                 Map<String, Integer> sharedShares,
                                                 Map<String, Double> stocks,
                                                 boolean defaultCancelBeforeDecide,
                                                 RiskControlConfig globalRisk,
                                                 StrategyParameters globalStrategyParameters,
                                                 Map<String, String> globalStrategyParams,
                                                 Map<String, Map<String, String>> agentStrategyParams,
                                                 int globalMaxConsecutiveErrors) {
        int declaredCount = (int) parseLong(properties, prefix + ".count", 0, 0, 1000);
        List<String> explicitIds = splitCsv(properties.getProperty(prefix + AGENT_IDS_SUFFIX, ""));

        if (!explicitIds.isEmpty()) {
            if (new LinkedHashSet<>(explicitIds).size() != explicitIds.size()) {
                throw new ConfigException("Property '" + prefix + AGENT_IDS_SUFFIX
                        + "' contains duplicate agent ids: " + explicitIds);
            }
            if (properties.containsKey(prefix + ".count")
                    && declaredCount != explicitIds.size()) {
                throw new ConfigException("Property '" + prefix + AGENT_IDS_SUFFIX
                        + "' defines " + explicitIds.size() + " ids but '" + prefix
                        + ".count' is " + declaredCount);
            }
        }

        int count = explicitIds.isEmpty() ? declaredCount : explicitIds.size();
        if (count == 0) {
            return List.of();
        }

        double defaultBalance = type == AgentType.HUMAN ? 100_000.00 : 50_000.00;
        double balance = parseDouble(properties, prefix + ".initial.balance", defaultBalance);
        if (!(balance > 0)) {
            throw new ConfigException(prefix + ".initial.balance must be positive: " + balance);
        }

        List<String> strategies = splitCsv(
                properties.getProperty(prefix + ".strategies", "random"));
        if (strategies.isEmpty()) {
            strategies = List.of("random");
        }

        // Optional group-level role; defaults keep iteration 1-4 behaviour.
        TraderKind defaultTraderKind = parseTraderKind(properties,
                prefix + ".trader.kind", TraderKind.defaultFor(type));

        List<Integer> intervals = parseIntList(
                properties.getProperty(prefix + DECIDE_INTERVAL_SUFFIX, "1"),
                prefix + DECIDE_INTERVAL_SUFFIX);

        String sharesKey = prefix + ".initial.shares";
        Map<String, Integer> shares = properties.containsKey(sharesKey)
                ? parseShares(properties.getProperty(sharesKey))
                : sharedShares;

        for (String symbol : shares.keySet()) {
            if (!stocks.containsKey(symbol)) {
                throw new ConfigException("Initial holding references unknown stock: " + symbol);
            }
        }
        double holdingsCost = 0.0;
        for (Map.Entry<String, Integer> entry : shares.entrySet()) {
            holdingsCost += stocks.get(entry.getKey()) * entry.getValue();
        }
        if (holdingsCost > balance) {
            throw new ConfigException(prefix + ".initial.shares costs " + holdingsCost
                    + " but the initial balance is only " + balance);
        }

        List<AgentConfig> agents = new ArrayList<>(count);
        for (int i = 1; i <= count; i++) {
            String id = explicitIds.isEmpty() ? idPrefix + '_' + i : explicitIds.get(i - 1);
            StrategySpec spec = parseStrategySpec(
                    strategies.get((i - 1) % strategies.size()), prefix + ".strategies");
            int interval = intervals.get((i - 1) % intervals.size());

            // Optional explicit override: agent.Human_1.decide.interval.ticks=4
            String overrideKey = "agent." + id + DECIDE_INTERVAL_SUFFIX;
            if (properties.containsKey(overrideKey)) {
                interval = parseIntList(properties.getProperty(overrideKey), overrideKey).get(0);
            }

            // Per-agent cancel switch; defaults to the global value when absent.
            boolean cancelBeforeDecide = defaultCancelBeforeDecide;
            String cancelKey = "agent." + id + ".cancelBeforeDecide";
            if (!properties.containsKey(cancelKey)) {
                cancelKey = "agent." + id + ".cancel.before.decide";
            }
            if (properties.containsKey(cancelKey)) {
                cancelBeforeDecide = parseBoolean(properties.getProperty(cancelKey), cancelKey);
            }

            // Risk parameters: global defaults, then optional per-agent overrides.
            // An explicit risk(base) expression always enables the decorator.
            RiskControlConfig risk = parseRiskConfig(
                    properties, "agent." + id + ".", globalRisk);
            if (spec.forceRisk()) {
                risk = risk.withEnabled(true);
            }

            // Strategy parameters: global defaults, then optional per-agent
            // overrides. Parsed once and cached inside the AgentConfig.
            StrategyParameters strategyParameters = parseStrategyParameters(
                    properties, "agent." + id + ".", globalStrategyParameters);

            Map<String, String> effectiveOverrides = agentStrategyParams.getOrDefault(id, Map.of());

            int maxConsecutiveErrors = globalMaxConsecutiveErrors;
            String maxErrorsKey = "agent." + id + ".maxConsecutiveErrors";
            if (properties.containsKey(maxErrorsKey)) {
                maxConsecutiveErrors = (int) parseLong(
                        properties, maxErrorsKey, globalMaxConsecutiveErrors, 1, 1000);
            }

            // Per-agent role override, e.g. agent.AI_1.trader.kind=LLM.
            TraderKind traderKind = defaultTraderKind;
            String traderKindKey = "agent." + id + ".trader.kind";
            if (properties.containsKey(traderKindKey)) {
                traderKind = parseTraderKind(properties, traderKindKey, defaultTraderKind);
            }

            agents.add(new AgentConfig(id, type, balance,
                    diversifiedShares(properties, shares, i - 1, count, traderKind),
                    spec.baseName(),
                    interval, cancelBeforeDecide, risk, strategyParameters,
                    globalStrategyParams, effectiveOverrides, maxConsecutiveErrors,
                    traderKind));
        }
        return agents;
    }

    /**
     * Collects all global {@code strategy.*} keys once, stripped of the prefix.
     * The cancel-before-decide switch is behaviour configuration, not a
     * strategy parameter, so it is excluded.
     */
    private static Map<String, String> collectGlobalStrategyParams(Properties properties) {
        Map<String, String> params = new LinkedHashMap<>();
        for (String name : properties.stringPropertyNames()) {
            if (!name.startsWith(STRATEGY_KEY_PREFIX)) {
                continue;
            }
            String key = name.substring(STRATEGY_KEY_PREFIX.length());
            if (key.isEmpty() || key.equals("cancel.before.decide")) {
                continue;
            }
            params.put(key, properties.getProperty(name));
        }
        return Map.copyOf(params);
    }

    /**
     * Collects all {@code agent.<id>.strategy.*} overrides once.
     *
     * <p>Scanning once avoids a per-agent walk over every property and keeps the
     * cost linear in the number of configured keys.</p>
     */
    private static Map<String, Map<String, String>> collectAgentStrategyParams(
            Properties properties) {
        Map<String, Map<String, String>> result = new LinkedHashMap<>();
        for (String name : properties.stringPropertyNames()) {
            if (!name.startsWith(AGENT_KEY_PREFIX)) {
                continue;
            }
            int infix = name.indexOf(AGENT_STRATEGY_INFIX, AGENT_KEY_PREFIX.length());
            if (infix < 0) {
                continue;
            }
            String agentId = name.substring(AGENT_KEY_PREFIX.length(), infix);
            String key = name.substring(infix + AGENT_STRATEGY_INFIX.length());
            if (agentId.isEmpty() || key.isEmpty()) {
                continue;
            }
            result.computeIfAbsent(agentId, ignored -> new LinkedHashMap<>())
                    .put(key, properties.getProperty(name));
        }

        Map<String, Map<String, String>> immutable = new LinkedHashMap<>();
        for (Map.Entry<String, Map<String, String>> entry : result.entrySet()) {
            immutable.put(entry.getKey(), Map.copyOf(entry.getValue()));
        }
        return Map.copyOf(immutable);
    }

    private static void validateUniqueAgentIds(List<AgentConfig> agents) {
        Set<String> seen = new LinkedHashSet<>();
        for (AgentConfig agent : agents) {
            if (!seen.add(agent.getId())) {
                throw new ConfigException("Duplicate agent id: " + agent.getId());
            }
        }
    }

    /**
     * Rejects {@code agent.<unknown>.strategy.*}; a typo in an agent id would
     * otherwise be ignored silently.
     */
    private static void validateAgentStrategyParamOwners(
            List<AgentConfig> agents, Map<String, Map<String, String>> overrides) {
        if (overrides.isEmpty()) {
            return;
        }
        Set<String> knownIds = new LinkedHashSet<>();
        for (AgentConfig agent : agents) {
            knownIds.add(agent.getId());
        }
        for (String agentId : overrides.keySet()) {
            if (!knownIds.contains(agentId)) {
                // The shipped config carries profiles for all five default
                // LLM desks. A user may reduce trader.llm.count in the GUI;
                // the now-unused LLM_4/LLM_5 profiles must not make the run
                // fail. Keep rejecting genuinely unknown ids (typos).
                if (agentId.matches("(LLM|Manual|Random|Momentum|MeanRev|Grid|Rsi)_\\d+")) {
                    continue;
                }
                throw new ConfigException("Property 'agent." + agentId
                        + ".strategy.*' refers to an unknown agent id. Known ids: " + knownIds);
            }
        }
    }

    /**
     * Parses a risk configuration block.
     *
     * @param prefix   {@code ""} for the global defaults, or
     *                 {@code "agent.AI_1."} for a per-agent override
     * @param defaults values used when a key is absent
     */
    private static RiskControlConfig parseRiskConfig(Properties properties, String prefix,
                                                     RiskControlConfig defaults) {
        String base = prefix + RISK_KEY_PREFIX;
        boolean enabled = parseBoolean(
                properties.getProperty(base + RISK_ENABLED,
                        Boolean.toString(defaults.isEnabled())),
                base + RISK_ENABLED);
        double maxTotal = parseDouble(properties, base + RISK_MAX_TOTAL,
                defaults.getMaxTotalPositionPercent());
        double maxSymbol = parseDouble(properties, base + RISK_MAX_SYMBOL,
                defaults.getMaxSymbolPositionPercent());
        double stopLoss = parseDouble(properties, base + RISK_STOP_LOSS,
                defaults.getStopLossPercent());
        int cooldown = (int) parseLong(properties, base + RISK_COOLDOWN,
                defaults.getCooldownTicks(), 0, 1_000_000);
        int maxFills = (int) parseLong(properties, base + RISK_MAX_FILLS,
                defaults.getMaxFillsPerWindow(), 1, 1_000_000);
        int fillWindow = (int) parseLong(properties, base + RISK_FILL_WINDOW,
                defaults.getFillWindowTicks(), 1, 1_000_000);

        try {
            return new RiskControlConfig(enabled, maxTotal, maxSymbol, stopLoss,
                    cooldown, maxFills, fillWindow);
        } catch (IllegalArgumentException e) {
            throw new ConfigException("Invalid risk configuration ("
                    + (prefix.isEmpty() ? "global" : prefix) + "): " + e.getMessage(), e);
        }
    }

    /**
     * Parses the mean-reversion, RSI, grid and market-maker parameters.
     *
     * @param prefix {@code ""} for the global defaults, or
     *               {@code "agent.AI_1."} for a per-agent override
     */
    private static StrategyParameters parseStrategyParameters(
            Properties properties, String prefix, StrategyParameters defaults) {
        String base = prefix + STRATEGY_KEY_PREFIX;
        int meanWindow = (int) parseLong(properties, base + MEAN_WINDOW,
                defaults.getMeanReversionWindow(), 2, 100_000);
        double meanThreshold = parseDouble(properties, base + MEAN_THRESHOLD,
                defaults.getMeanReversionThresholdPercent());
        int rsiPeriod = (int) parseLong(properties, base + RSI_PERIOD,
                defaults.getRsiPeriod(), 2, 100_000);
        double rsiOverbought = parseDouble(properties, base + RSI_OVERBOUGHT,
                defaults.getRsiOverbought());
        double rsiOversold = parseDouble(properties, base + RSI_OVERSOLD,
                defaults.getRsiOversold());
        double gridStep = parseDouble(properties, base + GRID_STEP,
                defaults.getGridStepPercent());
        int gridQuantity = (int) parseLong(properties, base + GRID_QUANTITY,
                defaults.getGridQuantity(), 100, 100_000);
        int gridMaxLevels = (int) parseLong(properties, base + GRID_MAX_LEVELS,
                defaults.getGridMaxLevels(), 1, 1000);
        double gridLowerPercent = parseDouble(properties, base + GRID_LOWER_PERCENT,
                defaults.getGridLowerPercent());
        double gridUpperPercent = parseDouble(properties, base + GRID_UPPER_PERCENT,
                defaults.getGridUpperPercent());
        double makerSpread = parseDouble(properties, base + MARKET_MAKER_SPREAD,
                defaults.getMarketMakerSpreadPercent());
        int makerQuantity = (int) parseLong(properties, base + MARKET_MAKER_QUANTITY,
                defaults.getMarketMakerQuantity(), 100, 100_000);
        int makerRequote = (int) parseLong(properties, base + MARKET_MAKER_REQUOTE,
                defaults.getMarketMakerRequoteTicks(), 0, 1_000_000);

        try {
            return new StrategyParameters(meanWindow, meanThreshold, rsiPeriod,
                    rsiOverbought, rsiOversold, gridStep, gridQuantity, gridMaxLevels,
                    gridLowerPercent, gridUpperPercent,
                    makerSpread, makerQuantity, makerRequote);
        } catch (IllegalArgumentException e) {
            throw new ConfigException("Invalid strategy parameters ("
                    + (prefix.isEmpty() ? "global" : prefix) + "): " + e.getMessage(), e);
        }
    }

    /**
     * Parses {@code random} or {@code risk(random)}.
     *
     * <p>Only one wrapper level is supported; nested expressions such as
     * {@code risk(risk(random))} are rejected because a second risk layer would
     * double-count the same limits.</p>
     */
    private static StrategySpec parseStrategySpec(String raw, String key) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) {
            throw new ConfigException("Property '" + key + "' contains an empty strategy name.");
        }
        int open = value.indexOf('(');
        if (open < 0) {
            if (value.indexOf(')') >= 0) {
                throw new ConfigException("Malformed strategy expression: " + value);
            }
            return new StrategySpec(value, false);
        }
        if (!value.endsWith(")")) {
            throw new ConfigException("Malformed strategy expression: " + value);
        }
        String wrapper = value.substring(0, open).trim();
        if (!wrapper.equalsIgnoreCase("risk")) {
            throw new ConfigException("Unknown strategy wrapper '" + wrapper
                    + "' in '" + value + "' (only risk(...) is supported).");
        }
        String inner = value.substring(open + 1, value.length() - 1).trim();
        if (inner.isEmpty() || inner.indexOf('(') >= 0 || inner.indexOf(')') >= 0) {
            throw new ConfigException("Nested or empty strategy expression: " + value);
        }
        return new StrategySpec(inner, true);
    }

    /**
     * Base strategy name plus whether the {@code risk(...)} wrapper was
     * requested explicitly.
     */
    private record StrategySpec(String baseName, boolean forceRisk) {
    }

    /**
     * Parses a comma-separated list of positive integers, e.g. {@code 1,2,3}.
     * An empty list falls back to {@code [1]}.
     */
    private static List<Integer> parseIntList(String raw, String key) {
        List<Integer> values = new ArrayList<>();
        for (String token : splitCsv(raw)) {
            try {
                int value = Integer.parseInt(token);
                if (value < 1) {
                    throw new NumberFormatException();
                }
                values.add(value);
            } catch (NumberFormatException e) {
                throw new ConfigException("Property '" + key
                        + "' must be a comma-separated list of positive integers: " + raw);
            }
        }
        if (values.isEmpty()) {
            values.add(1);
        }
        return values;
    }

    /**
     * Parses {@code AAPL:50,GOOGL:20} into a symbol-to-quantity map.
     */
    static Map<String, Integer> parseShares(String raw) {
        Map<String, Integer> shares = new LinkedHashMap<>();
        if (raw == null || raw.trim().isEmpty()) {
            return shares;
        }
        for (String token : raw.split(",")) {
            String entry = token.trim();
            if (entry.isEmpty()) {
                continue;
            }
            String[] parts = entry.split(":");
            if (parts.length != 2) {
                throw new ConfigException("Invalid share entry '" + entry
                        + "', expected SYMBOL:QUANTITY.");
            }
            String symbol = parts[0].trim().toUpperCase(Locale.ROOT);
            int quantity;
            try {
                quantity = Integer.parseInt(parts[1].trim());
            } catch (NumberFormatException e) {
                throw new ConfigException("Invalid quantity in share entry: " + entry);
            }
            if (quantity <= 0) {
                throw new ConfigException("Share quantity must be positive: " + entry);
            }
            if (shares.put(symbol, quantity) != null) {
                throw new ConfigException("Duplicate share entry for " + symbol);
            }
        }
        return shares;
    }

    private static List<String> splitCsv(String raw) {
        List<String> values = new ArrayList<>();
        if (raw == null) {
            return values;
        }
        for (String token : raw.split(",")) {
            String value = token.trim();
            if (!value.isEmpty()) {
                values.add(value);
            }
        }
        return values;
    }

    private static double parseDouble(Properties properties, String key, double fallback) {
        String raw = properties.getProperty(key);
        if (raw == null || raw.trim().isEmpty()) {
            return fallback;
        }
        try {
            return Double.parseDouble(raw.trim());
        } catch (NumberFormatException e) {
            throw new ConfigException("Property '" + key + "' is not a number: " + raw);
        }
    }

    private static long parseLong(Properties properties, String key, long fallback,
                                  long min, long max) {
        String raw = properties.getProperty(key);
        if (raw == null || raw.trim().isEmpty()) {
            return fallback;
        }
        long value;
        try {
            value = Long.parseLong(raw.trim());
        } catch (NumberFormatException e) {
            throw new ConfigException("Property '" + key + "' is not an integer: " + raw);
        }
        if (value < min || value > max) {
            throw new ConfigException("Property '" + key + "' must be in [" + min + ", " + max
                    + "]: " + value);
        }
        return value;
    }
}
