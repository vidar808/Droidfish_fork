# Complete available QA and ticketing handoff

> **Historical evidence:** This report describes its named source snapshot. Later fixes and current acceptance are recorded in [current project status](current-status.md). Its original failures and test counts remain unchanged. Public work is tracked in [GitHub Issues](https://github.com/vidar808/Droidfish_fork/issues).

> **Earlier follow-up, before the current accessibility work:** DF-0003 is fixed. Rodent IV's search
> thread captured its position pointer by reference (`[&]` in
> `cEngine::StartThinkThread`, `rodent.h`) and read it after the function returned;
> AddressSanitizer showed a stack-use-after-return. With the pointer captured by
> value, `bundledRodent` passed 20/20 repeated first searches on the API 34 x86_64
> emulator (10 with, 10 without `ucinewgame`); ARM devices are not yet re-verified.
> DF-0016 (board accessibility) was still open at that stage. The local ticket store, worktrees and
> raw artifacts referenced below are not published with the repository.

Completed 5 December 2026 UTC, for `/var/opt/CHESS`, the DroidFish fork only. **The product QA verdict is failed:** Rodent IV crashes during a normal first search, and the inspected board exposes no square/piece accessibility semantics. These are tracked as **DF-0003** and **DF-0016**. Docker and several device/release qualifications remain explicit gaps.

This exercise executes the available test system and accounts for the remaining capabilities. It is not a declaration that every platform, network, account, variant or release workflow passed. The [machine-readable record](../project/qa-runs/20261205-complete/run-summary.json) lists every result and all 26 manual acceptance areas with their next ticket.

## Source and artifact identity

The shared checkout was receiving product edits during QA. The first live-tree socket run returned passing assertions but its server source changed; that suite was invalidated. Rather than assign those results to an unstable tree, an explicitly labeled **evidence-only** snapshot was saved as `e1ac2e38517f4f9dc9e8c234040240f8a97dd0ff`, without moving the shared branch or changing its staged entries. It contains mixed, pre-existing unreviewed work and must not be treated as one fix or an integration approval.

QA then ran in an isolated worktree at **`c67fa7ce6b57c0515f0fa70d960673ecbbf0e8c9`**. The runner's new `--source-ref` option compares each suite's complete input set with the named immutable Git tree, including missing files and effective symlink contents. All 15 suites matched their source reference and retained unchanged input hashes during execution. This prevents later edits to the shared checkout from being mistaken for tested source.

One new UI test checked an asynchronously dispatched dialog callback too early. Its one-line synchronization repair is **`4755dfdf22fde677231f4b091740302a6092657b`**. Only the affected build/configuration suite was rerun against that commit; all 21 cases passed. The application APK was byte-identical across these two runs: SHA-256 **`b5f3289b11052ac699e5c2da9991fba721b5f923abdfb22361773e41f52bfb65`**. The test APK changed. The original failed full run has not been relabeled.

The emulator was API 34, x86_64, 720×1280. The debug build executed 84 Gradle tasks in 4m22s, including ARM native compilation. Prepared native outputs, including the emulator ABI, were copied with [78 binary hashes](../project/qa-runs/20261205-complete/prepared-native-inputs.json) recorded. This qualifies the named debug artifact; it does not establish a wholly clean native/release build or runtime behavior on every packaged ABI. The [environment receipt](../project/qa-runs/20261205-complete/environment.json) records the local tool versions.

Later changes in the shared checkout are outside this snapshot's acceptance. DF-0004 tracks attribution/integration of that existing uncommitted work into separately reviewed commits. The original shared HEAD (`0a22da7…`) and staged entries were preserved.

## Executed results

| Area | Result |
|---|---|
| QA runner, source-reference checks and failure accounting | 13 passed |
| Server/relay units | 302 passed |
| Actual Java rules/perft/FEN/clock core | 11 passed |
| Opening corpus legality and metadata | 2 passed |
| Deployment source/config/service contracts | 4 passed |
| Ordinary socket/auth/PSK/multiplex/error/reconnect cases | 55 passed |
| Previously excluded slow concurrency/sustained-command cases | 9 passed |
| Real Stockfish over TCP, TLS and TLS relay; limits/isolation/warm reuse/shutdown | 10 passed |
| Additional standalone host Stockfish contract | 4 passed |
| JVM engine-option/pipe/opening cases | 79 passed |
| Android rules/PGN/tree/clock/books/explorer, speech/color/cache/result ordering | 81 passed |
| Gameplay configuration | 21 passed on the focused follow-up; first run retained 20 passes/1 driver failure |
| Actual Android remote adapter and Quick Play White/Black | 8 passed |
| Bundled engine adapters | Stockfish and Patricia passed; Rodent failed |
| Separate bare-UCI Rodent diagnostic | Failed again; retained independently |
| Docker runtime | Skipped: local daemon/WSL integration unavailable |
| Ticket coordinator | 17 actual Git/worktree tests passed; initial implementation also retained its 16-case receipt |

Normal project accounting is **601 passed, 1 failed, 1 skipped**, excluding duplicate harness wrappers and repeat attempts. It combines the full pinned run, the corrected configuration follow-up and four additional host-engine cases. The separate Rodent diagnostic and tracker tests are reported separately. This accounting does not manufacture an all-green combined run.

Primary records: [full pinned run](../qa/results/20261205-complete-qa-pinned/REPORT.md), [configuration follow-up](../qa/results/20261205-configuration-followup/REPORT.md), [host-engine cases](../qa/results/20261205-host-engine-contract/results.xml), [native diagnostic](../qa/results/20261205-rodent-diagnostic-pinned/invocation.json). The [evidence manifest](../project/qa-runs/20261205-complete/evidence-manifest.json) binds 122 retained files by SHA-256.

## Observed issues

**DF-0003 — Rodent native search crash, P1.** The bundled adapter sends normal `ucinewgame` initialization and then requests a depth-three legal move. Rodent exits without `bestmove`; the native crash log records SIGSEGV. It reproduced in the live-tree and pinned full runs. The older bare-UCI diagnostic also fails. The observed binary Build ID is `24e6321b769c380de65f075a1e96f65003805d18`. No native repair or exact source-level cause is claimed. The next work is a symbolized/sanitizer reproduction and repeated normal/app searches, with ABI/artifact identity retained. Earlier isolated passes did not establish a repair. [Ticket](../project/tickets/DF-0003.json), [actual failure](../qa/results/20261205-complete-qa-pinned/android-engines.receipt.json), [crash log](../qa/results/20261205-complete-qa-pinned/native-crashes.log).

**DF-0016 — Missing board accessibility structure, P2.** After dismissing the real welcome dialog, the captured hierarchy exposes the clickable/focusable board as `NAF=true`, with empty text/description and zero child nodes. No square/piece nodes are exposed in that inspected hierarchy. This establishes a concrete structural gap; a complete TalkBack/keyboard walkthrough was not performed. [Ticket](../project/tickets/DF-0016.json), [hierarchy observation](../qa/results/20261205-ui-inspection/board-semantics.json), [rendered board](../qa/results/20261205-ui-inspection/board.png).

**DF-0005 — Test-driver synchronization repaired.** The invalid-saved-preset dialog case now waits for the actual queued callback before checking it. This fixes the test instrument rather than weakening an expected value or suppressing a product failure. All seven presets in both colors, engine-specific strength endpoints, unsupported strength, saved/canceled choices, actual Settings clocks and monotonic clock progress now have executed cases. These checks still do not establish calibrated ratings, every live per-preset clock workflow or personality fidelity.

## Capabilities still needing qualification

All 26 [manual acceptance areas](../qa/manual-checks.md) appear in the [coverage ledger](../project/qa-runs/20261205-complete/run-summary.json). `sampled` means a narrower contract was exercised, never that the whole manual case passed. The main follow-ups are:

| Ticket | Work remaining |
|---|---|
| DF-0004 | Attribute/integrate the pre-existing uncommitted product estate as coherent reviewed changes |
| DF-0006 | Fresh Docker/Compose runtime on an available daemon — blocked |
| DF-0007 | Installed standalone/systemd lifecycle in a disposable environment — blocked |
| DF-0008 | Real test LAN, camera QR/import and cross-host routes — blocked |
| DF-0009 | TalkBack/keyboard, themes, large fonts, localization, frames and thermal budgets |
| DF-0010 | Game process death, background clocks, upgrade/recovery and document-provider failures |
| DF-0011 | Separately supplied live explorer account/token, streaming/cache/error behavior — blocked |
| DF-0012 | Actual installed tablebase files and reference probes — blocked |
| DF-0013 | Clean signed release, ABI/API matrix, upgrades and 16 KB runtime — blocked |
| DF-0014 | Full trust/fallback policy, mid-game network transitions and sharing/log review |
| DF-0015 | Actual engine personality/strength options, analysis modes and variant semantics |

No private credentials were read. No installed production service, public server or other chess project was used to fill these gaps. Warm server reuse remains distinct from automatic Android in-game recovery.

## Ticketing and commit handoff

The canonical store now has **16 tickets** at `project/tickets/`. Read [the workflow](ticketing.md) or run `python3 tools/tickets.py list`. The tool provides shared scope claims across linked worktrees, append-only hashed events, full implementation/parent/revert links, actual command receipts, independent review records and an integration check before `done`. The additive commit-message hook is installed without replacing existing hooks; the supplied CI workflow checks ticket records and new commit footers when pushed.

The tracker implementation commits are **`28b12d8917f26de2168514a0741b9fc75f0f0b07`** and **`edf0229b32bc707590b5e4aaa87a891725aed83e`** on `agents/df-0001-ticketing`. They retain actual 16-case and 17-case verification receipts. Independent read-only advice identified four bypasses; the parent fixed them and added regressions. That advice was not recorded as approval. The QA implementation commits are `c67fa7c…` and `4755dfd…` on `agents/df-0005-qa`, with source-reference and on-device receipts.

The isolated aggregate branch `qa/df-0002-complete` combines these implementations and the QA record for review; its product/QA source is unchanged from the pinned follow-up. It still contains the explicitly unreviewed observed baseline. Implementation and QA-record work remains ready for independent review, with no forged approval and no merge into the shared branch. Full commit IDs and actual parents are in the ticket records. The mixed evidence snapshot is linked as evidence, not as a fix. Review a concrete change with `git show <sha>`; generate a nonexecuting rollback plan with:

```bash
python3 tools/tickets.py rollback-plan DF-0001 --onto agents/df-0001-ticketing
```

The plan creates an isolated worktree, reverts only that ticket's implementation commits in reverse order, and preserves ticket history and unrelated work. A real rollback gets a new ticket and actual `Reverts:` commit link; the shared branch is never reset.

The owned emulator and engine fixtures were cleaned up. [Cleanup receipt](../project/qa-runs/20261205-complete/cleanup.json). Raw artifacts remain local under ignored `qa/results/`; retain them when sharing the record. No commit was pushed and no product deployment was performed.
