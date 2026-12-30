// PlotMarkers - Add plot markers to BlueMap map
// SPDX-License-Identifier: GPL-3.0-or-later

package com.bobcat00.plotmarkers;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.UUID;

import com.bobcat00.plotmarkers.MarkerData.Key;
import com.bobcat00.plotmarkers.MarkerData.Owner;
import com.flowpowered.math.vector.Vector2d;
import com.flowpowered.math.vector.Vector2i;

import de.bluecolored.bluemap.api.markers.MarkerSet;
import de.bluecolored.bluemap.api.markers.POIMarker;
import de.bluecolored.bluemap.api.markers.ShapeMarker;

import org.junit.Test;

import static org.junit.Assert.*;

public class MarkerTest
{
    private static final Config.WorldSettings STYLE = new Config.WorldSettings(63, "", "", "test.png",
            15, 33, 0x3388ff, 0.1f, 0x4466dd, 1, 5, Config.Privacy.DEFAULT, false, true,
            Config.Layer.MARKERS, Config.Layer.OUTLINES);
    private static final ShapeMarkers.Grid GRID = new ShapeMarkers.Grid(103, 103, 0, 0);
    private static final Owner FIRST = new Owner(UUID.randomUUID(), "TestOwner", "01/01/20", "01/02/20");

    private final MapLayers map = MapLayers.attach(new HashMap<>(), "maps/test/assets/test.png");
    private final MapLayers second = MapLayers.attach(new HashMap<>(), "maps/second/assets/test.png");
    private final MarkerIndex index = new MarkerIndex();

    private MarkerData cell(int x, int z)
    {
        return new MarkerData(new Key("world", null, x, z), x * 103 - 51, 63, z * 103 - 51, FIRST);
    }

    private void update(MarkerData event, MarkerData... cells)
    {
        List<MarkerData> group = List.of(cells);
        List<ShapeMarker> shapes = group.isEmpty() ? List.of() : ShapeMarkers.create(cells[0], group, GRID, STYLE);
        index.replace(event.plot(), group, shapes, STYLE, List.of(map, second));
    }

    private void counts(int pois, int shapes)
    {
        for (var layers : List.of(map, second))
        {
            assertEquals(pois, layers.pois().getMarkers().size());
            assertEquals(shapes, layers.shapes().getMarkers().size());
        }
    }

    @Test
    public void renameUpdatesBothLayersOnEveryMapWithoutChangingThePlotId()
    {
        var old = cell(7, 2);
        update(old, old);
        var renamed = new Owner(FIRST.uuid(), ".NewName", FIRST.first(), FIRST.last());
        var current = new MarkerData(old.plot(), old.centerX(), old.y(), old.centerZ(), renamed);
        update(current, current);
        counts(1, 1);
        for (var layers : List.of(map, second))
        {
            var pin = (POIMarker) layers.pois().get(old.plot().id());
            var outline = (ShapeMarker) layers.shapes().getMarkers().values().iterator().next();
            assertEquals(renamed.label(), pin.getLabel());
            assertEquals(renamed.label(), outline.getLabel());
            assertEquals(current.detail(), pin.getDetail());
            assertEquals(current.detail(), outline.getDetail());
            assertFalse(current.detail().contains(FIRST.uuid().toString()));
        }
    }

    @Test
    public void rapidClaimsCoalesceAndUncommittedClaimLeavesNoGhost()
    {
        var a = cell(1, 1);
        for (int i = 0; i < 100; i++) index.request(a.plot());
        assertEquals(a.plot(), index.poll());
        assertNull(index.poll());
        update(a);
        counts(0, 0);
        assertFalse(index.contains(a.plot()));
    }

    @Test
    public void mergeUnlinkTransferAndDeleteReconcileNonBaseEvents()
    {
        var a = cell(1, 1);
        var b = cell(2, 1);
        update(a, a);
        update(b, b);
        counts(2, 2);
        update(b, a, b);
        counts(2, 1);
        update(b, b);
        assertEquals(a.plot(), index.poll());
        update(a, a);
        counts(2, 2);
        var newOwner = new MarkerData(b.plot(), 155, 63, 52, new Owner(UUID.randomUUID(), ".Other", "first", "last"));
        update(b, newOwner);
        assertEquals(".Other", map.pois().get(b.plot().id()).getLabel());
        assertEquals(1, map.shapes().getMarkers().values().stream().filter(m -> ".Other".equals(m.getLabel())).count());
        update(b);
        counts(1, 1);
        assertTrue(index.contains(a.plot()));
        assertFalse(index.contains(b.plot()));
        assertNull(index.poll());
    }

    @Test
    public void mergedOutlineChecksOwnerUuidsEvenWhenBothDisplayNamesAreUnknown()
    {
        var a = new MarkerData(cell(1, 1).plot(), 52, 63, 52, new Owner(UUID.randomUUID(), "Unknown owner", null, null));
        var b = new MarkerData(cell(2, 1).plot(), 155, 63, 52, new Owner(UUID.randomUUID(), "Unknown owner", null, null));
        update(a, a, b);
        counts(2, 1);
        var shape = (ShapeMarker) map.shapes().getMarkers().values().iterator().next();
        assertEquals("Multiple owners", shape.getLabel());
        assertEquals("Multiple owners<br>Merged plots: 2<br>Select a plot pin for details.", shape.getDetail());
        assertEquals(a.detail(), ((POIMarker) map.pois().get(a.plot().id())).getDetail());
        assertEquals(b.detail(), ((POIMarker) map.pois().get(b.plot().id())).getDetail());
    }

    @Test
    public void mergedDeleteAndRapidReclaimRereadOtherMembers()
    {
        var a = cell(1, 1);
        var b = cell(2, 1);
        update(a, a, b);
        update(b);
        counts(0, 0);
        assertEquals(a.plot(), index.poll());
        update(a, a);
        counts(1, 1);
        assertNull(index.poll());
    }

    @Test
    public void confirmedDeletionRechecksCellsAlreadySplitDuringClearing()
    {
        var a = cell(1, 1);
        var b = cell(2, 1);
        var c = cell(3, 1);
        var untouched = cell(4, 2);
        update(a, a, b, c);
        update(untouched, untouched);
        // PlotSquared sends a post-unlink before it finishes clearing the terrain.
        update(a, a);
        assertEquals(b.plot(), index.poll());
        update(b, b);
        assertEquals(c.plot(), index.poll());
        update(c, c);
        counts(4, 4);

        // The final post-delete carries only the base cell. A new claim can follow it.
        index.requestDeletion(a.plot());
        index.requestDeletion(a.plot());
        assertEquals(a.plot(), index.poll());
        update(a);
        var reclaimed = new MarkerData(c.plot(), 258, 63, 52, new Owner(UUID.randomUUID(), "NewOwner", "first", "last"));
        update(c, reclaimed);
        int checks = 0;
        Key check;
        while ((check = index.pollDeletionCheck()) != null)
        {
            assertTrue(++checks <= 4);
            if (check.equals(b.plot())) update(b);
        }
        counts(2, 2);
        assertFalse(index.contains(b.plot()));
        assertTrue(index.contains(untouched.plot()));
        assertEquals("NewOwner", map.pois().get(c.plot().id()).getLabel());
        assertNull(index.poll());
    }

    @Test
    public void idsDistinguishAreaAndCoordinateBoundaries()
    {
        var a = cell(1, 23);
        var b = cell(12, 3);
        var c = new MarkerData(new Key("world", "area:other", 12, 3), 0, 63, 0, FIRST);
        update(a, a);
        update(b, b);
        update(c, c);
        counts(3, 3);
        update(b);
        counts(2, 2);
        assertTrue(map.pois().getMarkers().containsKey(a.plot().id()));
        assertTrue(map.pois().getMarkers().containsKey(c.plot().id()));
    }

    @Test
    public void rectangleOutlinesMatchTheOriginalTraceIncludingWindingAndOffsets()
    {
        var grid = new ShapeMarkers.Grid(103, 91, 17, -8);
        for (int width : List.of(1, 2, 64))
        {
            for (int depth : List.of(1, 3, 64))
            {
                List<MarkerData> group = new ArrayList<>();
                for (int z = -32; z < depth - 32; z++)
                    for (int x = -17; x < width - 17; x++) group.add(cell(x, z));
                double west = -18 * 103 + 17, north = -33 * 91 - 8;
                double east = west + width * 103, south = north + depth * 91;
                Vector2d[] expected = {Vector2d.from(east, north), Vector2d.from(east, south),
                        Vector2d.from(west, south), Vector2d.from(west, north)};
                var outlines = ShapeMarkers.create(group.getFirst(), group, grid, STYLE);
                assertEquals(1, outlines.size());
                assertTrue(outlines.getFirst().getHoles().isEmpty());
                assertArrayEquals(expected, outlines.getFirst().getShape().getPoints());
            }
        }
    }

    @Test
    public void largeMergeCanShrinkWhileDeletionChecksAndOtherEventsAreQueued()
    {
        List<MarkerData> group = new ArrayList<>();
        for (int z = 1; z <= 64; z++)
            for (int x = 1; x <= 64; x++) group.add(cell(x, z));
        var base = group.getFirst();
        var last = group.getLast();
        update(base, group.toArray(MarkerData[]::new));
        for (int i = 0; i < 100; i++) index.requestDeletion(last.plot());
        assertEquals(4097, index.pendingCount());
        index.request(base.plot());
        update(last, group.subList(0, 4095).toArray(MarkerData[]::new));
        counts(4095, 1);
        assertFalse(index.contains(last.plot()));
        assertNull(index.poll());
        var checked = new java.util.HashSet<Key>();
        for (int i = 0; i < 4096; i++) checked.add(index.pollDeletionCheck());
        assertNull(index.pollDeletionCheck());
        assertEquals(4095, checked.size());
        for (int i = 0; i < 4095; i++) assertTrue(checked.contains(group.get(i).plot()));
        assertEquals(0, index.pendingCount());
    }

    @Test
    public void disconnectedPartsAndInteriorHolesSurviveRendering()
    {
        var a = cell(1, 1);
        var b = cell(4, 4);
        update(a, a, b);
        counts(2, 2);
        update(b);
        counts(0, 0);
        List<MarkerData> ring = new ArrayList<>();
        for (int x = -1; x <= 1; x++)
        {
            for (int z = -1; z <= 1; z++)
            {
                if (x != 0 || z != 0) ring.add(cell(x, z));
            }
        }
        var grid = new ShapeMarkers.Grid(103, 103, 17, -8);
        var shapes = ShapeMarkers.create(ring.getFirst(), ring, grid, STYLE);
        assertEquals(1, shapes.size());
        var shape = shapes.getFirst();
        assertEquals(1, shape.getHoles().size());
        assertEquals(-206 + 17, shape.getShape().getMin().getX(), 0);
        assertEquals(-103 - 8, shape.getHoles().iterator().next().getMin().getY(), 0);
        assertEquals(63, shape.getShapeY(), 0);
        assertEquals(5, shape.getLineWidth());
        assertFalse(shape.isDepthTestEnabled());
    }

    @Test
    public void popupLabelsOnlyKnownDatesAndNeverPublishesAnOwnerUuid()
    {
        var dates = new SimpleDateFormat("yyyy-MM-dd");
        dates.setTimeZone(TimeZone.getTimeZone("UTC"));
        var uuid = UUID.randomUUID();
        var unknown = Owner.of(uuid, null, 0, 0, dates);
        assertEquals("Unknown owner", unknown.label());
        assertEquals(MarkerData.popup("Owner: <b>Unknown owner</b><br>Plot: -1;0"),
                new MarkerData(cell(-1, 0).plot(), 0, 63, 0, unknown).detail());
        var player = Owner.of(uuid, ".Test&<name>", 86_400_000, 0, dates);
        assertEquals(".Test&<name>", player.label());
        assertEquals("1970-01-02", player.first());
        var plot = new MarkerData(cell(-1, 0).plot(), 0, 63, 0, player);
        assertEquals(MarkerData.popup("Owner: <b>.Test&amp;&lt;name&gt;</b><br>Plot: -1;0<br>First played: 1970-01-02"),
                plot.detail());
        var seen = Owner.of(uuid, "Steve", 0, 172_800_000, dates);
        assertEquals(MarkerData.popup("Owner: <b>Steve</b><br>Plot: 1;2<br>Last seen: 1970-01-03"),
                new MarkerData(cell(1, 2).plot(), 0, 63, 0, seen).detail());
    }

    @Test
    public void eachMapUsesItsOwnAssetsAndTheSameDetails()
    {
        var a = cell(1, 1);
        update(a, a);
        for (var layers : List.of(map, second))
        {
            var poi = (POIMarker) layers.pois().get(a.plot().id());
            assertEquals(layers.iconUrl(), poi.getIconAddress());
            assertEquals(new Vector2i(15, 33), poi.getAnchor());
            assertEquals(a.detail(), poi.getDetail());
            assertEquals(63, poi.getPosition().getY(), 0);
        }
    }

    @Test
    public void refuseConflictsAndDetachOnlyOurOwnObjects()
    {
        Map<String, MarkerSet> sets = new HashMap<>();
        MarkerSet external = new MarkerSet("Other");
        sets.put("shapemarkers", external);
        assertNull(MapLayers.attach(sets, null));
        assertEquals(Map.of("shapemarkers", external), sets);
        map.sets().put("poimarkers", second.pois());
        map.detach();
        assertSame(second.pois(), map.sets().get("poimarkers"));
        assertFalse(map.sets().containsKey("shapemarkers"));
        assertNull(MapLayers.attach(map.sets(), null));
    }
}
