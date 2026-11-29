package net.hvb007.keybindsgalore;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.NarratorStatus;
import net.minecraft.client.Options;
import net.minecraft.client.Screenshot;
import net.minecraft.client.player.LocalPlayer;
  import net.minecraft.ChatFormatting;
  import net.minecraft.network.chat.Component;
  import com.mojang.blaze3d.platform.InputConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

import net.hvb007.keybindsgalore.api.BindingRegistry;
import net.hvb007.keybindsgalore.api.KeybindApi;
import net.hvb007.keybindsgalore.configmanager.ConfigManager;
import net.hvb007.keybindsgalore.core.InputOwnershipStateMachine;
import net.hvb007.keybindsgalore.core.NarratorKeyboardAutoEnable;
import net.hvb007.keybindsgalore.customdata.DataManager;
import net.hvb007.keybindsgalore.integrations.minecraft.MinecraftBindingSource;
import net.hvb007.keybindsgalore.input.minecraft.MinecraftConflictIndex;
import net.hvb007.keybindsgalore.input.minecraft.PulseController;
import net.hvb007.keybindsgalore.mixin.GameRendererAccessor;
import net.hvb007.keybindsgalore.mixin.KeyMappingAccessor;
import net.hvb007.keybindsgalore.ui.minecraft.ConflictInspectorScreen;

public class KeybindsGalore implements ClientModInitializer {
    public static ConfigManager configManager;
    public static DataManager customDataManager;
    public static final Logger LOGGER = LoggerFactory.getLogger("keybindsgalore");

    /**
     * SDL scancode for the K key, used as the default binding for the capture hotkey.
     *
     * <p>26.3 replaced GLFW with SDL3, so {@code InputConstants.Type.KEYBOARD} stores
     * SDL scancodes rather than GLFW keycodes, and letter keys have no named constant on
     * {@code InputConstants}. SDL_SCANCODE_A is 4, so K is 14. This is the one value in
     * the 26.3 port that could not be confirmed from vanilla source, so it is the first
     * thing to check by hand: if the capture hotkey does not respond to K, rebind it in
     * the vanilla Controls screen.
     */
    private static final int SDL_SCANCODE_K = 14;
    private static final BindingRegistry BINDING_REGISTRY = new BindingRegistry();
    private static final InputOwnershipStateMachine INPUT_STATE = new InputOwnershipStateMachine();
    private static boolean minecraftSourceRegistered;
    private static boolean conflictsInitialized;

    // Development-only autonomous visual check. Creating a file named keybindsgalore-dev-capture
    // in the run directory makes the mod open the Conflict Inspector a few seconds after startup
    // and write a screenshot to run/screenshots/, so a screenshot harness can verify the screen
    // without a human binding a key. The marker file is never present during normal play.
    private static final String DEV_CAPTURE_MARKER = "keybindsgalore-dev-capture";
    private static boolean devInspectorOpened;
    private static boolean devCaptureDone;
    private static int devTicks;

    public static KeybindApi getApi() {
        return BINDING_REGISTRY;
    }

    public static InputOwnershipStateMachine inputState() {
        return INPUT_STATE;
    }

    public static void saveConfigAndRefresh() {
        if (configManager == null) {
            return;
        }
        configManager.saveConfigFile();
        KeybindManager.refreshConflicts(MinecraftConflictIndex.RefreshReason.CONFIG_SAVED);
    }

    // The keybinding we want to force-press after a menu selection.
    public static KeyMapping activePulseTarget = null;
    // Ticks remaining to hold the activePulseTarget as pressed.
    public static int pulseTimer = 0;
    public static KeyMapping activePriorityTarget = null;
    private static final Set<KeyMapping> ACTIVE_PRIORITY_TARGETS =
            Collections.newSetFromMap(new IdentityHashMap<>());
    private static final PulseController PULSE_CONTROLLER = new PulseController();

    public static KeyMapping openCaptureKey;
    public static KeyMapping openInspectorKey;
    private static InputConstants.Key captureCooldownKey;
    private static int captureCooldownTicks;

    public static void startPulse(KeyMapping target) {
        INPUT_STATE.selectionMade();
        PULSE_CONTROLLER.start(target, Configurations.PULSE_TIMER_DURATION);
    }

    public static void tickPulse() {
        PULSE_CONTROLLER.tick();
    }

    public static void clearPulseIf(KeyMapping target) {
        PULSE_CONTROLLER.clearIf(target);
    }

    public static boolean isPriorityTarget(KeyMapping target) {
        return ACTIVE_PRIORITY_TARGETS.contains(target);
    }

    public static void addPriorityTarget(KeyMapping target) {
        if (target != null) {
            ACTIVE_PRIORITY_TARGETS.add(target);
            activePriorityTarget = target;
            INPUT_STATE.priorityActivated();
        }
    }

    public static void removePriorityTarget(KeyMapping target) {
        if (target != null) {
            ACTIVE_PRIORITY_TARGETS.remove(target);
        }
        if (ACTIVE_PRIORITY_TARGETS.isEmpty()) {
            INPUT_STATE.released();
        }
        if (activePriorityTarget == target) {
            activePriorityTarget = ACTIVE_PRIORITY_TARGETS.isEmpty()
                    ? null
                    : ACTIVE_PRIORITY_TARGETS.iterator().next();
        }
    }

    public static void resetInputOwnership() {
        PULSE_CONTROLLER.reset();
        for (KeyMapping target : ACTIVE_PRIORITY_TARGETS) {
            ((KeyMappingAccessor) target).setIsDown(false);
        }
        ACTIVE_PRIORITY_TARGETS.clear();
        activePriorityTarget = null;
        INPUT_STATE.reset();
    }

    public static void beginCaptureCooldown(InputConstants.Key key) {
        captureCooldownKey = key;
        captureCooldownTicks = 5;
    }

    public static boolean shouldBlockCapturedKey(InputConstants.Key key) {
        return captureCooldownTicks > 0 && captureCooldownKey != null && captureCooldownKey.equals(key);
    }

    public static boolean isCaptureKey(InputConstants.Key key) {
        return openCaptureKey != null && ((KeyMappingAccessor) openCaptureKey).getKey().equals(key);
    }

    public static boolean tryOpenCaptureScreen(InputConstants.Key key) {
        if (!isCaptureKey(key) || captureCooldownTicks > 0) {
            return false;
        }
        if (Minecraft.getInstance().gui.screen() instanceof net.hvb007.keybindsgalore.configmanager.KeyCaptureScreen) {
            return true;
        }
        if (Minecraft.getInstance().gui.screen() != null) {
            return false;
        }
        openCaptureScreen();
        return true;
    }

    private static void openCaptureScreen() {
        Minecraft client = Minecraft.getInstance();
        beginCaptureCooldown(((KeyMappingAccessor) openCaptureKey).getKey());
        client.gui.setScreen(new net.hvb007.keybindsgalore.configmanager.KeyCaptureScreen(null, (capturedKey, conflicts) -> {
            beginCaptureCooldown(capturedKey);
            client.gui.setScreen(new net.hvb007.keybindsgalore.configmanager.ActionSelectionScreen(
                    null,
                    conflicts,
                    selected -> KeybindManager.prioritizeAction(selected, capturedKey),
                    () -> KeybindManager.removePriority(capturedKey)
            ));
        }));
    }

    @Override
    public void onInitializeClient() {
        LOGGER.info("KeybindsGalore initialising...");

        openCaptureKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.keybindsgalore.open_capture",
                InputConstants.Type.KEYBOARD,
                SDL_SCANCODE_K,
                KeyMapping.Category.MISC
        ));

        openInspectorKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.keybindsgalore.open_inspector",
                InputConstants.UNKNOWN.getValue(),
                KeyMapping.Category.MISC
        ));

        try {
            configManager = new ConfigManager("KeybindsGalore", FabricLoader.getInstance().getConfigDir(), "keybindsgalore.properties", Configurations.class, null);
            if (Configurations.DEBUG) {
                configManager.printAllConfigs();
            }

            customDataManager = new DataManager(FabricLoader.getInstance().getConfigDir(), "keybindsgalore_customdata.data");

            // Register a client tick event to manage the pulse timer.
            ClientTickEvents.END_CLIENT_TICK.register(client -> {
                if (!minecraftSourceRegistered && client.options != null) {
                    BINDING_REGISTRY.registerSource(new MinecraftBindingSource(client.options.keyMappings));
                    minecraftSourceRegistered = true;
                }
                if (!conflictsInitialized && client.options != null) {
                    KeybindManager.refreshConflicts(MinecraftConflictIndex.RefreshReason.STARTUP);
                    conflictsInitialized = true;
                }
                if (client.gui.screen() != null) {
                    resetInputOwnership();
                    while (openCaptureKey.consumeClick()) {
                    }
                } else {
                    while (openCaptureKey.consumeClick()) {
                        if (client.gui.screen() != null || captureCooldownTicks > 0 || openCaptureKey.isDown()) {
                            continue;
                        }
                        openCaptureScreen();
                    }
                    while (openInspectorKey.consumeClick()) {
                        if (client.gui.screen() != null || openInspectorKey.isDown()) {
                            continue;
                        }
                        client.gui.setScreen(new ConflictInspectorScreen(null));
                    }
                }

                tickPulse();
                if (captureCooldownTicks > 0) {
                    captureCooldownTicks--;
                }

                if (!devCaptureDone && new File(DEV_CAPTURE_MARKER).exists()) {
                    if (!devInspectorOpened) {
                        if (conflictsInitialized) {
                            devTicks++;
                            if (devTicks >= 200) {
                                client.gui.setScreen(new ConflictInspectorScreen(null));
                                devInspectorOpened = true;
                                devTicks = 0;
                                LOGGER.info("Dev capture: opened Conflict Inspector");
                            }
                        }
                    } else {
                        devTicks++;
                        if (devTicks >= 40) {
                            Screenshot.grab(client.gameDirectory,
                                    ((GameRendererAccessor) client.gameRenderer).getMainRenderTarget(),
                                    (java.util.function.Consumer<Component>) msg ->
                                            LOGGER.info("Dev capture: screenshot saved: {}", msg.getString()));
                            devCaptureDone = true;
                            LOGGER.info("Dev capture: screenshot requested");
                        }
                    }
                }
            });
        } catch (IOException ioe) {
            LOGGER.error("Failed to read config file on init!", ioe);
        }

        // Find all conflicting keybinds when the player joins a world.
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            KeybindManager.refreshConflicts(MinecraftConflictIndex.RefreshReason.WORLD_JOIN);
            enableKeyboardForNarratorIfNeeded(client);
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            resetInputOwnership();
        });
    }

    /**
     * Turns Keyboard Control Mode on for a player using a screen reader, once, and says so.
     *
     * <p>Narration is only useful if the player can hear the menu change, and with the option off
     * they cannot change it at all: the menu opens silently and nothing moves. Rather than leave
     * that contradiction in place, turn the option on and announce it, so the change is visible
     * and reversible rather than silent.
     *
     * <p>The opt-out flag is cleared once this runs, so a player who turns Keyboard Control Mode
     * back off later is not told about it again on every world join.
     */
    private static void enableKeyboardForNarratorIfNeeded(Minecraft client) {
        Options options = client.options;
        if (options == null || options.narrator().get() != NarratorStatus.ALL) {
            return;
        }
        if (!NarratorKeyboardAutoEnable.shouldEnable(true, Configurations.NARRATOR_AUTO_ENABLE,
                Configurations.KEYBOARD_CONTROL_MODE)) {
            return;
        }

        Configurations.KEYBOARD_CONTROL_MODE = true;
        Configurations.NARRATOR_AUTO_ENABLE = false;
        if (configManager != null) {
            configManager.saveConfigFile();
        }
        LOGGER.info("Keyboard Control Mode enabled automatically: narrator is set to All");

        LocalPlayer player = client.player;
        if (player != null) {
            player.sendSystemMessage(
                    Component.translatable("message.keybindsgalore.narrator_keyboard_enabled")
                            .withStyle(ChatFormatting.AQUA));
        }
    }

    /**
     * Logs a message if debug mode is enabled in the config.
     */
    public static void debugLog(String message, Object... args) {
        if (Configurations.DEBUG) {
            LOGGER.info("(KBG DEBUG) " + message, args);
        }
    }

    /**
     * Logs a high-volume message if both debug mode and verbose debug mode are enabled.
     * Used for per-frame and per-selection tracing such as selector hover changes.
     */
    public static void verboseLog(String message, Object... args) {
        if (Configurations.DEBUG && Configurations.VERBOSE_DEBUG) {
            LOGGER.info("(KBG VERBOSE) " + message, args);
        }
    }
}
