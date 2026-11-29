package net.hvb007.keybindsgalore.ui.model;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ScrollWindowTest {

    @Test
    void computesContentHeightFromPrefixSums() {
        ScrollWindow window = new ScrollWindow(List.of(10, 20, 30), 4, 40);
        assertEquals(68, window.contentHeight());
        assertEquals(28, window.maxScroll());
    }

    @Test
    void clampsScrollIntoViewportRange() {
        ScrollWindow window = new ScrollWindow(List.of(10, 20, 30), 4, 40);
        assertEquals(0, window.clamp(-5));
        assertEquals(28, window.clamp(100));
        assertEquals(15, window.clamp(15));
    }

    @Test
    void topOnScreenOffsetsByClampedScroll() {
        ScrollWindow window = new ScrollWindow(List.of(10, 20, 30), 4, 40);
        assertEquals(38, window.topOnScreen(2, 0));
        assertEquals(28, window.topOnScreen(2, 10));
        assertEquals(10, window.topOnScreen(2, 28));
    }

    @Test
    void revealsItemHiddenBelowTheViewport() {
        ScrollWindow window = new ScrollWindow(List.of(10, 20, 30), 4, 40);
        assertEquals(28, window.scrollToReveal(2, 0));
    }

    @Test
    void revealsItemHiddenAboveTheViewport() {
        ScrollWindow window = new ScrollWindow(List.of(10, 20, 30), 4, 40);
        assertEquals(0, window.scrollToReveal(0, 28));
    }

    @Test
    void leavesVisibleItemUntouched() {
        ScrollWindow window = new ScrollWindow(List.of(10, 20, 30), 4, 40);
        assertEquals(0, window.scrollToReveal(1, 0));
        assertEquals(14, window.scrollToReveal(1, 28));
    }

    @Test
    void emptyListHasNoScroll() {
        ScrollWindow window = new ScrollWindow(List.of(), 4, 40);
        assertEquals(0, window.contentHeight());
        assertEquals(0, window.maxScroll());
    }

    @Test
    void rejectsNegativeDimensions() {
        assertThrows(IllegalArgumentException.class, () -> new ScrollWindow(List.of(-1), 4, 40));
        assertThrows(IllegalArgumentException.class, () -> new ScrollWindow(List.of(1), -1, 40));
        assertThrows(IllegalArgumentException.class, () -> new ScrollWindow(List.of(1), 4, -1));
    }
}
