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
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

// Development-only scenario runner for automated visual and input testing.
//
// The runner is inert unless the file "keybindsgalore-dev-scenarios" exists in the run directory.
// That file holds one "name kind" pair per line. The runner opens each screen, saves a named
// screenshot to run/screenshots/<name>.png, and finally writes "keybindsgalore-dev-scenarios.result"
// with one "name PASS|FAIL detail" line per scenario and an END line. The "await-key" kind does not
// open anything: it waits for a real key press to open the key-capture screen, so the press comes
// from the operating system's input and exercises the same path a player uses.
public final class DevScenarioRunner {
    public static final String SCENARIO_FILE = "keybindsgalore-dev-scenarios";
    public static final String RESULT_FILE = "keybindsgalore-dev-scenarios.result";
    public static final String READY_LOG_LINE = "Dev scenario ready: waiting for key input";
    public static final String CAPTURE_REACHED_LOG_LINE = "Dev scenario key input reached: capture screen";

    private static final Logger LOGGER = LoggerFactory.getLogger("keybindsgalore-devtools");
    private static final int SETTLE_TICKS = 60;
    private static final int HOLD_TICKS = 20;
    private static final int AWAIT_TIMEOUT_TICKS = 600;
    private static final int PENDING_TIMEOUT_TICKS = 400;

    private record Scenario(String name, String kind) {}

    private static List<Scenario> scenarios;
    private static final List<String> results = new ArrayList<>();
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
        if (scenarios == null) {
            if (!conflictsReady || !new File(SCENARIO_FILE).exists()) {
                return;
            }
            scenarios = load();
            LOGGER.info("Dev scenarios: {} queued", scenarios.size());
        }
        if (index >= scenarios.size()) {
            drain(client);
            return;
        }
        phaseTicks++;
        runScenario(client, scenarios.get(index));
    }

    private static void runScenario(Minecraft client, Scenario scenario) {
        if (scenario.kind().equals("await-key")) {
            runAwaitKey(client, scenario);
            return;
        }
        if (phaseTicks == 1) {
            var screen = createScreen(scenario.kind());
            if (screen == null) {
                fail(scenario.name(), "no conflicting key available for " + scenario.kind());
                advance();
                return;
            }
            client.gui.setScreen(screen);
        } else if (phaseTicks == SETTLE_TICKS) {
            capture(client, scenario.name());
        } else if (phaseTicks == SETTLE_TICKS + HOLD_TICKS) {
            client.gui.setScreen(null);
            advance();
        }
    }

    private static void runAwaitKey(Minecraft client, Scenario scenario) {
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
                capture(client, scenario.name());
                advance();
            }
        } else if (phaseTicks > AWAIT_TIMEOUT_TICKS) {
            capture(client, scenario.name() + "-timeout");
            fail(scenario.name(), "no key press opened the capture screen within 30 seconds; current screen: "
                    + client.gui.screen());
            advance();
        }
    }

    private static Screen createScreen(String kind) {
        switch (kind) {
            case "inspector":
                return new ConflictInspectorScreen(null);
            case "list":
                return conflictKey() == null ? null : new KeybindSelectorScreen(conflictKey());
            case "pie":
                return conflictKey() == null ? null : new KeybindCircularScreen(conflictKey());
            default:
                throw new IllegalArgumentException("unknown scenario kind: " + kind);
        }
    }

    private static InputConstants.Key conflictKey() {
        return KeybindManager.conflictTable.entrySet().stream()
                .filter(e -> e.getValue().size() >= 2)
                .map(Map.Entry::getKey)
                .min(Comparator.comparing(InputConstants.Key::getName))
                .orElse(null);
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

    private static void drain(Minecraft client) {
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
                if (parts.length == 2) {
                    loaded.add(new Scenario(parts[0], parts[1]));
                }
            }
        } catch (IOException e) {
            LOGGER.error("Could not read dev scenario file", e);
        }
        return loaded;
    }
}
