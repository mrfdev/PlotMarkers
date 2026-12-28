# Configuration

PlotMarkers prepares `plugins/PlotMarkers/config.yml` after the startup delay. It detects PlotSquared plot worlds and adds missing per-world defaults without overwriting existing settings. Complete files stay byte-identical. Missing defaults are saved with an atomic file replacement.

An authorized BlueMap reload or a planned restart rereads settings and rebuilds the marker sets. Wait for both marker totals before checking the map or requesting another reload.

## Top-Level Settings

| Key | Default | Description |
| --- | --- | --- |
| `date-format` | `MM/dd/yy` | Java `SimpleDateFormat` pattern used for first-played and last-played dates in marker details. |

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
| `bluemap-map-id` | empty | Optional BlueMap map ID, usually the BlueMap map config filename without `.conf`. See [map matching](#bluemap-map-id-matching). |
| `custom-icon` | empty | Optional icon file in the PlotMarkers plugin folder for POI markers. |
| `custom-icon-anchor-x` | `0` | X pixel anchor for the custom icon. |
| `custom-icon-anchor-y` | `0` | Y pixel anchor for the custom icon. |
| `fill-color` | `#3388ff` | Shape marker fill color in `#rrggbb` format. |
| `fill-opacity` | `0.1` | Shape marker fill opacity from `0.0` to `1.0`. |
| `line-color` | `#3388ff` | Shape marker line color in `#rrggbb` format. |
| `line-opacity` | `1.0` | Shape marker line opacity from `0.0` to `1.0`. |
| `line-width` | `5` | Nonnegative integer border width. |

An invalid date format, color, opacity or line width produces a warning and an in-memory default. Invalid YAML or a non-mapping world section stops the new load and leaves the file intact. Correct the file and reload BlueMap. A missing first-played date displays as `Unknown`. A missing last-seen date falls back to first played.

## Marker Sets

For each configured world with a matching BlueMap map, the **Plots** layer shows a POI marker for each owned cell. The **Shapes** layer shows plot borders and merged outlines.

## Custom Icons

Set `custom-icon` to a regular image file directly in the PlotMarkers plugin folder, for example `marker_tower_red.png`. Use a simple filename with a PNG, JPEG, GIF, WebP, SVG, ICO or AVIF extension. Directory paths and symbolic links are rejected. Only use trusted images. Each map receives its own asset URL and the configured anchor. A missing, empty, rejected or unwritable image falls back to BlueMap's default icon for that map.

## BlueMap Map ID Matching

Use the actual ID reported by BlueMap on startup. For example, BlueMap 5.31 loads `pm-alias.conf` as `pm_alias`.

PlotMarkers uses all maps for a BlueMap world that matches the PlotSquared world name. It also adds the map identified by `bluemap-map-id` if that map exists. If the setting is empty or the map ID is unknown, PlotMarkers looks for a map whose ID matches the PlotSquared world name. This lookup supports Paper worlds stored as dimensions under the primary save folder, where the BlueMap world name may be the primary save folder.

## Persistent Data

PlotMarkers does not store a database. Marker content is rebuilt from PlotSquared data at startup and updated through PlotSquared events while the server is running.
