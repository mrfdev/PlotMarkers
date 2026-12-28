# Commands

PlotMarkers exposes one command with four diagnostic subcommands.

| Command | Description | Permission |
| --- | --- | --- |
| `/plotmarkers info` | Shows the plugin version and build, short description, Paper and Java targets, and documentation link. | None |
| `/plotmarkers version` | Shows the plugin version, release build number, and artifact filename. | None |
| `/plotmarkers status` | Shows the configured-world count and whether PlotMarkers, BlueMap, PlotSquared, and Multiverse-Core are enabled. | None |
| `/plotmarkers debug` | Shows release metadata, compiled Paper API and channel, Java target and runtime, server version, configured-world count, and integration status. | None |

Running `/plotmarkers` without arguments also shows the info output. The first argument supports case-insensitive tab completion. Paper registers the command and its `/plotmarkers:plotmarkers` namespace through `BasicCommand` at enable time. It has no permission gate. The debug output identifies the compiled API and running server separately.

Unknown subcommands and extra arguments show this usage message.

```text
Usage: /plotmarkers [info|version|status|debug]
```

Use PlotSquared commands to claim or manage plots.
