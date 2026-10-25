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

Release properties in `gradle.properties` reserve version 2.0.4 and build 032.
Increment each once for this release; reuse 032 after failed or repeated checks.
The exact API is `io.papermc.paper:paper-api:26.3.build.41-alpha`. The ALPHA channel
is deliberate. Never fall back to Paper 26.2 when a 26.3 build or test fails.

## Full rebuild

```bash
./scripts/rebuild.sh
```

This runs `./gradlew --no-daemon clean build docsCheck`. Checks cover release
metadata and current documentation, the launcher metadata, both JAR
descriptors, the mappings namespace, and all packaged classes. Plugin classes must
target Java 25; bundled library classes may target older Java but cannot require
newer or preview bytecode. Main and test class files must use major 69 without
preview bytecode. `-Xlint:deprecation -Werror` remains enabled.

Four JUnit toolchain regression tests check the actual test-worker Java version,
vendor, and selected home; plugin and test bytecode; and child JVMs launched from
both `JAVA_HOME` and `PATH`. These verify build infrastructure. The separate
populated Paper fixture below provides plugin integration coverage.

To report the actual Gradle JVM, compiler executable, and test launcher paths,
versions, and vendors without a rebuild, run:

```bash
./gradlew --no-daemon verifyJavaToolchains
```

The full rebuild also runs this task. Inspect `build/test-results/test/` and
`build/reports/tests/test/` for test results; test output records actual worker and
child JVM identities. Report successful execution and any failures from the
current run rather than treating toolchain configuration alone as verification.

The shaded JAR is the deployment artifact. The thin JAR is also built and checked,
but requires externally supplied BMUtils and bStats and is never installed alongside
the shaded JAR.

## Local toolchain verification, 2026-10-25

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

## Local Paper smoke tests

Keep `servers/Paper-26.2/` and `servers/jdk-refresh-031/` intact as rollback material.
The independent clone is `servers/Paper-26.3/`. All server data, downloads, artifacts,
and raw evidence stay under ignored `servers/`.

The new instance uses session `plotmarkers-paper-26-3-032` and loopback ports 28763
(TCP game), 28764 (UDP query, disabled), 28765 (TCP RCON, disabled), and 28766
(TCP BlueMap). Check availability before each run. DiscordSRV is inactive. Keep
Paper's duplication, unsafe portal, tripwire, and oversized-component protections
at their safe defaults.

The copied `1MB-minecraft.sh` selects Paper 26.3 and Java 27. PaperScript uses ALPHA
for both `default_channel` and `check_latest_channel_only`; copied 26.2 state,
cache, download, and launcher records were archived outside the active instance.
Stage only the reviewed exact build:

```bash
cd servers/Paper-26.3
./paperscript.sh --yes --no-metadata-cache download --version 26.3 --build 41 --channel ALPHA
./paperscript.sh verify
```

Install the shaded build as the only PlotMarkers JAR, then start from the repo root:

```bash
./scripts/start-test-server.sh
```

This selects the validated installed Oracle JDK 27 and checks the pinned server JAR's SHA-256 before startup.
It does not invoke the shared server. After Paper readiness and marker creation,
run these console commands:

```text
version
plugins
version BlueMap
version PlotSquared
version WorldEdit
version PlotMarkers
plotmarkers
plotmarkers info
plotmarkers version
plotmarkers status
plotmarkers debug
plotmarkers invalid
plotmarkers info extra
mv info minecraft:builders
bluemap
bluemap reload
stop
```

Wait for both marker-creation messages and reload completion before `stop`.
Verify diagnostics against release properties, enabled integrations, usage
responses, the `builders` world generator, and the HTTP marker data at
`http://127.0.0.1:28766/maps/builders/live/markers.json`. This populated fixture
must produce 361 POIs and 114 shapes, unchanged by reload. Require clean plugin
disable, saved worlds, exit 0, and no linkage/class-version or scheduled-task errors.

For the thin JAR, use the retained test-only `PlotMarkersTestLibraries` fixture
from `servers/jdk-refresh-031/thin-libraries/`. It supplies BMUtils 5.0.1 and
bStats Bukkit/Base 3.1.0. Only that test process uses
`JAVA_TOOL_OPTIONS=-Dbstats.relocatecheck=false`, because the fixture intentionally
provides unrelocated dependencies. Restore the shaded JAR and remove the fixture
afterward. Normal shaded operation keeps bStats relocation checking enabled.

The ignored `servers/upgrade-032/smoke.py` automates the diagnostics, HTTP checks,
reload and shutdown for `shaded` or `thin`, after installing the selected JAR.
See [the release record](releases/2.0.4-paper-26.3.md) for exact results and remaining
manual gameplay checks. The [build 031 record](releases/2.0.3-build-031-tests.md)
contains the historical Paper 26.2 procedure and evidence.
