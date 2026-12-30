// PlotMarkers - Add plot markers to BlueMap map
// Copyright 2023 Bobcat00
//
// This program is free software: you can redistribute it and/or modify
// it under the terms of the GNU General Public License as published by
// the Free Software Foundation, either version 3 of the License, or
// (at your option) any later version.
//
// This program is distributed in the hope that it will be useful,
// but WITHOUT ANY WARRANTY; without even the implied warranty of
// MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
// GNU General Public License for more details.
//
// You should have received a copy of the GNU General Public License
// along with this program.  If not, see <http://www.gnu.org/licenses/>.

package com.bobcat00.plotmarkers;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

import com.flowpowered.math.vector.Vector2d;
import com.flowpowered.math.vector.Vector2i;
import com.technicjelle.BMUtils.Cheese;

import de.bluecolored.bluemap.api.markers.ShapeMarker;
import de.bluecolored.bluemap.api.math.Color;
import de.bluecolored.bluemap.api.math.Shape;

final class ShapeMarkers
{
    private ShapeMarkers() {}

    record Grid(double width, double depth, double offsetX, double offsetZ)
    {
        Shape position(Shape shape)
        {
            if (offsetX == 0 && offsetZ == 0) return shape;
            return new Shape(Arrays.stream(shape.getPoints()).map(point -> point.add(offsetX, offsetZ)).toList());
        }
    }

    static List<ShapeMarker> create(MarkerData base, Collection<MarkerData> group, Grid grid,
                                    Config.WorldSettings settings)
    {
        if (!settings.outlines().enabled()) return List.of();
        boolean mixed = group.stream().anyMatch(cell -> !base.owner().uuid().equals(cell.owner().uuid()));
        String label = mixed ? "Multiple owners" : base.label(settings.privacy());
        String detail = mixed ? "Multiple owners<br>Merged plots: " + group.size()
                + (settings.markers().enabled() ? "<br>Select a plot pin for details." : "")
                : base.detail(settings.privacy(), settings.onePinPerMerge() ? group.size() : 1);
        List<ShapeMarker> shapes = new ArrayList<>();
        for (Cheese part : outlines(group, grid))
        {
            ShapeMarker shape = ShapeMarker.builder()
                    .shape(grid.position(part.getShape()), (float) base.y())
                    .holes(part.getHoles().stream().map(grid::position).toArray(Shape[]::new))
                    .label(label)
                    .detail(detail)
                    .depthTestEnabled(false)
                    .lineWidth(settings.lineWidth())
                    .fillColor(new Color(settings.fillColor(), settings.fillOpacity()))
                    .lineColor(new Color(settings.lineColor(), settings.lineOpacity()))
                    .build();
            shape.setMinDistance(settings.outlines().minDistance());
            shape.setMaxDistance(settings.outlines().maxDistance());
            shapes.add(shape);
        }
        return shapes;
    }

    private static Collection<Cheese> outlines(Collection<MarkerData> group, Grid grid)
    {
        // The reciprocal traversal visits each owned plot once. Only a filled rectangle
        // has as many distinct cells as its bounding box, including a single plot.
        int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (MarkerData cell : group)
        {
            minX = Math.min(minX, cell.plot().x());
            maxX = Math.max(maxX, cell.plot().x());
            minZ = Math.min(minZ, cell.plot().z());
            maxZ = Math.max(maxZ, cell.plot().z());
        }
        long width = (long) maxX - minX + 1, depth = (long) maxZ - minZ + 1;
        if (width > 0 && width <= group.size() && width * depth == group.size())
        {
            double west = (minX - 1.0) * grid.width(), east = maxX * grid.width();
            double north = (minZ - 1.0) * grid.depth(), south = maxZ * grid.depth();
            // Keep BMUtils' first vertex and winding so existing marker JSON stays stable.
            return List.of(new Cheese(new Shape(Vector2d.from(east, north), Vector2d.from(east, south),
                    Vector2d.from(west, south), Vector2d.from(west, north))));
        }
        Vector2i[] coordinates = group.stream().map(MarkerData::plot).map(plot -> new Vector2i(plot.x() - 1, plot.z() - 1))
                .toArray(Vector2i[]::new);
        return Cheese.createPlatterFromCells(Vector2d.from(grid.width(), grid.depth()), coordinates);
    }
}
