// SPDX-License-Identifier: GPL-3.0-or-later
package com.bobcat00.plotmarkers;

import java.lang.management.ManagementFactory;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.IntStream;

import javax.sql.rowset.RowSetMetaDataImpl;
import javax.sql.rowset.RowSetProvider;

import com.bobcat00.plotmarkers.MarkerData.Key;
import com.bobcat00.plotmarkers.MarkerData.Owner;
import com.sun.management.ThreadMXBean;

import de.bluecolored.bluemap.api.markers.POIMarker;
import de.bluecolored.bluemap.api.markers.ShapeMarker;

/** Run explicitly via scripts/scale-micro.sh. No wall-clock assertions in the unit suite. */
public final class ScaleBenchmark
{
    private static final Config.WorldSettings STYLE = new Config.WorldSettings(63, "", "", "test.png",
            15, 33, 0x3388ff, 0.1f, 0x4466dd, 1, 5, new Config.Privacy(false, false, false, false),
            true, true, Config.Layer.MARKERS, Config.Layer.OUTLINES);
    private static final ShapeMarkers.Grid GRID = new ShapeMarkers.Grid(103, 103, 17, -8);
    private static final Owner OWNER = new Owner(new UUID(1, 2), "Hidden", "First", "Last");
    private static final int COUNT = 4096;
    private static final int WARMUPS = 10;
    private static final int SAMPLES = 31;

    private interface Operation<T> { T run() throws Exception; }

    private static void check(boolean valid)
    {
        if (!valid) throw new AssertionError("Unexpected scale benchmark result");
    }

    private static <T> void measure(String name, Operation<T> operation, Consumer<T> verify) throws Exception
    {
        var thread = ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
        check(thread.isThreadAllocatedMemoryEnabled());
        long[] times = new long[SAMPLES], bytes = new long[times.length];
        for (int i = -WARMUPS; i < times.length; i++)
        {
            long before = thread.getCurrentThreadAllocatedBytes();
            long start = System.nanoTime();
            T result = operation.run();
            long time = System.nanoTime() - start;
            long allocated = thread.getCurrentThreadAllocatedBytes() - before;
            verify.accept(result);
            if (i >= 0)
            {
                times[i] = time;
                bytes[i] = allocated;
            }
        }
        Arrays.sort(times);
        Arrays.sort(bytes);
        System.out.printf(Locale.ROOT, "%-24s p50=%8.3f ms  p95=%8.3f ms  max=%8.3f ms  allocated_p50=%d B%n",
                name, times[SAMPLES / 2] / 1e6, times[(int) Math.ceil(SAMPLES * 0.95) - 1] / 1e6,
                times[SAMPLES - 1] / 1e6, bytes[SAMPLES / 2]);
    }

    private static List<MarkerData> square(int side, boolean hole)
    {
        var cells = new ArrayList<MarkerData>();
        for (int z = 1; z <= side; z++)
            for (int x = 1; x <= side; x++)
                if (!hole || z != side / 2 || x != side / 2)
                    cells.add(new MarkerData(new Key("test", null, x, z),
                            x * 103 - 51 + 17, 63, z * 103 - 51 - 8, OWNER));
        return cells;
    }

    private static String privatePopup(int size)
    {
        return MarkerData.popup("Plot: 1;1" + (size == 1 ? "" : "<br>Merged plots: " + size));
    }

    private static void geometry(int side, boolean hole) throws Exception
    {
        var group = square(side, hole);
        measure("outline-" + group.size(), () -> ShapeMarkers.create(group.getFirst(), group, GRID, STYLE), shapes -> {
            check(shapes.size() == 1);
            ShapeMarker shape = shapes.getFirst();
            check(shape.getShape().getMin().getX() == 17 && shape.getShape().getMin().getY() == -8);
            check(shape.getShape().getMax().getX() == side * 103 + 17 && shape.getShape().getMax().getY() == side * 103 - 8);
            check(shape.getHoles().size() == (hole ? 1 : 0));
            check(shape.getLabel().equals("Plot 1;1") && shape.getDetail().equals(privatePopup(group.size())));
        });
    }

    private static void markerWork() throws Exception
    {
        var cells = square(64, false);
        var index = new MarkerIndex();
        var map = MapLayers.attach(new HashMap<>(), "test.png");
        var maps = List.of(map);
        measure("redraw-4096-singles", () -> {
            for (var cell : cells)
            {
                var group = List.of(cell);
                index.replace(cell.plot(), group, ShapeMarkers.create(cell, group, GRID, STYLE), STYLE, maps);
            }
            return map;
        }, layers -> check(layers.pinCount() == COUNT && layers.outlineCount() == COUNT && index.pendingCount() == 0));

        var base = cells.getFirst().plot();
        var visited = new Key[COUNT];
        measure("deletion-scan-4096", () -> {
            for (int i = 0; i < 100; i++) index.requestDeletion(base);
            int queued = index.pendingCount();
            check(index.poll().equals(base));
            for (int i = 0; i < COUNT; i++) visited[i] = index.pollDeletionCheck();
            return queued;
        }, queued -> {
            check(queued == COUNT + 1 && index.pendingCount() == 0 && index.pollDeletionCheck() == null);
            for (int i = 0; i < COUNT; i++) check(cells.get(i).plot().equals(visited[i]));
        });

        for (int side : List.of(32, 64))
        {
            var group = square(side, false);
            var shapes = ShapeMarkers.create(group.getFirst(), group, GRID, STYLE);
            measure("replace-" + group.size() + "-merged", () -> {
                index.replace(base, group, shapes, STYLE, maps);
                return map;
            }, layers -> {
                check(layers.pinCount() == COUNT - group.size() + 1 && layers.outlineCount() == layers.pinCount());
                var pin = (POIMarker) layers.pois().get(base.id());
                check(pin.getLabel().equals("Plot 1;1") && pin.getDetail().equals(privatePopup(group.size())));
                check(index.pendingCount() == 0);
            });
        }
    }

    private static void names() throws Exception
    {
        var ids = IntStream.range(0, COUNT).mapToObj(i -> new UUID(2, i)).toList();
        try (var rows = RowSetProvider.newFactory().createCachedRowSet())
        {
            var schema = new RowSetMetaDataImpl();
            schema.setColumnCount(2);
            schema.setColumnType(1, Types.VARCHAR);
            schema.setColumnType(2, Types.VARCHAR);
            rows.setMetaData(schema);
            for (int i = 0; i < COUNT; i++)
            {
                rows.moveToInsertRow();
                rows.updateString(1, ids.get(i).toString());
                rows.updateString(2, ".User" + i);
                rows.insertRow();
                rows.moveToCurrentRow();
            }
            measure("build-name-cache-4096", () -> {
                rows.beforeFirst();
                return OwnerNames.read(rows);
            }, cache -> check(".User0".equals(cache.resolve(ids.getFirst(), null))));
            rows.beforeFirst();
            var cache = OwnerNames.read(rows);
            var results = new String[COUNT];
            measure("lookup-name-cache-4096", () -> {
                for (int i = 0; i < COUNT; i++) results[i] = cache.resolve(ids.get(i), null);
                return results;
            }, values -> {
                for (int i = 0; i < COUNT; i++) check((".User" + i).equals(values[i]));
            });
        }
    }

    public static void main(String[] args) throws Exception
    {
        System.out.printf("Per operation, %d warmups and %d samples. Allocations cover the benchmark thread only.%n",
                WARMUPS, SAMPLES);
        // Exercise the common irregular tracer first, before any rectangle can warm it.
        geometry(32, true);
        geometry(1, false);
        geometry(32, false);
        geometry(64, false);
        markerWork();
        names();
    }
}
