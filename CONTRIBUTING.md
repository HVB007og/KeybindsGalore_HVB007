# Contributing to KeybindsGalore

Thanks for working on KeybindsGalore. This file is the entry point for people and for AI agents.
Read it first, then follow the link for your task.

## Where things are

| You need | Read |
|---|---|
| The step-by-step procedure for doing work on this repo | [docs/GAMEPLAN.md](docs/GAMEPLAN.md) |
| What is planned, what is done, and what is deliberately not being done | [ROADMAP.md](ROADMAP.md) |
| The code map and the runtime rules that must not break | [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) |
| How tests and the in-game checks work | [docs/TESTING.md](docs/TESTING.md) |
| How configuration options are added or retired | [docs/CONFIGURATION.md](docs/CONFIGURATION.md) |
| How a release is built, archived, and published | [RELEASE_CHECKLIST.md](RELEASE_CHECKLIST.md) and [prompts/03-release-and-modrinth.md](prompts/03-release-and-modrinth.md) |
| What changed for players | [CHANGELOG_LATEST.md](CHANGELOG_LATEST.md) |
| Ready-made prompts for common jobs | [prompts/README.md](prompts/README.md) |

## Branches

- `master` is the working branch for Minecraft 26.3 on Fabric. It must always build.
- `recovery/<minecraft>-<loader>` branches hold the other published ports, for example
  `recovery/26.2-neoforge`. Their version strings differ from `master`. Do not copy files between
  them with cherry-pick, because `gradle.properties` and loader metadata differ. Hand-port anything
  that names a version.
- Feature work goes on `work/<short-name>` and is merged into `master` once it passes the gate in
  `docs/GAMEPLAN.md`.

## Before you commit

1. `.\gradlew.bat build` passes. On Windows, run `attrib.exe -R ".\build\*" /S /D` first if Gradle reports
   stale outputs.
2. `.\tools\verify.ps1` passes, or you have said in the commit why it could not run.
3. `git status` shows only the files you meant to change.
4. Docs that describe what you changed are updated. Usually that is `ROADMAP.md` (mark the item),
   `CHANGELOG_LATEST.md` (player-facing summary), and the relevant file in `docs/`.

## Never commit

These are local to a machine. Git already ignores most of them; check `.gitignore` before adding
anything new.

- `AGENTS.md` and `.opencode/`: local agent memory.
- `opencode.jsonc`, `opencode.jsonc.bak`, and any file holding credentials or API keys.
- `run/`, `build/`, `logs/`, `runclient*.log`, `jars/`, and the screenshots and reports from
  `tools/verify.ps1`.
- Built jars. Published jars are archived in `bkpjar/` outside version control. See `bkpjar/README.md`.

## Commit messages

Use an imperative first line under about 70 characters, then a short paragraph on why the change was
made. Name the layer or file when that helps. Examples in the history:

- `Fix raw translation keys in priority chat messages and add dev scenario harness`
- `Add one-command verification: build, unit tests, and in-game scenarios`

Do not rewrite or force-push `master` or any `recovery/` branch.

## Style

- `.editorconfig` is the formatting source: four-space indent, 120 columns, LF endings, two-space JSON.
- Javadoc belongs on the `api/` package only, where it is a real contract. Elsewhere, comment only a
  non-obvious *why*.
- Keep branches within three levels of indentation. Extract a method instead of nesting deeper.
- Log through `KeybindsGalore.LOGGER`. Gate high-volume tracing behind `VERBOSE_DEBUG`.
- Delete dead code rather than deprecating it. Configuration options are the exception: they must keep
  round-tripping, so retire them the three-step way in `docs/CONFIGURATION.md`.
- Pure logic goes in `core/` or `ui/model/` with a unit test. Adapters stay thin.

## Reporting what you verified

Say what was checked, what was not, and what a person still needs to do. Keep these claims separate:
*it compiles*, *the unit tests pass*, *the client launches*, *the mixins apply*, *the in-game scenarios
pass*, and *a person played it*. Only the last one shows the feel is right.
