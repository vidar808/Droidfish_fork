# Research notes (issue #11)

Experiments and evaluations that may become features. Nothing here ships in the
app until it has its own issue, tests and review.

## 1. Strength calibration (`strength/`)

**Question:** does the Elo shown in DroidFish's strength slider mean the same
thing for each bundled engine? Stockfish maps `UCI_Elo` 1320–3190 onto its
Skill Level; Rodent IV uses its own 800–2800 scale; Patricia has only
`Skill_Level` 1–21 with no Elo option.

**Harness:** `strength/build_engines.sh` builds desktop copies of the three
engines from the app's own sources (`DroidFishApp/src/main/cpp`, the same
defines, the same Stockfish network). `strength/match.py` plays opening pairs
(each opening with both colours) from positions reached by popular moves in the
bundled opening database, and reports W/D/L and the Elo difference with a 95%
interval. Games are saved as PGN; `--json` appends a result record.

```bash
research/strength/build_engines.sh
python3 research/strength/match.py --pair rodent@1600 stockfish@1600 \
    --games 100 --tc 10+0.1 --concurrency 4 --json research/strength/results/runs.jsonl
```

`engines.json` entries can set environment variables: `rodent-tal` and
`rodent-petrosian` load a personality from the app's assets as `InternalRodent`
does (`RODENT4PERSONALITIES`). Run on an otherwise idle machine; the engines play on a clock, so CPU
contention biases results. Desktop speed is several times a phone's, so these
numbers compare engines with each other, not with human ratings. Runs are
recorded in `strength/results/runs.jsonl` (PGN files stay local).

**Results** (5 December 2026; desktop x86-64, one thread per engine, 10 s + 0.1 s,
opening pairs from the bundled book; Elo for the first engine with a 95% interval;
1600 and 2200 pool two runs with different openings):

| Pairing | Games | Score | Elo difference |
|---|---|---|---|
| Rodent `UCI_Elo` 1400 vs Stockfish `UCI_Elo` 1400 | 98 | 68.9% | +138 [+73, +214] |
| Rodent 1600 vs Stockfish 1600 | 158 | 40.2% | −69 [−119, −22] |
| Rodent 1900 vs Stockfish 1900 | 98 | 41.8% | −57 [−121, +3] |
| Rodent 2200 vs Stockfish 2200 | 158 | 56.6% | +46 [+3, +91] |
| Rodent 2600 vs Stockfish 2600 | 98 | 71.4% | +159 [+101, +228] |
| Rodent *Tal* 2200 vs Stockfish 2200 | 98 | 57.7% | +54 [−1, +111] |
| Rodent *Petrosian* 2200 vs Stockfish 2200 | 98 | 54.1% | +28 [−28, +86] |
| Patricia `Skill_Level` 5 vs Stockfish 1500 | 98 | 34.2% | −114 [−190, −47] |
| Patricia `Skill_Level` 10 vs Stockfish 1700 | 98 | 43.9% | −43 [−112, +23] |
| Patricia `Skill_Level` 10 vs Stockfish 2000 | 60 | 15.0% | −301 [−452, −209] |
| Patricia `Skill_Level` 15 vs Stockfish 2200 | 98 | 56.1% | +43 [−20, +108] |

Findings:

- **Rodent's and Stockfish's Elo scales do not differ by a constant.** At the
  same setting Rodent is clearly stronger at 1400 and from 2200 up (about +160
  at 2600), and weaker around 1600–1900. The curves cross near 1500 and 2100.
  A single offset cannot map one scale onto the other; a per-level table could.
- **Personalities barely change strength at a fixed Elo.** Tal (attacking) and
  Petrosian (defensive) at 2200 are within the noise of the default
  personality (pooled +46), so choosing a style does not need a separate
  strength correction.
- **Patricia's skill levels sit about 85 Elo apart** on Stockfish's scale:
  skill 5 ≈ 1390, skill 10 ≈ 1660–1700 (two independent estimates), skill 15 ≈ 2240.
- **Phones will differ, mostly at the top.** Rodent weakens itself mainly by
  capping its search speed (`npsLimit`, plus evaluation noise at low ratings).
  A desktop always reaches the cap; a phone may not at high settings, where
  Rodent would play below these numbers. Stockfish limits strength through its
  Skill Level, which is calibrated at a fixed time control rather than a speed
  cap. Before the app's slider maps the scales onto each other, repeat the
  key levels at phone speed (on a device, or with the desktop engines slowed
  to phone node rates).

Raw records: `strength/results/runs.jsonl`.

## 2. Lichess cloud evaluation

`GET https://lichess.org/api/cloud-eval?fen=…&multiPv=N` returns a cached
Stockfish evaluation when Lichess has one (popular positions), without a token.
Lichess asks for one request in flight at a time and points bulk users to its
evaluation database export. Discussion on the Lichess tracker reports that most
stored positions have one deep PV, and asking for more PVs gives shallower
results. ([API reference](https://lichess.org/api),
[lila#14278](https://github.com/lichess-org/lila/issues/14278))

**Fit:** an optional "Cloud" line in the analysis view for book-phase
positions, next to the existing optional Lichess explorer sources. It must be
opt-in (it sends positions to Lichess), never block local analysis, cache
answers, and back off on HTTP 429. Low effort; useful on slow phones.

## 3. Human-like opponents

Maia models are Lc0 networks trained on human games (about 1100–1900 rating)
and are played with `go nodes 1`, i.e. the network's move choice with no search.
Maia-3 is described as free and open source, with its own inference code.
([maia-chess](https://github.com/CSSLab/maia-chess),
[Maia-3 announcement](https://lichess.org/@/ashtonanderson/blog/introducing-maia-3-free-and-open-source/vCPPRtX3))

**Fit:** a "human-like" opponent would complement Stockfish's Skill Level,
whose mistakes are random rather than human. Shipping it needs a bundled Lc0
(or Maia-3) inference build for Android and the model files. Before any work:
confirm the licence of the weight files themselves (the code repository is GPL;
the weights' terms were not confirmed) and measure 1-node latency on a
low-end ARM phone. The calibration harness can then place Maia levels on the
same scale as the bundled engines.

## 4. Rodent

Rodent IV (bundled, 0.33) is the final official release; there is no Rodent V.
Its Android build already uses the compiler's population count (NEON `cnt` on
ARM), so there is no obvious ARM speed gap. Its `UCI_Elo` scale and two
personalities are measured in section 1. Its arm64 and 32-bit ARM builds pass
the UCI conformance checks under emulator translation
(`qa/android/arm_engines.py`).
