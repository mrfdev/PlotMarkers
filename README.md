# PlotMarkers

PlotMarkers is a standalone 1MoreBlock plugin that adds PlotSquared plot markers to BlueMap. It creates clickable point-of-interest markers and plot-border shape markers so players can see plot ownership and plot boundaries on the web map.

This repository owns the standalone plugin. It requires no 1MB-Library or BlueMapAddons module.

## Features

- Find public plots with `/plotmarkers mine`, `here` and `map`. [Public links](docs/configuration.md#public-map-links) require an HTTPS address and an explicit map ID per world.
- List worlds, inspect an exact cell and refresh a single world or all active worlds with [admin commands](docs/commands.md#inspecting-and-refreshing).
- Creates BlueMap marker sets for configured PlotSquared worlds.
- Shows one pin per claimed cell by default, with an option to combine same-owner merges. Pins stay inside irregular properties and outside holes.
- Adds a shape marker for each base plot, including merged plot outlines.
- Lets each world choose layer titles, initial visibility, camera distance ranges and which layers to publish.
- Controls owner names, first-played dates and last-seen dates independently. PlotSquared aliases are optional and escaped.
- Refreshes an owner's plots on join using the server UUID. Names come from local records and raw UUIDs stay private.
- Updates markers when plots are claimed, deleted, merged, unlinked, or transferred.
- Supports per-world marker height, colors, opacity, line width, BlueMap map ID override, and custom POI icons.
- Reports marker readiness, counts and pending work in `/plotmarkers status`.
- Lets admins validate changes with `/plotmarkers check` and rebuild with `/plotmarkers reload` while the current layers remain visible.

For a quieter map, try [one pin per merged property](docs/configuration.md#marker-sets). To remove personal details from the public marker data, use the [privacy settings](docs/configuration.md#privacy) and verify the result after reloading.

## Compatibility

- Release: `2.1.2` build `045`
- Paper 26.4.1 build 91 BETA with `io.papermc.paper:paper-api:26.4.1.build.91-beta`
- Compatibility runtime on Paper 26.4.1 build 90 BETA
- Installed Oracle JDK 25 for Gradle and Java 25 bytecode, Oracle JDK 27 for tests and Paper
- Required BlueMap 5.31 and patched PlotSquared 7.6.1 Premium PR4993 with EngineHub WorldEdit
- Optional Multiverse-Core 5.9.0 for world loading

See [runtime pins and verification](docs/releases/2.1.2-build-045-paper-26.4.1-beta.md),
[26.4 history](docs/releases/2.0.4-build-036-paper-26.4-alpha.md) and
[26.3 history](docs/releases/2.0.4-build-035-paper-26.3-stable.md).

## Documentation

- [First install](docs/installation.md#first-install)
- [Scale benchmarks and synthetic fixtures](docs/scale.md)
- [Account, purchase and plugin mix tests](docs/testing.md#accounts-purchases-and-plugin-mix)
- [Roadmap](TODO.md)
- [Changelog](CHANGELOG.md)
- [Player guide](docs/player-guide.md)
- [Commands](docs/commands.md)
- [Configuration](docs/configuration.md)
- [Installation](docs/installation.md)
- [Integrations](docs/integrations.md)
- [Troubleshooting](docs/troubleshooting.md)

[Public player guide](https://docs.1moreblock.com/player-guides/custom-server-plugins/plotmarkers/)

## Build

Before **every plugin compile**, set `releaseBuild` in `gradle.properties` to the
next unused number above every known build, including failed attempts. This
also applies to fixes and deliberate recompiles. Never reuse numbers or rename
an old JAR. Testing an existing artifact consumes no number. Follow the
[build checks](docs/testing.md#build-number-and-dependency-verification), then run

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
build/libs/1MB-PlotMarkers-v2.1.2-045-j25-26.4.1.jar
```

Release version, build number, Java target, Paper target, API build, channel,
server checksum, and artifact naming are defined in `gradle.properties`. The
`check` task fails when generated metadata or documentation drifts from those
values. The test launcher uses the same pins and verifies the server JAR before
startup.

The canonical build uses strict SHA-256 dependency verification, treats compiler
deprecation warnings as errors, runs the test suite and inspects both JARs.
Only install the unclassified shaded JAR. See [testing](docs/testing.md) for
the macOS integration tests.

## Installation

Follow the [deployment and rollback instructions](docs/installation.md#deployment-target)
after authorization. Use one standalone PlotMarkers JAR, keep the plugin data
directory and verify the provider builds before startup.

## Persistent Data

PlotMarkers stores only its Bukkit configuration file and any custom icon files placed in the plugin folder. It does not maintain a database. BlueMap markers are rebuilt from PlotSquared data at startup and updated from PlotSquared events while the server is running.

## License

PlotMarkers is distributed under the GNU General Public License, version 3 or later. See [license.txt](src/main/resources/license.txt).
