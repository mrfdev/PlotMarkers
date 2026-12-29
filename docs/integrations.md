# Integrations

## BlueMap

BlueMap is required. PlotMarkers creates BlueMap marker sets and stores marker data in BlueMap's runtime marker API.

By default, the **Plots** layer contains a pin for each claimed cell. The **Shapes** layer traces the borders of individual and merged plots.

See [BlueMap map matching](configuration.md#bluemap-map-id-matching) for how PlotMarkers chooses maps for each PlotSquared world.

The standalone plugin owns only its `poimarkers` and `shapemarkers` sets. At startup it skips a map if another plugin owns a requested ID. A disabled layer does not reserve its ID. It detaches only the objects it installed. Individual marker IDs distinguish area and both coordinates. Links to old individual IDs may need updating. Never enable another PlotMarkers implementation at the same time.

Use [the admin commands](commands.md) to check and apply PlotMarkers settings. A BlueMap reload also rebuilds the layers. If you change BlueMap's own map definitions, let BlueMap finish loading them before checking the new map IDs.

## PlotSquared

PlotSquared is required. PlotMarkers reads PlotSquared plot areas, plots, owners, plot IDs, and plot size information.

PlotMarkers updates the map after these PlotSquared events.

- Plot claim and auto-claim
- Plot owner change and purchase
- Plot merge
- Plot unlink
- Plot delete

The event handlers queue addresses for a main-thread check against currently owned plots. Cancelled pre-events do not determine the published state. Only reciprocal links contribute to merged outlines. Terrain clearing can unlink a group before its final deletion. After a confirmed deletion the queue checks displayed cells for lost ownership, within the same tick budget. Cells that another player has already reclaimed survive the check. One shared quit handler refreshes the player's markers after four ticks.

### Owners and dates

PlotSquared supplies the owner's UUID for each cell. PlotMarkers prefers the name from Paper's local player records. If that name is missing, it uses a unique match for the UUID from PlotSquared's local `user_cache.db`. The cache is read-only. Missing or ambiguous matches display **Unknown owner**. This lookup uses no external identity service.

Paper supplies **First played** and **Last seen** independently. Unavailable dates are omitted. If a merged group contains different owner UUIDs, its outline says **Multiple owners**. The individual pins follow the [world’s privacy settings](configuration.md#privacy).

PlotSquared 7.6.1 exposes aliases through `Plot.getAlias()` without a dedicated change event. When enabled, PlotMarkers checks a rotating subset of the displayed cells on the main thread. A change reuses the normal marker update queue.

## Multiverse-Core

Multiverse-Core is a soft dependency. It is useful on multi-world servers because world managers can ensure plot worlds are loaded before plugins inspect them.

PlotMarkers does not call the Multiverse-Core API directly.

On Paper 26.1 and newer, Multiverse must persist custom worlds by their namespaced dimension key. For a [new world](installation.md#new-worlds-only) stored at `<level-name>/dimensions/minecraft/builders/`, use the namespaced key when importing.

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
