// SPDX-License-Identifier: GPL-3.0-or-later
package com.bobcat00.plotmarkers;

import java.nio.file.Files;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import de.bluecolored.bluemap.api.markers.DetailMarker;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class DisplayTest
{
    @Rule public final TemporaryFolder folder = new TemporaryFolder();
    private final MapLayers layers = MapLayers.attach(new HashMap<>(), null);
    private final MarkerIndex index = new MarkerIndex();
    private final MarkerData.Owner owner = new MarkerData.Owner(UUID.randomUUID(), ".Guest", "FIRST", "LAST");

    private Config.WorldSettings style(String options) throws Exception
    {
        var path = folder.getRoot().toPath();
        Files.writeString(path.resolve("config.yml"), "worlds:\n  plots: {" + options + "}\n");
        return Config.inspect(path, Set.of("plots"), message -> fail(message)).worlds().get("plots");
    }

    private MarkerData cell(int x, int z)
    {
        return new MarkerData(new MarkerData.Key("plots", null, x, z), x * 10 - 5, 63, z * 10 - 5, owner);
    }

    private void draw(Config.WorldSettings style, List<MarkerData> group)
    {
        var base = group.getFirst();
        var shapes = ShapeMarkers.create(base, group, new ShapeMarkers.Grid(10, 10, 0, 0), style);
        index.replace(base.plot(), group, shapes, style, List.of(layers));
    }

    @Test
    public void hiddenNamesAndDatesNeverReachEitherLayer() throws Exception
    {
        for (boolean first : List.of(true, false))
        {
            draw(style("show-owner-name: false, show-first-played: " + first + ", show-last-seen: " + !first),
                    List.of(cell(-1, 2)));
            for (var layer : List.of(layers.pois(), layers.shapes()))
            {
                var marker = layer.getMarkers().values().iterator().next();
                String detail = ((DetailMarker) marker).getDetail();
                assertEquals("Plot -1;2", marker.getLabel());
                assertTrue(detail.contains("Plot: -1;2"));
                assertFalse(detail.contains(".Guest") || detail.contains("Owner:") || detail.contains(owner.uuid().toString()));
                assertEquals(first, detail.contains("First played: FIRST"));
                assertEquals(!first, detail.contains("Last seen: LAST"));
            }
        }
    }

    @Test
    public void onePinUsesAnOwnedCellNearTheMiddleAndSurvivesTransfersAndSplits() throws Exception
    {
        var style = style("one-pin-per-merge: true, show-owner-name: false");
        var ring = List.of(cell(1, 1), cell(2, 1), cell(3, 1), cell(1, 2), cell(3, 2),
                cell(1, 3), cell(2, 3), cell(3, 3));
        draw(style, ring);
        assertEquals(1, layers.pois().getMarkers().size());
        var pin = layers.pois().get(":1:1");
        assertEquals(15, pin.getPosition().getX(), 0);
        assertEquals(5, pin.getPosition().getZ(), 0);
        assertTrue(((DetailMarker) pin).getDetail().contains("Plot: 1;1"));
        assertTrue(((DetailMarker) pin).getDetail().contains("Merged plots: 8"));
        var b = cell(2, 1);
        var other = new MarkerData(b.plot(), 15, 63, 5, new MarkerData.Owner(UUID.randomUUID(), ".Guest", null, null));
        draw(style, List.of(cell(1, 1), other));
        assertEquals(Set.of(":1:1", ":2:1"), layers.pois().getMarkers().keySet());
        draw(style, List.of(cell(1, 1), b));
        assertEquals(Set.of(":1:1"), layers.pois().getMarkers().keySet());
        draw(style, List.of(b));
        draw(style, List.of(cell(1, 1)));
        assertEquals(Set.of(":1:1", ":2:1"), layers.pois().getMarkers().keySet());
    }

    @Test
    public void layerTitlesVisibilityAndViewDistancesAreIndependent() throws Exception
    {
        var settings = style("markers-title: 'Homes', markers-default-hidden: true, markers-min-distance: 0.5, "
                + "markers-max-distance: 500, outlines-title: 'Boundaries', outlines-max-distance: 1200");
        var sets = new HashMap<String, de.bluecolored.bluemap.api.markers.MarkerSet>();
        var draft = MapLayers.stage(sets, null, settings.markers(), settings.outlines());
        assertTrue(MapLayers.publish(java.util.Map.of("map", draft), java.util.Map.of()));
        assertEquals("Homes", sets.get("poimarkers").getLabel());
        assertEquals("Boundaries", sets.get("shapemarkers").getLabel());
        assertTrue(draft.pois().isDefaultHidden());
        assertFalse(draft.shapes().isDefaultHidden());
        draw(settings, List.of(cell(1, 1)));
        var poi = (de.bluecolored.bluemap.api.markers.POIMarker) layers.pois().get(":1:1");
        var outline = (de.bluecolored.bluemap.api.markers.ShapeMarker) layers.shapes().get("shape::1:1:0");
        assertEquals(0.5, poi.getMinDistance(), 0);
        assertEquals(500, poi.getMaxDistance(), 0);
        assertEquals(0, outline.getMinDistance(), 0);
        assertEquals(1200, outline.getMaxDistance(), 0);
    }

    @Test
    public void aliasesAreOptInEscapedAndReplaceableOnBothLayers() throws Exception
    {
        var key = cell(1, 1).plot();
        var cell = new MarkerData(key, 5, 63, 5, owner, "<img onerror='x'> & \"south\"\u202e");
        draw(style(""), List.of(cell));
        assertFalse(((DetailMarker) layers.pois().get(key.id())).getDetail().contains("Alias:"));
        var shown = style("show-alias: true, show-owner-name: false");
        for (String alias : List.of(cell.alias(), "New name", "", owner.uuid().toString()))
        {
            draw(shown, List.of(new MarkerData(key, 5, 63, 5, owner, alias)));
            for (var layer : List.of(layers.pois(), layers.shapes()))
            {
                var marker = layer.getMarkers().values().iterator().next();
                String html = ((DetailMarker) marker).getDetail();
                assertEquals("Plot 1;1", marker.getLabel());
                assertTrue(html.contains("Plot: 1;1"));
                assertFalse(html.contains("<img") || html.contains("\u202e") || html.contains(owner.uuid().toString()));
                if (alias.startsWith("<"))
                    assertTrue(html.contains("Alias: &lt;img onerror=&#39;x&#39;&gt; &amp; &quot;south&quot;"));
                else if (alias.equals("New name")) assertTrue(html.contains("Alias: New name"));
                else assertFalse(html.contains("Alias:"));
            }
        }
    }

    @Test
    public void disabledLayersLeaveForeignSetsAloneAndRetireOurOldLayer() throws Exception
    {
        var settings = style("outlines-enabled: false");
        var sets = new HashMap<String, de.bluecolored.bluemap.api.markers.MarkerSet>();
        var old = MapLayers.attach(sets, null);
        var pins = MapLayers.stage(sets, null, settings.markers(), settings.outlines());
        assertTrue(MapLayers.publish(java.util.Map.of("a", pins), java.util.Map.of("a", old)));
        old.detach();
        assertEquals(Set.of("poimarkers"), sets.keySet());
        var external = new de.bluecolored.bluemap.api.markers.MarkerSet("External");
        sets.put("shapemarkers", external);
        var next = MapLayers.stage(sets, null, settings.markers(), settings.outlines());
        assertTrue(next.available(pins));
        assertTrue(MapLayers.publish(java.util.Map.of("a", next), java.util.Map.of("a", pins)));
        assertTrue(next.installed());
        next.detach();
        assertEquals(1, sets.size());
        assertSame(external, sets.get("shapemarkers"));
    }

    @Test
    public void onlyChangedAliasesInOptedInWorldsRequestUpdates() throws Exception
    {
        var a = cell(1, 1);
        draw(style(""), List.of(a));
        index.checkAliases(32, key -> { throw new AssertionError("Opted out"); });
        var enabled = style("show-alias: true");
        draw(enabled, List.of(a, cell(2, 1)));
        index.checkAliases(1, key -> "");
        assertNull(index.poll());
        index.checkAliases(1, key -> "Castle");
        assertEquals(cell(2, 1).plot(), index.poll());
        index.replace(a.plot(), List.of(), List.of(), enabled, List.of(layers));
        index.checkAliases(32, key -> { throw new AssertionError("Deleted"); });
    }

    @Test
    public void irregularMergeUsesARealCellAndTheBaseIdAcrossTwoMaps() throws Exception
    {
        var style = style("one-pin-per-merge: true");
        var cells = List.of(cell(-1, -1), cell(0, -1), cell(1, -1), cell(-1, 0), cell(-1, 1));
        var second = MapLayers.attach(new HashMap<>(), "other.png");
        index.replace(cells.getFirst().plot(), cells, List.of(), style, List.of(layers, second));
        for (var map : List.of(layers, second))
        {
            assertEquals(Set.of(":-1:-1"), map.pois().getMarkers().keySet());
            var point = map.pois().get(":-1:-1").getPosition();
            assertEquals(-5, point.getX(), 0);
            assertEquals(-15, point.getZ(), 0);
        }
        index.replace(cells.getLast().plot(), List.of(), List.of(), style, List.of(layers, second));
        assertEquals(0, layers.pinCount() + second.pinCount());
    }
}
