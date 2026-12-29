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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.logging.Logger;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.scheduler.BukkitScheduler;

import com.bobcat00.plotmarkers.MarkerPlan.Mode;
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

public final class Listeners implements Listener
{
    private static final int STARTUP_DELAY_TICKS = 40;

    private record Generation(MarkerPlan plan, Map<String, MapLayers> layers, MarkerUpdates updates) {}

    private final PlotMarkers plugin;
    private final PlotSquared plots;
    private final Path folder;
    private final Path plotFolder;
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
    private CompletableFuture<MarkerPlan> loading;
    private Generation active;
    private Generation staged;
    private Mode mode;
    private CommandSender requester;
    private long started, duration;
    private String failure;
    private long waitUntil;
    private String lastRejected;

    Listeners(PlotMarkers plugin, PlotSquared plots)
    {
        this.plugin = plugin;
        this.plots = plots;
        folder = plugin.getDataFolder().toPath();
        plotFolder = plugin.getServer().getPluginManager().getPlugin("PlotSquared").getDataFolder().toPath();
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
        if (active != null) active.updates().detach();
        plots.getEventDispatcher().unregisterListener(this);
    }

    void request(CommandSender sender, Mode operation)
    {
        if (closed || generation != revision.get() || delay > 0 || mode != null)
        {
            sender.sendMessage("A PlotMarkers operation is already in progress. Try again shortly.");
            return;
        }
        begin(operation, sender);
    }

    private Set<String> worlds()
    {
        Set<String> worlds = new TreeSet<>();
        for (PlotArea area : plots.getPlotAreaManager().getAllPlotAreas()) worlds.add(area.getWorldName());
        return worlds;
    }

    private void begin(Mode operation, CommandSender sender)
    {
        mode = operation;
        requester = sender;
        started = System.nanoTime();
        long token = generation;
        var detected = worlds();
        var api = BlueMapAPI.getInstance().orElse(null);
        if (operation == Mode.START && api == null)
        {
            // BlueMap often needs more than 40 ticks. Its enable callback restarts setup.
            waitUntil = System.nanoTime() + 30_000_000_000L;
            failure = "Waiting for BlueMap. Check that the web map has finished loading.";
            finish("");
            return;
        }
        waitUntil = 0;
        Config previous = plugin.config;
        loading = CompletableFuture.supplyAsync(() -> MarkerPlan.prepare(operation, folder, plotFolder,
                detected, api, previous, () -> revision.get() == token), files);
    }

    private boolean authorized()
    {
        return requester == null || (!(requester instanceof Player player) || player.isOnline())
                && requester.hasPermission(PlotMarkersCommand.ADMIN);
    }

    private void finish(String message)
    {
        if (requester != null && authorized()) requester.sendMessage(message);
        loading = null;
        staged = null;
        mode = null;
        requester = null;
    }

    private void reject(String reason)
    {
        if (mode == Mode.START) failure = reason;
        if (mode == Mode.RELOAD) lastRejected = reason;
        finish((mode == Mode.CHECK ? "Check failed: " : "Reload failed: ") + reason);
    }

    private void tick()
    {
        long current = revision.get();
        if (generation != current)
        {
            generation = current;
            finish("BlueMap changed. Try again after marker setup.");
            if (active != null) active.updates().detach();
            active = null;
            delay = STARTUP_DELAY_TICKS;
        }
        if (delay > 0 && --delay == 0) begin(Mode.START, null);
        if (active != null) active.updates().tick();
        if (mode == null || revision.get() != current) return;
        if (!authorized())
        {
            finish("");
            return;
        }
        try
        {
            if (loading != null && loading.isDone())
            {
                MarkerPlan plan = loading.join(); // isDone above, never wait on file I/O
                loading = null;
                if (revision.get() != current) return;
                stage(plan);
            }
            if (staged != null)
            {
                staged.updates().tick();
                if (staged.updates().ready() && revision.get() == current) publish();
            }
        }
        catch (RuntimeException ex)
        {
            // Do not leak YAML contents or player details in diagnostics.
            String message = "Cannot rebuild markers (" + ex.getClass().getSimpleName() + "). Check config.yml and BlueMap.";
            logger.warning(message);
            reject(message);
        }
    }

    private Map<String, MapLayers> installed()
    {
        return active == null ? Map.of() : active.layers();
    }

    private void stage(MarkerPlan plan)
    {
        Map<String, List<MapLayers>> bindings = new HashMap<>();
        Map<String, MapLayers> layers = new LinkedHashMap<>();
        for (var target : plan.targets())
        {
            String id = target.map().getId();
            var sets = target.map().getMarkerSets();
            MapLayers old = installed().get(id);
            var settings = plan.config().worlds().get(target.world());
            MapLayers candidate = MapLayers.stage(sets, target.iconUrl(), settings.markers(), settings.outlines());
            if (!candidate.available(old))
            {
                plan.problems().add("Marker set ID already in use on " + id + ". Skipping this map.");
                continue;
            }
            if (mode == Mode.CHECK)
            {
                requester.sendMessage(target.mapping());
                continue;
            }
            layers.put(id, candidate);
            bindings.computeIfAbsent(target.world(), ignored -> new ArrayList<>()).add(candidate);
        }
        if (mode == Mode.START) plan.problems().forEach(logger::warning);
        else if (!plan.problems().isEmpty())
        {
            reject(String.join(" ", plan.problems()));
            return;
        }
        if (mode == Mode.CHECK)
        {
            finish("Check passed. No files or layers changed.");
            return;
        }
        if (layers.isEmpty() && (!plan.problems().isEmpty() || plan.config().worlds().isEmpty()))
        {
            reject(plan.problems().isEmpty() ? "No usable maps." : String.join(" ", plan.problems()));
            return;
        }
        staged = new Generation(plan, layers, new MarkerUpdates(plots.getPlotAreaManager(), logger,
                plan.config(), bindings, plan.names()));
    }

    private void publish()
    {
        if (!authorized() || !MapLayers.publish(staged.layers(), installed()))
        {
            logger.warning("Cannot publish markers. Check permissions and marker set ownership.");
            reject("Check permissions and marker set ownership.");
            return;
        }
        if (active != null) active.updates().detach();
        active = staged;
        plugin.config = active.plan().config();
        duration = (System.nanoTime() - started) / 1_000_000;
        failure = null;
        lastRejected = null;
        finish("Reload complete. Marker layers rebuilt in " + duration + " ms.");
    }

    void find(CommandSender sender, String command, String argument)
    {
        if (closed || generation != revision.get() || active == null)
        {
            sender.sendMessage("Plot maps are unavailable. Try again after marker setup.");
            return;
        }
        var links = new java.util.TreeMap<String, String>();
        var loaded = worlds();
        for (var target : active.plan().targets())
        {
            MapLayers layers = active.layers().get(target.map().getId());
            if (target.publicUrl() != null && loaded.contains(target.world()) && layers != null && layers.installed()
                    && plugin.getServer().getWorld(target.world()) != null)
                links.put(target.world(), target.publicUrl());
        }
        new PlotFinder(plots.getPlotAreaManager(), active.plan().config(), links).find(sender, command, argument);
    }

    void status(CommandSender sender)
    {
        boolean admin = sender.hasPermission(PlotMarkersCommand.ADMIN);
        int maps = 0, pins = 0, outlines = 0;
        Set<String> detected = new TreeSet<>();
        if (active != null)
        {
            for (var target : active.plan().targets())
            {
                MapLayers layers = active.layers().get(target.map().getId());
                if (layers == null || !layers.installed()) continue;
                maps++;
                if (admin) sender.sendMessage(target.mapping());
                // A world may be visible on multiple maps. Count its plots just once.
                if (detected.add(target.world()))
                {
                    pins += layers.pinCount();
                    outlines += layers.outlineCount();
                }
            }
        }
        boolean starting = generation != revision.get() || delay > 0 || mode == Mode.START
                || waitUntil != 0 && waitUntil - System.nanoTime() > 0;
        String state = starting ? "loading" : active != null && installed().isEmpty() ? "disabled" : maps == 0 ? "failed"
                : maps < installed().size() || !active.plan().problems().isEmpty() ? "partial" : "ready";
        sender.sendMessage("Markers: " + state + (mode == Mode.RELOAD ? " (reload in progress)" : ""));
        sender.sendMessage("Active worlds: " + detected.size() + ", maps: " + maps);
        sender.sendMessage("Pins: " + pins + ", outlines: " + outlines);
        if (active != null)
            sender.sendMessage("Pending: " + active.updates().pendingCount() + ", initial build: " + duration + " ms");
        if (admin)
        {
            if (active != null) active.plan().problems().forEach(sender::sendMessage);
            if (maps < installed().size()) sender.sendMessage("Marker sets changed. Check for conflicting plugins.");
            if (failure != null && !starting) sender.sendMessage(failure);
            if (lastRejected != null) sender.sendMessage("Last reload failed: " + lastRejected);
        }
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
                if (active != null) active.updates().request(key, deletion);
                if (staged != null) staged.updates().request(key, deletion);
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
            if (active != null) active.updates().refreshOwner(uuid);
            if (staged != null) staged.updates().refreshOwner(uuid);
        }, 4L);
    }
}
