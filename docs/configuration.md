# Configuration

PlotMarkers prepares `plugins/PlotMarkers/config.yml` after the startup delay. It detects PlotSquared plot worlds and adds missing per-world defaults without overwriting existing settings. Complete files stay byte-identical. Missing defaults are saved with an atomic file replacement.

## Example

Edit the generated `builders` section for a plot surface at Y 62 and a BlueMap map whose reported ID is `pm_alias`. Keep your other world sections. Leave `bluemap-map-id` empty if automatic matching already finds the right maps.

```yaml
date-format: "yyyy-MM-dd"
worlds:
  builders:
    bluemap-map-id: "pm_alias"
    override-y: true
    y: 63
    fill-color: "#3388ff"
    fill-opacity: 0.1
```

Quote colors so YAML preserves the leading `#`. Use unquoted booleans and numbers.

## Applying changes

1. Save your edits. With `plotmarkers.admin`, run `/plotmarkers check` to validate the file against the loaded worlds, maps and local icons. This check makes no changes.
2. Resolve any warnings and run `/plotmarkers reload`. PlotMarkers checks the current files again and stages new layers. If validation fails or issues a warning, the existing layers stay in place.
3. Wait for completion, then check [status](commands.md#reading-status) and inspect both layers on BlueMap.

A manual reload can stage a changed image under a content-specific asset
name. BlueMap can keep the earlier asset, and its web view can briefly
show cached markers after the command finishes.

Both commands fill in missing defaults in memory only. An authorized BlueMap reload or a planned restart also rebuilds the layers and can save missing defaults. Use the PlotMarkers commands for routine edits.

## Top-Level Settings

| Key | Default | Description |
| --- | --- | --- |
| `date-format` | `MM/dd/yy` | Java `SimpleDateFormat` pattern for **First played** and **Last seen**. The popup omits each unavailable date. |

## Per-World Settings

The following keys belong to a world section.

```yaml
worlds:
  <world-name>:
```

| Key | Default | Description |
| --- | --- | --- |
| `override-y` | `true` | Uses the configured `y` value for marker height. If `false`, PlotMarkers uses the average plot height. |
| `y` | `63` | Marker height when `override-y` is enabled. Normally set this to one block above the plot surface. |
| `bluemap-map-id` | empty | Optional map ID as reported by BlueMap on startup. See [map matching](#bluemap-map-id-matching). |
| `custom-icon` | empty | Optional icon file in the PlotMarkers plugin folder for POI markers. |
| `custom-icon-anchor-x` | `0` | X pixel anchor for the custom icon. |
| `custom-icon-anchor-y` | `0` | Y pixel anchor for the custom icon. |
| `fill-color` | `#3388ff` | Shape marker fill color in `#rrggbb` format. |
| `fill-opacity` | `0.1` | Shape marker fill opacity from `0.0` to `1.0`. |
| `line-color` | `#3388ff` | Shape marker line color in `#rrggbb` format. |
| `line-opacity` | `1.0` | Shape marker line opacity from `0.0` to `1.0`. |
| `line-width` | `5` | Nonnegative integer border width. |

At startup, an invalid date format, color, opacity, line width or mistyped setting produces a warning and an in-memory default. Malformed YAML or a world section that is not a mapping stops the load and leaves the file intact. Correct the file and [check it again](#applying-changes).

## Marker Sets

For each configured world with a matching BlueMap map, the **Plots** layer shows a POI marker for each owned cell. The **Shapes** layer shows plot borders and merged outlines.

## Custom Icons

Set `custom-icon` to a regular image file directly in the PlotMarkers plugin folder, for example `marker_tower_red.png`. Use a simple filename with a PNG, JPEG, GIF, WebP, SVG, ICO or AVIF extension. Directory paths and symbolic links are rejected. Only use trusted images.

Each map receives its own asset URL and the configured anchor. The check reads the local file without writing a BlueMap asset. Verify the image in the browser after applying changes. At startup, a missing, empty, rejected or unwritable image falls back to BlueMap's default icon for that map.

## BlueMap Map ID Matching

Use the actual ID reported by BlueMap on startup. For example, BlueMap 5.31 loads `pm-alias.conf` as `pm_alias`.

PlotMarkers uses all maps for a BlueMap world matching the PlotSquared world name. It also adds the map specified by `bluemap-map-id`. When the setting is empty, PlotMarkers looks for a map whose ID matches the PlotSquared world name. This helps with dimensions stored under the primary save folder.

An unknown explicit ID triggers a warning even if startup finds a same-name map. A single world can use several maps. Assign each map to only one plot world. Run `/plotmarkers status` as an admin to see the active assignments.

## Persistent Data

PlotMarkers does not store a database. Marker content is rebuilt from PlotSquared data at startup and updated through PlotSquared events while the server is running.
