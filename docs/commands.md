# Commands

Run `/plotmarkers` for the same help as `/plotmarkers info`. To claim or manage a plot, use PlotSquared.

| Command | Description | Permission |
| --- | --- | --- |
| `/plotmarkers info` | Shows the plugin version and build, short description, Paper and Java targets, and documentation link. | None |
| `/plotmarkers version` | Shows the plugin version, release build number, and artifact filename. | None |
| `/plotmarkers status` | Shows marker readiness, active worlds and maps, live pin and outline counts, pending work, initial build time and integration status. Admins also see world-to-map assignments. | None |
| `/plotmarkers debug` | Shows release metadata, compiled Paper API and channel, Java target and runtime, server version, configured-world count, and integration status. | None |
| `/plotmarkers check` | Checks settings, loaded worlds, current BlueMap IDs, duplicate map assignments and local icon files. Leaves files and layers untouched. | `plotmarkers.admin` |
| `/plotmarkers reload` | Validates the current settings and rebuilds only the PlotMarkers layers. A validation warning or error leaves the existing layers in place. | `plotmarkers.admin` |

Operators have `plotmarkers.admin` by default. The first argument supports case-insensitive tab completion. Paper also registers the namespaced command `/plotmarkers:plotmarkers`.

## Reading status

| State | What to do |
| --- | --- |
| Loading | Wait for the initial marker build to finish before comparing counts. |
| Ready | Open the map and enable **Plots** and **Shapes**. An unclaimed world can have zero markers. |
| Disabled | All configured worlds or both layers are disabled. Enable a world and at least one layer to restore markers. |
| Partial | Check which maps are active and investigate the warnings. |
| Failed | Review the startup log and run `/plotmarkers check` as an admin. |

After editing [configuration](configuration.md), run `/plotmarkers check`, fix any warnings, then run `/plotmarkers reload`. Wait for the current operation to finish if PlotMarkers reports it is busy. Confirm the result with `/plotmarkers status`.
