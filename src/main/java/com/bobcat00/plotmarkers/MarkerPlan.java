// SPDX-License-Identifier: GPL-3.0-or-later
package com.bobcat00.plotmarkers;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;

import org.bukkit.configuration.InvalidConfigurationException;
import de.bluecolored.bluemap.api.BlueMapAPI;
import de.bluecolored.bluemap.api.BlueMapMap;

/** File-worker preparation. Only the server thread binds or changes marker sets. */
record MarkerPlan(Config config, List<Target> targets, OwnerNames names, List<String> problems)
{
    enum Mode { START, CHECK, RELOAD, REFRESH }
    record Target(String world, BlueMapMap map, String iconUrl, String publicUrl)
    {
        String mapping() { return world + " -> " + map.getId(); }
    }

    static MarkerPlan prepare(Mode mode, Path folder, Path plotFolder, Set<String> worlds,
                              BlueMapAPI api, Config previous, BooleanSupplier current)
    {
        var problems = new ArrayList<String>();
        Config config;
        try
        {
            if (mode != Mode.START && !Files.isRegularFile(folder.resolve("config.yml")))
                throw new IOException("Missing config");
            config = mode == Mode.START ? Config.load(folder, worlds, problems::add)
                    : Config.inspect(folder, worlds, problems::add);
        }
        catch (IOException | InvalidConfigurationException ex)
        {
            // YAML exceptions may include private file contents.
            problems.add("Cannot prepare PlotMarkers configuration. Check config.yml (" + ex.getClass().getSimpleName() + ").");
            if (mode != Mode.START || previous.worlds().isEmpty())
                return new MarkerPlan(Config.EMPTY, List.of(), OwnerNames.EMPTY, problems);
            problems.add("Reusing the last working settings.");
            config = previous;
        }

        if (api == null) problems.add("BlueMap is unavailable.");
        if (worlds.isEmpty()) problems.add("No loaded PlotSquared worlds. Load a plot world first.");
        var selected = new TreeMap<String, Target>();
        var conflicts = new java.util.HashSet<String>();
        var images = new HashMap<String, byte[]>();
        var links = new HashMap<String, String>();
        for (var entry : new TreeMap<>(config.worlds()).entrySet())
        {
            if (!entry.getValue().active()) continue;
            String world = entry.getKey();
            if (!worlds.contains(world))
            {
                problems.add("No loaded PlotSquared area for " + world + ".");
                continue;
            }
            String icon = entry.getValue().markers().enabled() ? entry.getValue().icon() : "";
            if (!icon.isEmpty() && !images.containsKey(icon))
            {
                try
                {
                    images.put(icon, PoiMarkers.readIcon(folder, icon));
                }
                catch (IOException | IllegalArgumentException ex)
                {
                    problems.add("Cannot copy custom icon for " + world + ". Check the image in the PlotMarkers folder.");
                }
            }
            if (api == null) continue;
            String id = entry.getValue().mapId();
            Map<String, BlueMapMap> matches = new TreeMap<>();
            api.getWorld(world).ifPresent(w -> w.getMaps().forEach(m -> matches.put(m.getId(), m)));
            var explicit = api.getMap(id.isEmpty() ? world : id);
            if (!id.isEmpty() && explicit.isEmpty())
                problems.add("Unknown BlueMap map ID " + id + " for " + world + ". Check bluemap-map-id.");
            explicit.or(() -> api.getMap(world)).ifPresent(m -> matches.put(m.getId(), m));
            if (matches.isEmpty())
            {
                problems.add("No BlueMap definition for world " + world + ".");
                problems.add("Known BlueMap map ids: " + api.getMaps().stream().map(BlueMapMap::getId).sorted().toList());
            }
            // A link may only name an existing binding. Never fall back to another map.
            String publicId = entry.getValue().publicMapId();
            if (!publicId.isEmpty())
            {
                if (!publicId.matches("[a-zA-Z0-9_-][a-zA-Z0-9_.-]{0,127}") || !matches.containsKey(publicId))
                    problems.add("Invalid public-map-id for " + world + ". Choose an exact map ID assigned to this world.");
                else if (config.publicMapUrl().isEmpty())
                    problems.add("Set public-map-url before enabling links for " + world + ".");
                else if (id.isEmpty() || explicit.isPresent())
                    links.put(publicId, config.publicMapUrl() + "#" + publicId);
            }
            for (var map : matches.values())
            {
                Target other = selected.putIfAbsent(map.getId(), new Target(world, map, null, links.get(map.getId())));
                if (other != null)
                {
                    conflicts.add(map.getId());
                    problems.add("Map " + map.getId() + " matches both " + other.world() + " and " + world + ".");
                }
            }
        }
        // Never let iteration order decide whose plots appear on a shared map.
        selected.keySet().removeAll(conflicts);
        Config effective = config;
        boolean needNames = selected.values().stream()
                .anyMatch(target -> effective.worlds().get(target.world()).privacy().ownerName());
        OwnerNames names = needNames && current.getAsBoolean()
                ? OwnerNames.load(plotFolder, problems::add) : OwnerNames.EMPTY;
        List<Target> targets = new ArrayList<>();
        for (Target target : selected.values())
        {
            if (!current.getAsBoolean()) break;
            var settings = config.worlds().get(target.world());
            String icon = settings.markers().enabled() ? settings.icon() : "";
            byte[] image = images.get(icon);
            String url = null;
            if (image != null && (mode == Mode.START || mode == Mode.RELOAD && problems.isEmpty()))
            {
                try
                {
                    var storage = target.map().getAssetStorage();
                    url = mode == Mode.RELOAD ? PoiMarkers.stageIcon(icon, image, storage)
                            : PoiMarkers.copyIcon(icon, image, storage);
                }
                catch (IOException | IllegalArgumentException ex)
                {
                    problems.add("Cannot copy custom icon for " + target.map().getId() + ". Check BlueMap asset storage.");
                }
            }
            targets.add(new Target(target.world(), target.map(), url, target.publicUrl()));
        }
        return new MarkerPlan(config, targets, names, problems);
    }
}
