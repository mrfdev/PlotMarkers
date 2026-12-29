// SPDX-License-Identifier: GPL-3.0-or-later
package com.bobcat00.plotmarkers;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import de.bluecolored.bluemap.api.markers.MarkerSet;
import org.junit.Test;
import static org.junit.Assert.*;

public class LayerSwapTest
{
    @Test
    public void stagingLeavesOldLayersVisibleAndDetachingOldGenerationCannotEraseNewSets()
    {
        var sets = new HashMap<String, MarkerSet>();
        var old = MapLayers.attach(sets, null);
        var next = MapLayers.stage(sets, null);
        assertSame(old.pois(), sets.get("poimarkers"));
        assertTrue(MapLayers.publish(Map.of("a", next), Map.of("a", old)));
        old.detach();
        assertSame(next.pois(), sets.get("poimarkers"));
        assertSame(next.shapes(), sets.get("shapemarkers"));
    }

    @Test
    public void reloadCanRepairAnAbsentSetButNeverStealsAReplacement()
    {
        var sets = new HashMap<String, MarkerSet>();
        var old = MapLayers.attach(sets, null);
        var next = MapLayers.stage(sets, null);
        sets.remove("poimarkers");
        assertFalse(old.installed());
        assertTrue(MapLayers.publish(Map.of("a", next), Map.of("a", old)));
        assertTrue(next.installed());
    }

    @Test
    public void lateExternalConflictRestoresAllAlreadyPublishedMaps()
    {
        var before = new java.util.LinkedHashMap<String, MapLayers>();
        var next = new java.util.LinkedHashMap<String, MapLayers>();
        for (String id : List.of("a", "b"))
        {
            var sets = new HashMap<String, MarkerSet>();
            before.put(id, MapLayers.attach(sets, null));
            next.put(id, MapLayers.stage(sets, null));
        }
        // Equal contents are not proof of ownership.
        var external = MapLayers.stage(new HashMap<>(), null).shapes();
        before.get("b").sets().put("shapemarkers", external);
        assertFalse(MapLayers.publish(next, before));
        assertSame(external, before.get("b").sets().get("shapemarkers"));
        for (var old : before.values()) assertSame(old.pois(), old.sets().get("poimarkers"));
        assertSame(before.get("a").shapes(), before.get("a").sets().get("shapemarkers"));
    }
}
