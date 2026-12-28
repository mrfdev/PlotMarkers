// PlotMarkers - Add plot markers to BlueMap map
// SPDX-License-Identifier: GPL-3.0-or-later

package com.bobcat00.plotmarkers;

import java.util.Map;

import de.bluecolored.bluemap.api.markers.MarkerSet;

/** A map has its own asset storage, so its POI icon URLs must belong to that map. */
record MapLayers(Map<String, MarkerSet> sets, MarkerSet pois, MarkerSet shapes, String iconUrl)
{
    static MapLayers attach(Map<String, MarkerSet> sets, String iconUrl)
    {
        MarkerSet pois = MarkerSet.builder().label("Plots").toggleable(true).defaultHidden(false).sorting(0).build();
        MarkerSet shapes = MarkerSet.builder().label("Shapes").toggleable(true).defaultHidden(false).sorting(1).build();
        if (sets.putIfAbsent("poimarkers", pois) != null) return null;
        if (sets.putIfAbsent("shapemarkers", shapes) != null)
        {
            sets.computeIfPresent("poimarkers", (key, value) -> value == pois ? null : value);
            return null;
        }
        return new MapLayers(sets, pois, shapes, iconUrl);
    }

    void detach()
    {
        // MarkerSet.equals compares contents. A different plugin can own an equal replacement.
        sets.computeIfPresent("poimarkers", (key, value) -> value == pois ? null : value);
        sets.computeIfPresent("shapemarkers", (key, value) -> value == shapes ? null : value);
    }
}
