package com.trading.simulation;

import com.trading.config.AgentConfig;
import com.trading.config.AppConfig;
import com.trading.config.ConfigException;
import com.trading.engine.MatchingEngine;
import com.trading.engine.MatchingEngineListener;
import com.trading.llm.LlmServices;
import com.trading.strategy.RiskControlWrapper;
import com.trading.strategy.StrategyFactory;
import com.trading.strategy.TradingStrategy;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Builds a {@link SimulationMarket} from configuration.
 *
 * <p>This is the single place where the engine, the accounts, the opening
 * positions, the strategies and the cached agent clocks are wired together.
 * Everything here runs once at start-up; the tick loop only touches the
 * resulting in-memory objects.</p>
 */
public final class MarketBootstrap {

    private MarketBootstrap() {
    }

    /**
     * Creates accounts, grants opening positions and builds one runtime agent
     * per configured participant.
     *
     * @param config validated configuration
     * @return a ready-to-trade market
     */
    public static SimulationMarket create(AppConfig config) {
        MatchingEngine engine = new MatchingEngine(
                config.getStocks(), config.getStStocks(), config.getFeeSchedule());

        Map<String, Agent> agents = new LinkedHashMap<>();
        LlmServices llmServices = new LlmServices(config.getLlmConfig());

        int index = 0;
        for (AgentConfig agentConfig : config.getAgents()) {
            engine.addAccount(agentConfig.getId(), agentConfig.getInitialCash());

            for (Map.Entry<String, Integer> holding : agentConfig.getInitialHoldings().entrySet()) {
                engine.endowShares(agentConfig.getId(), holding.getKey(), holding.getValue(),
                        config.getStocks().get(holding.getKey()));
            }

            long seed = config.getRandomSeed() + index;
            TradingStrategy strategy;
            try {
                strategy = StrategyFactory.create(
                        agentConfig, seed, config.getPriceBoundPercent(), llmServices);
            } catch (IllegalArgumentException ex) {
                throw new ConfigException("Invalid strategy configuration for agent '"
                        + agentConfig.getId() + "': " + ex.getMessage(), ex);
            }
            if (strategy instanceof RiskControlWrapper riskWrapper) {
                // The wrapper needs its own fills to enforce the cooldown and
                // forwards the events to a wrapped stateful strategy.
                engine.addListener(riskWrapper);
            } else if (strategy instanceof MatchingEngineListener listener) {
                // GridStrategy needs accept/fill/cancel events to keep its
                // per-level state accurate.
                engine.addListener(listener);
            }
            agents.put(agentConfig.getId(), new Agent(agentConfig, strategy));
            index++;
        }

        return new SimulationMarket(config, engine, agents, llmServices);
    }
}
