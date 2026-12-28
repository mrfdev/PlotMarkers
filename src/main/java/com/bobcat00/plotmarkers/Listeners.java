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

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.logging.Logger;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.scheduler.BukkitScheduler;

import com.google.common.eventbus.Subscribe;
import com.plotsquared.core.PlotSquared;
import com.plotsquared.core.events.PlotClaimedNotifyEvent;
import com.plotsquared.core.events.PlotEvent;
import com.plotsquared.core.events.post.PostPlayerAutoPlotEvent;
import com.plotsquared.core.events.post.PostPlayerBuyPlotEvent;
import com.plotsquared.core.events.post.PostPlotChangeOwnerEvent;
import com.plotsquared.core.events.post.PostPlotDeleteEvent;
import com.plotsquared.core.events.post.PostPlotMergeEvent;
import com.plotsquared.core.events.post.PostPlotUnlinkEvent;
import com.plotsquared.core.plot.PlotArea;

import de.bluecolored.bluemap.api.BlueMapAPI;
import de.bluecolored.bluemap.api.BlueMapMap;

public final class Listeners implements Listener
{
    private static final int STARTUP_DELAY_TICKS = 40;

    private record Target(String world, BlueMapMap map, String iconUrl) {}
    private record Prepared(Config config, List<Target> targets) {}

    private final PlotMarkers plugin;
    private final PlotSquared plots;
    private final Path folder;
    private final Logger logger;
    private final BukkitScheduler scheduler;
    private final ExecutorService files = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().daemon().name("PlotMarkers files").factory());
    // BlueMap may signal enable/disable from its own threads. Only tick() binds maps.
    private final AtomicLong revision = new AtomicLong();
    private final Consumer<BlueMapAPI> lifecycle = ignored -> revision.incrementAndGet();
    private volatile boolean closed;
    private long generation = -1;
    private int delay;
    private CompletableFuture<Prepared> loading;
    private MarkerUpdates active;

    Listeners(PlotMarkers plugin, PlotSquared plots)
    {
        this.plugin = plugin;
        this.plots = plots;
        folder = plugin.getDataFolder().toPath();
        logger = plugin.getLogger();
        scheduler = plugin.getServer().getScheduler();
    }

    void start()
    {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        plots.getEventDispatcher().registerListener(this);
        BlueMapAPI.onDisable(lifecycle);
        BlueMapAPI.onEnable(lifecycle);
        scheduler.runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    void close()
    {
        closed = true;
        revision.incrementAndGet();
        BlueMapAPI.unregisterListener(lifecycle);
        scheduler.cancelTasks(plugin);
        HandlerList.unregisterAll(this);
        files.shutdownNow();
        if (active != null) active.detach();
        plots.getEventDispatcher().unregisterListener(this);
    }

    private void tick()
    {
        long current = revision.get();
        if (generation != current)
        {
            generation = current;
            if (active != null) active.detach();
            active = null;
            loading = null;
            delay = STARTUP_DELAY_TICKS;
        }
        if (delay > 0 && --delay == 0)
        {
            Set<String> worlds = new TreeSet<>();
            for (PlotArea area : plots.getPlotAreaManager().getAllPlotAreas()) worlds.add(area.getWorldName());
            BlueMapAPI api = BlueMapAPI.getInstance().orElse(null);
            loading = CompletableFuture.supplyAsync(() -> prepare(current, worlds, api), files);
        }
        if (loading != null && loading.isDone())
        {
            CompletableFuture<Prepared> ready = loading;
            loading = null;
            try
            {
                Prepared result = ready.join(); // isDone above, never wait on file I/O
                if (revision.get() == current) install(result);
            }
            catch (CompletionException ex)
            {
                // YAML exceptions may include file contents. Keep those out of the server log.
                logger.warning("Cannot prepare PlotMarkers configuration or assets ("
                        + ex.getCause().getClass().getSimpleName() + "). Check config.yml and reload BlueMap.");
            }
        }
        if (active != null && revision.get() == current) active.tick();
    }

    private Prepared prepare(long current, Set<String> worlds, BlueMapAPI api)
    {
        Config config;
        try
        {
            config = Config.load(folder, worlds, logger::warning);
        }
        catch (IOException | InvalidConfigurationException ex)
        {
            throw new CompletionException(ex);
        }

        List<Target> targets = new ArrayList<>();
        if (api == null) return new Prepared(config, targets);
        if (config.worlds().isEmpty())
        {
            logger.warning("No PlotSquared worlds are configured for PlotMarkers yet.");
            logger.warning("Create or load a PlotSquared world, then restart the server to generate world settings.");
        }
        for (var entry : config.worlds().entrySet())
        {
            String name = entry.getKey();
            Config.WorldSettings settings = entry.getValue();
            Map<String, BlueMapMap> maps = new LinkedHashMap<>();
            api.getWorld(name).ifPresent(world -> world.getMaps().forEach(map -> maps.put(map.getId(), map)));
            // A namespaced dimension can share the primary save folder with other worlds.
            String id = settings.mapId().isEmpty() ? name : settings.mapId();
            api.getMap(id).or(() -> api.getMap(name)).ifPresent(map -> maps.put(map.getId(), map));
            if (maps.isEmpty())
            {
                logger.warning("No BlueMap definition for world " + name + ".");
                logger.warning("Known BlueMap map ids: " + api.getMaps().stream().map(BlueMapMap::getId).sorted().toList());
            }
            for (BlueMapMap map : maps.values())
            {
                if (revision.get() != current) return new Prepared(config, List.of());
                String iconUrl = null;
                if (!settings.icon().isEmpty())
                {
                    try
                    {
                        iconUrl = PoiMarkers.copyIcon(folder, settings.icon(), map.getAssetStorage());
                        logger.info("Icon " + settings.icon() + " copied to " + map.getId() + " asset storage.");
                    }
                    catch (IOException | IllegalArgumentException ex)
                    {
                        logger.warning("Cannot copy custom icon for " + map.getId() + ". Using BlueMap's default icon.");
                    }
                }
                targets.add(new Target(name, map, iconUrl));
            }
        }
        return new Prepared(config, targets);
    }

    private void install(Prepared prepared)
    {
        plugin.config = prepared.config();
        Map<String, List<MapLayers>> bindings = new HashMap<>();
        for (Target target : prepared.targets())
        {
            MapLayers layers = MapLayers.attach(target.map().getMarkerSets(), target.iconUrl());
            if (layers == null)
            {
                logger.warning("Marker set ID already in use on " + target.map().getId() + ". Skipping this map.");
                continue;
            }
            bindings.computeIfAbsent(target.world(), ignored -> new ArrayList<>()).add(layers);
        }
        active = new MarkerUpdates(plots.getPlotAreaManager(), logger, plugin.config, bindings);
    }

    @Subscribe public void claimed(PlotClaimedNotifyEvent event) { changed(event); }
    @Subscribe public void autoClaimed(PostPlayerAutoPlotEvent event) { changed(event); }
    @Subscribe public void transferred(PostPlotChangeOwnerEvent event) { changed(event); }
    @Subscribe public void bought(PostPlayerBuyPlotEvent event) { changed(event); }
    @Subscribe public void merged(PostPlotMergeEvent event) { changed(event); }
    @Subscribe public void unlinked(PostPlotUnlinkEvent event) { changed(event); }
    @Subscribe public void deleted(PostPlotDeleteEvent event) { changed(event); }

    private void changed(PlotEvent event)
    {
        if (closed) return;
        // A claim notification can precede create(), and Guava dispatches on the producer thread.
        // Transfer only its address. Resolve the current plot and map generation on the next tick.
        MarkerData.Key key = MarkerUpdates.key(event.getPlot());
        boolean deletion = event instanceof PostPlotDeleteEvent;
        try
        {
            scheduler.runTask(plugin, () -> {
                if (active != null) active.request(key, deletion);
            });
        }
        catch (IllegalPluginAccessException ex)
        {
            if (!closed) throw ex;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerQuit(PlayerQuitEvent event)
    {
        UUID uuid = event.getPlayer().getUniqueId();
        scheduler.runTaskLater(plugin, () -> {
            if (active != null) active.refreshOwner(uuid);
        }, 4L);
    }
}
