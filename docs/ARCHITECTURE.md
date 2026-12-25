# Architecture

This document is the map of the codebase and the rules that keep it correct. Read it before
changing anything in the input path, the configuration, or the selector screens.

## Layers

The code is split by responsibility. Each layer has a rule about what it may import.

| Layer | Path | Holds | May import Minecraft? |
|---|---|---|---|
| core | `core/` | conflict, priority, input-ownership, and narrator rules | **No** |
| config | `config/` | typed settings, codec, migration, atomic file writes | No Minecraft UI |
| input | `input/minecraft/` | adapters that feed `core` from `KeyMapping` state | Yes |
| ui/model | `ui/model/` | pie and list geometry, selection state, input actions | **No** |
| ui/minecraft | `ui/minecraft/` | screens and presentation | Yes |
| integrations | `integrations/minecraft/` | binding sources for other mods | Yes |
| api | `api/` | the small versioned public contract | No |
| devtools | `devtools/` | development-only scenario runner, inert without its marker file | Yes |

`core`, `ui/model`, `config`, and `api` are pure Java and are covered by unit tests. Keep them that
way: if a rule needs Minecraft, put the rule in `core` and call it from an adapter.

Existing public classes such as `KeybindManager`, `KeybindSelectorScreen`, and `Configurations` are
compatibility façades. Other code and mods may refer to their names, so move behaviour out of them
rather than renaming them.

## Source map

- `KeybindsGalore.java`: client entrypoint, capture key, lifecycle handlers, and the global managers.
- `KeybindManager.java`: conflict table, priority migration and resolution, and input interception.
  `conflictTable` keeps its object identity; do not replace the map.
- `KeybindSelectorScreen.java`: vanilla list selector. Delegates layout and selection to `ui/model`.
- `KeybindCircularScreen.java`: pie selector. Delegates sector geometry and selection to `ui/model`,
  and draws through `RingRenderer`.
- `RingRenderer.java`: GPU-batched pie renderer, the only pie drawing path. Keep the deferred ordering:
  enqueue geometry after the superclass render-state call, then draw labels.
- `core/ConflictReport.java`: the one-line conflict summary logged on every scan, and the `DEBUG` detail.
- `core/PriorityResolver.java`, `core/PriorityCandidate.java`, `core/ConflictIndexBuilder.java`,
  `core/BindingSnapshot.java`, `core/ConflictGroup.java`: the policy and conflict models.
- `core/InputOwnershipStateMachine.java` and `core/InputOwnershipState.java`: who owns a key press.
- `core/NarratorKeyboardAutoEnable.java`: the one-time keyboard-mode enable for narrator users.
- `input/minecraft/MinecraftConflictIndex.java`: the canonical conflict-index builder. Records the refresh reason.
- `input/minecraft/MinecraftInputController.java`: the single translation point for the `KeyMapping`
  mixins. It delegates to `releaseConflictingBindings` and `sendConflictWarning`.
- `input/minecraft/PulseController.java`: the short forced press after a selection.
- `ui/model/ConflictListLayout.java`, `CircularMenuGeometry.java`, `ConflictSelectionModel.java`,
  `ConflictInputActions.java`, `ScrollWindow.java`, `ContestedKeyConfirmGate.java`: pure UI state.
- `ui/minecraft/ConflictInspectorScreen.java`: the Conflict Inspector, opened by an unbound-by-default key.
- `ui/minecraft/ConflictActionPresentation.java`: labels and sector colours for the Minecraft screens.
- `configmanager/ConfigScreenBuilder.java`: the Cloth Config settings screen, one method per tab.
- `configmanager/KeyCaptureScreen.java` and `ActionSelectionScreen.java`: the K-key priority flow.
- `config/ConfigurationSnapshot.java`, `ConfigurationSnapshotCodec.java`, `ConfigurationPersistence.java`,
  `ConfigurationMigrator.java`: the typed config layer. See `docs/CONFIGURATION.md`.
- `configmanager/ConfigManager.java`: active file path, legacy reflection fallback, compatibility logging.
- `customdata/DataManager.java`: optional display names, category hiding, and list colours.
- `mixin/KeyMappingMixin.java`, `KeyMappingAccessor.java`, `KeyBindsScreenMixin.java`,
  `MinecraftAccessor.java`, `GameRendererAccessor.java`: the only Minecraft internals the mod touches.
- `api/`: the staged public contract. `BindingRegistry` aggregates sources and permits only exact
  source-owned invocation. `ApiVersion` gates it.
- `integrations/minecraft/MinecraftBindingSource.java`: exposes vanilla `KeyMapping` discovery. It
  rejects invocation on purpose, because vanilla mappings have no public action callback.
- `devtools/DevScenarioRunner.java`: the scenario runner used by `tools/verify.ps1`. Inert unless
  `run/keybindsgalore-dev-scenarios` exists.

## Runtime invariants

These are the rules that past regressions broke. A change that touches them needs a unit test where
the logic is pure, and a manual or `verify.ps1` check where it is not.

1. **Exactly one selector per press.** A single press, rapid re-presses, and a deliberate 5 to 10
   second hold must each produce exactly one selector session. Verified by hand. Do not add a physical
   key-state poll, a `WindowAccessor` mixin, or a `keysAwaitingRelease` latch to "fix" repeat handling.
   A latch was written once and reverted: because the mod never sees the key-up event, it swallows the
   next genuine press.
2. **Releases for an open screen arrive via `Screen.keyReleased` and `mouseReleased`**, not through
   `KeyMapping.set`. Do not unify these two paths.
3. **A physical key released while a selector is open finalises the selection.** It manually sets the
   chosen mapping down, increments its click count, and starts a short pulse. In keyboard control mode
   the release is only recorded and the menu stays open.
4. **Priorities.** A direct priority is stored as `actionTranslationKey:physicalKeyName`, for example
   `key.jump:key.keyboard.space`. Each direct priority is exclusive per physical key. A category
   priority is the fallback, and a direct priority always beats it.
5. **Category matching is exact and case-insensitive** against either `Category.id()` (for example
   `minecraft:movement`) or the English label. The vanilla 26.x client has no translation for the
   `debug` category, so `FILTERED_CATEGORY_KEYS` defaults to `[]`.
6. **Two capture paths share one cooldown.** The edge-triggered path and the click-poll path must not
   reopen the capture screen while it is already open.
7. **The capture screen scans all mappings** for the captured key. Normal conflict detection uses the
   filtered table. The two lists can differ, and that is intended.
8. **Conflict scans refresh** on startup, world join, closing the vanilla Controls screen, config save,
   and priority changes. Rebinds made by another mod at runtime are not detected; see the roadmap.
9. **The `KeyMapping` mixins** intercept `set`, `click`, and `setDown`. Changing those signatures or
   injection points needs a Minecraft-version compatibility review.
10. **The manager releases conflicting mappings on release**, not only on press. Verify held and
    one-shot behaviour after any change to the input flow.

## Rendering

On the 26.x branches the pie is drawn with `RingRenderer` through `GuiRenderState` and
`RenderPipelines.GUI`. Do not reintroduce `Tesselator`, owo-lib, or triangle-strip code. The 26.3
client moved from GLFW to SDL3 and renders through the `renderpearl` package, so a branch for an older
Minecraft version is not interchangeable with `master`.

The NeoForge 26.2 port touched three source files, and the NeoForge 26.3 port needed no renderer
edits. Porting work therefore concentrates on the loader surface, not the renderer.

## Keyboard input on 26.3

`InputConstants.Type.KEYBOARD` stores SDL scancodes, not GLFW keycodes. The capture key K is SDL
scancode 14 (`SDL_SCANCODE_A` is 4, so K is 4 + 10). This was derived, not read from vanilla source,
and it was confirmed by hand in game. If the capture key stops responding, rebind it in the vanilla
Controls screen and then check the constant.

The automated K press in `tools/verify.ps1` sends virtual key 0x4B with scancode 0x25. Both codes are
needed: sending the scancode alone was ignored in testing.
