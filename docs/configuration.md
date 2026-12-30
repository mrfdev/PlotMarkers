# Configuration

PlotMarkers prepares `plugins/PlotMarkers/config.yml` after the startup delay. It detects PlotSquared plot worlds and adds missing per-world defaults without overwriting existing settings. New world sections include display and privacy options. On upgrades, a complete 2.0.6 file stays byte-identical. Add the options below to each world you want to change. Missing defaults are saved with an atomic file replacement.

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
    one-pin-per-merge: true
    markers-title: "Properties"
    markers-max-distance: 800
    outlines-default-hidden: true
    show-owner-name: false
    show-first-played: false
    show-last-seen: false
    show-alias: false
```

Quote colors so YAML preserves the leading `#`. Use unquoted booleans and numbers.

## Public map links

Links are off by default. To share a map, add a top-level `public-map-url` and a `public-map-id` under the appropriate world. Merge these keys into your existing file.

```yaml
public-map-url: "https://maps.example.org/server/"
worlds:
  builders:
    public-map-id: "builders"
```

Use the public HTTPS address of the BlueMap web app. A DNS hostname, optional port and simple path are supported. Omit credentials, query strings, encoded characters and fragments. PlotMarkers does not contact the URL. Confirm it works from a player's browser before sharing.

Choose the exact, case-sensitive ID from `/plotmarkers worlds`. The ID must be assigned to that world. It cannot create a new binding or select an unrelated map. Leave a world's ID blank to keep it out of `map`, `mine` and `here`. Remove all public IDs before clearing the base address. Run `/plotmarkers check` and `/plotmarkers reload` after editing.

These settings control links in chat. BlueMap access controls and [marker privacy](#privacy) are separate. Check what visitors can access from the public web app, including its map selector.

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
| `public-map-url` | empty | Public HTTPS base address for [map links](#public-map-links). |
| `date-format` | `MM/dd/yy` | Java `SimpleDateFormat` pattern for **First played** and **Last seen**. The popup omits each unavailable date. |

## Per-World Settings

The following keys belong to a world section.

```yaml
worlds:
  <world-name>:
```

| Key | Default | Description |
| --- | --- | --- |
| `public-map-id` | empty | Exact BlueMap ID to share with players in this world. |
| `enabled` | `true` | Set to `false` to skip this world, including map matching and icon loading. |
| `markers-enabled` | `true` | Publish clickable plot pins. |
| `outlines-enabled` | `true` | Publish plot boundaries. |
| `one-pin-per-merge` | `false` | Combine a single owner's merged cells into one pin. |
| `markers-title` / `outlines-title` | `Plots` / `Shapes` | Layer names in the map menu. Use 1–64 plain characters without angle brackets. |
| `markers-default-hidden` / `outlines-default-hidden` | `false` | Start the layer switched off for new viewers. BlueMap can remember the viewer's choice. |
| `markers-min-distance` / `outlines-min-distance` | `0` | Closest camera distance in blocks. |
| `markers-max-distance` / `outlines-max-distance` | `10000000` | Furthest camera distance in blocks. |
| `show-owner-name` | `true` | Include owner names on pins and outlines. Turning this off uses plot IDs for labels. |
| `show-first-played` | `true` | Include the player's first recorded visit to the server. |
| `show-last-seen` | `true` | Include the player's most recent recorded visit. |
| `show-alias` | `false` | Add a plain-text PlotSquared alias to the popup. Player-supplied aliases can identify owners. |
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

By default, each claimed cell gets a pin and each property gets an outline. Renaming a layer leaves its BlueMap ID (`poimarkers` or `shapemarkers`) intact. Turning off both layers has the same display effect as disabling the world. The plugin leaves other plugins' layers alone.

With `one-pin-per-merge`, the pin keeps the base plot ID. Its position is the center of the claimed cell nearest the group's average position, so it stays out of holes and roads. The popup includes the cell count. If owners differ, each cell keeps its pin and the outline says **Multiple owners**. Hiding names does not change this decision.

For crowded maps, try `markers-max-distance: 800` and `outlines-max-distance: 1500`. BlueMap fades pins and outlines as the camera moves. Each layer needs finite values satisfying `0 <= min < max <= 10000000`. These are camera distances in blocks, independent of screen size.

## Privacy

**Hidden layers still send marker data to browsers.** To remove information from BlueMap's marker response, use the four `show-*` settings independently. For a plot-ID-only map, set all four to `false`, as in the example. Disabled layers are omitted. UUIDs are used internally for ownership and never displayed. Other plugins can publish their own information.

When an owner joins with a new name, PlotMarkers queues that server UUID's plots for an update on the next tick. BlueMap can cache the old response briefly. A prefixed name such as `.Builder` stays distinct from `Builder`. A linked account that changes its server UUID needs separate ownership verification in PlotSquared.

Aliases supplement plot IDs. PlotMarkers escapes HTML, filters control and formatting characters, limits aliases to 64 Unicode code points and suppresses UUID-like values. It checks up to 32 alias-enabled cells every 10 ticks. Renames and removals can take a full pass plus BlueMap's cache delay to appear. A merged pin uses the base cell's alias.

Run `/plotmarkers check` and `/plotmarkers reload` and verify the result in a fresh browser session. A rejected reload preserves the previous settings, including previously visible information. During startup a mistyped boolean value for a privacy setting falls back to `false`. A missing key uses its documented default. Changes cannot recall data already fetched by visitors.

## Custom Icons

Set `custom-icon` to a regular image file directly in the PlotMarkers plugin folder, for example `marker_tower_red.png`. Use a simple filename with a PNG, JPEG, GIF, WebP, SVG, ICO or AVIF extension. Directory paths and symbolic links are rejected. Only use trusted images.

Each map receives its own asset URL and the configured anchor. The check reads the local file without writing a BlueMap asset. Verify the image in the browser after applying changes. At startup, a missing, empty, rejected or unwritable image falls back to BlueMap's default icon for that map.

## BlueMap Map ID Matching

Use the actual ID reported by BlueMap on startup. For example, BlueMap 5.31 loads `pm-alias.conf` as `pm_alias`.

PlotMarkers uses all maps for a BlueMap world matching the PlotSquared world name. It also adds the map specified by `bluemap-map-id`. When the setting is empty, PlotMarkers looks for a map whose ID matches the PlotSquared world name. This helps with dimensions stored under the primary save folder.

An unknown explicit ID triggers a warning even if startup finds a same-name map. A single world can use several maps. Assign each map to only one plot world. Run `/plotmarkers status` as an admin to see the active assignments.

## Persistent Data

PlotMarkers does not store a database. Marker content is rebuilt from PlotSquared data at startup and updated through PlotSquared events while the server is running.
