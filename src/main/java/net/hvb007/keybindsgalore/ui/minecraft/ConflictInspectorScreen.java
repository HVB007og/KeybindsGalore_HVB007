package net.hvb007.keybindsgalore.ui.minecraft;

import com.mojang.blaze3d.platform.InputConstants;
import net.hvb007.keybindsgalore.KeybindManager;
import net.hvb007.keybindsgalore.KeybindsGalore;
import net.hvb007.keybindsgalore.SelectorKeyBindings;
import net.hvb007.keybindsgalore.core.ResolutionReason;
import net.hvb007.keybindsgalore.ui.model.ConflictInputActions;
import net.hvb007.keybindsgalore.ui.model.ConflictSelectionModel;
import net.hvb007.keybindsgalore.ui.model.ScrollWindow;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The Conflict Inspector: every conflict across every key at once, with the resolved owner and
 * why it won. A row opens that key's resolution flow, so it is a map over the conflict table
 * rather than a reactive popup for the one key the player happened to press.
 */
public class ConflictInspectorScreen extends Screen {

    private static final int LIST_LEFT = 20;
    private static final int LIST_TOP = 42;
    private static final int ROW_PADDING = 6;
    private static final int ACTION_INDENT = 12;
    private static final int SCROLLBAR_WIDTH = 4;
    private static final int SCROLL_STEP_PX = 24;
    private static final int PANEL_COLOR = 0x50000000;
    private static final int PANEL_SELECTED_COLOR = 0x80303030;
    private static final int TEXT_COLOR = 0xFFFFFFFF;
    private static final int MUTED_COLOR = 0xFFAAAAAA;
    private static final int WINNER_COLOR = 0xFF55FF55;
    private static final int KEY_COLOR = 0xFFEED202;

    private record Row(
            InputConstants.Key key,
            ConflictActionPresentation presentation,
            int winnerIndex,
            ResolutionReason reason) {
    }

    private final Screen parent;
    private final List<Row> rows = new ArrayList<>();
    private final ConflictSelectionModel<Row> selection;
    private final ConflictInputActions input;

    private ScrollWindow scrollWindow;
    private int scroll;
    private int listRight;
    private int listBottom;

    public ConflictInspectorScreen(Screen parent) {
        super(Component.translatable("title.keybindsgalore.inspector"));
        this.parent = parent;
        buildRows();
        this.selection = new ConflictSelectionModel<>(rows);
        this.input = new ConflictInputActions(selection);
    }

    @Override
    protected void init() {
        super.init();
        this.listRight = width - LIST_LEFT;
        this.listBottom = height - 30;
        this.scrollWindow = new ScrollWindow(rowHeights(), 4, listBottom - LIST_TOP);
        this.scroll = 0;
        this.selection.select(rows.isEmpty() ? -1 : 0);
    }

    private void buildRows() {
        rows.clear();
        List<InputConstants.Key> keys = new ArrayList<>(KeybindManager.conflictTable.keySet());
        keys.sort(Comparator.comparing(InputConstants.Key::getName));
        for (InputConstants.Key key : keys) {
            List<KeyMapping> conflicts = KeybindManager.getConflicts(key);
            if (conflicts == null || conflicts.isEmpty()) {
                continue;
            }
            KeybindManager.PriorityResolution resolution = KeybindManager.resolvePriority(key);
            int winnerIndex = -1;
            ResolutionReason reason = ResolutionReason.NONE;
            if (resolution != null) {
                winnerIndex = conflicts.indexOf(resolution.winner());
                reason = resolution.reason();
            }
            rows.add(new Row(key, new ConflictActionPresentation(conflicts, KeybindsGalore.customDataManager),
                    winnerIndex, reason));
        }
    }

    private List<Integer> rowHeights() {
        List<Integer> heights = new ArrayList<>(rows.size());
        int line = font.lineHeight;
        for (Row row : rows) {
            heights.add(ROW_PADDING * 2 + line + row.presentation.size() * line);
        }
        return heights;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
        super.extractRenderState(context, mouseX, mouseY, delta);
        context.fill(0, 0, width, height, 0x90000000);
        context.centeredText(font, getTitle(), width / 2, 20, TEXT_COLOR);

        if (rows.isEmpty()) {
            context.centeredText(font, Component.translatable("text.keybindsgalore.inspector.empty"),
                    width / 2, height / 2, MUTED_COLOR);
            return;
        }

        for (int i = 0; i < rows.size(); i++) {
            int top = LIST_TOP + scrollWindow.topOnScreen(i, scroll);
            int height = scrollWindow.height(i);
            if (top + height < LIST_TOP || top > listBottom) {
                continue;
            }
            renderRow(context, i, top, height);
        }

        if (scrollWindow.maxScroll() > 0) {
            renderScrollbar(context);
        }

        context.centeredText(font, Component.translatable("text.keybindsgalore.inspector.hint"),
                width / 2, height - 16, MUTED_COLOR);
    }

    private void renderRow(GuiGraphicsExtractor context, int index, int top, int height) {
        Row row = rows.get(index);
        boolean selected = selection.selectedIndex() == index;
        context.fill(LIST_LEFT, top, listRight, top + height,
                selected ? PANEL_SELECTED_COLOR : PANEL_COLOR);

        int x = LIST_LEFT + 8;
        int y = top + ROW_PADDING;

        String keyName = keyLabel(row.key());
        String header = keyName + "  " + reasonText(row);
        int headerColor = selected ? KEY_COLOR : TEXT_COLOR;
        context.text(font, header, x, y, headerColor, true);
        y += font.lineHeight;

        for (int i = 0; i < row.presentation.size(); i++) {
            String label = row.presentation.label(i);
            boolean winner = i == row.winnerIndex();
            String line = (winner ? "> " : "") + label;
            int color = winner ? WINNER_COLOR : (selected ? TEXT_COLOR : MUTED_COLOR);
            context.text(font, line, x + ACTION_INDENT, y, color, true);
            y += font.lineHeight;
        }
    }

    private static String keyLabel(InputConstants.Key key) {
        String name = key.getDisplayName().getString();
        return name.isBlank() ? Component.translatable("text.keybindsgalore.unnamed_key").getString() : name;
    }

    private String reasonText(Row row) {
        if (row.winnerIndex() < 0) {
            return Component.translatable("text.keybindsgalore.inspector.no_priority").getString();
        }
        if (row.reason() == ResolutionReason.DIRECT_PRIORITY) {
            return Component.translatable("text.keybindsgalore.inspector.direct_priority").getString();
        }
        if (row.reason() == ResolutionReason.CATEGORY_PRIORITY) {
            return Component.translatable("text.keybindsgalore.inspector.category_priority").getString();
        }
        return "";
    }

    private void renderScrollbar(GuiGraphicsExtractor context) {
        int trackTop = LIST_TOP;
        int trackBottom = listBottom;
        int trackHeight = trackBottom - trackTop;
        int max = scrollWindow.maxScroll();
        int thumbHeight = Math.max(16, (int) ((long) trackHeight * (trackBottom - trackTop) / (scrollWindow.contentHeight())));
        int thumbY = trackTop + (int) ((long) (trackHeight - thumbHeight) * scroll / max);
        int x = width - 8;
        context.fill(x, trackTop, x + SCROLLBAR_WIDTH, trackBottom, 0x20FFFFFF);
        context.fill(x, thumbY, x + SCROLLBAR_WIDTH, thumbY + thumbHeight, 0x80FFFFFF);
    }

    private int rowAt(int mouseX, int mouseY) {
        if (mouseX < LIST_LEFT || mouseX > listRight) {
            return -1;
        }
        for (int i = 0; i < rows.size(); i++) {
            int top = LIST_TOP + scrollWindow.topOnScreen(i, scroll);
            int height = scrollWindow.height(i);
            if (mouseY >= top && mouseY <= top + height) {
                return i;
            }
        }
        return -1;
    }

    private void revealSelected() {
        int index = selection.selectedIndex();
        if (index >= 0) {
            scroll = scrollWindow.scrollToReveal(index, scroll);
        }
    }

    private void openRow(Row row) {
        if (row != null) {
            KeybindManager.openConflictMenu(row.key());
        }
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        ConflictInputActions.Action action = SelectorKeyBindings.toAction(InputConstants.getKey(event));
        if (action == null) {
            return super.keyPressed(event);
        }
        switch (action) {
            case CANCEL -> {
                onClose();
                return true;
            }
            case COMMIT -> {
                Row row = selection.selected();
                if (row == null) {
                    return false;
                }
                openRow(row);
                return true;
            }
            case MOVE_PREVIOUS, MOVE_NEXT -> {
                ConflictInputActions.Outcome outcome = input.apply(action);
                if (outcome == ConflictInputActions.Outcome.SELECTION_MOVED) {
                    revealSelected();
                    triggerImmediateNarration(false);
                }
                return outcome != ConflictInputActions.Outcome.IGNORED;
            }
            default -> {
                return super.keyPressed(event);
            }
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean bl) {
        int index = rowAt((int) event.x(), (int) event.y());
        if (index >= 0) {
            selection.select(index);
            openRow(rows.get(index));
            return true;
        }
        return super.mouseClicked(event, bl);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        if (scrollWindow != null && scrollWindow.maxScroll() > 0) {
            scroll = scrollWindow.clamp(scroll - (int) (scrollY * SCROLL_STEP_PX));
            return true;
        }
        return super.mouseScrolled(mx, my, scrollX, scrollY);
    }

    @Override
    protected void updateNarrationState(NarrationElementOutput output) {
        output.add(NarratedElementType.TITLE, getTitle());
        output.add(NarratedElementType.USAGE, Component.translatable("narration.keybindsgalore.inspector"));
        int index = selection.selectedIndex();
        if (index >= 0 && index < rows.size()) {
            Row row = rows.get(index);
            String keyName = keyLabel(row.key());
            output.add(NarratedElementType.HINT, Component.translatable(
                    "narration.keybindsgalore.inspector_row", keyName, index + 1, rows.size()));
        }
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().gui.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
