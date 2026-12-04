package com.trading.llm;

import com.trading.config.AgentConfig;
import com.trading.config.AppConfig;
import com.trading.engine.MatchingEngine;
import com.trading.model.AgentType;
import com.trading.model.FeeSchedule;
import com.trading.model.TraderKind;
import com.trading.simulation.Agent;
import com.trading.simulation.SimulationMarket;
import com.trading.simulation.SimulationRunner;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end: an async LLM response becomes a normal engine order on the next
 * tick, with the same validation and account path as every other trader.
 */
class LlmTraderIntegrationTest {

    @Test
    @DisplayName("a mocked LLM decision is applied to the shared engine")
    void mockLlmPlacesOrder() throws InterruptedException {
        MatchingEngine engine = new MatchingEngine(Map.of("AAPL", 100.0));
        engine.addAccount("LLM_1", 100_000);
        engine.endowShares("LLM_1", "AAPL", 100, 100.0);

        AgentConfig agentConfig = new AgentConfig("LLM_1", AgentType.AI, 100_000,
                Map.of("AAPL", 100), "llm", 1, false,
                com.trading.config.RiskControlConfig.disabled(),
                com.trading.config.StrategyParameters.defaults(), Map.of(), Map.of(), 3,
                TraderKind.LLM);

        LlmConfig llmConfig = new LlmConfig("http://localhost", "test-key", "deepseek-chat",
                "system", 0.3, 300, 8000, LlmConfig.Trigger.TICK, 5, 1, 3, false, 6);
        MockClient client = new MockClient(
                "{\"action\":\"BUY\",\"symbol\":\"AAPL\",\"price\":100.00,\"quantity\":100}");
        LlmServices services = new LlmServices(llmConfig, client, new LlmTelemetry());

        Agent agent = new Agent(agentConfig, services.createStrategy(agentConfig));
        AppConfig config = new AppConfig(
                Map.of("AAPL", 100.0), Set.of(), List.of(agentConfig),
                10, 100, 0, 1.0, 2.0, FeeSchedule.ZERO, false, List.of(), 42,
                Path.of("data-test"), null);
        Map<String, Agent> agents = new LinkedHashMap<>();
        agents.put(agent.getId(), agent);
        SimulationMarket market = new SimulationMarket(config, engine, agents, services);

        new SimulationRunner(market).run(2, 0, null);

        assertEquals(1, engine.getActiveOrders("LLM_1").size());
        assertEquals(100, engine.getActiveOrders("LLM_1").get(0).getQuantity());
        assertTrue(client.calls >= 1);
    }

    private static final class MockClient implements LlmClient {

        private final String response;
        private int calls;

        private MockClient(String response) {
            this.response = response;
        }

        @Override
        public boolean isConfigured() {
            return true;
        }

        @Override
        public CompletableFuture<String> complete(LlmRequest request) {
            calls++;
            return CompletableFuture.completedFuture(response);
        }
    }
}
