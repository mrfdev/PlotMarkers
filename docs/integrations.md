# Integrations

## BlueMap

BlueMap is required. PlotMarkers creates BlueMap marker sets and stores marker data in BlueMap's runtime marker API.

Marker sets:

- `Plots`
- `Shapes`

See [BlueMap map matching](configuration.md#bluemap-map-id-matching) for how PlotMarkers chooses maps for each PlotSquared world.

The standalone plugin owns only its `poimarkers` and `shapemarkers` sets. It skips a map if either ID is occupied and detaches only the objects it installed. Individual marker IDs distinguish area and both coordinates. Links to old individual IDs may need updating. Never enable another PlotMarkers implementation at the same time.

## PlotSquared

PlotSquared is required. PlotMarkers reads PlotSquared plot areas, plots, owners, plot IDs, and plot size information.

PlotMarkers listens for PlotSquared events including:

- Plot claim and auto-claim
- Plot owner change and purchase
- Plot merge
- Plot unlink
- Plot delete

The event handlers queue addresses for a main-thread check against currently owned plots. Cancelled pre-events do not determine the published state. Only reciprocal links contribute to merged outlines. Terrain clearing can unlink a group before its final deletion. After a confirmed deletion the queue checks displayed cells for lost ownership, within the same tick budget. Cells that another player has already reclaimed survive the check. One shared quit handler refreshes the player's markers after four ticks. Ownership comes from PlotSquared UUIDs. Display names and available dates come from local Paper player records. A missing name falls back to the UUID.

## Multiverse-Core

Multiverse-Core is a soft dependency. It is useful on multi-world servers because world managers can ensure plot worlds are loaded before plugins inspect them.

PlotMarkers does not call the Multiverse-Core API directly.

On Paper 26.1 and newer, Multiverse must persist custom worlds by their namespaced dimension key. A world stored at `<level-name>/dimensions/minecraft/builders/` should be imported as:

```text
/mv import minecraft:builders normal --generator PlotSquared
```

The resulting `plugins/Multiverse-Core/worlds.yml` entry must be named `minecraft:builders`, while PlotSquared and Bukkit continue to expose the Bukkit world name as `builders`.

## WorldEdit

Use the [reviewed PlotSquared and EngineHub WorldEdit pairing](installation.md#requirements) on these Paper builds. Compatibility of the stable compile APIs does not establish support for another runtime generator.

## PlaceholderAPI

PlotMarkers does not register PlaceholderAPI placeholders.

## bStats

PlotMarkers uses bStats metrics if metrics are enabled in `plugins/bStats/config.yml`.
