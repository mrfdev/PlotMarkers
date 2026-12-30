# Installation

## Requirements

- The maintained target is Paper 26.4.1 build 91 BETA. The compatibility target
  is build 90 BETA. Both use the same standalone PlotMarkers JAR.
- Use installed Oracle JDK 27 for the maintained server tests. The plugin
  targets Java 25 bytecode and compiles against
  `io.papermc.paper:paper-api:26.4.1.build.91-beta`.
- Use BlueMap 5.31, PlotSquared 7.6.1 Premium with the reviewed PR4993 patch,
  and EngineHub WorldEdit 7.4.7 snapshot 7756 on #90 or 7762 on #91.
  The compile APIs are BlueMap 2.8.4, PlotSquared Core 7.6.1 and WorldEdit Core 7.4.6.
  Keep the approved provider combination for new terrain. See the
  [compatibility record](releases/2.1.2-build-045-paper-26.4.1-beta.md)
  for the separate PlotSquared 7.7.0 test on existing terrain. FAWE was outside this matrix.
- Multiverse-Core 5.9.0 is optional. The plot world must be loaded.
  Keep any bundled PlotMarkers module in another plugin disabled.

## First install

1. Confirm PlotSquared has loaded the plot world and BlueMap shows its terrain.
   For an existing installation, follow the [upgrade steps](#deployment-target).
2. With authorization and a backup, stop Paper cleanly and place the verified
   shaded JAR in `plugins/`. Leave the `-thin.jar` out.
3. Start Paper. PlotMarkers waits 40 ticks before preparing
   `plugins/PlotMarkers/config.yml` and building the layers. Check
   [marker status](commands.md#reading-status) with `/plotmarkers status`.
4. As an admin, run `/plotmarkers check`. If a world needs an explicit map ID,
   follow the [configuration example](configuration.md#example), check again
   and apply the change with `/plotmarkers reload`.
5. On BlueMap, select the plot world and enable **Plots** and **Shapes**.
   With default settings, two merged plots show two pins and one outline.
   Review [privacy and layer settings](configuration.md#privacy) before sharing the map.
   A world with no claims can show zero of each.

## Build from source

Before each compile, reserve the next unused `releaseBuild` in
`gradle.properties` and update the release references. Run
`./scripts/rebuild.sh`. Installed Oracle JDK 25 runs Gradle and
both compilers. Installed Oracle JDK 27 runs tests. Both are detected and
validated on each invocation. Rechecking an existing JAR does not require
a build. Use only this shaded artifact.

```text
build/libs/1MB-PlotMarkers-v2.1.2-045-j25-26.4.1.jar
```

## Deployment target

Choose the server that hosts the intended PlotSquared worlds and BlueMap maps.
Confirm the destination and retain a backup before replacing an installed JAR.
The former shared test server has been retired.

Deployment and live server operations require separate explicit authorization.
Review the checksum and test limitations for the exact build. This is a plugin-only update.
Do not upgrade Paper, replace providers, regenerate terrain or reimport existing
worlds as part of this procedure.

1. Recheck the running Paper build, dependencies, installed PlotMarkers filename,
   SHA-256, current marker counts and any existing warnings. Compare the candidate
   with the recorded SHA-256 using `shasum -a 256`. Stop if the stack has drifted.
2. In an approved maintenance window, stop Paper cleanly and wait for world saves.
   Save the original JAR outside every plugin loading directory along with the
   complete `plugins/PlotMarkers/` folder, BlueMap config and assets, PlotSquared
   storage, world configuration and a consistent server backup. Keep them private.
3. Put only the verified shaded JAR in `plugins/`. Preserve data folders, custom
   icons, permissions and providers. Check for duplicate or queued JARs.
4. Start normally. Check that PlotMarkers enables once, then run
   `/plotmarkers version`, `/plotmarkers status` and `/plotmarkers debug`.
   Confirm the actual runtime build and the compiled #91 API separately.
   Wait for marker readiness, then run `/plotmarkers check` as an admin.
5. Check the log for both marker totals. Compare the Plots and Shapes layers,
   owners, dates, merged outlines and custom icon anchors on BlueMap with the
   baseline. Previously unknown owners can now show a cached name. Expect
   unavailable date rows to disappear and mixed groups to identify multiple
   owners. Verify actual plot ownership in PlotSquared if a name looks stale.

## Rollback

If startup, data, counts, owner details, gameplay or map behavior regresses,
stop the approved deployment and keep the logs. With authorization for the
server operation, stop cleanly, move the new JAR out, restore the **exact**
pre-change JAR and changed PlotMarkers settings or assets from the backup.
Restart, recheck provider status, counts and map behavior. PlotMarkers owns no
database. Never revert player progress, the plot database or a world as a
routine plugin rollback. Investigate discrepancies separately. Builds 035 and
036 are historical references for other Paper targets.

## New worlds only

For a separate plot dimension at `spawn/dimensions/minecraft/builders/` with
`level-name=spawn`, the Multiverse import on a new setup is

```text
/mv import minecraft:builders normal --generator PlotSquared
```

After a planned restart, confirm `/mv info minecraft:builders` reports the
Bukkit world name `builders` and generator `PlotSquared`. Configure BlueMap's
dimension and map ID as described in [configuration](configuration.md).
