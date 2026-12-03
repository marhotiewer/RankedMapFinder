package io.github.marhotiewer.gui;

import io.github.marhotiewer.Category;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class AppStateTest {

    @Test
    void filterChangesAreReportedOnce() {
        AppState state = new AppState();
        List<AppState.Change> changes = new ArrayList<>();
        state.addListener(changes::add);
        state.setFilter(7, 9, true, false, "tech");
        state.setFilter(7, 9, true, false, "tech"); // nothing new
        state.setFilter(Double.NaN, Double.NaN, true, false, "tech");
        state.setFilter(Double.NaN, Double.NaN, true, false, "tech");
        assertEquals(List.of(AppState.Change.FILTER, AppState.Change.FILTER), changes);
    }

    @Test
    void withoutAPlayerTheFilterLetsEverythingThrough() {
        AppState state = new AppState();
        Category.Filter f = state.filter();
        assertEquals(0, f.minStars());
        assertTrue(f.maxStars() >= 20);
        state.setFilter(6, 8, false, false, "");
        assertEquals(6, state.filter().minStars());
        assertEquals(8, state.filter().maxStars());
    }

    @Test
    void hidingAndShowingMaps() {
        AppState state = new AppState();
        state.toggleHidden(List.of("a", "b"), true);
        assertTrue(state.isHidden("a"));
        assertEquals(Set.of("a", "b"), state.filter().hidden());
        state.toggleHidden(List.of("a"), false);
        assertEquals(Set.of("b"), state.hidden());
    }
}
