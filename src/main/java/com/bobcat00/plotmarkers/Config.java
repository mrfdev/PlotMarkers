// PlotMarkers - Add plot markers to BlueMap map
// Copyright 2024 Bobcat00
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
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.text.SimpleDateFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Pattern;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

/** Immutable settings. Only the file worker ever touches the YAML document. */
record Config(String dateFormat, Map<String, WorldSettings> worlds, String publicMapUrl)
{
    static final Config EMPTY = new Config("MM/dd/yy", Map.of(), "");
    private static final Pattern RGB = Pattern.compile("#[0-9a-fA-F]{6}");

    record Privacy(boolean ownerName, boolean firstPlayed, boolean lastSeen, boolean alias)
    {
        static final Privacy DEFAULT = new Privacy(true, true, true, false);
    }

    record Layer(boolean enabled, String title, boolean hidden, double minDistance, double maxDistance)
    {
        static final Layer MARKERS = new Layer(true, "Plots", false, 0, 10_000_000);
        static final Layer OUTLINES = new Layer(true, "Shapes", false, 0, 10_000_000);

        private void addDefaults(ConfigurationSection world, String prefix)
        {
            world.set(prefix + "-enabled", enabled);
            world.set(prefix + "-title", title);
            world.set(prefix + "-default-hidden", hidden);
            world.set(prefix + "-min-distance", minDistance);
            world.set(prefix + "-max-distance", maxDistance);
        }
    }

    record WorldSettings(Integer y, String mapId, String publicMapId, String icon, int anchorX, int anchorY,
                         int fillColor, float fillOpacity, int lineColor, float lineOpacity, int lineWidth,
                         Privacy privacy, boolean onePinPerMerge, boolean enabled, Layer markers, Layer outlines)
    {
        boolean active() { return enabled && (markers.enabled() || outlines.enabled()); }
    }

    static Config load(Path folder, Set<String> detected, Consumer<String> warning)
            throws IOException, InvalidConfigurationException
    {
        return read(folder, detected, warning, true);
    }

    /** Preview the same effective settings without creating the folder or saving missing defaults. */
    static Config inspect(Path folder, Set<String> detected, Consumer<String> warning)
            throws IOException, InvalidConfigurationException
    {
        return read(folder, detected, warning, false);
    }

    private static Config read(Path folder, Set<String> detected, Consumer<String> warning, boolean saveDefaults)
            throws IOException, InvalidConfigurationException
    {
        Path file = folder.resolve("config.yml");
        YamlConfiguration yaml = new YamlConfiguration();
        // Dots in a world name are literal keys, not sub-sections.
        yaml.options().pathSeparator('/');
        boolean exists = !Files.notExists(file);
        String original = exists ? Files.readString(file) : "";
        yaml.loadFromString(original);
        if (!exists)
        {
            yaml.set("public-map-url", "");
            yaml.setComments("public-map-url", List.of("Public HTTPS BlueMap root. Leave blank to disable links.",
                    "Also set public-map-id in each world you want to share."));
        }
        String base = publicBase(scalar(yaml, "public-map-url", String.class, "", warning), warning);
        boolean changed = setDefault(yaml, "date-format", EMPTY.dateFormat());
        if (changed)
        {
            yaml.setComments("date-format", List.of("Java SimpleDateFormat for marker dates, e.g. MM/dd/yy or dd/MM/yy."));
        }
        String pattern = yaml.getObject("date-format", String.class, "");
        try
        {
            if (pattern.isBlank()) throw new IllegalArgumentException();
            new SimpleDateFormat(pattern);
        }
        catch (IllegalArgumentException ex)
        {
            warning.accept("Invalid date-format. Using " + EMPTY.dateFormat() + ".");
            pattern = EMPTY.dateFormat();
        }

        Map<String, WorldSettings> settings = new LinkedHashMap<>();
        if (yaml.isSet("worlds") || !detected.isEmpty())
        {
            boolean first = !yaml.isSet("worlds");
            ConfigurationSection worlds = section(yaml, "worlds");
            if (first) yaml.setComments("worlds", List.of("Markers will be created for each world listed below."));
            for (String name : detected)
            {
                boolean fresh = !worlds.isSet(name);
                ConfigurationSection world = section(worlds, name);
                // Offer new options on first discovery. Keep existing, complete files byte-identical.
                if (fresh)
                {
                    world.set("enabled", true);
                    world.set("public-map-id", "");
                    world.setComments("public-map-id", List.of("Exact BlueMap ID for player links. Blank keeps this world private."));
                    Layer.MARKERS.addDefaults(world, "markers");
                    Layer.OUTLINES.addDefaults(world, "outlines");
                    world.set("one-pin-per-merge", false);
                    world.setComments("one-pin-per-merge", List.of("Combine pins only when every cell has the same owner."));
                    world.setComments("markers-min-distance", List.of("BlueMap camera distances in blocks. Hidden layers are still public."));
                    world.set("show-owner-name", true);
                    world.set("show-first-played", true);
                    world.set("show-last-seen", true);
                    world.set("show-alias", false);
                    world.setComments("show-alias", List.of("Aliases are player-supplied and may identify players even when names are hidden."));
                }
                changed |= setDefault(world, "override-y", true);
                changed |= setDefault(world, "y", 63);
                changed |= setDefault(world, "bluemap-map-id", "");
                changed |= setDefault(world, "custom-icon", "");
                changed |= setDefault(world, "custom-icon-anchor-x", 0);
                changed |= setDefault(world, "custom-icon-anchor-y", 0);
                changed |= setDefault(world, "fill-color", "#3388ff");
                changed |= setDefault(world, "fill-opacity", 0.1);
                changed |= setDefault(world, "line-color", "#3388ff");
                changed |= setDefault(world, "line-opacity", 1.0);
                changed |= setDefault(world, "line-width", 5);
                if (first)
                {
                    world.setComments("override-y", List.of("Use y above the plot surface, or set false for average height."));
                    world.setComments("bluemap-map-id", List.of("Optional map ID reported by BlueMap on startup, e.g. pm_alias for pm-alias.conf."));
                    world.setComments("custom-icon", List.of("Image in the plugin folder. Anchors are pixel offsets."));
                    world.setComments("fill-color", List.of("Use '#rrggbb' colors and opacity between 0.0 and 1.0."));
                    first = false;
                }
            }
            for (String name : worlds.getKeys(false))
            {
                ConfigurationSection world = section(worlds, name);
                boolean override = scalar(world, "override-y", Boolean.class, true, warning);
                int height = scalar(world, "y", Integer.class, 63, warning);
                int width = scalar(world, "line-width", Integer.class, 5, warning);
                if (width < 0)
                {
                    warning.accept("Invalid line-width for " + name + ". Using 5.");
                    width = 5;
                }
                settings.put(name, new WorldSettings(override ? height : null,
                        scalar(world, "bluemap-map-id", String.class, "", warning),
                        scalar(world, "public-map-id", String.class, "", warning),
                        scalar(world, "custom-icon", String.class, "", warning),
                        scalar(world, "custom-icon-anchor-x", Integer.class, 0, warning),
                        scalar(world, "custom-icon-anchor-y", Integer.class, 0, warning),
                        color(world, "fill-color", warning), opacity(world, "fill-opacity", 0.1, warning),
                        color(world, "line-color", warning), opacity(world, "line-opacity", 1.0, warning), width,
                        new Privacy(flag(world, "show-owner-name", true, warning),
                                flag(world, "show-first-played", true, warning),
                                flag(world, "show-last-seen", true, warning),
                                flag(world, "show-alias", false, warning)),
                        flag(world, "one-pin-per-merge", false, warning),
                        flag(world, "enabled", true, warning),
                        layer(world, "markers", Layer.MARKERS, warning),
                        layer(world, "outlines", Layer.OUTLINES, warning)));
            }
        }

        // Do not truncate a malformed document or replace a concurrent operator edit.
        if (saveDefaults && changed)
        {
            Files.createDirectories(folder);
            Path temporary = Files.createTempFile(folder, "config-", ".tmp");
            try
            {
                Files.writeString(temporary, yaml.saveToString());
                if (Files.isSymbolicLink(file) || (exists ? !original.equals(Files.readString(file)) : Files.exists(file)))
                {
                    throw new IOException("config.yml is a link or changed while loading. Check it and reload BlueMap.");
                }
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            }
            finally
            {
                Files.deleteIfExists(temporary);
            }
        }
        return new Config(pattern, Map.copyOf(settings), base);
    }

    // Never use URL resolution, DNS or the local BlueMap web server address for player links.
    private static String publicBase(String value, Consumer<String> warning)
    {
        if (value.isEmpty()) return "";
        try
        {
            var uri = java.net.URI.create(value);
            String host = uri.getHost();
            if (value.length() <= 512 && "https".equalsIgnoreCase(uri.getScheme())
                    && host != null && host.matches("(?i)[a-z0-9.-]+[.][a-z][a-z0-9-]*")
                    && !host.matches("(?i).*[.](localhost|local|internal|lan|home|invalid|onion)")
                    && uri.getRawUserInfo() == null && !uri.getRawAuthority().endsWith(":")
                    && uri.getPort() != 0 && uri.getPort() <= 65535
                    && uri.getRawQuery() == null && uri.getRawFragment() == null
                    && uri.getRawPath().matches("(/[-a-zA-Z0-9_.~]+)*/?")
                    && uri.normalize().equals(uri) && !uri.getRawPath().matches("(.*/)?[.][.](/.*)?"))
                return value.endsWith("/") ? value : value + "/";
        }
        catch (IllegalArgumentException ignored)
        {
            // The supplied URL may contain credentials. Never include it in diagnostics.
        }
        warning.accept("Invalid public-map-url. Use a public HTTPS site without credentials, query or fragment.");
        return "";
    }

    private static ConfigurationSection section(ConfigurationSection parent, String key)
            throws InvalidConfigurationException
    {
        if (key.isEmpty() || key.contains("/")) throw new InvalidConfigurationException("Invalid section name.");
        if (!parent.isSet(key)) return parent.createSection(key);
        ConfigurationSection child = parent.getConfigurationSection(key);
        if (child == null) throw new InvalidConfigurationException("Expected a mapping for " + key + ".");
        return child;
    }

    private static boolean setDefault(ConfigurationSection section, String key, Object value)
    {
        if (section.isSet(key)) return false;
        section.set(key, value);
        return true;
    }

    private static <T> T scalar(ConfigurationSection section, String key, Class<T> type,
                                T fallback, Consumer<String> warning)
    {
        if (!section.isSet(key)) return fallback;
        T value = section.getObject(key, type);
        if (value != null) return value;
        warning.accept("Invalid " + key + " for " + section.getName()
                + ". Using " + (fallback.equals("") ? "an empty value" : fallback) + ".");
        return fallback;
    }

    private static Layer layer(ConfigurationSection world, String prefix, Layer defaults, Consumer<String> warning)
    {
        String title = scalar(world, prefix + "-title", String.class, defaults.title(), warning).strip();
        if (title.isBlank() || title.codePointCount(0, title.length()) > 64 || title.contains("<")
                || title.contains(">") || title.codePoints().anyMatch(Character::isISOControl))
        {
            warning.accept("Invalid " + prefix + "-title for " + world.getName() + ". Use 1 to 64 plain characters.");
            title = defaults.title();
        }
        double min = distance(world, prefix + "-min-distance", defaults.minDistance());
        double max = distance(world, prefix + "-max-distance", defaults.maxDistance());
        if (!Double.isFinite(min) || !Double.isFinite(max) || min < 0 || max <= min || max > defaults.maxDistance())
        {
            warning.accept("Invalid " + prefix + "-min-distance or " + prefix + "-max-distance for "
                    + world.getName() + ". Use 0 <= min < max <= 10000000.");
            min = defaults.minDistance();
            max = defaults.maxDistance();
        }
        return new Layer(flag(world, prefix + "-enabled", true, warning), title,
                flag(world, prefix + "-default-hidden", false, warning), min, max);
    }

    private static double distance(ConfigurationSection world, String key, double fallback)
    {
        return world.isSet(key) ? world.getDouble(key, Double.NaN) : fallback;
    }

    // Missing keys retain 2.0.6 defaults. Invalid opt-outs must never enable disclosure.
    private static boolean flag(ConfigurationSection world, String key, boolean missing, Consumer<String> warning)
    {
        return world.isSet(key) ? scalar(world, key, Boolean.class, false, warning) : missing;
    }

    private static int color(ConfigurationSection section, String key, Consumer<String> warning)
    {
        String value = section.getString(key, "#3388ff");
        if (RGB.matcher(value).matches()) return Integer.parseInt(value.substring(1), 16);
        warning.accept("Invalid " + key + " for " + section.getName() + ". Using #3388ff.");
        return 0x3388ff;
    }

    private static float opacity(ConfigurationSection section, String key, double fallback, Consumer<String> warning)
    {
        if (!section.isSet(key)) return (float) fallback;
        double value = section.getDouble(key, Double.NaN);
        if (value >= 0 && value <= 1) return (float) value;
        warning.accept("Invalid " + key + " for " + section.getName() + ". Using " + fallback + ".");
        return (float) fallback;
    }
}
