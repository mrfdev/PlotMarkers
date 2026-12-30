// PlotMarkers - Add plot markers to BlueMap map
// SPDX-License-Identifier: GPL-3.0-or-later

package com.bobcat00.plotmarkers;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;

import com.bobcat00.plotmarkers.MarkerData.Key;
import com.bobcat00.plotmarkers.MarkerData.Owner;
import com.plotsquared.core.generator.SquarePlotWorld;
import com.plotsquared.core.location.Direction;
import com.plotsquared.core.location.Location;
import com.plotsquared.core.plot.Plot;
import com.plotsquared.core.plot.PlotArea;
import com.plotsquared.core.plot.PlotId;
import com.plotsquared.core.plot.world.PlotAreaManager;

/** One main-thread queue and one snapshot of map bindings per BlueMap generation. */
final class MarkerUpdates
{
    private static final long BUDGET_NANOS = 5_000_000L;
    private static final List<Direction> SIDES = List.of(Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST);

    private final PlotAreaManager areas;
    private final Logger logger;
    private final Config config;
    private final Map<String, List<MapLayers>> maps;
    private final MarkerIndex index = new MarkerIndex();
    private final Map<String, Map<UUID, Owner>> owners = new HashMap<>();
    private final OwnerNames names;
    private final SimpleDateFormat dates;
    private Iterator<Plot> initial;
    private int aliasTicks;
    private int processed;

    MarkerUpdates(PlotAreaManager areas, Logger logger, Config config, Map<String, List<MapLayers>> maps,
                  OwnerNames names)
    {
        this.areas = areas;
        this.logger = logger;
        this.config = config;
        this.maps = maps;
        this.names = names;
        dates = new SimpleDateFormat(config.dateFormat());
        initial = Arrays.stream(areas.getAllPlotAreas())
                .filter(area -> maps.containsKey(area.getWorldName()))
                .flatMap(area -> area.getPlots().stream()).iterator();
    }

    static Key key(Plot plot)
    {
        return new Key(plot.getWorldName(), plot.getArea().getId(), plot.getId().getX(), plot.getId().getY());
    }

    void request(Key key, boolean deletion)
    {
        if (!maps.containsKey(key.world())) return;
        if (deletion) index.requestDeletion(key);
        else index.request(key);
    }

    void refreshOwner(UUID uuid)
    {
        owners.values().forEach(cache -> cache.remove(uuid));
        for (PlotArea area : areas.getAllPlotAreas())
        {
            if (maps.containsKey(area.getWorldName()))
            {
                for (Plot plot : area.getPlotsAbs(uuid)) index.request(key(plot));
            }
        }
    }

    int processed() { return processed; }

    void tick(int worlds)
    {
        long started = System.nanoTime();
        if (initial == null && ++aliasTicks == 10)
        {
            aliasTicks = 0;
            index.checkAliases(32, key -> {
                Plot plot = owned(key);
                return plot == null ? null : Objects.toString(plot.getAlias(), "");
            });
        }
        do
        {
            Key key = index.poll();
            if (key == null)
            {
                Key check = index.pollDeletionCheck();
                if (check != null)
                {
                    // Never redraw still-owned cells, including a concurrent reclaim.
                    if (owned(check) == null) remove(check);
                    continue;
                }
                if (initial == null || !initial.hasNext())
                {
                    if (initial != null)
                    {
                        initial = null;
                        maps.forEach((world, layers) -> {
                            MapLayers map = layers.getFirst();
                            logCount(world, map.pinCount(), "POI");
                            logCount(world, map.outlineCount(), "shape");
                        });
                    }
                    owners.clear();
                    return;
                }
                key = key(initial.next());
                processed++;
                if (index.contains(key)) continue;
            }
            refresh(key);
        }
        while (System.nanoTime() - started < BUDGET_NANOS / worlds);
    }

    private void logCount(String world, int count, String type)
    {
        logger.info("Created " + count + " " + type + " marker" + (count == 1 ? "" : "s") + " for " + world + ".");
    }

    private Plot owned(Key key)
    {
        PlotArea area = areas.getPlotArea(key.world(), key.area());
        // PlotSquared can return its only area even if the caller's area ID differs.
        Plot plot = area != null && Objects.equals(key.area(), area.getId()) && key.world().equals(area.getWorldName())
                ? area.getOwnedPlotAbs(PlotId.of(key.x(), key.z())) : null;
        return plot != null && plot.getOwnerAbs() != null ? plot : null;
    }

    private void remove(Key key)
    {
        index.replace(key, List.of(), List.of(), config.worlds().get(key.world()), maps.get(key.world()));
    }

    private void refresh(Key key)
    {
        Plot plot = owned(key);
        if (plot == null)
        {
            remove(key);
            return;
        }
        Config.WorldSettings settings = config.worlds().get(key.world());
        List<MapLayers> targets = maps.get(key.world());
        List<MarkerData> group = connected(plot, settings);
        MarkerData base = group.getFirst();
        index.replace(key, group, ShapeMarkers.create(base, group, grid(plot), settings), settings, targets);
    }

    private List<MarkerData> connected(Plot start, Config.WorldSettings settings)
    {
        // getConnectedPlots() and getBasePlot() can repair and persist asymmetric merge flags.
        // A map must be read-only. Follow only reciprocal edges between currently owned cells.
        Set<PlotId> seen = new HashSet<>();
        ArrayDeque<Plot> remaining = new ArrayDeque<>();
        List<MarkerData> group = new ArrayList<>();
        remaining.add(start);
        seen.add(start.getId());
        while (!remaining.isEmpty())
        {
            Plot current = remaining.removeFirst();
            group.add(snapshot(current, settings));
            for (Direction side : SIDES)
            {
                if (!current.isMerged(side)) continue;
                PlotId id = current.getId().getRelative(side);
                if (seen.contains(id)) continue;
                Plot next = current.getArea().getOwnedPlotAbs(id);
                if (next != null && next.getOwnerAbs() != null && next.isMerged(side.opposite()))
                {
                    seen.add(id);
                    remaining.add(next);
                }
            }
        }
        // Match PlotSquared's northernmost, then westernmost, base cell.
        group.sort(Comparator.comparing(MarkerData::plot, Comparator.comparingInt(Key::z).thenComparingInt(Key::x)));
        return group;
    }

    private MarkerData snapshot(Plot plot, Config.WorldSettings settings)
    {
        Location top = plot.getTopAbs();
        Location bottom = plot.getBottomAbs();
        double y = settings.y() == null ? ((double) top.getY() + bottom.getY()) / 2 : settings.y();
        var cache = owners.computeIfAbsent(plot.getWorldName(), ignored -> new HashMap<>());
        Owner owner = cache.computeIfAbsent(plot.getOwnerAbs(), uuid -> {
            var privacy = settings.privacy();
            if (!privacy.ownerName() && !privacy.firstPlayed() && !privacy.lastSeen())
                return new Owner(uuid, null, null, null);
            OfflinePlayer player = Bukkit.getOfflinePlayer(uuid);
            return Owner.of(uuid, privacy.ownerName() ? names.resolve(uuid, player.getName()) : null,
                    privacy.firstPlayed() ? player.getFirstPlayed() : 0, privacy.lastSeen() ? player.getLastSeen() : 0, dates);
        });
        return new MarkerData(key(plot), ((double) top.getX() + bottom.getX() + 1) / 2,
                y, ((double) top.getZ() + bottom.getZ() + 1) / 2, owner,
                settings.privacy().alias() ? plot.getAlias() : "");
    }

    private static ShapeMarkers.Grid grid(Plot plot)
    {
        if (plot.getArea() instanceof SquarePlotWorld square)
        {
            double size = (double) square.PLOT_WIDTH + square.ROAD_WIDTH;
            if (size > 0) return new ShapeMarkers.Grid(size, size, square.ROAD_OFFSET_X, square.ROAD_OFFSET_Z);
        }
        // Custom plot generators may have no square-grid road settings.
        Location top = plot.getTopAbs();
        Location bottom = plot.getBottomAbs();
        double width = (double) top.getX() - bottom.getX() + 1;
        double depth = (double) top.getZ() - bottom.getZ() + 1;
        return new ShapeMarkers.Grid(width, depth, bottom.getX() - (plot.getId().getX() - 1.0) * width,
                bottom.getZ() - (plot.getId().getY() - 1.0) * depth);
    }

    String describe(Key key, MapLayers layers)
    {
        return index.describe(key, layers);
    }

    boolean ready()
    {
        return initial == null;
    }

    int pendingCount()
    {
        return index.pendingCount();
    }

    void detach()
    {
        maps.values().forEach(layers -> layers.forEach(MapLayers::detach));
    }
}
