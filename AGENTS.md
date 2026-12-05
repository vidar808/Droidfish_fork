# DroidFish development

This repository contains the DroidFish Android fork, its bundled engines and the Python UCI server/relay. Other chess projects on the machine are outside scope.

GitHub Issues at https://github.com/vidar808/Droidfish_fork/issues is the live work queue. Read [CONTRIBUTING.md](CONTRIBUTING.md) before implementation. Historical local `DF-*` records, ignored tools and QA snapshots may exist in older checkouts; they are evidence, not an additional public queue or a source of integration approval.

- Read the issue and record acceptance criteria, an owner, branch/worktree and intended file scope before starting. Coordinate overlapping edits with the owner. Claims are cooperative, not locks across independent clones.
- Use an isolated branch/worktree per issue. Stage explicit owned files. Preserve other agents' work and historical evidence; do not force push, reset a shared branch, use broad stashes or bundle unrelated work.
- Reference the GitHub issue in each implementation commit (`Refs: #N`). Keep commits coherent so they can be reviewed and reverted independently. Link full implementation and revert SHAs on the issue/PR. Existing commits and historical DF footers need no rewriting.
- Report tests actually run, exact tested source, source/APK hashes where relevant, failures and untested scope. A dirty working-tree run or reused native artifact does not qualify another commit or a clean release.
- Request independent review of a concrete diff with its evidence before integration. Do not invent review approvals. Close an issue only when its acceptance criteria are verified; keep hardware/account/release gates open when their prerequisites are absent.
- Revert with a new commit and issue link, recording the original and revert SHAs. Preserve shared history and unrelated changes.

## Secondary DeepSeek workers

The global read-only `deepseek-worker "<bounded task>"` is available for independent analysis, review and diagnostics. It runs DeepSeek 4.1 Flash at `high` effort (`DEEPSEEK_EFFORT=max` selects `max`). The parent retains responsibility for scope, verification, integration and authority. Workers must not launch agents. A worker response is not proof of test execution. Credentials come from `DEEPSEEK_API_KEY` or the opencode auth store; never print them.
