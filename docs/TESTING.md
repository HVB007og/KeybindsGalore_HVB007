# Testing

Testing has four layers. Each catches a different kind of mistake, and no layer proves the mod
looks or feels right. Run the first two on every change. Run the in-game layer before any merge into
`master`, and the manual checklist before any release.

| Layer | Command | Runs | Catches |
|---|---|---|---|
| 1. Compile and unit tests | `.\gradlew.bat build` | everywhere | compile errors, resource problems, logic regressions in pure code, missing translation keys, config drift |
| 2. Pure rule tests | `.\gradlew.bat test` | everywhere | the same as layer 1, without packaging |
| 3. In-game automation | `.\tools\verify.ps1` | Windows, needs a display | crashes at startup, mixin failures, screens that do not open, blank frames, expected text missing, K not reaching the mod |
| 4. Manual play | a person, using the checklist below | a person | feel, timing, layout at odd sizes, anything visual that text matching cannot judge |

## Layer 1 and 2: unit tests

Unit tests live in `src/test/java` and cover the pure layers: `core`, `ui/model`, `config`, `api`,
`input/minecraft` (the conflict index and pulse controller), and `resources` (the translation
check). There are 86 tests on `master`.

A test that needs Minecraft classes at runtime is the wrong test. Move the rule into `core` or
`ui/model` and test it there.

Gradle deletes read-only files under `build/` only if they have been cleared first. The build does
this itself on Windows. If Gradle still reports "Failed to clean up stale outputs", run:

```powershell
attrib.exe -R ".\build\*" /S /D
```

## Layer 3: in-game automation (`tools/verify.ps1`)

`verify.ps1` is the one command for the full automated check. It runs in three stages:

1. **Build**: `gradlew build`, which includes layers 1 and 2. A failing build stops the run.
2. **Scenarios**: launches the client with `-PkbgQuickPlay="KBG Test World"`, so the game opens into
   a world without clicking. The harness in `devtools/DevScenarioRunner.java` then:
   - waits until the player is in the world,
   - presses K with operating-system input, and checks the mod reached the capture screen,
   - opens each screen listed in `tools/scenarios.json`, waits for it to draw, and saves a named
     screenshot to `run/screenshots/`.
3. **Log scan**: fails on errors from this mod, mixin errors, or uncaught exceptions. Errors from
   Minecraft's own online services, which fail while offline, are listed as information only.

Scenario kinds:

- `inspector`, `pie`, `list`: one screen. Pie and list use the first real conflicting key.
- `sweep-pie`, `sweep-list`: one screen per real conflicting key, up to `limit`. These cover every key
  that the current game actually has in conflict.
- `stress-pie`, `stress-list`: one screen per **synthetic** conflict, up to `limit`. Each has 2 to 8
  actions, and some have very long names. A synthetic conflict is added to the live conflict table just
  before its screen opens and removed as soon as the screen closes, so it does not persist or get saved.
  These exist to find layout problems that a stock install never shows.
- `await-key`: waits for a real key press to open the key-capture screen.

A step that throws is recorded as FAIL and the run continues. The game log scan then fails on the logged
error, so a crash is still reported.

Each screenshot is checked four ways. The vision review is the main layout check. OCR only confirms
words are present, and cannot tell that a label runs past its box.

- **Vision review.** The screenshot, the screen type, and the expected labels go to a vision model through
  the OpenCode CLI that is already signed in (`tools/lib/Review.ps1`). The model must answer with JSON
  listing any layout defects. A defect fails the step. A reply the harness cannot parse also fails the
  step, so an unreadable review is never counted as a pass. No separate API key is needed.

- **Every action label the key should show.** The harness writes the labels to
  `run/keybindsgalore-dev-scenarios.manifest`. Each label must be found on screen.
- **No raw translation key.** The text `keybindsgalore` must not appear on screen.

- **Text.** Windows OCR reads the screenshot. The expected text comes from `en_us.json` (`expectKeys`)
  or is written literally for vanilla labels (`expectText`). A phrase matches when some run of OCR words
  is at least 80% similar to it, so one misread letter does not fail a screen.
- **Pixels.** The brightness deviation of the frame must exceed `minStdDev`. A blank or single-colour
  frame fails.

Results go to `build/verify/report.md`, with the OCR text for each screen, and `build/verify/results.json`.
Client output is in `build/verify/runclient.log` and the game's own log is `run/logs/latest.log`.

### Options

| Option | Effect |
|---|---|
| `-SkipBuild` | run only the in-game stage, reusing the last build |
| `-SkipRuntime` | run only the build |
| `-SkipKeyInput` | drop the K press. Use this when the laptop must stay free, because the key step needs the game in the foreground |
| `-SkipReview` | skip the vision model review of each screenshot. Faster, but layout defects are then not caught |
| `-ReviewModel` | the model that reviews screenshots. Default `opencode-go/kimi-k3.1-pro-fast` |
| `-WorldName`, `-WorldTemplate` | change the world the run loads. The default is a copy of `New World (1)` |

Exit code 0 means every stage passed. Anything else means read `build/verify/report.md` first.

### Adding a scenario

1. Add a `kind` to `DevScenarioRunner.createScreen` if the screen is new. Keep the kind name the same
   as the entry in `scenarios.json`.
2. Add an object to `tools/scenarios.json` with `name`, `kind`, `description`, and at least one of
   `expectKeys` or `expectText`.
3. Run `.\tools\verify.ps1 -SkipBuild`, read the OCR text in the report, and adjust the expected phrases
   to words the screen actually shows. Do not lower `MinSimilarity` to make a failing check pass.

### Known limits of layer 3

- **Focus.** The key step needs the game in the foreground. Any keystroke you type during that
  window may land in the game.
- **Windows only.** The key step and the OCR depend on Windows APIs.
- **Text is a proxy.** A screen can show the right words and still be laid out wrongly. The pixel check
  catches only blank frames.
- **World needed.** The mod ignores K while any screen is open, so the key step needs a loaded world.
- **Stress steps fail on purpose** while long action names overflow. `verify.ps1` therefore exits 1 until
  the overflow decision in `ROADMAP.md` (P1.5) is made and implemented. Read the report: the real-key,
  inspector, and sweep steps are the ones that must pass.
- **OCR accuracy** is good for large UI text and weaker for small or rotated labels, such as the pie
  wedge labels. Keep pie expectations to text that reads reliably.

## Layer 4: manual checklist

Run this before a release, and after any change to the input path. Use a real modpack, because
vanilla has only one genuine conflict.

- [ ] Single press opens exactly one selector.
- [ ] A 5 second hold opens exactly one selector and finalises once on release.
- [ ] Rapid deliberate re-presses do not flicker the pie.
- [ ] Direct priority beats category priority, and a priority runs without opening a menu.
- [ ] Held and one-shot actions both behave on the chosen action.
- [ ] List menu and pie menu both open, select, and cancel with mouse and with Escape.
- [ ] Keyboard control mode: arrows or WASD move, Enter or Space commit, Escape cancels, and the
      conflicting key confirms.
- [ ] K opens the capture screen, the captured key shows its conflicts, and removing a priority works.
- [ ] Conflict Inspector opens, lists every conflict, and Enter or a click opens resolution.
- [ ] Rebinding in Options > Controls and closing the screen refreshes the conflicts.
- [ ] Joining a multiplayer world refreshes the conflicts.
- [ ] The settings screen opens, every tab saves, and a saved change survives a restart.
- [ ] Narrator on: the menu announces its key and options, and keyboard mode turns on once.
- [ ] Layout at a small GUI scale and at a large one, with long action names.

Record results in the release notes with what was and was not checked. Do not mark an item verified
because the automated stage passed.

## Continuous integration

`.github/workflows/build.yml` runs layers 1 and 2 on every push and pull request to `master`. It does
not run layer 3, which needs a Windows desktop. The workflow was written to match the local build; if
it fails on the first run, read its log before changing the build.
