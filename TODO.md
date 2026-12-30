# PlotMarkers roadmap

## 2.0.6 · Merge and publish to GitHub

- [x] Preserve all uncommitted changes and untracked files on `master`. Keep `maintenance/2.0.5` available for fixes.
- [x] Merge `next/2.0.6` into `master`, commit the result, push to GitHub and verify the remote commit. Leave the live server untouched.

## 2.0.7 · Map display and privacy

- [x] Offer one pin per merged property. Keep separate pins when ownership differs and position each pin inside its property, including irregular plots with holes.
- [x] Add per-world switches for markers, outlines and enabled worlds. Preserve current defaults and stable layer IDs.
- [x] Allow custom layer titles, initial visibility and zoom limits. Test hidden layers, crowded maps and mobile screens.
- [x] Offer per-world controls for owner names, first-played and last-seen dates. Keep UUIDs private by default and apply privacy choices to both layers.
- [x] Optionally display safe, escaped PlotSquared aliases. Preserve plot IDs and handle renames.

## 2.1.0 · Finding plots

- [x] Add clickable BlueMap links with a configurable public HTTPS base URL and validated world mappings.
- [x] Provide `/plotmarkers map`, `mine` (paginated, by server UUID) and `here` (current location). Handle console, private maps, unclaimed cells and missing worlds.
- [x] Add admin tools for `worlds`, `inspect <x;z>` and `refresh [world]` with explicit world/area selection, permissions, progress and safe retries.

## 2.1.x · Scale and compatibility

- [x] Benchmark thousands of cells, large merges, deletion scans, cold caches, reloads and concurrent changes. Record tick latency, queue size, memory use and time to readiness. See [measurements](docs/releases/2.1.1-build-044-paper-26.4.1-beta.md) and [rerun instructions](docs/scale.md).
- [ ] Extend the isolated matrix to real Floodgate/Bedrock clients, renamed accounts, economy-backed purchases and the complete server plugin mix.
- [ ] Test unpublished world changes, config migrations, rollback and performance on each supported Paper update.
