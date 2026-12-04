package com.trading.simulation;

import com.trading.config.AgentConfig;
import com.trading.config.AppConfig;
import com.trading.engine.MatchingEngine;
import com.trading.engine.PriceShockResult;
import com.trading.event.MarketEvent;
import com.trading.event.MarketEventListener;
import com.trading.event.MarketEventType;
import com.trading.llm.LlmServices;
import com.trading.llm.LlmTelemetry;
import com.trading.model.AgentType;
import com.trading.model.TraderKind;
import com.trading.strategy.TradingStrategy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * A running market: the engine, the runtime agents and the exogenous-event bus.
 *
 * <p>This is the object the user interface (console now, JavaFX later) talks
 * to. A JavaFX controller can call {@link #triggerBlackSwan(String, double)} or
 * {@link #applyMacroShock(double)} directly and subscribe through
 * {@link #addEventListener(MarketEventListener)}.</p>
 *
 * <p>Event injection only changes reference prices; resting orders stay in the
 * book and keep matching.</p>
 */
public final class SimulationMarket {

    private final AppConfig config;
    private final MatchingEngine engine;
    private final Map<String, Agent> agents;
    private final Map<String, TradingStrategy> strategies;
    private final Map<String, AgentType> agentTypes;
    private final Map<String, TraderKind> traderKinds;
    private final LlmServices llmServices;

    private final List<MarketEventListener> eventListeners = new CopyOnWriteArrayList<>();

    /** True after the first listener failure in a run, to avoid log flooding. */
    private boolean listenerFailureReported;

    /** Updated by the simulation runner; used as the event log tick. */
    private volatile int currentTick;

    public SimulationMarket(AppConfig config,
                            MatchingEngine engine,
                            Map<String, Agent> agents) {
        this(config, engine, agents, null);
    }

    /**
     * @param llmServices shared LLM runtime, or {@code null} for markets without
     *                    LLM agents
     */
    public SimulationMarket(AppConfig config,
                            MatchingEngine engine,
                            Map<String, Agent> agents,
                            LlmServices llmServices) {
        this.config = config;
        this.engine = engine;
        this.llmServices = llmServices;
        Map<String, Agent> agentCopy = new LinkedHashMap<>(agents);
        this.agents = Collections.unmodifiableMap(agentCopy);

        Map<String, TradingStrategy> strategyMap = new LinkedHashMap<>();
        Map<String, AgentType> typeMap = new LinkedHashMap<>();
        Map<String, TraderKind> kindMap = new LinkedHashMap<>();
        for (Agent agent : agentCopy.values()) {
            strategyMap.put(agent.getId(), agent.getStrategy());
            typeMap.put(agent.getId(), agent.getType());
            kindMap.put(agent.getId(), agent.getTraderKind());
        }
        this.strategies = Collections.unmodifiableMap(strategyMap);
        this.agentTypes = Collections.unmodifiableMap(typeMap);
        this.traderKinds = Collections.unmodifiableMap(kindMap);
    }

    /**
     * Compatibility constructor for tests and legacy callers that only know a
     * strategy map. Every agent is created with decision interval 1.
     */
    public SimulationMarket(AppConfig config,
                            MatchingEngine engine,
                            Map<String, TradingStrategy> strategies,
                            Map<String, AgentType> agentTypes) {
        this(config, engine, legacyAgents(strategies, agentTypes));
    }

    public AppConfig getConfig() {
        return config;
    }

    public MatchingEngine getEngine() {
        return engine;
    }

    public List<String> getSymbols() {
        return engine.getSymbols();
    }

    public List<String> getAgentIds() {
        return List.copyOf(agents.keySet());
    }

    public Agent getAgent(String agentId) {
        Agent agent = agents.get(agentId);
        if (agent == null) {
            throw new IllegalArgumentException("Unknown agent " + agentId);
        }
        return agent;
    }

    /**
     * @return immutable map of agent id to runtime agent, in configuration order
     */
    public Map<String, Agent> getAgents() {
        return agents;
    }

    public TradingStrategy getStrategy(String agentId) {
        return getAgent(agentId).getStrategy();
    }

    public Map<String, TradingStrategy> getStrategies() {
        return strategies;
    }

    public AgentType getAgentType(String agentId) {
        return getAgent(agentId).getType();
    }

    public Map<String, AgentType> getAgentTypes() {
        return agentTypes;
    }

    /**
     * @return trading-desk role of one agent
     */
    public TraderKind getTraderKind(String agentId) {
        return getAgent(agentId).getTraderKind();
    }

    /**
     * @return immutable map of agent id to trading-desk role
     */
    public Map<String, TraderKind> getTraderKinds() {
        return traderKinds;
    }

    /**
     * @return shared LLM runtime, or {@code null} when this market has no LLM
     *         support
     */
    public LlmServices getLlmServices() {
        return llmServices;
    }

    /**
     * @return telemetry bus for LLM traces, or {@code null} when absent
     */
    public LlmTelemetry getLlmTelemetry() {
        return llmServices == null ? null : llmServices.getTelemetry();
    }

    // ------------------------------------------------------------------
    // Exogenous events
    // ------------------------------------------------------------------

    /**
     * Injects a black-swan price gap.
     *
     * @param symbol             ticker, or {@code null} for the whole market
     * @param priceChangePercent signed percentage, e.g. {@code -8.0}
     * @return the event that was broadcast
     */
    public synchronized MarketEvent triggerBlackSwan(String symbol, double priceChangePercent) {
        String normalized = normalizeSymbol(symbol);
        List<PriceShockResult> results = engine.applyPriceShock(normalized, priceChangePercent);
        warnIfClamped("black-swan", priceChangePercent, results);

        List<MarketEvent> events = new ArrayList<>(results.size());
        for (PriceShockResult result : results) {
            MarketEvent event = new MarketEvent(currentTick, MarketEventType.BLACK_SWAN,
                    result.getSymbol(), priceChangePercent, result.getAppliedPercent());
            events.add(event);
            fire(event);
        }
        return events.isEmpty() ? null : events.get(0);
    }

    /**
     * Applies a market-wide macro / liquidity shock to every stock.
     *
     * <p>One event is emitted per affected symbol so the event CSV can record
     * the exact applied magnitude after clamping.</p>
     *
     * @param priceChangePercent signed percentage, e.g. {@code -3.0}
     * @return first emitted event, or {@code null} when no symbol exists
     */
    public synchronized MarketEvent applyMacroShock(double priceChangePercent) {
        List<PriceShockResult> results = engine.applyPriceShock(null, priceChangePercent);
        warnIfClamped("macro shock", priceChangePercent, results);

        List<MarketEvent> events = new ArrayList<>(results.size());
        for (PriceShockResult result : results) {
            MarketEvent event = new MarketEvent(currentTick, MarketEventType.MACRO_SHOCK,
                    result.getSymbol(), priceChangePercent, result.getAppliedPercent());
            events.add(event);
            fire(event);
        }
        return events.isEmpty() ? null : events.get(0);
    }

    private static void warnIfClamped(String label, double requestedPercent,
                                      List<PriceShockResult> results) {
        List<String> clamped = results.stream()
                .filter(PriceShockResult::isClamped)
                .map(PriceShockResult::getSymbol)
                .toList();
        if (!clamped.isEmpty()) {
            System.err.printf(Locale.US,
                    "WARNING: %s %.2f%% clamped at daily limit for %s%n",
                    label, requestedPercent, String.join(", ", clamped));
        }
    }

    public void addEventListener(MarketEventListener listener) {
        eventListeners.add(listener);
    }

    public void removeEventListener(MarketEventListener listener) {
        eventListeners.remove(listener);
    }

    public int getCurrentTick() {
        return currentTick;
    }

    /**
     * Called by the runner at the start of every tick. Public so a GUI or an
     * external controller can keep manual events aligned with the clock.
     */
    public void setCurrentTick(int tick) {
        if (tick < 0) {
            throw new IllegalArgumentException("tick must be >= 0");
        }
        if (tick == 0) {
            listenerFailureReported = false;
        }
        currentTick = tick;
    }

    /**
     * Broadcasts one event to every listener.
     *
     * <p>A broken listener must not abort the tick or hide the event from the
     * remaining listeners. The first failure of a run is reported once on
     * stderr; later failures are swallowed to avoid log flooding.</p>
     */
    private void fire(MarketEvent event) {
        for (MarketEventListener listener : eventListeners) {
            try {
                listener.onEvent(event);
            } catch (RuntimeException ex) {
                if (!listenerFailureReported) {
                    listenerFailureReported = true;
                    System.err.println("WARNING: market event listener "
                            + listener.getClass().getName() + " failed: " + ex);
                }
            }
        }
    }

    private static String normalizeSymbol(String symbol) {
        if (symbol == null || symbol.isBlank()) {
            return null;
        }
        return symbol.trim().toUpperCase(Locale.ROOT);
    }

    private static Map<String, Agent> legacyAgents(Map<String, TradingStrategy> strategies,
                                                   Map<String, AgentType> agentTypes) {
        Map<String, Agent> result = new LinkedHashMap<>();
        for (Map.Entry<String, TradingStrategy> entry : strategies.entrySet()) {
            String id = entry.getKey();
            AgentType type = agentTypes.getOrDefault(id, AgentType.AI);
            AgentConfig agentConfig = new AgentConfig(id, type, 0.0, Map.of(), "legacy", 1);
            result.put(id, new Agent(agentConfig, entry.getValue()));
        }
        return result;
    }
}
