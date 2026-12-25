# KeybindsGalore — LLM prompt library

Paste-ready prompts so a fresh chat or a different LLM does not need the whole story
repeated. Each file is written **to the assistant**, not to you.

## How to use

1. Open a new chat.
2. Paste one prompt file in full.
3. Say something like: *"Follow `prompts/02-minecraft-version-upgrade.md` to port to 26.4."*
4. Answer any questions it asks, then let it work.

Prompts are additive. If you need two at once, say so explicitly, e.g. *"Follow
`05-bug-investigation-from-log.md`, then `03-release-and-modrinth.md` when it's fixed."*

## Before anything else

Start with [docs/GAMEPLAN.md](../docs/GAMEPLAN.md). It is the procedure every prompt assumes, and it
links to the rest. The tracked documents are the source of truth; the prompts here are *how to do a
job*, not *what is true*.

| File | What it holds |
|---|---|
| `CONTRIBUTING.md` | Entry point: where everything is, branch rules, what never to commit |
| `docs/GAMEPLAN.md` | The procedure, phase by phase, with checkpoints and decisions for the owner |
| `docs/ARCHITECTURE.md` | Code map, layer rules, and the runtime invariants |
| `docs/TESTING.md` | The four test layers and how to run `tools/verify.ps1` |
| `docs/CONFIGURATION.md` | How configuration options are added and retired |
| `ROADMAP.md` | What is planned and not yet done |

**Older prompts mention `AGENTS.md`.** That file is the owner's local memory. It is not in the
repository and may not exist in your checkout. Read the table above where a prompt names it:
the runtime invariants are in `docs/ARCHITECTURE.md`, the build and style rules are in
`CONTRIBUTING.md`, and the procedure is in `docs/GAMEPLAN.md`.

**Do not cherry-pick release commits between loader branches.** A cherry-pick that touched
`gradle.properties` or `fabric.mod.json` tried to set the 26.3 version string on the 26.2
NeoForge branch. The conflict warning caught it, but the safe rule is to copy only the
loader-agnostic files (`prompts/`, `docs/`, `ROADMAP.md`, `CONTRIBUTING.md`) and hand-write anything
that names a Minecraft or loader version.

## The prompts

| File | Use it for |
|---|---|
| `01-manual-testing.md` | Driving a full manual test pass in game, then reporting results |
| `02-minecraft-version-upgrade.md` | Porting to a new Minecraft version, per loader branch |
| `03-release-and-modrinth.md` | Getting a release ready and publishing it to both platforms |
| `04-neoforge-port.md` | Porting the mod to NeoForge. Used for 26.2 and again for 26.3 |
| `05-bug-investigation-from-log.md` | Diagnosing a bug from a log file, without guessing |
| `06-codebase-audit.md` | Reviewing and tidying the codebase against ecosystem conventions |
| `07-new-feature.md` | Adding a feature without breaking the input path or the config contract |
| `08-unattended-overnight-run.md` | Letting an assistant work for hours with you asleep |
| `12-prepare-a-github-release.md` | Tagging a release and attaching both jars |

## Recommended additions, not yet written

These are worth creating when the need is real rather than speculative. Each would be a
small file in this folder.

| Candidate | Why it earns its place |
|---|---|
| `09-revert-a-bad-change.md` | Undoing a change that turned out wrong, without losing unrelated work. There have been several this project, including a bulk config edit that silently removed `useKeybindFix` and a bulk GUI edit that deleted six unrelated widgets. |
| `10-translate-the-mod.md` | Adding or correcting a language file. Must include the rule that `en_us.json` is not validated by the build, and that a trailing comma on the last entry is invalid. |
| `11-dependency-upgrade.md` | Bumping Fabric API, Cloth Config, or ModMenu without assuming the Modrinth version string is the Maven coordinate. This project lost a build to exactly that. |
| `13-audit-config-options.md` | Finding options that are persisted but never read. A repeatable version of the sweep that retired nine options. |
| `14-multi-loader-maintenance.md` | Keeping the four active branches in step. Now genuinely needed: there are four published branches and they have drifted once already, when a cherry-pick tried to put the 26.3 version string onto the 26.2 NeoForge branch. |
| `15-verify-a-release.md` | Checking that what is actually published matches what is in the repo, across both platforms and all four branches. Every release so far needed a download-back hash check to catch something. |

## One rule that outranks all of them

Do not claim verification that was not performed. Say what was checked, what was not, and
what a human still needs to do. Overclaiming here caused a false bug report earlier in
this project, and the correction cost more time than the original mistake.
