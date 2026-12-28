// SPDX-License-Identifier: GPL-3.0-or-later
package com.bobcat00.plotmarkers;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import org.bukkit.configuration.InvalidConfigurationException;
import de.bluecolored.bluemap.api.BlueMapAPI;
import de.bluecolored.bluemap.api.BlueMapMap;

/** File-worker preparation. Only the server thread binds or changes marker sets. */
record MarkerPlan(Config config, List<Target> targets, OwnerNames names, List<String> problems)
{
    enum Mode { START, CHECK, RELOAD }
    record Target(String world, BlueMapMap map, String iconUrl)
    {
        String mapping() { return world + " -> " + map.getId(); }
    }

    static MarkerPlan prepare(Mode mode, Path folder, Path plotFolder, Set<String> worlds,
                              BlueMapAPI api, Config previous, BooleanSupplier current, Consumer<String> log)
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
        for (var entry : new TreeMap<>(config.worlds()).entrySet())
        {
            String world = entry.getKey();
            if (!worlds.contains(world))
            {
                problems.add("No loaded PlotSquared area for " + world + ".");
                continue;
            }
            String icon = entry.getValue().icon();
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
            for (var map : matches.values())
            {
                Target other = selected.putIfAbsent(map.getId(), new Target(world, map, null));
                if (other != null)
                {
                    conflicts.add(map.getId());
                    problems.add("Map " + map.getId() + " matches both " + other.world() + " and " + world + ".");
                }
            }
        }
        // Never let iteration order decide whose plots appear on a shared map.
        selected.keySet().removeAll(conflicts);
        List<Target> targets = new ArrayList<>();
        for (Target target : selected.values())
        {
            if (!current.getAsBoolean()) break;
            String icon = config.worlds().get(target.world()).icon();
            byte[] image = images.get(icon);
            String url = null;
            if (image != null && (mode == Mode.START || mode == Mode.RELOAD && problems.isEmpty()))
            {
                try
                {
                    url = publishIcon(target.map(), icon, image, mode);
                }
                catch (IOException | IllegalArgumentException ex)
                {
                    problems.add("Cannot copy custom icon for " + target.map().getId() + ". Check BlueMap asset storage.");
                }
            }
            targets.add(new Target(target.world(), target.map(), url));
        }
        OwnerNames names = mode == Mode.CHECK || !current.getAsBoolean()
                ? OwnerNames.EMPTY : OwnerNames.load(plotFolder, log);
        return new MarkerPlan(config, targets, names, problems);
    }

    private static String publishIcon(BlueMapMap map, String icon, byte[] image, Mode mode) throws IOException
    {
        var storage = map.getAssetStorage();
        if (mode == Mode.RELOAD)
        {
            // The currently visible generation may still reference this filename.
            var stored = storage.readAsset(icon);
            if (stored.isPresent())
            {
                try (var input = stored.get())
                {
                    if (Arrays.equals(image, input.readNBytes(image.length)) && input.read() == -1)
                        return storage.getAssetUrl(icon);
                }
            }
            try
            {
                String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(image));
                icon = "plotmarkers-" + hash + icon.substring(icon.lastIndexOf('.'));
                if (storage.assetExists(icon)) return storage.getAssetUrl(icon);
            }
            catch (NoSuchAlgorithmException ex)
            {
                throw new IOException(ex);
            }
        }
        return PoiMarkers.copyIcon(icon, image, storage);
    }
}
