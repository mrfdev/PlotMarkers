// PlotMarkers - Add plot markers to BlueMap map
// SPDX-License-Identifier: GPL-3.0-or-later

package com.bobcat00.plotmarkers;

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
    private int deletionChecks;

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

    boolean contains(Key key)
    {
        return drawn.containsKey(key);
    }

    void replace(Key seed, List<MarkerData> plots, List<ShapeMarker> shapes,
                 Config.WorldSettings settings, List<MapLayers> maps)
    {
        // The event can refer to any member, including a plot that no longer exists.
        List<Key> cells = plots.stream().map(MarkerData::plot).toList();
        Set<Key> retained = Set.copyOf(cells);
        removeGroup(seed, retained, maps);
        for (Key key : cells) removeGroup(key, retained, maps);
        pending.remove(seed); // already re-read, even on a delete
        if (cells.isEmpty()) return;

        Group group = new Group(cells, "shape:" + cells.getFirst().id() + ":", shapes.size());
        for (MarkerData plot : plots)
        {
            pending.remove(plot.plot());
            drawn.put(plot.plot(), group);
            for (MapLayers map : maps)
            {
                map.pois().put(plot.plot().id(), PoiMarkers.create(plot, settings, map.iconUrl()));
            }
        }
        for (int i = 0; i < shapes.size(); i++)
        {
            for (MapLayers map : maps) map.shapes().put(group.prefix() + i, shapes.get(i));
        }
    }

    private void removeGroup(Key key, Set<Key> retained, List<MapLayers> maps)
    {
        Group previous = drawn.get(key);
        if (previous == null) return;
        for (Key member : previous.cells())
        {
            drawn.remove(member);
            if (!retained.contains(member))
            {
                for (MapLayers map : maps) map.pois().remove(member.id());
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
