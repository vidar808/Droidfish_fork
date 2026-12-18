# Closing source review

> Links to test evidence and source snapshots that are not part of this repository were removed; their names are kept.

Status: completed bounded reconciliation. Closing source captured 2026-12-05T01:35:55.004284+00:00. The observed files are retained here; subsequent changes in the live checkout are outside this snapshot.

Another writer changed product source during the study. The initial report diagnoses are preserved as baseline findings. They are not all open defects in this closing source. No product repair is claimed as work of the study agent.

The seven original server diagnostics replay identically against the preserved committed baseline. The separately frozen closing server unit suite passes **272 tests, with 19 warnings**. The earlier 16-pass/2-xfail socket result belongs to the earlier source; it was not rerun against this closing snapshot. No Android receiving, clean APK build or deployment was performed.

Seven entries have a source remedy present: G01, G02, N01, N05, N06, N07, N08. This is source-level disposition, not blanket feature acceptance. N03 has auth-token redaction but still exposes a relay session ID in a client strategy log.

| ID | Closing disposition | Consumer check / retained boundary |
|---|---|---|
| G01 | source repair present; Android acceptance pending | Closing source persists the mode, calls startGame(), and renames the former unlimited option to Time control from Settings. Retain the baseline finding; verify actual White/Black/reload behavior. |
| G02 | source repair present; Android acceptance pending | Closing Quick Play passes movesPerSession=0. The clock-class probe demonstrates why the former caller was wrong; period-based clock behavior itself remains legitimate. |
| G03 | unchanged finding/risk/proposal; qualification as stated | No specific remedy identified; retain the evidence classification and acceptance target. |
| G04 | partly addressed; capability mismatch remains | Closing Quick Play uses ctrl.setStrength(), but the slider still hardcodes 1320–3190 and does not derive an engine-specific range. |
| G05 | unchanged finding/risk/proposal; qualification as stated | No specific remedy identified; retain the evidence classification and acceptance target. |
| G06 | unchanged finding/risk/proposal; qualification as stated | No specific remedy identified; retain the evidence classification and acceptance target. |
| U01 | unchanged finding/risk/proposal; qualification as stated | No specific remedy identified; retain the evidence classification and acceptance target. |
| U02 | unchanged finding/risk/proposal; qualification as stated | No specific remedy identified; retain the evidence classification and acceptance target. |
| A01 | unchanged finding/risk/proposal; qualification as stated | No specific remedy identified; retain the evidence classification and acceptance target. |
| O01 | unchanged finding/risk/proposal; qualification as stated | No specific remedy identified; retain the evidence classification and acceptance target. |
| O02 | partly addressed; timing qualification pending | Closing getBookMove() is cache-only and network fetching has moved to a background path. The original direct blocking call is gone; verify the total request/move deadline and clock accounting. |
| O03 | unchanged finding/risk/proposal; qualification as stated | No specific remedy identified; retain the evidence classification and acceptance target. |
| N01 | source repair present; Android relay acceptance pending | Closing client/server add TLS_READY negotiation and an end-to-end TLS upgrade through the relay. Source presence and server unit checks do not establish actual Android relay acceptance. |
| N02 | partly addressed; fail-open policy remains | Closing code improves effective TLS advertising/error messages but create_ssl_context() still returns None after certificate failure. Fail-closed startup remains proposed work. |
| N03 | partly addressed; relay-secret logging remains | Closing auth logging redacts token/PSK contents and uses constant-time comparison. The client strategy log still includes the full relay session ID. The primary auth-token leak is repaired in source; complete secret redaction remains open. |
| N04 | unchanged finding/risk/proposal; qualification as stated | No specific remedy identified; retain the evidence classification and acceptance target. |
| N05 | source repair present; integration qualification pending | Closing handler uses a shared active_engine_clients counter across listeners. Bound pending authentication separately and qualify limits with real sockets/processes. |
| N06 | source repair present; integration qualification pending | Closing SessionManager creates under the lock, records attached state, uses private overflow processes, and checks process identity at release. Preserve and exercise the new ownership regressions. |
| N07 | source repair present; integration qualification pending | Closing handler uses FIRST_COMPLETED, cancels/joins paired tasks and adds bounded engine cleanup/tracking. Do not carry the original warm-reconnect xfail outcome over as a verdict on this changed source. |
| N08 | source repair present; Android acceptance pending | Closing NetworkEngine adds socket stage deadlines and improved startup/cancellation handling. Silent/partial peer and blocked-handshake behavior still need actual Android receiving. |
| N09 | feature gap remains; wording improved | Closing source and README explicitly distinguish initial retries from mid-session reconnect. Full position/options/search/clock recovery remains unimplemented. |
| N10 | unchanged finding/risk/proposal; qualification as stated | No specific remedy identified; retain the evidence classification and acceptance target. |
| N11 | unchanged finding/risk/proposal; qualification as stated | No specific remedy identified; retain the evidence classification and acceptance target. |
| D01 | unchanged finding/risk/proposal; qualification as stated | No specific remedy identified; retain the evidence classification and acceptance target. |
| D02 | unchanged finding/risk/proposal; qualification as stated | No specific remedy identified; retain the evidence classification and acceptance target. |
| D03 | unchanged finding/risk/proposal; qualification as stated | No specific remedy identified; retain the evidence classification and acceptance target. |
| B01 | unchanged finding/risk/proposal; qualification as stated | No specific remedy identified; retain the evidence classification and acceptance target. |
| B02 | unchanged finding/risk/proposal; qualification as stated | No specific remedy identified; retain the evidence classification and acceptance target. |
| B03 | unchanged finding/risk/proposal; qualification as stated | No specific remedy identified; retain the evidence classification and acceptance target. |
| B04 | unchanged finding/risk/proposal; qualification as stated | No specific remedy identified; retain the evidence classification and acceptance target. |
| T01 | partly addressed; broader workflow coverage pending | The frozen closing server suite expands to 272 passing tests, with 19 warnings. New regression coverage exists; Android UI, fresh integration on this snapshot, and CI remain separate work. |
| M01 | partly addressed; remaining drift present | Concurrent docs update several version/retry/security descriptions. README example keys and the TOFU roadmap item still need reconciliation; no blanket documentation-current claim follows. |

## Source identities

- [Initial observation manifest](source-manifest.json): 77 selected files at its capture time; not all earlier reads were simultaneous.
- [Committed baseline manifest](baseline-source-manifest.json): 73 files from commit 0a22da7c98253d2e28731aa117c9f83f7da088d2. The baseline diagnostic replay executes its server source.
- [Closing manifest](closing-source-manifest.json): 79 copied files, 2,734,054 bytes, including uncommitted concurrent changes. Eleven of the original selected files differ from the earlier manifest. The full working tree had further pre-existing/concurrent edits; this is a selected snapshot, not a full checkout.
- [Initial report validation](report-validation-initial.json): preserved detection of source changes; not erased or counted as a successful immutable-source check.
- [Closing unit log](closing-server-unit.log) and [XML](closing-server-unit.xml).
- [Baseline replay driver](baseline_probe_replay.py) and [results](baseline-probe-replay.json).

The original line locators in findings.csv describe the earlier read and can move after edits. The retained_baseline_source and retained_closing_source columns resolve stable source files; use the named function/statement in the report to locate a changed implementation. Source presence and passing unit tests do not replace integration/device/release acceptance.
