// PlotMarkers - Add plot markers to BlueMap map
// SPDX-License-Identifier: GPL-3.0-or-later

package com.bobcat00.plotmarkers;

import java.util.ArrayList;
import java.util.Map;
import de.bluecolored.bluemap.api.markers.MarkerSet;

/** A map has its own asset storage, so its POI icon URLs must belong to that map. */
record MapLayers(Map<String, MarkerSet> sets, MarkerSet pois, MarkerSet shapes, String iconUrl)
{
    static MapLayers stage(Map<String, MarkerSet> sets, String iconUrl)
    {
        MarkerSet pois = MarkerSet.builder().label("Plots").toggleable(true).defaultHidden(false).sorting(0).build();
        MarkerSet shapes = MarkerSet.builder().label("Shapes").toggleable(true).defaultHidden(false).sorting(1).build();
        return new MapLayers(sets, pois, shapes, iconUrl);
    }

    static MapLayers attach(Map<String, MarkerSet> sets, String iconUrl)
    {
        MapLayers layers = stage(sets, iconUrl);
        return publish(Map.of("", layers), Map.of()) ? layers : null;
    }

    static boolean available(Map<String, MarkerSet> sets, MapLayers old)
    {
        MarkerSet pins = sets.get("poimarkers");
        MarkerSet borders = sets.get("shapemarkers");
        return (pins == null || old != null && pins == old.pois)
                && (borders == null || old != null && borders == old.shapes);
    }

    boolean installed()
    {
        return sets.get("poimarkers") == pois && sets.get("shapemarkers") == shapes;
    }

    // MarkerSet.equals compares contents. Replace only the objects we actually own.
    private boolean swap(String key, MarkerSet expected, MarkerSet replacement)
    {
        return sets.compute(key, (k, current) -> current == expected ? replacement : current) == replacement;
    }

    static boolean publish(Map<String, MapLayers> next, Map<String, MapLayers> previous)
    {
        var undo = new ArrayList<Runnable>();
        boolean committed = false;
        try
        {
            for (var entry : next.entrySet())
            {
                MapLayers layers = entry.getValue();
                MapLayers old = previous.get(entry.getKey());
                MarkerSet oldPins = layers.sets.get("poimarkers");
                MarkerSet oldShapes = layers.sets.get("shapemarkers");
                if (oldPins != null && (old == null || oldPins != old.pois)) return false;
                if (oldShapes != null && (old == null || oldShapes != old.shapes)) return false;
                if (!layers.swap("poimarkers", oldPins, layers.pois)) return false;
                undo.add(() -> layers.swap("poimarkers", layers.pois, oldPins));
                if (!layers.swap("shapemarkers", oldShapes, layers.shapes)) return false;
                undo.add(() -> layers.swap("shapemarkers", layers.shapes, oldShapes));
            }
            committed = true;
            return true;
        }
        finally
        {
            if (!committed) undo.reversed().forEach(Runnable::run);
        }
    }

    void detach()
    {
        swap("poimarkers", pois, null);
        swap("shapemarkers", shapes, null);
    }
}
