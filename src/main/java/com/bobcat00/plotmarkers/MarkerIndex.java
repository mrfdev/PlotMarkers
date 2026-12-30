// PlotMarkers - Add plot markers to BlueMap map
// SPDX-License-Identifier: GPL-3.0-or-later

package com.bobcat00.plotmarkers;

import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import com.bobcat00.plotmarkers.MarkerData.Key;

import de.bluecolored.bluemap.api.markers.ShapeMarker;

/** Main-thread index of what was actually drawn, independent of cancellable pre-events. */
final class MarkerIndex
{
    private record Group(List<Key> cells, String prefix, int parts) {}

    private final LinkedHashMap<Key, Group> drawn = new LinkedHashMap<>();
    private final LinkedHashSet<Key> pending = new LinkedHashSet<>();
    private final LinkedHashMap<Key, String> aliases = new LinkedHashMap<>();
    private int deletionChecks;

    // PlotSquared 7.6.1 has no alias-change event. Rotate only opted-in cells.
    void checkAliases(int limit, java.util.function.Function<Key, String> current)
    {
        int count = Math.min(aliases.size(), limit);
        for (int i = 0; i < count; i++)
        {
            var entry = aliases.firstEntry();
            Key key = entry.getKey();
            aliases.putLast(key, entry.getValue());
            String value = current.apply(key);
            if (value == null || !entry.getValue().equals(MarkerData.safeAlias(value))) request(key);
        }
    }

    void request(Key key)
    {
        pending.add(key);
    }

    void requestDeletion(Key key)
    {
        request(key);
        // Clearing a merged plot can publish an unlink long before the delete.
        // The base cell is then the only address in the final notification and
        // even a new map generation can already have drawn the cells separately.
        deletionChecks = drawn.size();
    }

    Key pollDeletionCheck()
    {
        if (deletionChecks == 0 || drawn.isEmpty())
        {
            deletionChecks = 0;
            return null;
        }
        // Rotate instead of copying the entire index or holding an iterator over
        // mutations. Consecutive deletes share a single, time-sliced pass.
        deletionChecks--;
        var entry = drawn.firstEntry();
        drawn.putLast(entry.getKey(), entry.getValue());
        return entry.getKey();
    }

    int pendingCount()
    {
        return pending.size() + deletionChecks;
    }

    Key poll()
    {
        return pending.isEmpty() ? null : pending.removeFirst();
    }

    String describe(Key key, MapLayers layers)
    {
        Group group = drawn.get(key);
        if (group == null) return "no indexed cell";
        Key base = group.cells().getFirst();
        String pin = layers.pois() == null ? "disabled" : layers.pois().get(key.id()) != null ? "present"
                : layers.pois().get(base.id()) != null ? "shared" : "missing";
        String outline = layers.shapes() == null ? "disabled"
                : layers.shapes().get(group.prefix() + "0") == null ? "missing" : "present";
        return "base " + base.x() + ";" + base.z() + ", cells: " + group.cells().size()
                + ", pin: " + pin + ", outline: " + outline;
    }

    boolean contains(Key key)
    {
        return drawn.containsKey(key);
    }

    void replace(Key seed, List<MarkerData> plots, List<ShapeMarker> shapes,
                 Config.WorldSettings settings, List<MapLayers> maps)
    {
        // The event can refer to any member, including a plot that no longer exists.
        List<Key> cells = plots.stream().map(MarkerData::plot).toList();
        // Adjacent plot coordinates cluster in the flat table used by Set.copyOf.
        // Bucketed lookup keeps checking every former member cheap on large merges.
        Set<Key> retained = switch (cells.size())
        {
            case 0 -> Set.of();
            case 1 -> Set.of(cells.getFirst());
            default -> new HashSet<>(cells);
        };
        removeGroup(seed, retained, maps);
        for (Key key : cells) removeGroup(key, retained, maps);
        pending.remove(seed); // already re-read, even on a delete
        if (cells.isEmpty()) return;

        Group group = new Group(cells, "shape:" + cells.getFirst().id() + ":", shapes.size());
        MarkerData base = plots.getFirst();
        boolean single = settings.markers().enabled() && settings.onePinPerMerge() && plots.size() > 1
                && plots.stream().allMatch(p -> base.owner().uuid().equals(p.owner().uuid()));
        MarkerData position = single ? interiorCell(plots) : null;
        for (MarkerData plot : plots)
        {
            pending.remove(plot.plot());
            drawn.put(plot.plot(), group);
            if (settings.privacy().alias()) aliases.put(plot.plot(), plot.alias());
            if (!settings.markers().enabled()) continue;
            for (MapLayers map : maps)
            {
                if (single && plot != base) map.pois().remove(plot.plot().id());
                else map.pois().put(plot.plot().id(), PoiMarkers.create(plot, single ? position : plot,
                        single ? plots.size() : 1, settings, map.iconUrl()));
            }
        }
        for (int i = 0; i < shapes.size(); i++)
        {
            for (MapLayers map : maps) map.shapes().put(group.prefix() + i, shapes.get(i));
        }
    }

    // The centroid itself may be in a road, a concavity or a hole. Use a real cell's
    // center and height, retaining the northernmost/westernmost base as the stable ID.
    private static MarkerData interiorCell(List<MarkerData> plots)
    {
        double x = plots.stream().mapToDouble(MarkerData::centerX).average().orElseThrow();
        double z = plots.stream().mapToDouble(MarkerData::centerZ).average().orElseThrow();
        return plots.stream().min(Comparator.comparingDouble(p ->
                Math.hypot(p.centerX() - x, p.centerZ() - z))).orElseThrow();
    }

    private void removeGroup(Key key, Set<Key> retained, List<MapLayers> maps)
    {
        Group previous = drawn.get(key);
        if (previous == null) return;
        for (Key member : previous.cells())
        {
            drawn.remove(member);
            aliases.remove(member);
            if (!retained.contains(member))
            {
                for (MapLayers map : maps) if (map.pois() != null) map.pois().remove(member.id());
                // Recheck remaining members after unlink/split, or drop them after a merged delete.
                request(member);
            }
        }
        for (int i = 0; i < previous.parts(); i++)
        {
            for (MapLayers map : maps) map.shapes().remove(previous.prefix() + i);
        }
    }
}
