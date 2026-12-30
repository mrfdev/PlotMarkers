# PlotMarkers Player Guide

## Introduction

PlotMarkers shows plot information on BlueMap. When you open the server map, you can see plot markers and plot outlines for supported PlotSquared worlds.

## Find a plot in chat

Run `/plotmarkers mine` and select **Open map** next to a plot to open BlueMap in your browser. You stay in place in game. Only worlds shared by staff appear.

For more than five cells, select **Next** or **Previous**, or enter a page number such as `/plotmarkers mine 2`. A merged property can have several entries in this list even when the map shows a single pin.

## How Players Use It

Open BlueMap and look for the plot layers. Their default names are `Plots` and `Shapes`. Worlds can have different names, starting visibility and zoom ranges.

- `Plots` shows clickable markers near the center of plots.
- `Shapes` shows plot borders and merged plot outlines.

Click a pin to see the plot ID. Depending on the world, you may also see an owner name, plot alias and dates. **First played** and **Last seen** refer to the player's activity on the server.

A merged property may have one pin with its base plot ID and cell count. If the outline says **Multiple owners**, each cell keeps its own pin. Zoom in or out if the pins have faded.

## Available Features

- See which plots are claimed.
- See plot owner names where known.
- See plot IDs in `x;z` format.
- See plot border outlines, including merged plots.
- See marker updates after normal PlotSquared changes such as claiming, deleting, merging, unlinking, and ownership changes.

## Quick Start

1. Open BlueMap in your browser and select the plot world.
2. Enable the `Plots` and `Shapes` marker sets if they are hidden.
3. Click a pin inside a border. If no markers appear, run `/plotmarkers status` in game to see whether the map is still loading.

## Commands

| Command | Description |
| --- | --- |
| `/plotmarkers map [world]` | Get a link to the current world or a named one, such as `/plotmarkers map builders`. |
| `/plotmarkers mine [page]` | List your claimed cells on public maps, five per page. |
| `/plotmarkers here` | Get a link to the claimed cell under your feet. Roads and unclaimed cells have no link. |
| `/plotmarkers info` | Shows what PlotMarkers does, the installed version, and a clickable documentation link. |
| `/plotmarkers version` | Shows the installed release and build number. |
| `/plotmarkers status` | Shows layer readiness, pin and outline counts, and pending updates. |
| `/plotmarkers debug` | Shows technical release and runtime details useful for support. |

## Permissions or Rank Requirements

Everyone can use these commands. Map links appear only for worlds shared by staff. Inspection, refresh and configuration commands are for admins.

Access to claim, merge, delete, or manage plots is controlled by PlotSquared and the server's normal rank permissions.

## Rewards, Costs, Limits, and Cooldowns

Viewing plots and following map links is free. PlotMarkers adds no rewards or cooldowns.

## Placeholders

PlotMarkers does not provide PlaceholderAPI placeholders.

## Important Notes

- Marker data comes from PlotSquared.
- The web map must be available through BlueMap.
- Marker changes may not be instant during heavy startup or world-loading work.
- **Unknown owner** means the server could not identify a name for the owner. The plot is still claimed.

## Related Features

- PlotSquared handles plot claiming, merging, deletion, and ownership.
- BlueMap provides the web map and marker display.

## Technical Documentation

Technical documentation is available in the [project README](../README.md).
