package net.hvb007.keybindsgalore.devtools;

import com.mojang.blaze3d.platform.InputConstants;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import net.hvb007.keybindsgalore.KeybindCircularScreen;
import net.hvb007.keybindsgalore.KeybindManager;
import net.hvb007.keybindsgalore.KeybindSelectorScreen;
import net.hvb007.keybindsgalore.configmanager.KeyCaptureScreen;
import net.hvb007.keybindsgalore.mixin.GameRendererAccessor;
import net.hvb007.keybindsgalore.ui.minecraft.ConflictInspectorScreen;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

// Development-only scenario runner for automated visual and input testing.
//
// Inert unless the file "keybindsgalore-dev-scenarios" exists in the run directory. Each line is
// "name kind [limit]". Kinds:
//   inspector, pie, list        one screen (pie and list use the first real conflicting key)
//   sweep-pie, sweep-list       one screen per real conflicting key, up to limit
//   stress-pie, stress-list     one screen per synthetic conflict, up to limit. A synthetic conflict has 2 to 8
//                               actions, some with very long names. It is added to the live conflict table just
//                               before its screen opens and removed as soon as the screen closes.
//   await-key                   waits for a real key press to open the key-capture screen
//
// A step that throws is recorded as FAIL and the run continues, so one broken screen does not hide the rest.
//
// Output: a screenshot per step in run/screenshots/<step>.png, "keybindsgalore-dev-scenarios.manifest" with the
// action labels each key's screen must show, and "keybindsgalore-dev-scenarios.result" with one
// "step PASS|FAIL detail" line per step and a final END line.
public final class DevScenarioRunner {
    public static final String SCENARIO_FILE = "keybindsgalore-dev-scenarios";
    public static final String RESULT_FILE = "keybindsgalore-dev-scenarios.result";
    public static final String MANIFEST_FILE = "keybindsgalore-dev-scenarios.manifest";
    public static final String READY_LOG_LINE = "Dev scenario ready: waiting for key input";
    public static final String CAPTURE_REACHED_LOG_LINE = "Dev scenario key input reached: capture screen";

    private static final Logger LOGGER = LoggerFactory.getLogger("keybindsgalore-devtools");
    private static final int SETTLE_TICKS = 60;
    private static final int HOLD_TICKS = 20;
    private static final int AWAIT_TIMEOUT_TICKS = 600;
    private static final int PENDING_TIMEOUT_TICKS = 400;
    private static final int DEFAULT_LIMIT = 6;
    private static final int SYNTHETIC_FIRST_KEYCODE = 'a';
    private static final int SYNTHETIC_MAX_ACTIONS = 8;
    private static final String LONG_ACTION_SUFFIX =
            " with a deliberately long description to test whether the label overflows its wedge or row";

    private record Scenario(String name, String kind, int limit) {}

    // synthetic is non-null only for stress steps; it is the list of mappings injected for that step.
    private record Step(String name, String kind, InputConstants.Key key, List<KeyMapping> synthetic) {}

    private static List<Step> steps;
    private static final List<String> results = new ArrayList<>();
    private static final List<String> manifest = new ArrayList<>();
    private static final AtomicInteger pendingCaptures = new AtomicInteger();
    private static int index;
    private static int phaseTicks;
    private static int drainTicks;
    private static int reachedAt = -1;
    private static boolean finished;

    private DevScenarioRunner() {}

    public static void tick(Minecraft client, boolean conflictsReady) {
        if (finished) {
            return;
        }
        if (steps == null) {
            if (!conflictsReady || !new File(SCENARIO_FILE).exists()) {
                return;
            }
            expand(load());
            LOGGER.info("Dev scenarios: {} steps queued", steps.size());
        }
        if (index >= steps.size()) {
            drain();
            return;
        }
        phaseTicks++;
        Step step = steps.get(index);
        try {
            runStep(client, step);
        } catch (RuntimeException e) {
            fail(step.name(), "threw " + e);
            LOGGER.error("Dev scenario {} threw", step.name(), e);
            removeSynthetic(step);
            client.gui.setScreen(null);
            advance();
        }
    }

    private static void runStep(Minecraft client, Step step) {
        if (step.kind().equals("await-key")) {
            runAwaitKey(client, step);
            return;
        }
        if (phaseTicks == 1) {
            addSynthetic(step);
            Screen screen = createScreen(step);
            if (screen == null) {
                fail(step.name(), "no conflicting key available for " + step.kind());
                removeSynthetic(step);
                advance();
                return;
            }
            client.gui.setScreen(screen);
        } else if (phaseTicks == SETTLE_TICKS) {
            capture(client, step.name());
        } else if (phaseTicks == SETTLE_TICKS + HOLD_TICKS) {
            client.gui.setScreen(null);
            removeSynthetic(step);
            advance();
        }
    }

    private static void runAwaitKey(Minecraft client, Step step) {
        if (client.player == null) {
            phaseTicks = 0;
            return;
        }
        if (phaseTicks == 1) {
            client.gui.setScreen(null);
            LOGGER.info(READY_LOG_LINE);
            return;
        }
        if (client.gui.screen() instanceof KeyCaptureScreen) {
            if (reachedAt < 0) {
                reachedAt = phaseTicks;
                LOGGER.info(CAPTURE_REACHED_LOG_LINE);
            } else if (phaseTicks == reachedAt + SETTLE_TICKS) {
                capture(client, step.name());
                advance();
            }
        } else if (phaseTicks > AWAIT_TIMEOUT_TICKS) {
            capture(client, step.name() + "-timeout");
            fail(step.name(), "no key press opened the capture screen within 30 seconds; current screen: "
                    + client.gui.screen());
            advance();
        }
    }

    private static Screen createScreen(Step step) {
        switch (step.kind()) {
            case "inspector":
                return new ConflictInspectorScreen(null);
            case "list":
                return step.key() == null ? null : new KeybindSelectorScreen(step.key());
            case "pie":
                return step.key() == null ? null : new KeybindCircularScreen(step.key());
            default:
                throw new IllegalArgumentException("unknown step kind: " + step.kind());
        }
    }

    private static void addSynthetic(Step step) {
        if (step.synthetic() != null) {
            KeybindManager.conflictTable.put(step.key(), step.synthetic());
        }
    }

    private static void removeSynthetic(Step step) {
        if (step.synthetic() != null) {
            KeybindManager.conflictTable.remove(step.key());
        }
    }

    private static void expand(List<Scenario> scenarios) {
        // Snapshot the real keys before any synthetic entry can appear in the table.
        List<InputConstants.Key> realKeys = conflictingKeys();
        List<Step> expanded = new ArrayList<>();
        int nextCode = SYNTHETIC_FIRST_KEYCODE;
        for (Scenario s : scenarios) {
            switch (s.kind()) {
                case "await-key", "inspector" -> expanded.add(new Step(s.name(), s.kind(), null, null));
                case "pie", "list" -> expanded.add(new Step(s.name(), s.kind(),
                        realKeys.isEmpty() ? null : realKeys.get(0), null));
                case "sweep-pie", "sweep-list" -> {
                    String kind = s.kind().substring("sweep-".length());
                    for (int i = 0; i < Math.min(s.limit(), realKeys.size()); i++) {
                        expanded.add(new Step(s.name() + "-" + i, kind, realKeys.get(i), null));
                    }
                }
                case "stress-pie", "stress-list" -> {
                    String kind = s.kind().substring("stress-".length());
                    for (int k = 0; k < s.limit(); k++) {
                        InputConstants.Key key = syntheticKey(nextCode);
                        nextCode = key.getValue() + 1;
                        expanded.add(new Step(s.name() + "-" + k, kind, key, syntheticMappings(k, key)));
                    }
                }
                default -> throw new IllegalArgumentException("unknown scenario kind: " + s.kind());
            }
        }
        steps = expanded;
        writeManifest();
    }

    private static List<InputConstants.Key> conflictingKeys() {
        return KeybindManager.conflictTable.entrySet().stream()
                .filter(e -> e.getValue().size() >= 2)
                .map(Map.Entry::getKey)
                .sorted(Comparator.comparing(InputConstants.Key::getName))
                .toList();
    }

    // Returns a keyboard key that has no real conflicts, starting the search at the given key code.
    private static InputConstants.Key syntheticKey(int fromCode) {
        int code = fromCode;
        InputConstants.Key key = InputConstants.Type.KEYBOARD.getOrCreate(code);
        while (KeybindManager.conflictTable.containsKey(key)) {
            code++;
            key = InputConstants.Type.KEYBOARD.getOrCreate(code);
        }
        return key;
    }

    private static List<KeyMapping> syntheticMappings(int keyIndex, InputConstants.Key key) {
        int actions = 2 + (keyIndex % (SYNTHETIC_MAX_ACTIONS - 1));
        List<KeyMapping> mappings = new ArrayList<>();
        for (int j = 0; j < actions; j++) {
            String name = j == 0 ? "Short synthetic action " + keyIndex
                    : "Synthetic action " + keyIndex + "." + j + LONG_ACTION_SUFFIX;
            mappings.add(new KeyMapping(name, InputConstants.Type.KEYBOARD, key.getValue(), KeyMapping.Category.MISC));
        }
        return mappings;
    }

    private static void writeManifest() {
        for (Step step : steps) {
            if (step.key() == null) {
                continue;
            }
            List<KeyMapping> mappings = step.synthetic() != null
                    ? step.synthetic()
                    : KeybindManager.conflictTable.getOrDefault(step.key(), List.of());
            StringBuilder labels = new StringBuilder();
            for (KeyMapping mapping : mappings) {
                if (labels.length() > 0) {
                    labels.append('|');
                }
                labels.append(Component.translatable(mapping.getName()).getString());
            }
            manifest.add(step.name() + "\t" + step.key().getName() + "\t" + labels);
        }
        try {
            Files.writeString(new File(MANIFEST_FILE).toPath(), String.join("\n", manifest) + "\n",
                    StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOGGER.error("Could not write dev scenario manifest", e);
        }
    }

    private static void capture(Minecraft client, String name) {
        pendingCaptures.incrementAndGet();
        Consumer<Component> onSaved = message -> onSaved(client, name, message.getString());
        Screenshot.grab(client.gameDirectory,
                ((GameRendererAccessor) client.gameRenderer).getMainRenderTarget(),
                onSaved);
    }

    private static void onSaved(Minecraft client, String name, String message) {
        try {
            int at = message.lastIndexOf(" as ");
            if (at < 0) {
                fail(name, "screenshot not saved: " + message);
                return;
            }
            File source = new File(client.gameDirectory, "screenshots/" + message.substring(at + 4).trim());
            File target = new File(source.getParentFile(), name + ".png");
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            pass(name, target.getPath());
        } catch (IOException e) {
            fail(name, "could not rename screenshot: " + e.getMessage());
        } finally {
            pendingCaptures.decrementAndGet();
        }
    }

    private static void advance() {
        index++;
        phaseTicks = 0;
        reachedAt = -1;
    }

    private static void drain() {
        drainTicks++;
        if (pendingCaptures.get() > 0 && drainTicks < PENDING_TIMEOUT_TICKS) {
            return;
        }
        if (pendingCaptures.get() > 0) {
            fail("pending", pendingCaptures.get() + " screenshot(s) never reported back");
        }
        finished = true;
        writeResults();
    }

    private static void pass(String name, String path) {
        results.add(name + " PASS " + path);
        LOGGER.info("Dev scenario {}: saved {}", name, path);
    }

    private static void fail(String name, String detail) {
        results.add(name + " FAIL " + detail);
        LOGGER.error("Dev scenario {} failed: {}", name, detail);
    }

    private static void writeResults() {
        results.add("END");
        try {
            Files.writeString(new File(RESULT_FILE).toPath(), String.join("\n", results) + "\n",
                    StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOGGER.error("Could not write dev scenario results", e);
        }
        LOGGER.info("Dev scenarios finished");
    }

    private static List<Scenario> load() {
        List<Scenario> loaded = new ArrayList<>();
        try {
            for (String line : Files.readAllLines(new File(SCENARIO_FILE).toPath(), StandardCharsets.UTF_8)) {
                String[] parts = line.trim().split("\\s+");
                if (parts.length >= 2) {
                    int limit = parts.length == 3 ? Integer.parseInt(parts[2]) : DEFAULT_LIMIT;
                    loaded.add(new Scenario(parts[0], parts[1], limit));
                }
            }
        } catch (IOException e) {
            LOGGER.error("Could not read dev scenario file", e);
        }
        return loaded;
    }
}
