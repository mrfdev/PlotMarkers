# PlotMarkers

PlotMarkers is a standalone 1MoreBlock plugin that adds PlotSquared plot markers to BlueMap. It creates clickable point-of-interest markers and plot-border shape markers so players can see plot ownership and plot boundaries on the web map.

The plugin is based on PlotMarkers 2.x and is maintained here for Paper 26 compatibility testing.

## Features

- Creates BlueMap marker sets for configured PlotSquared worlds.
- Adds a POI marker for each plot.
- Adds a shape marker for each base plot, including merged plot outlines.
- Shows owner name, plot ID, first played date, and last played date in marker details.
- Updates markers when plots are claimed, deleted, merged, unlinked, or transferred.
- Supports per-world marker height, colors, opacity, line width, BlueMap map ID override, and custom POI icons.
- Provides `/plotmarkers info`, `version`, `status`, and `debug` diagnostics generated from release metadata.

## Compatibility

- Build JDK: installed Oracle JDK 25 for Gradle and compilation
- Java bytecode target: 25; automated tests and maintained test server: installed Oracle JDK 27
- Paper API target: 26.3
- Compiled Paper API: `io.papermc.paper:paper-api:26.3.build.175-stable`
- PlotSquared API target: `com.intellectualsites.plotsquared:plotsquared-core:7.6.0`
- Release: `2.0.4` build `033`
- Required plugins: BlueMap and PlotSquared
- Soft dependency: Multiverse-Core

PlotMarkers targets Paper 26.3 build 175 STABLE while retaining Java 25 bytecode. The stable build is pinned for reproducible development and testing; see the [verification record](docs/releases/2.0.4-build-033-paper-26.3-stable.md) for runtime results and remaining manual checks.

## Documentation

- [Player guide](docs/player-guide.md)
- [Commands](docs/commands.md)
- [Configuration](docs/configuration.md)
- [Installation](docs/installation.md)
- [Integrations](docs/integrations.md)
- [Troubleshooting](docs/troubleshooting.md)

Canonical public URL:

https://docs.1moreblock.com/custom-server-plugins/plotmarkers/

## Build

With Oracle JDK 25 and Oracle JDK 27 installed, run the canonical local rebuild:

```bash
./scripts/rebuild.sh
```

This runs `./gradlew --no-daemon clean build docsCheck`. Direct wrapper commands
use the same validated selection: Gradle and all compilation use Oracle 25 with
`--release 25`; automated test workers and their child JVMs use Oracle 27. The
Gradle 9.8.2 wrapper supports Java 27 toolchains.

`scripts/java-env.sh` resolves installed homes on each invocation with
`/usr/libexec/java_home -F -v 25` and `-v 27`, then validates the actual major
versions, Oracle vendor, and compilers. Missing or mismatched installations fail
clearly. No JDK is downloaded, and patch upgrades require no project edits.
Use `PLOTMARKERS_BUILD_JAVA_HOME` and `PLOTMARKERS_TEST_JAVA_HOME` only to select
other installed Oracle 25/27 homes; `ONE_MB_BUILD_JAVA_HOME` and
`ONE_MB_TEST_JAVA_HOME` are fallback aliases. The shell's default Java does not
control the build. See [toolchain verification](docs/testing.md) for checks and
override restrictions.

The shaded plugin jar is written to:

```text
build/libs/1MB-PlotMarkers-v2.0.4-033-j25-26.3.jar
```

Release version, build number, Java target, Paper target, API build, stable channel, server checksum, and artifact naming are defined in `gradle.properties`. The `check` task fails when generated metadata or documentation drifts from those values. The test launcher uses the same pins and verifies the server JAR before startup.

The rebuild includes four toolchain regression tests and bytecode verification.
Increment `releaseBuild` for a new release build; keep the same number when repeating verification of that build. The stable migration retains version `2.0.4` and increments the build to `033`; failed or repeated checks reuse that number.

See [build and runtime verification](docs/testing.md) for the Java 27 smoke-test procedure and results. The Paper 26.2 rollback snapshot is tagged `v2.0.3-paper-26.2`.

Gradle also creates a thin jar with the `thin` classifier; install the unclassified shaded jar on the server.

## Installation

The former shared test server no longer exists. See the current
[deployment guidance](docs/installation.md#deployment-target) before choosing a destination.

1. Stop the server.
2. Install BlueMap and PlotSquared.
3. Put `1MB-PlotMarkers-v2.0.4-033-j25-26.3.jar` in the server `plugins/` folder.
4. Start the server once so PlotMarkers can detect PlotSquared plot worlds and generate `plugins/PlotMarkers/config.yml`.
5. Configure BlueMap maps and any per-world PlotMarkers settings.
6. Restart the server so markers are rebuilt with the final configuration.

## Persistent Data

PlotMarkers stores only its Bukkit configuration file and any custom icon files placed in the plugin folder. It does not maintain a database. BlueMap markers are rebuilt from PlotSquared data at startup and updated from PlotSquared events while the server is running.

## License

PlotMarkers is distributed under the GNU General Public License, version 3 or later. See [license.txt](src/main/resources/license.txt).
