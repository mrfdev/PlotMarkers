# Build and runtime verification

## Toolchain and release

Install Oracle JDK 25 and Oracle JDK 27 locally. Gradle and all plugin/test
compilation use Oracle 25 with `--release 25` (class major 69). All Gradle `Test`
tasks, including worker forks, and the maintained Paper integration fixture run
on Oracle 27. Test processes receive Oracle 27 as `JAVA_HOME` and first on `PATH`
so child JVMs use the same installation. Paper itself requires Java 25 or newer.

Both `./gradlew` and `./scripts/rebuild.sh` call `scripts/java-env.sh`. On every
invocation it resolves the installed paths with `/usr/libexec/java_home -F -v 25`
and `/usr/libexec/java_home -F -v 27`, validates actual Java major versions and
the `Oracle Corporation` vendor, and checks each `javac` major. It fails clearly
if an installation is absent, invalid, or from another vendor. No patch-version
folder is hardcoded; installing a newer Oracle patch requires no project edit.

For an explicit installed-home selection, set `PLOTMARKERS_BUILD_JAVA_HOME` and/or
`PLOTMARKERS_TEST_JAVA_HOME`. `ONE_MB_BUILD_JAVA_HOME` and `ONE_MB_TEST_JAVA_HOME`
are fallback aliases when the corresponding project variable is unset. Explicit
selections undergo the same validation and cannot select another major or vendor.
The existing shell `JAVA_HOME` and Java executable on `PATH` do not control the build.

The wrapper uses Gradle 9.8.2 because [Java 27 toolchain support starts with
Gradle 9.8](https://docs.gradle.org/current/userguide/compatibility.html).
It pins the Gradle JVM to the validated Oracle 25 home and limits Gradle toolchain
discovery to the two validated installations. Automatic detection and JDK downloads
are disabled. Compiler and test toolchains declare both their major and Oracle
vendor explicitly; settings checks reject a different Gradle JVM or effective
toolchain properties.

Use the supported home variables rather than protected `org.gradle.java.*` or
toolchain command-line/JVM-option overrides. These are rejected. A stale
`gradle/gradle-daemon-jvm.properties` also stops the wrapper because daemon criteria
can override Java selection before project settings load. If settings validation
fails, inspect project and `~/.gradle/gradle.properties`, IDE Gradle settings, and
Gradle init scripts for stale overrides. The normal workflow needs no changes to
global Java/Gradle settings. Preserve the project selection hook if regenerating
the wrapper scripts.

The current target is **Paper 26.4.1 build 91 BETA**, API
`io.papermc.paper:paper-api:26.4.1.build.91-beta`. Exercise the same shaded
JAR on Paper 26.4.1 build 90 BETA. Keep the 26.4 and 26.3 release fixtures
and their archived artifacts intact.

## Build number and dependency verification

1. Before **every new plugin compile**, including a fix, failed attempt, retry
   or deliberate recompile, check the owning repository, branches, worktrees,
   uncommitted changes, local attempts, JARs, archives, compatibility records,
   external candidates, test installs, delivered and deployed artifacts.
   Set `releaseBuild` in `gradle.properties` to the next unused number above
   the highest known value. Never reuse a number, undo a failed attempt or
   rename an old JAR. Keep three digits minimum. Testing an existing artifact
   consumes no number. Plugin version and Git commit counts are independent.
2. Update current docs and preserve prior evidence. `verifyUnusedBuildNumber`
   checks local archives, output names and `servers/build-attempts/`.
   The compiler reserves the number there before javac. The local check cannot
   see every other installation or a failure before javac. Record those too.
3. Keep the wrapper distribution checksum and strict SHA-256 checks for plugin,
   dependency and descriptor files in `gradle/verification-metadata.xml`.
   A checksum failure requires investigation. Never disable verification.
   For an intentional dependency change, review upstream releases and hashes,
   then run the isolated metadata command below. Review every diff independently
   before accepting it. It has no compile or test dependency. Check resolution
   again with an empty dependency cache. A warm cache can omit intermediate
   parent POMs and BOM descriptors when generating verification metadata.

```sh
./gradlew --no-daemon --write-verification-metadata sha256 verifyReleaseDependencies
./gradlew --no-daemon --offline verifyReleaseDependencies verifyJavaToolchains
# With PRIVATE_GRADLE_HOME pointing to a fresh, private Gradle home
GRADLE_USER_HOME="${PRIVATE_GRADLE_HOME:?choose a fresh private directory}" ./gradlew --no-daemon verifyReleaseDependencies
```

## Full rebuild

After advancing the build number, use the canonical local entry point.

```sh
./scripts/rebuild.sh --info --warning-mode fail
```

This runs `./gradlew --no-daemon clean build docsCheck`. Compiler options include
`--release 25 -Xlint:deprecation -Werror`. The checks cover Java 25 class headers
(69.0) for plugin and test sources, compatible bundled bytecode, both descriptors,
Mojang mappings namespace, manifest, embedded metadata, filename and current
documentation. Tests exercise actual JVM selection and child processes, config
migration, bad settings, icon failures, grouping, holes, marker identity,
ownership and reconciliation. Results are in `build/test-results/test/`
and `build/reports/tests/test/`.

Only use `build/libs/1MB-PlotMarkers-v2.1.2-045-j25-26.4.1.jar` at runtime.
The thin variant omits the relocated BMUtils and bStats libraries.
Use `./gradlew --no-daemon --offline docsCheck verifyReleaseDependencies`
for documentation and dependency checks without compiling. The full build
already runs `verifyReleaseArtifact`, which can trigger compilation.
Inspect existing release files without running compile-dependent tasks.
The checksum file is a release record created after the build. For a new
candidate, run `shasum -a 256 "$jar" > "$jar.sha256"` from `build/libs/` with
`jar` set to the new shaded filename. Record that hash independently in the
release evidence. For an existing candidate, compare against that record
and check the supplied checksum file without regenerating it.

```sh
cd build/libs
shasum -a 256 -c 1MB-PlotMarkers-v2.1.2-045-j25-26.4.1.jar.sha256
unzip -p 1MB-PlotMarkers-v2.1.2-045-j25-26.4.1.jar plugin.yml plotmarkers-release.properties META-INF/MANIFEST.MF
```

## Isolated populated fixture

Use macOS, Python 3.11+ and the local Oracle installations. Set `PAPER90` and
`PAPER91` to **private test input directories** with the corresponding server
JAR, cached game resources, Flow Math library files and exact providers pinned
in `scripts/fixture.py`. The fixture additionally needs the retained 036 test
world, SQLite files, icon, config and its existing EULA acceptance. It copies
the world with APFS copy-on-write. Never point a launcher at an input directory.

```sh
python3 -B scripts/fixture.py "$PAPER90" --paper-build 90
python3 -B scripts/fixture.py "$PAPER91" --paper-build 91
python3 -B scripts/smoke-test.py --paper-build 90 --failure-paths
python3 -B scripts/smoke-test.py --paper-build 91 --failure-paths
python3 -B scripts/fixture.py "$PAPER91" --paper-build 91 --mode no-multiverse
python3 -B scripts/smoke-test.py --paper-build 91 --without-multiverse --runs 1 --map-options --display-browser
```

On a storage-constrained Mac, pass `--compact` to `fixture.py`. This retains all
claims and local identity records while restricting the builders terrain, POI
and entity regions to the four central regions around the test view. The
copied world input is capped at 128 MiB. Keep at least 2 GiB free before
preparing a compact fixture. The default continues to use the whole test world.

Pass `--baseline` with a private prior run's `markers.json` to compare
content independent of internal keys and polygon order. For unlabeled
popups from older builds, compare geometry and styles separately from the
new owner and date checks.
For fresh retries use `--suffix` when preparing and pass the new directory as
the first smoke-test argument. Each fixture has a unique name under
`servers/Paper-26.4.1-beta-045-<build>-<mode>`. The populated 90/91 port ranges
are 28800–28803 and 28820–28823 for game, disabled query, disabled RCON and
BlueMap, respectively. Add 4 for the local world loader without Multiverse,
8 for synthetic gameplay, 12 for map plugin coexistence or 16 for the purchase
and rename test. The launcher checks the ports, provider and server hashes, the plugin allowlist and
loopback bindings before startup.
The macOS sandbox only allows loopback listeners and denies all new outbound
connections from the server. A refused self-connection is required before
launch. Java uses `scripts/fixture.hosts` for offline name resolution.
Aether may report using localhost and providers may log failed update lookups.
DiscordSRV, management, external player lookups, skins and metrics stay off.

The smoke harness checks runtime and compile API identities separately,
safe Paper settings, diagnostic commands, exactly one shared quit handler,
361 POIs and 114 outlines, icon bytes, repeated reloads, missing icon fallback,
unmapped worlds, malformed YAML, recovery, restart, four dimension saves and
clean exit. After each stop, it compares plugin files, saved player files and
Paper's user cache byte for byte. It compares PlotSquared storage and user
cache rows logically because SQLite can rewrite a file without changing rows.
The alternate loader uses `servers/upgrade-034/fixture-world-loader/`.
Repeat the alternate loader commands for #90 with `PAPER90`. The
`--map-options` check adds a temporary second map definition, verifies
custom height, line and fill styles, anchors and map-specific icon bytes,
tests an unknown map ID and restores the original settings. It also checks
each layer on its own, all layers off, world disabled, failed reloads, custom
titles, visibility, camera distances, privacy and merged properties. For the
361-cell alternate loader fixture, `--display-browser` uses installed
Chrome and Playwright on each build with the same
`NODE_PATH` as the gameplay checks below. It opens fresh 1280×900 and
390×844 sessions, turns on the initially hidden pins, opens the center
popup, checks the text and viewport bounds and verifies distant fade.

Run `python3 -B scripts/verify-markers.py --full` after both builds have stopped.
It compares saved snapshots against local PlotSquared storage, checks holes
and ownership, and checks the private merged snapshot from the browser runs.
Keep the fixture databases, provider JARs and snapshots in place for this step.
Keep evidence under ignored `servers/verification-045/`. For a manual console
use `./scripts/start-test-server.sh` on a prepared #91 fixture only, or pass
a verified fixture path. Exit with `stop`.

See the [current release evidence](releases/2.1.2-build-045-paper-26.4.1-beta.md)
and [previous 26.4 record](releases/2.0.4-build-036-paper-26.4-alpha.md).

## Coexistence and synthetic gameplay

For the additional 372-plot dataset, set `PLOT_DB` to a stopped, checkpointed
private test copy of PlotSquared's `storage.db`. The two Paper input directories
must include the hash-pinned standalone MapHide and BlueMapAddons builds. Change
the build and corresponding input variable together to repeat on #90.

```sh
python3 -B scripts/fixture.py "$PAPER91" --paper-build 91 --mode coexistence --plot-database "$PLOT_DB"
python3 -B scripts/smoke-test.py --paper-build 91 --coexistence --counts 372 119
```

The gameplay mode uses the retained local world loader to generate new terrain
and an empty plot database. It pre-creates the shared PlotSquared backup
directory for builders so parallel backups on the first merged deletion
can create their own subdirectories safely. Only the gameplay and compatibility fixtures disable the
whitelist and allow the two synthetic clients. The launcher limits networking to loopback. Keep the
default populated fixture separate from the gameplay test. The browser check
uses installed Node, Playwright and Chrome with a fresh profile. When needed
set `NODE_PATH` to the installed modules directory. Omit `--browser` only when
recording that the popup check was skipped.

```sh
python3 -B scripts/fixture.py "$PAPER91" --paper-build 91 --mode gameplay
python3 -B scripts/gameplay-test.py --paper-build 91 --browser
# Wait for the previous fixture to release its four ports before starting the next one.
python3 -B scripts/fixture.py "$PAPER91" --paper-build 91 --mode gameplay --suffix claims
python3 -B scripts/gameplay-test.py --paper-build 91 --suffix claims --claims --browser
# A separate fresh world isolates the merged-deletion regression.
python3 -B scripts/fixture.py "$PAPER91" --paper-build 91 --mode gameplay --suffix merged
python3 -B scripts/gameplay-test.py --paper-build 91 --suffix merged --merged-delete second
```

Repeat with `PAPER90` and 90. For a fresh repeat, give both scripts the same
`--suffix`. No client connects to a shared server. Player commands use the
server-assigned UUID for ownership transfer. After a kick, macOS may hold a
closed TCP connection in TIME_WAIT. The restart test waits for normal binds
to succeed without overriding another listener. The separate `--claims`
scenario exercises competing claims, a timestamp refresh on quit, an
offline-owner popup with second-resolution dates and an automatic claim.
It restores the original date format. The `--merged-delete` test requires both
layers to be empty after deletion, before any reload. It then verifies the
empty result after a reload and in the stopped SQLite database. Use
`--merged-delete base` on #90 to repeat the original failure case and
`--merged-delete second` on #91 to delete from the other cell. The
full two-player scenario deletes from the base on both Paper builds.
The two-player run also enables one private pin on a real merge, sets,
renames and removes a PlotSquared alias, reloads BlueMap, and restores normal
per-cell pins before unlink and transfer.
The Java client accepts only the two synthetic names and four fixed gameplay
and compatibility ports on loopback. It uses the 26.4.1 test protocol. It does not need
player credentials. Check the [release record](releases/2.1.2-build-045-paper-26.4.1-beta.md)
for executed coverage and limitations.

## Accounts, purchases and plugin mix

Run `python3 -B scripts/test_compat.py` for offline regression checks covering
client restrictions, protocol parsing and invalid purchase evidence.
Run the standard gameplay scenarios first. The compatibility harness reads only
the two synthetic server UUIDs from each matching gameplay fixture. It refuses to
seed an existing world. Use disposable fixtures, keep 25 GiB free and run one
mix at a time. Never use a production plugin directory or credentials.

The additional inputs are private. Set `PLOTMARKERS_MIX_PROJECTS` to the absolute
local parent of the test projects if they are outside the default projects
directory. `scripts/mix_inputs.py` pins the two 1MB-Library lab manifests,
the rollback and target plugin inventories, their module manifests, the #90
BentoBox fallback and the JobsMilestones 26.4.1 Gradle cache. It copies only
approved binaries and Maven descriptors. It recreates AxAPI dependency metadata
and rejects altered or extra nested JARs in the checked caches. Keep these
artifacts and the generated provider keys, databases and logs under ignored
`servers/`. Use the same `PAPER90` and `PAPER91` inputs as for coexistence.

```sh
for build in 90 91; do
    input="$PAPER90"
    if [ "$build" = 91 ]; then input="$PAPER91"; fi
    python3 -B scripts/fixture.py "$input" --paper-build "$build" --mode compat
    python3 -B scripts/compat-test.py --paper-build "$build"
    python3 -B scripts/fixture.py "$input" --paper-build "$build" --mode mix --compact
    python3 -B scripts/mix-test.py --paper-build "$build"
done
# Separate compatibility run with the #91 lab's original PlotSquared 7.7.0.
python3 -B scripts/fixture.py "$PAPER91" --paper-build 91 --mode mix-stock --compact
python3 -B scripts/mix-test.py --paper-build 91 --mode mix-stock
```

For retries pass the same fresh `--suffix` to preparation and its harness. The
mix ports are 28900–28903 and 28920–28923. Reserve 28990/28991 for Geyser,
29090/29091 for the probe, 29190/29191 for WebRTC and 29290/29291 for
NuVotifier. These are local ports. The same sandbox and offline hosts file
apply to all modes. Keep DiscordSRV absent.

- The compatibility test puts an old name in local caches for one real fixture
  UUID and creates a separate prefixed owner. It observes Paper's rename
  message and checks both map layers before any refresh. Two synthetic
  operators then exercise PlotSquared, Vault and CMI. After the failed sale,
  funded sale and retry, check both balances, the price flag and ownership
  by UUID after shutdown and again after restart.
- The mix test verifies provider counts, refreshes the map, checks pins and
  outlines against storage, hides all owner fields, then restores the public
  response. Read the resulting `summary.json` in the private verification
  folder for disabled providers, known diagnostics and the Bedrock result.
  An unexpected error fails the run.
- `BedrockCheck.java` is a standalone test, compiled with the validated Oracle
  25 compiler and run on Oracle 27. It checks a synthetic ID with the installed
  Floodgate API and exchanges network-settings bytes with Geyser's bundled
  Bedrock codec. The separate loopback UDP probe stops before login. If
  Geyser cannot initialize offline, the report marks discovery blocked.
  Neither check proves an authenticated player joined. Keep the network guard
  in place and use the [manual player checks](#manual-player-verification)
  in an authorized test environment for that step.

## Finding plots and refreshing

The populated failure-path checks exercise console selection, permissions for player-only commands, unknown worlds and areas, malformed plot IDs, scoped refresh, progress, overlapping commands and a retry. The layer digest must survive a refresh with invalid settings on disk.

The gameplay scenario starts with private links, verifies admin denial and tab completion, and then opts in the local test map using an example HTTPS address. The clients inspect the received Adventure actions without fetching the URL. Ownership transfer, pagination, unclaimed cells and roads use synthetic players. The harness restores the original file and verifies that map links disappear. Keep Paper's normal spam protection enabled.

## Scale and performance

See [measuring PlotMarkers at scale](scale.md) for the synthetic fixture
generator, paired JAR timings, Paper queue and tick measurements, and privacy
checks. See the [build 044 comparison](releases/2.1.1-build-044-paper-26.4.1-beta.md)
for results and limits.

## Verify saved markers

After the six populated scenarios stop, run the following from the worktree.

```sh
python3 -B scripts/verify-markers.py --full
```

This checks both datasets against their stopped local PlotSquared databases,
the Paper user cache and the PlotSquared name cache. It independently checks
pin placement, owner labels, date availability, the mixed-owner group,
polygon edges, areas and holes. The test only prints aggregate counts.
Keep the fixtures and all raw data private.

The failure scenarios also test a read-only admin check, a border change
through a plugin-only reload, overlapping requests, bad YAML, stale worlds,
invalid IDs and icon failures. A rejected edit must preserve the previous
map. After a BlueMap restart, the plugin can recover malformed YAML using
the last working settings in memory. A fresh process with broken YAML must
report failure until the file is corrected and reloaded.

## Build 033 toolchain verification, 2026-10-25

These are observed installations on this Mac, not configured path pins:

| Role | Runtime version | Vendor |
| --- | --- | --- |
| Gradle, plugin compiler, test compiler | `25.0.5.0.3+1-LTS-2` | Oracle Corporation |
| Test worker, child JVMs, Paper integration fixture | `27.0.1.0.3+1-2` | Oracle Corporation |

The build home was
`/Library/Java/JavaVirtualMachines/jdk-25.0.5.0.3.jdk/Contents/Home`, with compiler
`bin/javac`. The test home was
`/Library/Java/JavaVirtualMachines/jdk-27.0.1.0.3.jdk/Contents/Home`, with launcher
`bin/java`. Both were discovered dynamically by the commands documented above.
Gradle's metadata displays the normalized vendor `Oracle`; the running JVMs
report `Oracle Corporation`.

`./scripts/rebuild.sh --offline --info --warning-mode fail` passed all 11 tasks
after the initial dependency download. All four JUnit tests passed with no skips,
failures, or errors. The log confirms Oracle 25 compiled both source sets and
Oracle 27 executed the test worker and both child JVMs. All eight main/test class
files were verified as Java 25, major 69, minor 0; independent `javap -verbose`
checks confirmed the plugin and test class headers. Both release JAR checks and
documentation checks passed.

Starting `./gradlew --no-daemon --offline verifyJavaToolchains --warning-mode fail`
with shell `JAVA_HOME` set to the discovered Oracle 27 home still selected Oracle
25 for Gradle and compilation and Oracle 27 for tests. No stale user Gradle
properties/init scripts, Maven toolchains, repository Gradle JVM settings, or
daemon criteria were found during inspection. No global settings were changed.

The 46 launcher guard checks passed: missing, empty, wrong-major and simulated
non-Oracle installations; protected CLI/JVM-option overrides; invalid smoke-test
homes; and an isolated stale daemon-criteria fixture. The simulated metadata
fixtures were used only to prove rejection, never for compilation or tests.
Two additional environment-property checks confirmed conflicting installation
paths and `auto-download=true` were superseded by the wrapper's validated paths
and `false`, giving 48 successful guard/precedence checks in total.
Raw local evidence is retained in ignored `.gradle/toolchain-verification/`:
`clean-build.log`, `shell-java-27.log`, `javap.txt`, `guard-tests.txt`, and
`project-env-precedence.txt`.

`python3 scripts/smoke-test.py --failure-paths` passed both complete startup and
shutdown cycles on Oracle 27. The tests verified 361 POIs, 114 shapes, custom icon
bytes, repeated reloads, missing-icon/unmatched-map recovery, identical markers
after restart, four saved dimensions, and unchanged plugin configuration, icons,
and logical PlotSquared database contents. Both server processes exited 0.
The installed shaded JAR matched the clean build byte for byte, SHA-256
`a50d84c8a1df9e465c9918f12be8813d262a3c08b4fc8734111b4e31ce2bfc75`.
The initial harness run revealed its dependency on optional marker-file exports;
that wait was replaced with checks against BlueMap's populated live HTTP response.
The initial run was interrupted with a clean server shutdown before rerunning.
Successful evidence is in
`servers/verification-033/1792922345058908000/summary.json`, with console logs,
Paper logs, and marker snapshots alongside it. The harness transcript is in
`.gradle/toolchain-verification/paper-smoke.log`.

Remaining limits: the JUnit tests cover toolchain behavior, while the populated
fixture supplies automated plugin integration coverage. Interactive Java/Bedrock
player scenarios below and standalone thin-JAR runtime deployment were not tested
in this toolchain change. Existing third-party runtime warnings are retained in
the smoke-test summary, and the tests passed. The logs and fixture stayed local.
The tested shaded JAR was published in the [build 033 GitHub release](https://github.com/mrfdev/PlotMarkers/releases/tag/v2.0.4-033).

## Manual player verification

On a disposable copy, connect a Java player and, when Floodgate is available, a
Bedrock player. Use known local UUID records, including a renamed account.

1. As a non-op, run all PlotMarkers diagnostics and tab completion. The public commands
   need no permission. Check that admin completions stay hidden and both
   check and reload are denied without `plotmarkers.admin`. Check PlotSquared denies unauthorized
   claims/deletes and that denied operations leave marker data unchanged.
2. With appropriate PlotSquared permissions, claim, transfer, merge, unlink and
   delete disposable plots. Verify POI owners and shape boundaries after each
   action, including fast repeated operations and cancelled actions.
3. Quit, kick, reconnect and switch worlds. Verify last-seen updates, UUID/name
   presentation, and absence of scheduled-task errors. Restart and confirm the
   resulting plots and markers persist.
4. Open BlueMap in a browser and inspect icon anchors, dates, owner text, custom
   colors, heights, and merged outlines. Reload BlueMap during marker generation
   and stop the server during queued updates; check clean shutdown and restart.

PlotSquared and the economy provider handle payment. PlotMarkers observes the
purchase event and publishes the resulting owner. For an authenticated Bedrock
check, compare the buyer's actual server UUID against PlotSquared and both
balances before and after restart. Check `mine`, both map layers, an
unaffordable offer and a repeated purchase attempt. Keep the prefix intact.
PlotMarkers uses `Player#getUniqueId()` and PlotSquared plot owners. It needs
no online identity lookup or LuckPerms command.
