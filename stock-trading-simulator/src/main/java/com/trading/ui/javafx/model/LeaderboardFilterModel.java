package com.trading.ui.javafx.model;

import com.trading.model.TraderKind;
import com.trading.simulation.LeaderboardRow;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Multi-select trader-kind filter for the leaderboard.
 *
 * <p>Pure Java so the filter can be unit-tested without starting JavaFX.
 * The controller adapts {@link #test(LeaderboardRow)} to a
 * {@code FilteredList}.</p>
 */
public final class LeaderboardFilterModel {

    private final EnumSet<TraderKind> selected;

    public LeaderboardFilterModel() {
        this.selected = EnumSet.allOf(TraderKind.class);
    }

    public void setSelected(Collection<TraderKind> kinds) {
        selected.clear();
        if (kinds != null) {
            selected.addAll(kinds);
        }
    }

    public void select(TraderKind kind, boolean on) {
        if (on) {
            selected.add(kind);
        } else {
            selected.remove(kind);
        }
    }

    public boolean isSelected(TraderKind kind) {
        return selected.contains(kind);
    }

    public Set<TraderKind> getSelected() {
        return selected.isEmpty() ? Set.of() : EnumSet.copyOf(selected);
    }

    public boolean isEmptySelection() {
        return selected.isEmpty();
    }

    public boolean test(LeaderboardRow row) {
        return row != null && selected.contains(row.getTraderKind());
    }

    public List<LeaderboardRow> filter(List<LeaderboardRow> rows) {
        List<LeaderboardRow> result = new ArrayList<>();
        for (LeaderboardRow row : rows) {
            if (test(row)) {
                result.add(row);
            }
        }
        return result;
    }
}
