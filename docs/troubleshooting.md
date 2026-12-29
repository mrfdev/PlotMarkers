# Troubleshooting

## No Markers Appear

Start with [`/plotmarkers status`](commands.md#reading-status). If the command is unavailable, check the startup log for dependency errors.

1. Wait for loading to finish. Confirm BlueMap and PlotSquared are enabled.
2. Select the right map and enable the plot layers. Check custom titles and remembered visibility in the menu. Try zooming in and out. A ready world with no claims has zero pins and outlines.
3. If you expect claims, run `/plotmarkers status` as an admin. Check which maps are active for the plot world. Look for both `[PlotMarkers] Created` totals in the startup log.
4. Run `/plotmarkers check` to find configuration and map assignment issues. Confirm the world is loaded in PlotSquared.

## Fewer pins or missing details

Check [display and privacy settings](configuration.md#marker-sets) for that world. A merged property can show a single pin. Layers can be disabled or start hidden. If an alias is missing, check `show-alias`, allow a refresh cycle and verify the alias on the base plot. If private details remain after an edit, verify the reload succeeded and check the map in a fresh browser session.

## No BlueMap Definition For World

BlueMap needs a loaded map for the plot world. If the names differ, use the [ID BlueMap reports](configuration.md#bluemap-map-id-matching) for `worlds.<world>.bluemap-map-id` in `plugins/PlotMarkers/config.yml`. For example, `pm-alias.conf` can load as `pm_alias`.

If you created a new BlueMap map, load it in BlueMap first. Then run `/plotmarkers check`, fix any warnings and run `/plotmarkers reload`.

## Duplicate Map or Marker Set

- If two plot worlds target one map, review both automatic matches and explicit IDs. Remove the conflicting assignment.
- If a marker set ID is already in use, check for another plugin registering `poimarkers` or `shapemarkers`. Keep only one PlotMarkers implementation enabled.

## PlotSquared Says A World Was Not Properly Loaded

This means PlotSquared has an area configuration for a world that was not loaded correctly. Do not ignore the warning if PlotMarkers creates zero markers or PlotSquared logs a scheduled-task exception.

On a new setup, follow the [world import instructions](installation.md#new-worlds-only). For an existing world, check the loader configuration before changing anything. With Multiverse-Core and the example `builders` world, verify the following after a planned restart.

- `/mv info minecraft:builders` reports `World Name: builders` and `Generator: PlotSquared`.
- The log contains `Detected world load for 'builders'`.
- The log contains a load line for `minecraft:builders`.
- PlotMarkers creates POI and shape markers if the world has claims.
- PlotSquared does not log `PLOT AREA CANNOT BE NULL` during shutdown.

## BlueMap Fallback Dimension Warning

BlueMap may use fallback metadata for a custom dimension such as `minecraft:builders`. Check the map's primary save folder and namespaced dimension. This example uses a save folder named `spawn`.

```hocon
world: "spawn"
dimension: "minecraft:builders"
```

If BlueMap loads the expected map and PlotMarkers creates nonzero markers, the fallback warning alone is not a PlotMarkers failure.

## Marker Height Is Wrong

For a plot surface at Y 62, set the pin and outline height to 63.

```yaml
worlds:
  <world>:
    override-y: true
    y: 63
```

Set `y` to one block above the plot surface. If you want PlotMarkers to use the average plot height, set `override-y` to `false`.

## Custom Icon Does Not Show

- Confirm the icon is a regular, nonempty image directly inside the PlotMarkers plugin folder. Check the [filename restrictions](configuration.md#custom-icons).
- Confirm `custom-icon` matches the file name.
- Confirm BlueMap loaded successfully.
- Check the log for an icon-copy warning.

## Config Changes Did Not Apply

`/plotmarkers check` only previews your settings. To apply them, run `/plotmarkers reload` with `plotmarkers.admin`. If an operation is busy, wait for it to finish. If validation reports a warning or error, the previous layers remain active. Correct the file, repeat the check and reload, then verify the result with `/plotmarkers status`.

Startup can use fallback settings that a manual reload will reject. For example, remove the `custom-icon` value if you want to use BlueMap's default icon.

## Unknown Owner or Missing Dates

The plot is still claimed. A pin shows **Unknown owner** when the [local records](integrations.md#owners-and-dates) cannot supply a reliable name. Each missing date is omitted independently. For a merged outline labeled **Multiple owners**, select the individual pins.

## Hard Compatibility Errors

If the log shows `NoSuchMethodError`, `NoClassDefFoundError`, `ClassNotFoundException`, `UnsupportedClassVersionError`, or an enable exception involving PlotMarkers, capture the full startup log and the exact Paper, BlueMap, PlotSquared, Java, and PlotMarkers versions.

Run `/plotmarkers debug` to capture the generated plugin version/build, exact compiled Paper API, Java target/runtime, server version, and integration state.
