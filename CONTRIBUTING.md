# Contributing to the DroidFish fork

Use [GitHub Issues](https://github.com/vidar808/Droidfish_fork/issues) for bugs, enhancements and QA work. An issue should state the observed behavior, reproduction steps, expected behavior and acceptance checks. For a defect, identify the tested commit, device/runtime and relevant sanitized evidence. Distinguish a reproduced defect from a proposal or an untested qualification gate.

Before editing, record the owner, branch, worktree and file scope on the issue or PR. Use one isolated branch/worktree per issue. Coordinate overlapping scope; independent clones cannot rely on a local claim file. Keep credentials, installed configuration and other agents' changes out of commits.

Each implementation commit should contain `Refs: #N` in its message. Keep one coherent change per commit and put the full commit links, verification commands/results and remaining limits on the issue or PR. `Closes #N` is appropriate only when all acceptance criteria are met. GitHub links provide the public ticket-to-commit history; old local DF records and mixed QA snapshots do not establish that a fix was integrated.

Run the checks appropriate to the change using [the QA guide](qa/README.md). Use `qa/run.py --source-ref <full-sha>` for source-pinned runs. Preserve failed runs and use new result directories for follow-ups. Include actual device case counts and APK hashes for Android acceptance. Physical ARM, WAN routing, external accounts and signed release qualification remain separate from emulator/loopback passes.

Have another reviewer inspect the concrete diff and its receipts before integrating. A read-only review worker can advise, but the integration owner must verify its findings and the tests. When one actor also has to integrate, record who reviewed and the actual review scope rather than claiming an independent approval that did not happen.

Revert through a new commit, linking the original SHA, the revert SHA and the issue. Rerun affected checks. Do not rewrite shared history or fold unrelated fixes into the revert. For a release, document the source SHA, build run, APK digest, signing identity and unresolved qualification gates before publishing it.
