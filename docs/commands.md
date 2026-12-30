# Commands

Run `/plotmarkers` for the same help as `/plotmarkers info`. To claim or manage a plot, use PlotSquared.

| Command | Description | Permission |
| --- | --- | --- |
| `/plotmarkers map [world]` | Open the current or named public map. The console lists public URLs if the world is omitted. | None |
| `/plotmarkers mine [page]` | List your claimed cells on public maps, five per page, with clickable links and page buttons. | Player |
| `/plotmarkers here` | Open the claimed cell under your feet. Roads and unclaimed cells have no link. | Player |
| `/plotmarkers worlds` | List configured and detected worlds, exact area IDs, layer availability and public link status. | `plotmarkers.admin` |
| `/plotmarkers inspect <x;z> [world [area]]` | Compare an exact cell's ownership state with its indexed group, pin and outline on each map. | `plotmarkers.admin` |
| `/plotmarkers refresh [world]` | Rebuild one world or all active worlds using the current settings and icons. | `plotmarkers.admin` |
| `/plotmarkers info` | Shows the plugin version and build, short description, Paper and Java targets, and documentation link. | None |
| `/plotmarkers version` | Shows the plugin version, release build number, and artifact filename. | None |
| `/plotmarkers status` | Shows marker readiness, active worlds and maps, live pin and outline counts, pending work, initial build time and integration status. Admins also see world-to-map assignments. | None |
| `/plotmarkers debug` | Shows release metadata, compiled Paper API and channel, Java target and runtime, server version, configured-world count, and integration status. | None |
| `/plotmarkers check` | Checks settings, loaded worlds, current BlueMap IDs, duplicate map assignments and local icon files. Leaves files and layers untouched. | `plotmarkers.admin` |
| `/plotmarkers reload` | Validates the current settings and rebuilds only the PlotMarkers layers. A validation warning or error leaves the existing layers in place. | `plotmarkers.admin` |

Operators have `plotmarkers.admin` by default. Use Tab to complete command names and public worlds for `map`. Admins can also complete worlds for `refresh` and worlds and areas for `inspect`. Use the exact spelling of the suggested name. Paper also registers `/plotmarkers:plotmarkers`.

## Finding plots

[Enable public links](configuration.md#public-map-links) for each map you wish to share. `mine` checks the current server UUID, including Bedrock accounts. It lists each physical cell even when a merged property has a single pin. It never searches by name. A map that lacks a public link is omitted. These commands do not teleport or modify plots.

## Inspecting and refreshing

Use `/plotmarkers worlds` to see the exact world and area names. Try `/plotmarkers inspect -3;2 builders`. Players may omit the world in their current plot world. Console must specify it. When there is more than one area, supply its ID as well. A dash identifies the unnamed area. Inspections report claim and marker state without printing an owner's UUID.

Use `/plotmarkers refresh builders` to rescan claims in one world. Omit the world for all active maps. Current layers remain in place until the replacement is ready. Watch `/plotmarkers status` for progress. A concurrent operation is refused. Wait for it to finish before retrying. If BlueMap restarts, wait for setup to finish. If permissions change or the requesting player leaves, the pending operation is cancelled.

A refresh uses the settings, icon assets and name cache from the active map generation. To read changes from disk, run `/plotmarkers check` and `/plotmarkers reload` instead.

## Reading status

| State | What to do |
| --- | --- |
| Loading | Wait for the initial marker build to finish before comparing counts. |
| Ready | Open the map and enable **Plots** and **Shapes**. An unclaimed world can have zero markers. |
| Disabled | All configured worlds or both layers are disabled. Enable a world and at least one layer to restore markers. |
| Partial | Check which maps are active and investigate the warnings. |
| Failed | Review the startup log and run `/plotmarkers check` as an admin. |

After editing [configuration](configuration.md), run `/plotmarkers check`, fix any warnings, then run `/plotmarkers reload`. Wait for the current operation to finish if PlotMarkers reports it is busy. Confirm the result with `/plotmarkers status`.
