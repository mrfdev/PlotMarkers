# PlotMarkers changelog

## 2.1.2 build 045 · Local candidate

- Update plot pins and outlines on join when an account has changed its name. Ownership still follows the server UUID.
- Add [local compatibility checks](docs/releases/2.1.2-build-045-paper-26.4.1-beta.md) for renamed owners, Floodgate identities, plot purchases and plugin coexistence.

## 2.1.1 build 044 · Local candidate

- Reduced redraw costs for single plots, filled rectangles and large merges. Plot IDs, privacy controls and map settings are unchanged.
- Added [repeatable local scale checks](docs/releases/2.1.1-build-044-paper-26.4.1-beta.md) for merged plots, refreshes, cache lookups and deletion.

## 2.1.0 build 043 · 2026-12-30

[Local build record](docs/releases/2.1.0-build-043-paper-26.4.1-beta.md) · [Player and admin commands](docs/commands.md)

- Open public maps and find claimed cells in chat. List your plots by server UUID, five per page.
- Keep links disabled until the administrator chooses an HTTPS address and exact public map IDs.
- List worlds, inspect an individual cell and refresh the selected world's markers without applying file edits.
- Verified locally with 50 automated tests and 12 integration scenarios across Paper 26.4.1 builds 90 and 91.

## 2.0.7 build 041 · 2026-12-29

[Local release record](docs/releases/2.0.7-build-041-paper-26.4.1-beta.md) · [Display and privacy settings](docs/configuration.md#marker-sets)

- Combine a merged property's pins when all cells have the same owner. Keep its base ID and place the pin on an owned cell, including properties with holes.
- Enable worlds, pins and outlines separately. Customize each layer's name, starting visibility and camera distance range without changing layer IDs.
- Hide owner names and either date independently on both layers. Optionally show escaped PlotSquared aliases and refresh renames and removals.
- Keep existing settings and default marker output. Report intentionally disabled maps through `/plotmarkers status`.

## 2.0.6 build 040 · 2026-12-28

[Local release record](docs/releases/2.0.6-build-040-paper-26.4.1-beta.md) · [Roadmap](TODO.md)

- Show labeled plot details, preserve the current Paper name when known and use unique names from PlotSquared's local cache for other owners. Display **Unknown owner** when records are missing or ambiguous. Omit unavailable dates.
- Show **Multiple owners** on shared outlines and keep individual cells clickable. Existing marker IDs, layers and styling are preserved.
- Report actual readiness, bindings, live counts, pending work and build time through `/plotmarkers status`. Show map assignments and failure details to admins.
- Add read-only `/plotmarkers check` and staged `/plotmarkers reload` for `plotmarkers.admin` (operators by default). Keep working layers on validation failure and rebuild from the previous settings if a BlueMap reload encounters malformed YAML.
- Detect stale world entries, incorrect map IDs, conflicting layers and mistyped settings. Recheck partial icon writes, recover released layer IDs and wait for BlueMap to initialize.

[Build 039](docs/releases/2.0.6-build-039-paper-26.4.1-beta.md) was a local trial superseded by 040. Do not deploy it.

## 2.0.5 build 038 · 2026-12-27

Standalone release candidate for Paper 26.4.1 BETA. Includes the 037 compatibility changes below. [Release evidence](docs/releases/2.0.5-build-038-paper-26.4.1-beta.md)

- Fix the remaining pin and outline after deleting a merged plot. Recheck displayed cells against PlotSquared after a confirmed deletion, even when an earlier unlink already split the marker group.
- Cover the intermediate split and preserve a rapid reclaim. Add a one-player merged deletion regression and separate two-player competing claim, quit timestamp and automatic claim checks.
- Verified the shaded JAR on Paper #90 and #91. All 20 unit tests and 12 isolated scenarios passed, including 18 start and stop cycles and 46 BlueMap reloads.

## 2.0.5 build 037 · 2026-12-27

**Rejected after the merged deletion test. Do not deploy.** [Release evidence](docs/releases/2.0.5-build-037-paper-26.4.1-beta.md)

- Target Paper API build 91 and verify the same shaded artifact on builds 90 and 91. Update BlueMap API to 2.8.4, BMUtils to 5.1.0, bStats to 3.2.1 and Shadow to 9.6.1.
- Register the public diagnostics through Paper's command API. Keep the four subcommands, tab suggestions, usage and guide link.
- Recheck owned cells on the main thread after PlotSquared changes. Use reciprocal merge links and a shared queue for POIs and outlines. Remove previous shapes on splits, transfers and deletion. Handle auto-claims and purchases. Release listeners and map bindings on disable.
- Separate marker IDs by plot area and coordinates, retain each outline part and hole, and respect grid offsets. Keep layer IDs, styles and anchors. Old individual marker links may change.
- Display `Unknown` for absent dates instead of the Unix epoch. Escape popup text, keep the UUID fallback and preserve the original last-seen fallback.
- Load YAML and copy icon assets on a file worker. Preserve complete configuration files and unknown keys, reject malformed sections, and use safe display defaults for invalid values or unavailable icons.
- Require verified dependencies, a new number for every compile attempt and matching artifact metadata. Add regression tests and isolated Mac fixtures for commands, gameplay, failure recovery, restarts and data preservation.

## Earlier releases

[2.0.4 build 036 on 26.4](docs/releases/2.0.4-build-036-paper-26.4-alpha.md) ·
[2.0.4 build 035 on 26.3](docs/releases/2.0.4-build-035-paper-26.3-stable.md) ·
[Build 034 reload fixes](docs/releases/2.0.4-build-034-paper-26.3-stable.md) ·
[All release records](docs/releases/)
