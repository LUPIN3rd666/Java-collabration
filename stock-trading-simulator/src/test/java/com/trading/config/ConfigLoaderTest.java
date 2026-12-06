package com.trading.config;

import com.trading.model.AgentType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Parsing and validation of {@code config.properties}.
 */
class ConfigLoaderTest {

    @Test
    @DisplayName("the bundled configuration matches the course specification")
    void bundledConfigurationIsComplete() {
        AppConfig config = ConfigLoader.loadDefault();

        assertEquals(5, config.getStocks().size());
        assertEquals(175.50, config.getStocks().get("AAPL"), 1e-9);
        assertEquals(141.80, config.getStocks().get("GOOGL"), 1e-9);
        assertEquals(245.30, config.getStocks().get("TSLA"), 1e-9);
        assertEquals(24.39, config.getStocks().get("000158"), 1e-9);
        assertEquals(28.04, config.getStocks().get("600410"), 1e-9);

        assertEquals(25, config.getAgents().size());
        assertEquals(5, config.getAgents().stream()
                .filter(a -> a.getType() == AgentType.HUMAN).count());
        assertEquals(20, config.getAgents().stream()
                .filter(a -> a.getType() == AgentType.AI).count());

        assertEquals(3, config.getAgents().stream()
                .filter(a -> a.getTraderType() == com.trading.model.TraderType.RANDOM).count());
        assertEquals(3, config.getAgents().stream()
                .filter(a -> a.getTraderType() == com.trading.model.TraderType.MOMENTUM).count());
        assertEquals(3, config.getAgents().stream()
                .filter(a -> a.getTraderType() == com.trading.model.TraderType.MEAN_REVERSION).count());
        assertEquals(3, config.getAgents().stream()
                .filter(a -> a.getTraderType() == com.trading.model.TraderType.GRID).count());
        assertEquals(3, config.getAgents().stream()
                .filter(a -> a.getTraderType() == com.trading.model.TraderType.RSI).count());
        assertEquals(5, config.getAgents().stream()
                .filter(a -> a.getTraderType() == com.trading.model.TraderType.LLM).count());

        AgentConfig llm1 = config.getAgents().stream()
                .filter(a -> a.getId().equals("LLM_1")).findFirst().orElseThrow();
        assertEquals("steady", llm1.getStringParam("llm.prompt.template", ""));
        AgentConfig llm5 = config.getAgents().stream()
                .filter(a -> a.getId().equals("LLM_5")).findFirst().orElseThrow();
        assertEquals("reversal", llm5.getStringParam("llm.prompt.template", ""));

        AgentConfig first = config.getAgents().get(0);
        assertEquals("Manual_1", first.getId());
        assertEquals(100_000.00, first.getInitialCash(), 1e-9);
        assertEquals(50, first.getInitialHoldings().get("AAPL"));
        assertEquals(100, first.getInitialHoldings().get("000158"));
        assertEquals(com.trading.model.TraderKind.MANUAL, first.getTraderKind());

        AgentConfig firstAi = config.getAgents().stream()
                .filter(a -> a.getType() == AgentType.AI).findFirst().orElseThrow();
        assertEquals("Random_1", firstAi.getId());
        assertEquals(50_000.00, firstAi.getInitialCash(), 1e-9);

        assertEquals(100, config.getSimulationSteps());
        assertEquals(42, config.getRandomSeed());
        assertEquals(300, config.getTicksPerDay());

        assertTrue(config.isStStock("TSLA"));
        assertFalse(config.isStStock("AAPL"));
        assertEquals(0.0003, config.getFeeSchedule().getCommissionRate(), 1e-12);
        assertEquals(0.0005, config.getFeeSchedule().getStampTaxRate(), 1e-12);
        assertEquals(0.00001, config.getFeeSchedule().getTransferFeeRate(), 1e-12);

        // The iteration-7 pool uses interval 1 for every family by default.
        assertTrue(config.getAgents().stream()
                .allMatch(agent -> agent.getDecideIntervalTick() == 1));

        assertFalse(config.isCancelBeforeDecide());
        assertNull(config.getBlackSwanPlan());
        assertFalse(config.isCompactLlmSnapshot());
        assertEquals(10, config.getLlmTopGainers());
        assertFalse(first.isRiskEnabled());
        assertEquals(10, first.getStrategyParameters().getMeanReversionWindow());
        assertEquals(14, first.getStrategyParameters().getRsiPeriod());
        assertEquals(AgentConfig.DEFAULT_MAX_CONSECUTIVE_ERRORS,
                first.getMaxConsecutiveErrors());
        assertTrue(config.isMarketSnapshotEnabled());
        assertEquals(10, config.getMarketSnapshotInterval());
        assertEquals(252, config.getMetricsAnnualizationFactor());
    }

    @Test
    @DisplayName("metrics annualization factor is configurable and validated")
    void metricsAnnualizationFactorIsParsed() {
        Properties properties = minimalProperties();
        properties.setProperty("metrics.annualizationFactor", "12");

        AppConfig config = ConfigLoader.fromProperties(properties, null);

        assertEquals(12, config.getMetricsAnnualizationFactor());
    }

    @Test
    @DisplayName("a non-positive metrics annualization factor is rejected")
    void invalidMetricsAnnualizationFactorIsRejected() {
        Properties properties = minimalProperties();
        properties.setProperty("metrics.annualizationFactor", "0");

        assertThrows(ConfigException.class,
                () -> ConfigLoader.fromProperties(properties, null));
    }

    @Test
    @DisplayName("agent.maxConsecutiveErrors is global with a per-agent override")
    void agentErrorThresholdIsParsed() {
        Properties properties = minimalProperties();
        properties.setProperty("agent.maxConsecutiveErrors", "5");
        properties.setProperty("agent.human.count", "2");
        properties.setProperty("agent.Human_2.maxConsecutiveErrors", "2");

        AppConfig config = ConfigLoader.fromProperties(properties, null);

        assertEquals(5, config.getAgents().get(0).getMaxConsecutiveErrors());
        assertEquals(2, config.getAgents().get(1).getMaxConsecutiveErrors());
    }

    @Test
    @DisplayName("a non-positive agent.maxConsecutiveErrors is rejected")
    void invalidAgentErrorThresholdIsRejected() {
        Properties properties = minimalProperties();
        properties.setProperty("agent.maxConsecutiveErrors", "0");

        assertThrows(ConfigException.class,
                () -> ConfigLoader.fromProperties(properties, null));
    }

    @Test
    @DisplayName("market snapshot switches are parsed")
    void marketSnapshotOptionsAreParsed() {
        Properties properties = minimalProperties();
        properties.setProperty("market.snapshot.enabled", "false");
        properties.setProperty("market.snapshot.interval", "0");

        AppConfig config = ConfigLoader.fromProperties(properties, null);

        assertFalse(config.isMarketSnapshotEnabled());
        assertEquals(0, config.getMarketSnapshotInterval());
    }

    @Test
    @DisplayName("global mean-reversion, RSI, grid and market-maker parameters are cached")
    void strategyParametersAreParsed() {
        Properties properties = minimalProperties();
        properties.setProperty("strategy.mean.reversion.window", "5");
        properties.setProperty("strategy.mean.reversion.threshold.percent", "3.5");
        properties.setProperty("strategy.rsi.period", "9");
        properties.setProperty("strategy.rsi.overbought", "75");
        properties.setProperty("strategy.rsi.oversold", "25");
        properties.setProperty("strategy.grid.step.percent", "1.5");
        properties.setProperty("strategy.grid.quantity", "200");
        properties.setProperty("strategy.grid.max.levels", "4");
        properties.setProperty("strategy.market.maker.spread.percent", "0.5");
        properties.setProperty("strategy.market.maker.quantity", "300");
        properties.setProperty("strategy.market.maker.requote.ticks", "2");

        AppConfig config = ConfigLoader.fromProperties(properties, null);
        StrategyParameters parameters = config.getAgents().get(0).getStrategyParameters();

        assertEquals(5, parameters.getMeanReversionWindow());
        assertEquals(3.5, parameters.getMeanReversionThresholdPercent(), 1e-9);
        assertEquals(9, parameters.getRsiPeriod());
        assertEquals(75.0, parameters.getRsiOverbought(), 1e-9);
        assertEquals(25.0, parameters.getRsiOversold(), 1e-9);
        assertEquals(1.5, parameters.getGridStepPercent(), 1e-9);
        assertEquals(200, parameters.getGridQuantity());
        assertEquals(4, parameters.getGridMaxLevels());
        assertEquals(0.5, parameters.getMarketMakerSpreadPercent(), 1e-9);
        assertEquals(300, parameters.getMarketMakerQuantity());
        assertEquals(2, parameters.getMarketMakerRequoteTicks());
    }

    @Test
    @DisplayName("per-agent strategy parameters override the global values")
    void perAgentStrategyParametersOverrideGlobals() {
        Properties properties = minimalProperties();
        properties.setProperty("strategy.rsi.period", "14");
        properties.setProperty("agent.Human_1.strategy.rsi.period", "7");
        properties.setProperty("agent.Human_1.strategy.mean.reversion.window", "20");
        properties.setProperty("agent.Human_1.strategy.grid.quantity", "200");
        properties.setProperty("agent.Human_1.strategy.market.maker.requote.ticks", "5");

        AppConfig config = ConfigLoader.fromProperties(properties, null);
        StrategyParameters parameters = config.getAgents().get(0).getStrategyParameters();

        assertEquals(7, parameters.getRsiPeriod());
        assertEquals(20, parameters.getMeanReversionWindow());
        assertEquals(200, parameters.getGridQuantity());
        assertEquals(5, parameters.getMarketMakerRequoteTicks());
    }

    @Test
    @DisplayName("an RSI oversold threshold at or above overbought is rejected")
    void invalidRsiThresholdsAreRejected() {
        Properties properties = minimalProperties();
        properties.setProperty("strategy.rsi.overbought", "30");
        properties.setProperty("strategy.rsi.oversold", "70");

        assertThrows(ConfigException.class,
                () -> ConfigLoader.fromProperties(properties, null));
    }

    @Test
    @DisplayName("a grid quantity that is not a 100-share multiple is rejected")
    void invalidGridQuantityIsRejected() {
        Properties properties = minimalProperties();
        properties.setProperty("strategy.grid.quantity", "150");

        assertThrows(ConfigException.class,
                () -> ConfigLoader.fromProperties(properties, null));
    }

    @Test
    @DisplayName("a non-positive market-maker spread is rejected")
    void invalidMarketMakerSpreadIsRejected() {
        Properties properties = minimalProperties();
        properties.setProperty("strategy.market.maker.spread.percent", "0");

        assertThrows(ConfigException.class,
                () -> ConfigLoader.fromProperties(properties, null));
    }

    @Test
    @DisplayName("global risk parameters are parsed once into every AgentConfig")
    void riskConfigurationIsParsed() {
        Properties properties = minimalProperties();
        properties.setProperty("risk.enabled", "true");
        properties.setProperty("risk.max.total.position.percent", "70");
        properties.setProperty("risk.max.symbol.position.percent", "25");
        properties.setProperty("risk.stop.loss.percent", "6");
        properties.setProperty("risk.cooldown.ticks", "3");
        properties.setProperty("risk.max.fills.per.window", "5");
        properties.setProperty("risk.fill.window.ticks", "20");

        AppConfig config = ConfigLoader.fromProperties(properties, null);
        AgentConfig agent = config.getAgents().get(0);

        assertTrue(agent.isRiskEnabled());
        assertEquals(70.0, agent.getRiskConfig().getMaxTotalPositionPercent(), 1e-9);
        assertEquals(25.0, agent.getRiskConfig().getMaxSymbolPositionPercent(), 1e-9);
        assertEquals(6.0, agent.getRiskConfig().getStopLossPercent(), 1e-9);
        assertEquals(3, agent.getRiskConfig().getCooldownTicks());
        assertEquals(5, agent.getRiskConfig().getMaxFillsPerWindow());
        assertEquals(20, agent.getRiskConfig().getFillWindowTicks());
    }

    @Test
    @DisplayName("risk(base) enables the decorator even when the global switch is off")
    void riskExpressionForcesTheDecorator() {
        Properties properties = minimalProperties();
        properties.setProperty("risk.enabled", "false");
        properties.setProperty("agent.human.strategies", "risk(momentum)");

        AppConfig config = ConfigLoader.fromProperties(properties, null);
        AgentConfig agent = config.getAgents().get(0);

        assertEquals("momentum", agent.getStrategyName());
        assertTrue(agent.isRiskEnabled());
    }

    @Test
    @DisplayName("per-agent risk switches override the global default, explicit risk(...) wins")
    void perAgentRiskSwitchOverridesGlobal() {
        Properties properties = minimalProperties();
        properties.setProperty("agent.human.count", "3");
        properties.setProperty("agent.human.strategies", "random,risk(random),random");
        properties.setProperty("risk.enabled", "true");
        properties.setProperty("agent.Human_1.risk.enabled", "false");

        AppConfig config = ConfigLoader.fromProperties(properties, null);

        assertFalse(config.getAgents().get(0).isRiskEnabled(),
                "per-agent false should disable the global default");
        assertTrue(config.getAgents().get(1).isRiskEnabled(),
                "an explicit risk(...) must win over the per-agent false");
        assertTrue(config.getAgents().get(2).isRiskEnabled());
    }

    @Test
    @DisplayName("an invalid risk percentage is rejected")
    void invalidRiskPercentageIsRejected() {
        Properties properties = minimalProperties();
        properties.setProperty("risk.max.total.position.percent", "150");

        assertThrows(ConfigException.class,
                () -> ConfigLoader.fromProperties(properties, null));
    }

    @Test
    @DisplayName("nested risk(risk(...)) is rejected")
    void nestedRiskExpressionIsRejected() {
        Properties properties = minimalProperties();
        properties.setProperty("agent.human.strategies", "risk(risk(random))");

        assertThrows(ConfigException.class,
                () -> ConfigLoader.fromProperties(properties, null));
    }

    @Test
    @DisplayName("compact LLM snapshot options are parsed")
    void compactLlmSnapshotOptionsAreParsed() {
        Properties properties = minimalProperties();
        properties.setProperty("llm.snapshot.compact", "true");
        properties.setProperty("llm.snapshot.top.gainers", "3");

        AppConfig config = ConfigLoader.fromProperties(properties, null);

        assertTrue(config.isCompactLlmSnapshot());
        assertEquals(3, config.getLlmTopGainers());
    }

    @Test
    @DisplayName("a non-positive top-gainer limit is rejected")
    void invalidTopGainersIsRejected() {
        Properties properties = minimalProperties();
        properties.setProperty("llm.snapshot.top.gainers", "0");

        assertThrows(ConfigException.class,
                () -> ConfigLoader.fromProperties(properties, null));
    }

    @Test
    @DisplayName("per-agent decision intervals and an explicit override are parsed")
    void agentDecisionIntervalsAreParsed() {
        Properties properties = minimalProperties();
        properties.setProperty("agent.human.count", "2");
        properties.setProperty("agent.human.decide.interval.ticks", "3,4");
        properties.setProperty("agent.Human_1.decide.interval.ticks", "5");

        AppConfig config = ConfigLoader.fromProperties(properties, null);

        assertEquals(5, config.getAgents().get(0).getDecideIntervalTick());
        assertEquals(4, config.getAgents().get(1).getDecideIntervalTick());
    }

    @Test
    @DisplayName("an invalid decision interval is rejected")
    void invalidDecisionIntervalIsRejected() {
        Properties properties = minimalProperties();
        properties.setProperty("agent.human.decide.interval.ticks", "0");

        assertThrows(ConfigException.class,
                () -> ConfigLoader.fromProperties(properties, null));
    }

    @Test
    @DisplayName("per-agent cancel flags override the global default")
    void perAgentCancelFlagsOverrideGlobal() {
        Properties properties = minimalProperties();
        properties.setProperty("agent.human.count", "2");
        properties.setProperty("strategy.cancel.before.decide", "true");
        properties.setProperty("agent.Human_1.cancelBeforeDecide", "false");
        properties.setProperty("agent.Human_2.cancel.before.decide", "true");

        AppConfig config = ConfigLoader.fromProperties(properties, null);

        assertFalse(config.getAgents().get(0).isCancelBeforeDecide());
        assertTrue(config.getAgents().get(1).isCancelBeforeDecide());
    }

    @Test
    @DisplayName("cancel-before-decide and the automatic black-swan plan are parsed")
    void cancelSwitchAndBlackSwanAreParsed() {
        Properties properties = minimalProperties();
        properties.setProperty("strategy.cancel.before.decide", "true");
        properties.setProperty("blackswan.tick", "5");
        properties.setProperty("blackswan.symbol", "AAPL");
        properties.setProperty("blackswan.change.percent", "-9.5");

        AppConfig config = ConfigLoader.fromProperties(properties, null);

        assertTrue(config.isCancelBeforeDecide());
        assertEquals(1, config.getBlackSwanPlans().size());
        assertEquals(5, config.getBlackSwanPlan().getTick());
        assertEquals("AAPL", config.getBlackSwanPlan().getSymbol());
        assertEquals(-9.5, config.getBlackSwanPlan().getChangePercent(), 1e-9);
    }

    @Test
    @DisplayName("multiple black-swan events are parsed and cached")
    void multipleBlackSwanEventsAreParsed() {
        Properties properties = minimalProperties();
        properties.setProperty("blackswan.events", "5:AAPL:-8,12:ALL:-3.5");

        AppConfig config = ConfigLoader.fromProperties(properties, null);

        assertEquals(2, config.getBlackSwanPlans().size());
        assertEquals(5, config.getBlackSwanPlans().get(0).getTick());
        assertEquals("AAPL", config.getBlackSwanPlans().get(0).getSymbol());
        assertEquals(-8.0, config.getBlackSwanPlans().get(0).getChangePercent(), 1e-9);
        assertEquals(12, config.getBlackSwanPlans().get(1).getTick());
        assertEquals(null, config.getBlackSwanPlans().get(1).getSymbol());
        assertEquals(-3.5, config.getBlackSwanPlans().get(1).getChangePercent(), 1e-9);
    }

    @Test
    @DisplayName("a black-swan symbol on an unknown stock is rejected")
    void blackSwanUnknownSymbolIsRejected() {
        Properties properties = minimalProperties();
        properties.setProperty("blackswan.tick", "5");
        properties.setProperty("blackswan.symbol", "MSFT");
        properties.setProperty("blackswan.change.percent", "-9.5");

        assertThrows(ConfigException.class,
                () -> ConfigLoader.fromProperties(properties, null));
    }

    @Test
    @DisplayName("a zero black-swan change is rejected when the event is enabled")
    void blackSwanZeroChangeIsRejected() {
        Properties properties = minimalProperties();
        properties.setProperty("blackswan.tick", "5");
        properties.setProperty("blackswan.change.percent", "0");

        assertThrows(ConfigException.class,
                () -> ConfigLoader.fromProperties(properties, null));
    }

    @Test
    @DisplayName("strategies are assigned round-robin")
    void strategiesAreAssignedRoundRobin() {
        Properties properties = minimalProperties();
        properties.setProperty("agent.human.count", "3");
        properties.setProperty("agent.human.strategies", "random,momentum");

        AppConfig config = ConfigLoader.fromProperties(properties, null);

        assertEquals("random", config.getAgents().get(0).getStrategyName());
        assertEquals("momentum", config.getAgents().get(1).getStrategyName());
        assertEquals("random", config.getAgents().get(2).getStrategyName());
    }

    @Test
    @DisplayName("a missing price is rejected with a helpful message")
    void missingPriceIsRejected() {
        Properties properties = minimalProperties();
        properties.remove("AAPL");

        ConfigException ex = assertThrows(ConfigException.class,
                () -> ConfigLoader.fromProperties(properties, null));
        assertTrue(ex.getMessage().contains("AAPL"));
    }

    @Test
    @DisplayName("an opening position that costs more than the balance is rejected")
    void tooExpensiveHoldingsAreRejected() {
        Properties properties = minimalProperties();
        properties.setProperty("agent.human.count", "1");
        properties.setProperty("agent.human.initial.balance", "100.00");
        properties.setProperty("agent.initial.shares", "AAPL:50");

        ConfigException ex = assertThrows(ConfigException.class,
                () -> ConfigLoader.fromProperties(properties, null));
        assertTrue(ex.getMessage().contains("initial balance"));
    }

    @Test
    @DisplayName("an unknown stock in the opening position is rejected")
    void unknownHoldingSymbolIsRejected() {
        Properties properties = minimalProperties();
        properties.setProperty("agent.initial.shares", "MSFT:1");

        assertThrows(ConfigException.class,
                () -> ConfigLoader.fromProperties(properties, null));
    }

    @Test
    @DisplayName("malformed share entries are rejected")
    void malformedSharesAreRejected() {
        Properties properties = minimalProperties();
        properties.setProperty("agent.initial.shares", "AAPL-50");

        assertThrows(ConfigException.class,
                () -> ConfigLoader.fromProperties(properties, null));
    }

    @Test
    @DisplayName("the ST flag and the day length are parsed")
    void stFlagAndDayLengthAreParsed() {
        Properties properties = minimalProperties();
        properties.setProperty("AAPL.st", "true");
        properties.setProperty("simulation.ticks.per.day", "5");

        AppConfig config = ConfigLoader.fromProperties(properties, null);

        assertTrue(config.isStStock("AAPL"));
        assertEquals(5, config.getTicksPerDay());
    }

    @Test
    @DisplayName("an ST flag for an unknown stock is rejected")
    void unknownStSymbolIsRejected() {
        Properties properties = minimalProperties();
        properties.setProperty("MSFT.st", "true");

        ConfigException ex = assertThrows(ConfigException.class,
                () -> ConfigLoader.fromProperties(properties, null));
        assertTrue(ex.getMessage().contains("MSFT"));
    }

    @Test
    @DisplayName("an invalid fee rate is rejected")
    void invalidFeeRateIsRejected() {
        Properties properties = minimalProperties();
        properties.setProperty("fee.commission.rate", "1.5");

        assertThrows(ConfigException.class,
                () -> ConfigLoader.fromProperties(properties, null));
    }

    @Test
    @DisplayName("a malformed ticks-per-day value is rejected")
    void malformedTicksPerDayIsRejected() {
        Properties properties = minimalProperties();
        properties.setProperty("simulation.ticks.per.day", "0");

        assertThrows(ConfigException.class,
                () -> ConfigLoader.fromProperties(properties, null));
    }

    @Test
    @DisplayName("a UTF-8 BOM written by Windows editors does not break the first key")
    void utf8BomIsTolerated(@TempDir Path directory) throws IOException {
        Path file = directory.resolve("config.properties");
        String content = """
                \uFEFFstocks=AAPL
                AAPL=100.00
                agent.human.count=1
                agent.human.initial.balance=10000.00
                agent.ai.count=0
                """;
        Files.writeString(file, content, StandardCharsets.UTF_8);

        AppConfig config = ConfigLoader.load(file);

        assertEquals(1, config.getAgents().size());
        assertEquals(100.00, config.getStocks().get("AAPL"), 1e-9);
    }

    @Test
    @DisplayName("generic strategy parameters are layered: agent override beats global")
    void genericStrategyParametersAreLayered() {
        Properties properties = minimalProperties();
        properties.setProperty("strategy.ma.short", "5");
        properties.setProperty("strategy.ma.long", "20");
        properties.setProperty("strategy.buy.threshold", "0.02");
        properties.setProperty("agent.Human_1.strategy.ma.short", "3");

        AppConfig config = ConfigLoader.fromProperties(properties, null);
        AgentConfig agent = config.getAgents().get(0);

        assertEquals(3, agent.getIntParam("ma.short", 99));
        assertEquals(20, agent.getIntParam("ma.long", 99));
        assertEquals(0.02, agent.getDoubleParam("buy.threshold", 0.0), 1e-12);
        assertEquals("5", agent.getGlobalStrategyParams().get("ma.short"));
        assertEquals("3", agent.getAgentStrategyParams().get("ma.short"));
        assertEquals("3", agent.getStrategyParams().get("ma.short"));
        assertEquals("20", agent.getEffectiveStrategyParams().get("ma.long"));
    }

    @Test
    @DisplayName("agent.human.ids=agent01 renames the single human agent")
    void singleCustomAgentIdIsUsed() {
        Properties properties = minimalProperties();
        properties.setProperty("agent.human.ids", "agent01");

        AppConfig config = ConfigLoader.fromProperties(properties, null);

        assertEquals("agent01", config.getAgents().get(0).getId());
        assertEquals(AgentType.HUMAN, config.getAgents().get(0).getType());
    }

    @Test
    @DisplayName("without agent ids the legacy Human_1 name is kept")
    void defaultAgentIdRemainsHuman1() {
        AppConfig config = ConfigLoader.fromProperties(minimalProperties(), null);

        assertEquals("Human_1", config.getAgents().get(0).getId());
    }

    @Test
    @DisplayName("an agent without its own override inherits the global strategy value")
    void agentWithoutOverrideInheritsGlobalValue() {
        Properties properties = minimalProperties();
        properties.setProperty("agent.human.count", "2");
        properties.setProperty("strategy.ma.short", "5");
        properties.setProperty("agent.Human_1.strategy.ma.short", "3");

        AppConfig config = ConfigLoader.fromProperties(properties, null);

        assertEquals(3, config.getAgents().get(0).getIntParam("ma.short", 0));
        assertEquals(5, config.getAgents().get(1).getIntParam("ma.short", 0));
    }

    @Test
    @DisplayName("optional agent.ids allow the example agent01 overrides")
    void customAgentIdsCanBeTargeted() {
        Properties properties = minimalProperties();
        properties.setProperty("agent.human.count", "2");
        properties.setProperty("agent.human.ids", "agent01,agent02");
        properties.setProperty("agent.agent01.strategy.ma.short", "4");
        properties.setProperty("agent.agent02.strategy.ma.long", "12");

        AppConfig config = ConfigLoader.fromProperties(properties, null);

        assertEquals("agent01", config.getAgents().get(0).getId());
        assertEquals("agent02", config.getAgents().get(1).getId());
        assertEquals(4, config.getAgents().get(0).getIntParam("ma.short", 0));
        assertEquals(12, config.getAgents().get(1).getIntParam("ma.long", 0));
    }

    @Test
    @DisplayName("agent.ids and agent.count must describe the same number of agents")
    void agentIdAndCountMismatchIsRejected() {
        Properties properties = minimalProperties();
        properties.setProperty("agent.human.count", "2");
        properties.setProperty("agent.human.ids", "agent01");

        ConfigException ex = assertThrows(ConfigException.class,
                () -> ConfigLoader.fromProperties(properties, null));
        assertTrue(ex.getMessage().contains("agent.human.ids"), ex.getMessage());
    }

    @Test
    @DisplayName("duplicate agent.ids are rejected")
    void duplicateAgentIdsAreRejected() {
        Properties properties = minimalProperties();
        properties.setProperty("agent.human.count", "2");
        properties.setProperty("agent.human.ids", "agent01,agent01");

        assertThrows(ConfigException.class,
                () -> ConfigLoader.fromProperties(properties, null));
    }

    @Test
    @DisplayName("an override for an unknown agent id is rejected")
    void unknownAgentOverrideIsRejected() {
        Properties properties = minimalProperties();
        properties.setProperty("agent.unknown.strategy.ma.short", "3");

        ConfigException ex = assertThrows(ConfigException.class,
                () -> ConfigLoader.fromProperties(properties, null));
        assertTrue(ex.getMessage().contains("unknown agent"), ex.getMessage());
    }

    @Test
    @DisplayName("reducing the LLM count ignores extra shipped profiles")
    void unusedLlmProfilesAreIgnored() {
        Properties properties = minimalProperties();
        properties.setProperty("trader.manual.count", "1");
        properties.setProperty("trader.llm.count", "2");
        properties.setProperty("agent.LLM_5.strategy.llm.model", "unused-model");

        AppConfig config = ConfigLoader.fromProperties(properties, null);

        assertEquals(2, config.getAgents().stream()
                .filter(a -> a.getTraderType() == com.trading.model.TraderType.LLM).count());
    }

    private static Properties minimalProperties() {
        Properties properties = new Properties();
        properties.setProperty("stocks", "AAPL");
        properties.setProperty("AAPL", "100.00");
        properties.setProperty("agent.human.count", "1");
        properties.setProperty("agent.human.initial.balance", "10000.00");
        properties.setProperty("agent.ai.count", "0");
        return properties;
    }
}
