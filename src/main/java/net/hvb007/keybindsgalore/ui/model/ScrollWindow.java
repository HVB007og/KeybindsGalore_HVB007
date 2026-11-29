package net.hvb007.keybindsgalore.ui.model;

import java.util.List;
import java.util.Objects;

/**
 * Variable-height scroll math for a vertical list.
 *
 * <p>Items may have different heights (the conflict inspector's rows grow with the number of
 * actions on a key), so positions are built as a running prefix sum and every query works in
 * content coordinates that are translated by the current scroll offset. Pure and Minecraft-free so
 * the scroll and reveal behaviour can be unit-tested without launching the game.
 */
public final class ScrollWindow {
    private final int[] tops;
    private final int[] heights;
    private final int spacing;
    private final int viewportHeight;

    public ScrollWindow(List<Integer> itemHeights, int spacing, int viewportHeight) {
        Objects.requireNonNull(itemHeights, "itemHeights");
        if (spacing < 0 || viewportHeight < 0) {
            throw new IllegalArgumentException("spacing and viewportHeight must not be negative");
        }
        this.spacing = spacing;
        this.viewportHeight = viewportHeight;
        this.tops = new int[itemHeights.size()];
        this.heights = new int[itemHeights.size()];
        int top = 0;
        for (int i = 0; i < itemHeights.size(); i++) {
            int height = itemHeights.get(i);
            if (height < 0) {
                throw new IllegalArgumentException("item height must not be negative");
            }
            this.heights[i] = height;
            this.tops[i] = top;
            top += height + spacing;
        }
    }

    public int size() {
        return heights.length;
    }

    public int height(int index) {
        return heights[index];
    }

    /** Total height of all items plus the trailing gaps between them. */
    public int contentHeight() {
        return size() == 0 ? 0 : tops[size() - 1] + heights[size() - 1];
    }

    public int maxScroll() {
        return Math.max(0, contentHeight() - viewportHeight);
    }

    public int clamp(int scroll) {
        return Math.max(0, Math.min(maxScroll(), scroll));
    }

    /** Y position of an item's top edge within the viewport, already offset by the scroll. */
    public int topOnScreen(int index, int scroll) {
        return tops[index] - clamp(scroll);
    }

    /**
     * Returns the smallest scroll offset that makes {@code index} fully visible, moving as little
     * as possible. Used to follow a keyboard highlight as it moves off the top or bottom edge.
     */
    public int scrollToReveal(int index, int scroll) {
        int current = clamp(scroll);
        int top = tops[index];
        int height = heights[index];
        if (top < current) {
            return top;
        }
        if (top + height > current + viewportHeight) {
            return Math.max(0, top + height - viewportHeight);
        }
        return current;
    }
}
