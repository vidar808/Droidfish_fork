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

Run on an otherwise idle machine; the engines play on a clock, so CPU
contention biases results. Desktop speed is several times a phone's, so these
numbers compare engines with each other, not with human ratings. No calibration
results are recorded yet; runs go to `strength/results/` (JSON lines; PGN files
stay local).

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
ARM), so there is no obvious ARM speed gap. The open question is calibration:
whether its 800–2800 `UCI_Elo` scale and personalities match Stockfish's
(section 1).
