# PlotMarkers Player Guide

## Introduction

PlotMarkers shows plot information on BlueMap. When you open the server map, you can see plot markers and plot outlines for supported PlotSquared worlds.

## How Players Use It

Open BlueMap and look for the marker sets named `Plots` and `Shapes`.

- `Plots` shows clickable markers near the center of plots.
- `Shapes` shows plot borders and merged plot outlines.

Click a pin to see **Owner** and **Plot**. **First played** and **Last seen** appear only when the server has those dates. They describe the player's activity on the server.

A merged plot has a pin for each claimed cell. If the outline says **Multiple owners**, select a pin to see who owns that cell.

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
| `/plotmarkers info` | Shows what PlotMarkers does, the installed version, and a clickable documentation link. |
| `/plotmarkers version` | Shows the installed release and build number. |
| `/plotmarkers status` | Shows layer readiness, pin and outline counts, and pending updates. |
| `/plotmarkers debug` | Shows technical release and runtime details useful for support. |

## Permissions or Rank Requirements

Everyone can use the four commands above. Configuration checks and reloads are for admins.

Access to claim, merge, delete, or manage plots is controlled by PlotSquared and the server's normal rank permissions.

## Rewards, Costs, Limits, and Cooldowns

PlotMarkers does not add rewards, costs, cooldowns, or repeatable reward claims. It only displays plot information on BlueMap.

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
