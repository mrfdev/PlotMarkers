# Measuring PlotMarkers at scale

Use an isolated macOS test worktree with the [local test prerequisites](testing.md).
Use existing, checksum-verified standalone JARs. Neither benchmark builds the
plugin. Keep at least 25 GiB free, avoid other heavy workloads where possible,
and leave all raw output in ignored `servers/` directories. Never point either
harness at an installed server.

## Compare packaged code

Set `BEFORE` and `AFTER` to absolute paths to the shaded JARs. Each needs its
adjacent `.jar.sha256`. Compare those hashes to the release records first.
Use the same benchmark source, local Gradle cache and Oracle installations for
each pair. No server, network or Gradle invocation is required for this step.

```sh
umask 077
out=$(mktemp -d servers/scale-pairs.XXXXXXXX)
for i in 1 2 3; do
    ./scripts/scale-micro.sh "$BEFORE" > "$out/before-$i.txt" 2>&1 || exit 1
    ./scripts/scale-micro.sh "$AFTER" > "$out/after-$i.txt" 2>&1 || exit 1
done
```

The script verifies BlueMap API and Flow Math against Gradle verification
metadata, compiles the benchmark alone with Oracle 25 and runs it on Oracle 27.
Each process uses 10 warmups and 31 timed operations per case. Compare medians
across fresh JVMs. The irregular case runs first so both versions enter BMUtils
without earlier rectangle warmups. The reported bytes cover allocations on the
benchmark thread, including temporary objects. They do not measure retained heap.

- Outlines use one cell, a 32×32 block with and without a hole, and a 64×64 block.
- The redraw updates 4,096 singletons. The merge cases replace existing groups
  with one pin per owner-consistent property and precomputed geometry.
- A burst of 100 delete notifications for the same key must coalesce into
  one pending key and exactly 4,096 checks. All keys must be visited once.
  This measures queue work alone. Server lookups are covered below.
- Name loading uses a repeatable in-memory row set of 4,096 accounts. Warm
  lookups reuse the resulting cache. Disk latency is outside this measurement.

## Measure the real Paper loop

The scale fixture uses only the pinned test binaries, launcher, provider
settings, local icon and EULA from the [test setup](testing.md). The gameplay
mode creates fresh terrain and does not copy an existing claim or player
database. `scale_data.py` seeds a new private fixture before its first boot.
The server must pass the port, JAR, loopback and outbound-denial checks.

```sh
python3 -B scripts/fixture.py "$PAPER90" --paper-build 90 --mode gameplay --suffix scale
python3 -B scripts/scale-test.py --paper-build 90
python3 -B scripts/fixture.py "$PAPER91" --paper-build 91 --mode gameplay --suffix scale
python3 -B scripts/scale-test.py --paper-build 91
```

Use the same new `--suffix scale-2` on both commands for a repeat. Do not run
two gameplay fixtures on the same Paper build at once. Results are in
`servers/scale-results/<fixture>/metrics.json` after a clean stop.
To repeat an earlier build, use a separate test directory containing the
earlier release's `gradle.properties` and matching verified JAR in `build/libs/`.
Copy the current `scripts/` and the same small test prerequisites into it.
Run the commands from that directory. Never rename a JAR or change a build pin
to fit a fixture. Compare both `public` and `private` hashes between runs
using the same time zone and settings.

For a separate steady-state refresh comparison, prepare a fresh gameplay
fixture with `--suffix scale-refresh` and run the following command on each
build. This test runs 3 warmups and 11 successive scoped refreshes, waiting
for completion each time. It records the plugin durations in `refreshes.json`
and checks the original and final layer contents. It does not run the player
or deletion scenarios.

```sh
python3 -B scripts/scale-test.py --paper-build 90 --suffix scale-refresh --refresh-series
python3 -B scripts/scale-test.py --paper-build 91 --suffix scale-refresh --refresh-series
```

The 4,096 claims form 3,019 properties, including one 1,024-cell solid merge,
two rings and a 39-cell mixed-owner block. The test checks geometry against
independent SQLite edge counts, validates owner sources and dates, then switches
to 3,057 private pins. Both layers must hide names, dates and UUIDs. A synthetic
player claims two additional plots, merges them during a scoped refresh and
deletes the merge. The other markers and stored ownership must survive intact.

Read the measurements as follows.

| Field | What it measures |
| --- | --- |
| `boot_to_markers_ms` | Launcher to observed server and marker readiness, including world generation and startup delay |
| `phases.*.ms` | Plugin-reported build, refresh or reload time. For deletion, wall time to a client acknowledgement followed by an empty queue sample |
| `p50`, `p95`, `p99` | Whole-server tick times in milliseconds from `tick query` over the last 100 ticks |
| `avg`, `maximum` | Whole-server milliseconds per tick from Paper `mspt` over its five-second window |
| `rss_mib` | Point sample of the server process resident set in MiB, including other plugins and the JVM |
| `queue_sample_max`, `queue_samples` | Highest observed active pending count and number of status samples. Work drained between samples can be missed |
| `scanned_samples` | Progress through the staged refresh, separate from pending events and deletion checks |

Non-startup measurements allow 5.2 seconds to settle. Windows include idle
ticks and can overlap if the server falls behind. Polling, other plugins,
world clearing, JVM warmup and concurrent jobs affect the numbers. A fresh
process starts empty plugin caches but does not flush the operating system
file cache. A warm refresh reuses the loaded name map. A reload reads it
again. Neither operation promises that all Paper player data is in memory.
Treat timings as observations, never as pass criteria or a per-tick guarantee.

## Smaller regression profiles

For a fresh, **synthetic** test seed with the existing test-only config and
a stopped empty generated builders dimension, create the smoke data before
preparing populated or alternate-loader fixtures. Start without player files
or either database. The generator refuses existing targets and links.

```sh
python3 -B scripts/scale_data.py servers/Paper-26.4-alpha-036 --profile smoke
python3 -B scripts/scale_data.py servers/synthetic-coexistence --profile coexistence
```

Only use these commands in a new test worktree with no historic seed data.
Pass `--plot-database servers/synthetic-coexistence/plugins/PlotSquared/storage.db`
when preparing coexistence. The two profiles share the synthetic name and
date caches. Follow the [regular smoke and saved marker checks](testing.md).
