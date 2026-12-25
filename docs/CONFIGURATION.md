# Configuration contract

Settings live in `config/keybindsgalore.properties` in the Fabric config directory. The in-game
settings screen edits the same file. Custom display data is read-only and lives in
`keybindsgalore_customdata.data` in the same directory.

Every option is either **wired** to runtime or **retired** (see below). Nothing is persisted and
unread. Keep it that way.

## Changing an option

An option touches several files. Change all of them in one commit, or the option becomes
persisted but unreachable, or editable but discarded.

1. `config/ConfigurationSnapshot.java`: the typed field.
2. `ConfigurationSnapshot.defaults()`: **the single source of truth for defaults.** `Configurations`
   seeds itself from it, so do not hand-write defaults anywhere else.
3. `config/ConfigurationSnapshotCodec.java`: read and write.
4. `Configurations.java`: the static field, `snapshot()`, and `apply()`.
5. `src/main/resources/keybindsgalore.properties`: the shipped file, with a comment.
6. `configmanager/ConfigScreenBuilder.java`: the widget. Reset defaults must match `defaults()`.
7. `src/main/resources/assets/keybindsgalore/lang/en_us.json`: the label and tooltip.
8. A test. `ConfigurationSnapshotCodecTest`, `ConfigurationMigratorTest`, and the translation-key test
   catch most mistakes. Add a case for anything new.

Then run `.\tools\verify.ps1` (or at least `.\gradlew.bat test`).

## Rules

- **One widget per setting.** Two toggles writing the same field revert each other on save. Shared
  settings get exactly one control.
- **Tab placement.** Anything that only changes how a menu looks or feels goes in the matching
  Visual tab, including geometry and text. Behaviour is conflict detection and priority resolution.
  General holds diagnostics, input handling, and settings shared by both selectors.
- **The two list-menu colours and opacity** (`PIE_MENU_COLOR`, `PIE_MENU_HIGHLIGHT_COLOR`,
  `PIE_MENU_ALPHA`) are read only by the list screen, despite their names. They live in the List Menu
  tab.
- **Colours** are ARGB hex values such as `C0606060`. Cloth Config 26.x has no colour picker, so
  colour fields are text fields with a button. A real picker is a roadmap item.
- **Hex literals** are accepted for any key whose name contains `COLOR`, and are rewritten as
  `0x%08X` on save. `PIE_MENU_COLOR_LIGHTEN_FACTOR` is stored as hex even though it is an offset.
- **Bounded numbers** use sliders. `startIntSlider` takes its bounds as arguments. `startIntField` and
  `startFloatField` use `setMin` and `setMax`.
- **Saving from the GUI** writes the file but does not rescan conflicts. Call the appropriate refresh
  after a change that affects filters or priorities.
- **`en_us.json` is not validated by the build.** A trailing comma is invalid and ships silently.
  `LanguageFileTest` now parses the file and checks every key used in the source.

## Retiring an option

Removing a key outright makes `ConfigManager` log an error and set `errorFlag` for every existing
user who has it. Retire in three steps:

1. Remove it from `ConfigurationSnapshot`, `ConfigurationSnapshotCodec`, `Configurations`, and the
   properties file, and note the replacement in the properties file.
2. Add the old key to `ConfigurationMigrator.RETIRED_KEYS`, so it is stripped on load.
3. `ConfigurationMigratorTest` asserts that everything surviving migration is still a key the snapshot
   recognises. Run it.

Retired so far: `PIE_MENU_COLOR_LIGHTEN_FACTOR`, `PIE_MENU_SELECT_COLOR`, `PIE_MENU_BLEND`,
`LABEL_TEXT_INSET`, `IGNORED_KEYS`, `INVERT_IGNORED_KEYS_LIST`, `USE_SOFTWARE_RENDERING`,
`LAZY_CONFLICT_CHECK`, and `USE_KEYBIND_FIX`.

## Deliberate exception

`PIE_MENU_SELECT_COLOR` is superseded by `PIE_MENU_SECTOR_COLOR_SELECTED` and read by nothing. It stays
in the codec and properties file only, so existing configs round-trip. Do not add a widget for it.

## Migration

- Legacy `FILTER_DEBUG_KEYS` is migrated to `FILTERED_CATEGORY_KEYS` as `[Debug]` or `[]`, depending on
  its boolean value. `[Debug]` matches nothing in 26.x, so the migrated value is harmless and
  pointless. See the roadmap's open questions.
- List values use Java list syntax, for example `[Debug]` or `[key.jump:key.keyboard.space]`.
- There is no schema version yet. A JSON format is a roadmap decision (P2.1), not a cleanup.

## Files that read the config

- `Configurations.java`: the public static façade. Mods and the GUI read these fields.
- `configmanager/ConfigManager.java`: file I/O and the legacy reflection path for non-active callers.
- `config/ConfigurationPersistence.java`: atomic replacement. The file is written to a temporary
  path and moved into place, so a crash cannot leave a half-written config.
