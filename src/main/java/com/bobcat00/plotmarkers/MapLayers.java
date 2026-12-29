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
        return stage(sets, iconUrl, Config.Layer.MARKERS, Config.Layer.OUTLINES);
    }

    static MapLayers stage(Map<String, MarkerSet> sets, String iconUrl, Config.Layer pins, Config.Layer borders)
    {
        return new MapLayers(sets, layer(pins, 0), layer(borders, 1), iconUrl);
    }

    private static MarkerSet layer(Config.Layer layer, int order)
    {
        return layer.enabled() ? MarkerSet.builder().label(layer.title()).toggleable(true)
                .defaultHidden(layer.hidden()).sorting(order).build() : null;
    }

    static MapLayers attach(Map<String, MarkerSet> sets, String iconUrl)
    {
        MapLayers layers = stage(sets, iconUrl);
        return publish(Map.of("", layers), Map.of()) ? layers : null;
    }

    boolean available(MapLayers old)
    {
        MarkerSet pins = sets.get("poimarkers");
        MarkerSet borders = sets.get("shapemarkers");
        return (pois == null || pins == null || old != null && pins == old.pois)
                && (shapes == null || borders == null || old != null && borders == old.shapes);
    }

    boolean installed()
    {
        return (pois == null || sets.get("poimarkers") == pois) && (shapes == null || sets.get("shapemarkers") == shapes);
    }

    int pinCount() { return pois == null ? 0 : pois.getMarkers().size(); }
    int outlineCount() { return shapes == null ? 0 : shapes.getMarkers().size(); }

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
                // Retired layers detach only after the whole generation succeeds.
                if (layers.pois != null)
                {
                    if (oldPins != null && (old == null || oldPins != old.pois)) return false;
                    if (!layers.swap("poimarkers", oldPins, layers.pois)) return false;
                    undo.add(() -> layers.swap("poimarkers", layers.pois, oldPins));
                }
                if (layers.shapes != null)
                {
                    if (oldShapes != null && (old == null || oldShapes != old.shapes)) return false;
                    if (!layers.swap("shapemarkers", oldShapes, layers.shapes)) return false;
                    undo.add(() -> layers.swap("shapemarkers", layers.shapes, oldShapes));
                }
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
        if (pois != null) swap("poimarkers", pois, null);
        if (shapes != null) swap("shapemarkers", shapes, null);
    }
}
