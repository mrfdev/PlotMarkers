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
        Vector2i[] coordinates = group.stream().map(MarkerData::plot).map(plot -> new Vector2i(plot.x() - 1, plot.z() - 1))
                .toArray(Vector2i[]::new);
        List<ShapeMarker> shapes = new ArrayList<>();
        for (Cheese part : Cheese.createPlatterFromCells(Vector2d.from(grid.width(), grid.depth()), coordinates))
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
}
