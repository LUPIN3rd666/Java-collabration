package com.trading.ui.javafx.model;

import com.trading.model.AgentType;
import com.trading.model.TraderKind;
import com.trading.simulation.Agent;
import com.trading.simulation.LeaderboardRow;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.SortedList;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Comparator;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The leaderboard uses ObservableList + SortedList; this test covers the
 * sortable-table path without starting the JavaFX toolkit.
 */
class LeaderboardSortTest {

    private static LeaderboardRow row(String id, TraderKind kind, double equity) {
        return new LeaderboardRow(0, id, kind == TraderKind.MANUAL
                ? AgentType.HUMAN : AgentType.AI, kind, "grid",
                equity, equity / 2, equity / 2, 0.0,
                0.0, 0.0, 0.0, 0.0, 0, 0, 0, Agent.Status.NORMAL);
    }

    @Test
    @DisplayName("clicking a numeric header can sort by equity descending")
    void sortedListSortsByEquity() {
        ObservableList<LeaderboardRow> source = FXCollections.observableArrayList(
                row("H", TraderKind.MANUAL, 100.0),
                row("S", TraderKind.STRATEGY, 300.0),
                row("L", TraderKind.LLM, 200.0));
        SortedList<LeaderboardRow> sorted = new SortedList<>(source);
        sorted.setComparator(Comparator.comparingDouble(LeaderboardRow::getEquity).reversed());

        assertEquals("S", sorted.get(0).getAgentId());
        assertEquals("L", sorted.get(1).getAgentId());
        assertEquals("H", sorted.get(2).getAgentId());
    }

    @Test
    @DisplayName("sorting stays stable when the underlying list refreshes")
    void refreshKeepsSortOrder() {
        ObservableList<LeaderboardRow> source = FXCollections.observableArrayList(
                row("A", TraderKind.STRATEGY, 10.0),
                row("B", TraderKind.STRATEGY, 30.0));
        SortedList<LeaderboardRow> sorted = new SortedList<>(source);
        sorted.setComparator(Comparator.comparingDouble(LeaderboardRow::getEquity));

        source.setAll(row("C", TraderKind.STRATEGY, 20.0),
                row("D", TraderKind.STRATEGY, 40.0));

        assertEquals("C", sorted.get(0).getAgentId());
        assertEquals("D", sorted.get(1).getAgentId());
    }
}
