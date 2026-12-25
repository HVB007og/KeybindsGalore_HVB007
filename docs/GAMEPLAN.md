# Gameplan

This is the procedure for any agent or person working on KeybindsGalore. Follow it in order. Each
phase ends with a checkpoint. If a checkpoint fails, stop and report, rather than working around it.

The owner of this project is not a software developer. Explain what you are doing in plain language,
keep the owner's to-do list current, and ask only for the decisions listed in Phase 6. Everything else
is yours to decide and do.

## Phase 0: Orient (every session, before anything else)

1. Read [CONTRIBUTING.md](../CONTRIBUTING.md), then [ARCHITECTURE.md](ARCHITECTURE.md) and
   [TESTING.md](TESTING.md).
2. Read the top of [ROADMAP.md](../ROADMAP.md), the open questions, and the "Explicitly not doing" list.
3. Check the repository state:
   ```powershell
   git status --short
   git branch --show-current
   git log --oneline -5
   ```
   Untracked files that are not on the never-commit list in CONTRIBUTING.md are someone's work. Ask
   before deleting or committing them.
4. Confirm the version you are working on in `gradle.properties`. Do not take version numbers from
   any document.

**Checkpoint:** you can state, in two sentences, what the branch targets and what is in progress.

## Phase 1: Environment

Windows, with these installed:

- A Java 25 JDK. The IntelliJ runtime at `C:\Program Files\JetBrains\IntelliJ IDEA 2026.2.0.1\jbr` works.
  Set `JAVA_HOME` to it for the session. Do not put a machine-specific path into `gradle.properties`.
- Windows OCR with an English language pack. Check with
  `[Windows.Media.Ocr.OcrEngine]::TryCreateFromUserProfileLanguages()` returning a non-null engine.
- A desktop session the owner can leave alone. The key step in `verify.ps1` needs the Minecraft window
  in the foreground for about 15 seconds.
- The test world `run/saves/KBG Test World`. `verify.ps1` creates it from `New World (1)` on first run.
  If `New World (1)` does not exist, create any singleplayer world in the game once and rerun.

Set up the session:

```powershell
$env:JAVA_HOME = "C:\Program Files\JetBrains\IntelliJ IDEA 2026.2.0.1\jbr"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
```

**Checkpoint:** `.\gradlew.bat --version` prints Gradle 9.5.1 and a Java 25 runtime.

## Phase 2: Baseline

Establish that the branch is green before changing anything:

```powershell
.\tools\verify.ps1
```

This runs the build and unit tests, the in-game scenarios with a real K press, and the log scan. It
writes `build/verify/report.md`.

- If the build stage fails, stop. Report the first error in `build/verify/build.log`. Do not start new
  work on a red branch.
- If only an in-game scenario fails, read its row in the report. Check whether the problem is the
  harness (focus, world loading, OCR) or the mod before changing either. Rerun once before concluding.
- If the log scan fails, read the first mod or mixin error line. That is a real defect until shown otherwise.

If the owner must not be disturbed, run `.\tools\verify.ps1 -SkipKeyInput` and say in your report that the
key step was skipped.

**Checkpoint:** the baseline result is written down in the session report, including any skipped stage.

## Phase 3: Choose the work

Work comes from [ROADMAP.md](../ROADMAP.md). Take items in this order, and do not start a gated item
(Phase 6) without a decision.

**Queue A: autonomous.** These need no product decision. Each is a well-bounded piece of work.

1. Check the roadmap's "Outstanding, small" list for anything still open that needs no decision. The
   remaining items there (beta re-check, gallery order) are owner-facing, so note them and skip them.
2. P1.5 reduced motion: collapse the pie open animation to instant when the player asks for it. Decide
   the source of the preference from the game's own settings, and record the choice in the roadmap.
3. P1.5 high-contrast mode honouring Minecraft's own accessibility setting. Find the setting in the
   vanilla options first. If it is not exposed to mods, record that and stop.
4. P1.1 colour picker: a custom Cloth Config entry with RGB and alpha sliders, replacing typed ARGB for
   the colour options. Pure colour maths goes in `ui/model` with tests. Do this only after items 2 and 3.
5. Verify the Conflict Inspector's long action names do not overflow. Add a `verify.ps1` scenario that
   loads a long name if the harness can supply one, or record that it cannot.

**Queue B: docs and hygiene.** Run these whenever the docs drift from the code. Read the code first.

- Compare `ROADMAP.md`, `CHANGELOG_LATEST.md`, `README.md`, and `docs/*` against `gradle.properties`
  and the source. Fix what is wrong. Do not add claims you have not checked.
- Confirm every translation key used in source exists (the unit test does this) and that no config key
  exists in one place but not the others (`docs/CONFIGURATION.md`).

## Phase 4: Do one item

For each item, in order:

1. **Plan.** Write three lines in the session notes: what changes, which layer it lives in, and how you
   will know it works. If the item touches the input path (`MinecraftInputController`, the `KeyMapping`
   mixins, the selector screens), re-read the invariants in `ARCHITECTURE.md` first.
2. **Branch.** For anything touching the input path or a config contract, use `git switch -c work/<name>`.
   Other small work may commit straight to `master` once it is green.
3. **Test first where the logic is pure.** Add or extend a unit test in `src/test/java` that fails
   before the change. This applies to `core`, `ui/model`, `config`, and `api`.
4. **Change the code.** Keep it to the smallest change that does the job. Match the surrounding style.
5. **Config option?** Follow all eight steps in `docs/CONFIGURATION.md`. Missing one is a defect.
6. **Translations?** Edit `en_us.json`. The unit test parses it and checks every key.
7. **Build and test:** `.\gradlew.bat build`. Fix every failure before moving on.
8. **Verify in game:** `.\tools\verify.ps1`. If the change affects a screen, add or update a scenario in
   `tools/scenarios.json` so the next run covers it.
9. **Look at the screenshot.** Open `run/screenshots/*.png` and check the change is visible and not
   clipped. The OCR check cannot judge layout, so you must.
10. **Update the docs** for what changed:
    - `ROADMAP.md`: mark the item `[x]` with one line on how it was verified, or add a note if it is partly done.
    - `CHANGELOG_LATEST.md`: one player-facing line under the right heading.
    - `docs/*.md`: any rule, command, or structure that changed.
11. **Commit** with a message that says why. Stage explicit paths, not `git add -A`.
12. **Push** after each green milestone (see Phase 5).

**Checkpoint before moving on:** build green, verify green or explained, docs updated, `git status` clean
apart from intentional files.

## Phase 5: Commit and push cadence

- Commit each working milestone. A milestone is a change that builds, passes its tests, and leaves the
  docs right. Do not batch unrelated changes.
- Push after each commit on `master`, or after pushing a `work/` branch. Run `git push origin <branch>`.
- Before pushing, run `git diff --stat origin/<branch>..HEAD` and read the file list. If a
  local-only file appears, unstage it.
- Never force-push. Never push to a `recovery/` branch unless the owner has asked for that port.
- A feature branch is merged into `master` only after:
  1. `build` and `verify` pass,
  2. the owner has been told what was verified and what needs a person,
  3. the owner has said yes, or the change is docs-only.

## Phase 6: Decisions for the owner

Stop and ask, in one message, when a task reaches one of these. Give the options and your
recommendation. Do not guess.

- Mechanism for P1.4 context rules (curated list, a player setting, or a live probe).
- Interaction for P1.4b hold mode: right click only, a modifier, or a changed click behaviour.
- Scope of P1.3 profiles: per world, per server, or global.
- Whether to move the config format from `.properties` to JSON (P2.1). This is a breaking change for players.
- Which external integration to pursue first (P2.3).
- Any release: version number, tag, publishing to Modrinth or CurseForge, and when.
- Removing or renaming any configuration option, or any public API method.
- Whether the in-game harness (`devtools/`) should stay in the release jar. It is inert without its marker
  file, but it is development code.
- Anything that would change an input-path invariant in `ARCHITECTURE.md`.

## Phase 7: Release

Do not start a release without the owner's instruction. Then follow [RELEASE_CHECKLIST.md](../RELEASE_CHECKLIST.md)
and [prompts/03-release-and-modrinth.md](../prompts/03-release-and-modrinth.md). Key points:

- Decide the version and loader before the first upload. Modrinth cannot change a primary file afterwards.
- Archive the jars in `bkpjar/` before uploading. Never delete a version directory there.
- Run the manual checklist in [TESTING.md](TESTING.md) on a real modpack, and record what was not checked.
- Tag with the Minecraft version and loader, for example `keybindsgalore-1.9.1+26.3`.

## Phase 8: Session report

End every session with this structure. Keep it short.

- **Done and verified.** Each item, with how it was verified: built, unit tests, scenarios, log scan,
  screenshot read.
- **Done but not verified in game.** The single most likely thing to be wrong.
- **Blocked or needs a decision.** What, and the options.
- **Pushed.** Branch names and commit hashes.
- **Try this first.** A short ordered list for the owner, usually `.\tools\verify.ps1` and one manual
  check from the checklist.

## Things that have gone wrong before

Read these so the same mistakes are not made again.

- A speculative latch to stop key auto-repeat was written for a bug nobody had reproduced. It would have
  swallowed the next genuine key press. Verify a bug with a deliberate 5 second hold before changing input code.
- A bulk edit removed a config line and an unrelated field, and broke a constructor. Build after every
  bulk edit.
- A bulk GUI edit deleted six unrelated widgets. Review a diff before you commit it.
- A trailing comma in `en_us.json` shipped, because nothing checked it. The unit test now does.
- A Modrinth version string was used as a Maven coordinate, which lost a build. Maven versions are not Modrinth version strings.
- Two Cloth Config screen options were bound to one field, and each reverted the other on save.
- The chat messages for priorities showed raw translation keys, because nothing checked that every key
  existed. The unit test now does.
- A screenshot taken on the same tick a screen opened was blank. Wait for the screen to draw.
- `gradlew` was not marked executable in git, so a Linux runner could not run it. Check `git ls-files -s`
  for modes after adding scripts.
