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

import org.bstats.bukkit.Metrics;
import org.bstats.charts.SimplePie;
import org.bukkit.plugin.java.JavaPlugin;

import com.plotsquared.core.PlotAPI;

public final class PlotMarkers extends JavaPlugin
{
    volatile Config config = Config.EMPTY;
    private ReleaseMetadata releaseMetadata;
    private Listeners listeners;
    private Metrics metrics;

    @Override
    public void onEnable()
    {
        releaseMetadata = ReleaseMetadata.load(this);
        registerCommand("plotmarkers", "Shows PlotMarkers information, status, version, and diagnostics.",
                new PlotMarkersCommand(this));

        listeners = new Listeners(this, new PlotAPI().getPlotSquared());
        listeners.start();

        metrics = new Metrics(this, 20792);
        metrics.addCustomChart(new SimplePie("worlds", () -> String.valueOf(config.worlds().size())));
        getLogger().info("Metrics enabled if allowed by plugins/bStats/config.yml");
    }

    @Override
    public void onDisable()
    {
        if (listeners != null)
        {
            listeners.close();
        }
        if (metrics != null)
        {
            metrics.shutdown();
        }
    }

    Listeners listeners()
    {
        return listeners;
    }

    public ReleaseMetadata getReleaseMetadata()
    {
        return releaseMetadata;
    }
}
