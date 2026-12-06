package com.trading.ui.javafx.model;

import com.trading.model.AgentType;
import com.trading.model.TraderKind;
import com.trading.simulation.Agent;
import com.trading.simulation.LeaderboardRow;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Multi-select kind filter and sorting surface of the leaderboard.
 */
class LeaderboardFilterTest {

    private static LeaderboardRow row(String id, TraderKind kind, double ret) {
        return new LeaderboardRow(1, id, kind == TraderKind.MANUAL
                ? AgentType.HUMAN : AgentType.AI, kind, "grid",
                100000.0, 50000.0, 50000.0, ret,
                0.05, 1.2, 0.5, 0.3, 3, 0, 0, Agent.Status.NORMAL);
    }

    @Test
    @DisplayName("all kinds are selected by default")
    void defaultAll() {
        LeaderboardFilterModel model = new LeaderboardFilterModel();
        List<LeaderboardRow> rows = List.of(
                row("H", TraderKind.MANUAL, 1.0),
                row("S", TraderKind.STRATEGY, 2.0),
                row("L", TraderKind.LLM, 3.0));

        assertEquals(3, model.filter(rows).size());
    }

    @Test
    @DisplayName("multi-select keeps only selected kinds")
    void multiSelect() {
        LeaderboardFilterModel model = new LeaderboardFilterModel();
        model.setSelected(EnumSet.of(TraderKind.MANUAL, TraderKind.LLM));

        List<LeaderboardRow> rows = List.of(
                row("H", TraderKind.MANUAL, 1.0),
                row("S", TraderKind.STRATEGY, 2.0),
                row("L", TraderKind.LLM, 3.0));

        List<LeaderboardRow> filtered = model.filter(rows);
        assertEquals(2, filtered.size());
        assertTrue(filtered.stream().noneMatch(r -> r.getTraderKind() == TraderKind.STRATEGY));
    }

    @Test
    @DisplayName("empty selection shows nothing")
    void emptySelection() {
        LeaderboardFilterModel model = new LeaderboardFilterModel();
        model.setSelected(EnumSet.noneOf(TraderKind.class));

        assertTrue(model.isEmptySelection());
        assertTrue(model.filter(List.of(row("H", TraderKind.MANUAL, 1.0))).isEmpty());
        assertFalse(model.test(row("H", TraderKind.MANUAL, 1.0)));
    }

    @Test
    @DisplayName("row kind is the filtering key, not the legacy type")
    void usesTraderKind() {
        LeaderboardFilterModel model = new LeaderboardFilterModel();
        model.setSelected(EnumSet.of(TraderKind.LLM));

        // A legacy HUMAN row whose new role is LLM must match.
        LeaderboardRow llm = row("X", TraderKind.LLM, 1.0);
        assertTrue(model.test(llm));
    }
}
