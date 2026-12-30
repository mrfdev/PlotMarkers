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
import org.bukkit.event.player.PlayerJoinEvent;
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
import com.plotsquared.core.plot.PlotId;

import de.bluecolored.bluemap.api.BlueMapAPI;

public final class Listeners implements Listener
{
    private static final int STARTUP_DELAY_TICKS = 40;

    // Each world keeps its own queue so a targeted refresh never resets a different world's updates.
    private record Generation(MarkerPlan plan, Map<String, MapLayers> layers, Map<String, MarkerUpdates> updates)
    {
        void tick() { updates.values().forEach(u -> u.tick(updates.size())); }
        boolean ready() { return updates.values().stream().allMatch(MarkerUpdates::ready); }
        int processed() { return updates.values().stream().mapToInt(MarkerUpdates::processed).sum(); }
        int pendingCount() { return updates.values().stream().mapToInt(MarkerUpdates::pendingCount).sum(); }
        void detach() { layers.values().forEach(MapLayers::detach); }
        void request(MarkerData.Key key, boolean deletion)
        {
            var queue = updates.get(key.world());
            if (queue != null) queue.request(key, deletion);
        }
        void refreshOwner(UUID owner) { updates.values().forEach(u -> u.refreshOwner(owner)); }
    }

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
    private long nextProgress;
    private volatile Map<String, List<String>> areaSuggestions = Map.of();
    private volatile List<String> mapSuggestions = List.of();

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
        if (active != null) active.detach();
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

    void refresh(CommandSender sender, String world)
    {
        if (closed || generation != revision.get() || delay > 0 || mode != null)
        {
            sender.sendMessage("A PlotMarkers operation is already in progress. Try again shortly.");
            return;
        }
        if (active == null || active.updates().isEmpty() || world != null && !active.updates().containsKey(world))
        {
            sender.sendMessage("No active plot world matches. Check /plotmarkers worlds and reload if needed.");
            return;
        }
        var plan = active.plan();
        var targets = plan.targets().stream().filter(t -> world == null || t.world().equals(world)).toList();
        mode = Mode.REFRESH;
        requester = sender;
        started = System.nanoTime();
        nextProgress = started + 2_000_000_000L;
        // Reuse the published settings and assets. Never apply pending config edits on a refresh.
        loading = CompletableFuture.completedFuture(new MarkerPlan(plan.config(), targets, plan.names(), new ArrayList<>()));
        sender.sendMessage("Refreshing " + (world == null ? "all active worlds" : world) + ". See /plotmarkers status.");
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
        if (mode == Mode.REFRESH)
        {
            finish("Refresh failed: " + reason + " Previous layers retained. Check /plotmarkers worlds and retry.");
            return;
        }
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
            if (active != null) active.detach();
            active = null;
            areaSuggestions = Map.of();
            mapSuggestions = List.of();
            delay = STARTUP_DELAY_TICKS;
        }
        if (delay > 0 && --delay == 0) begin(Mode.START, null);
        if (active != null) active.tick();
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
                staged.tick();
                if (mode == Mode.REFRESH && System.nanoTime() >= nextProgress)
                {
                    progress(requester);
                    nextProgress = System.nanoTime() + 2_000_000_000L;
                }
                if (staged.ready() && revision.get() == current) publish();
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
        Map<String, MarkerUpdates> queues = new LinkedHashMap<>();
        bindings.forEach((world, maps) -> queues.put(world, new MarkerUpdates(plots.getPlotAreaManager(), logger,
                plan.config(), Map.of(world, maps), plan.names())));
        staged = new Generation(plan, layers, queues);
    }

    private void publish()
    {
        if (mode == Mode.REFRESH)
        {
            var loaded = worlds();
            for (String name : staged.updates().keySet())
                if (!loaded.contains(name) || plugin.getServer().getWorld(name) == null)
                {
                    reject("World unavailable: " + name + ".");
                    return;
                }
        }
        if (!authorized() || !MapLayers.publish(staged.layers(), installed()))
        {
            logger.warning("Cannot publish markers. Check permissions and marker set ownership.");
            reject("Check permissions and marker set ownership.");
            return;
        }
        if (mode == Mode.REFRESH)
        {
            active.layers().putAll(staged.layers());
            active.updates().putAll(staged.updates());
            updateSuggestions();
            finish("Refresh complete. Scanned " + staged.processed() + " cells across " + staged.updates().size()
                    + " world(s) in " + (System.nanoTime() - started) / 1_000_000 + " ms.");
            return;
        }
        if (active != null) active.detach();
        active = staged;
        updateSuggestions();
        plugin.config = active.plan().config();
        duration = (System.nanoTime() - started) / 1_000_000;
        failure = null;
        lastRejected = null;
        finish("Reload complete. Marker layers rebuilt in " + duration + " ms.");
    }

    private void updateSuggestions()
    {
        var areas = new HashMap<String, List<String>>();
        for (var area : plots.getPlotAreaManager().getAllPlotAreas())
            areas.computeIfAbsent(area.getWorldName(), ignored -> new ArrayList<>()).add(areaId(area));
        areaSuggestions = Map.copyOf(areas);
        mapSuggestions = active.plan().targets().stream().filter(t -> t.publicUrl() != null
                && installed().containsKey(t.map().getId())).map(MarkerPlan.Target::world).sorted().toList();
    }

    // Completion can run outside the tick. Only read the published name snapshots.
    List<String> suggest(String[] args, boolean admin)
    {
        var areas = areaSuggestions;
        java.util.Collection<String> choices;
        if (args.length == 2 && args[0].equalsIgnoreCase("map")) choices = mapSuggestions;
        else if (!admin) return List.of();
        else if (args.length == 2 && args[0].equalsIgnoreCase("refresh")
                || args.length == 3 && args[0].equalsIgnoreCase("inspect")) choices = areas.keySet();
        else if (args.length == 4 && args[0].equalsIgnoreCase("inspect")) choices = areas.getOrDefault(args[2], List.of());
        else return List.of();
        String prefix = args[args.length - 1];
        return choices.stream().filter(s -> s.regionMatches(true, 0, prefix, 0, prefix.length())).sorted().toList();
    }

    private void progress(CommandSender sender)
    {
        sender.sendMessage("Refresh progress: " + (staged == null ? 0 : staged.processed())
                + " cells scanned. Existing layers stay visible.");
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

    private static String areaId(PlotArea area)
    {
        return area.getId() == null ? "-" : area.getId();
    }

    void listWorlds(CommandSender sender)
    {
        Set<String> names = worlds();
        names.addAll(plugin.config.worlds().keySet());
        if (names.isEmpty()) sender.sendMessage("No plot worlds are loaded or configured.");
        for (String world : names)
        {
            List<String> areas = new ArrayList<>();
            for (var area : plots.getPlotAreaManager().getAllPlotAreas())
                if (world.equals(area.getWorldName())) areas.add(areaId(area));
            var settings = plugin.config.worlds().get(world);
            String state = areas.isEmpty() || plugin.getServer().getWorld(world) == null ? "missing"
                    : settings == null ? "unconfigured" : settings.active() ? "enabled" : "disabled";
            List<String> maps = new ArrayList<>();
            if (active != null)
            {
                for (var target : active.plan().targets())
                {
                    if (!world.equals(target.world())) continue;
                    String id = target.map().getId();
                    MapLayers layers = installed().get(id);
                    maps.add(id + (layers == null || !layers.installed() ? " (unavailable)"
                            : target.publicUrl() == null ? " (private)" : " (public)"));
                }
            }
            sender.sendMessage(world + " [" + state + "] areas: " + areas + ", maps: " + maps);
        }
    }

    void inspect(CommandSender sender, String coordinates, String world, String areaName)
    {
        if (world == null && sender instanceof Player player) world = player.getWorld().getName();
        if (world == null)
        {
            sender.sendMessage("Specify a world from /plotmarkers worlds. " + PlotMarkersCommand.INSPECT_USAGE);
            return;
        }
        var key = MarkerData.Key.parse(world, areaName, coordinates);
        if (key == null)
        {
            sender.sendMessage(PlotMarkersCommand.INSPECT_USAGE);
            return;
        }
        if (!worlds().contains(world) || plugin.getServer().getWorld(world) == null)
        {
            sender.sendMessage("No loaded plot world with that name. See /plotmarkers worlds.");
            return;
        }
        PlotArea match = null;
        for (var area : plots.getPlotAreaManager().getAllPlotAreas())
        {
            if (!world.equals(area.getWorldName()) || areaName != null && !areaName.equals(areaId(area))) continue;
            if (match != null)
            {
                sender.sendMessage("Ambiguous plot area. Specify an exact area from /plotmarkers worlds.");
                return;
            }
            match = area;
        }
        var id = PlotId.of(key.x(), key.z());
        if (match == null || !match.contains(id))
        {
            sender.sendMessage("No matching plot area for that cell. See /plotmarkers worlds.");
            return;
        }
        var plot = match.getOwnedPlotAbs(id);
        boolean claimed = plot != null && plot.getOwnerAbs() != null;
        sender.sendMessage("Plot " + key.x() + ";" + key.z() + " in " + world + " area " + areaId(match)
                + (claimed ? " is claimed." : " is unclaimed."));
        var actual = new MarkerData.Key(world, match.getId(), key.x(), key.z());
        MarkerUpdates updates = active == null ? null : active.updates().get(world);
        if (updates == null)
        {
            sender.sendMessage("No active plot layers for this world.");
            return;
        }
        for (var target : active.plan().targets())
        {
            if (!world.equals(target.world())) continue;
            MapLayers layers = installed().get(target.map().getId());
            sender.sendMessage(target.mapping() + " " + (layers == null || !layers.installed()
                    ? "unavailable" : updates.describe(actual, layers)));
        }
    }

    void status(CommandSender sender)
    {
        boolean admin = sender.hasPermission(PlotMarkersCommand.ADMIN);
        if (admin && mode == Mode.REFRESH) progress(sender);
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
            sender.sendMessage("Pending: " + active.pendingCount() + ", initial build: " + duration + " ms");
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
                if (active != null) active.request(key, deletion);
                if (staged != null) staged.request(key, deletion);
            });
        }
        catch (IllegalPluginAccessException ex)
        {
            if (!closed) throw ex;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(PlayerJoinEvent event)
    {
        // Paper may have replaced a cached name. Read the joined account on the next tick.
        scheduleOwnerRefresh(event.getPlayer().getUniqueId(), 1L);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerQuit(PlayerQuitEvent event)
    {
        scheduleOwnerRefresh(event.getPlayer().getUniqueId(), 4L);
    }

    private void scheduleOwnerRefresh(UUID uuid, long delayTicks)
    {
        scheduler.runTaskLater(plugin, () -> {
            if (active != null) active.refreshOwner(uuid);
            if (staged != null) staged.refreshOwner(uuid);
        }, delayTicks);
    }
}
