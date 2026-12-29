// PlotMarkers - Add plot markers to BlueMap map
// SPDX-License-Identifier: GPL-3.0-or-later

package com.bobcat00.plotmarkers;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.bukkit.configuration.InvalidConfigurationException;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class ConfigTest
{
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    private Path folder()
    {
        return temporary.getRoot().toPath();
    }

    private Config load(Set<String> names) throws Exception
    {
        return Config.load(folder(), names, message -> fail(message));
    }

    @Test
    public void inspectionPreviewsDefaultsWithoutCreatingOrUpdatingFiles() throws Exception
    {
        Set<String> worlds = Set.of("builders");
        Path fresh = folder().resolve("fresh");
        Config preview = Config.inspect(fresh, worlds, message -> fail(message));
        assertEquals(Integer.valueOf(63), preview.worlds().get("builders").y());
        assertTrue(Files.notExists(fresh));

        Path file = folder().resolve("config.yml");
        String partial = "# Keep my formatting\nworlds:\n  builders:\n    y: 82\n";
        Files.writeString(file, partial);
        Config candidate = Config.inspect(folder(), worlds, message -> fail(message));
        assertEquals(partial, Files.readString(file));
        assertEquals(Integer.valueOf(82), candidate.worlds().get("builders").y());
        assertEquals(candidate, load(worlds));
        assertTrue(Files.readString(file).contains("bluemap-map-id"));
    }

    @Test
    public void startupWithoutPlotsAndLaterWorldDiscoveryAreIdempotent() throws Exception
    {
        assertEquals(Config.EMPTY, load(Set.of()));
        var first = load(Set.of("builders", "creative.two"));
        var settings = first.worlds().get("creative.two");
        assertEquals(Integer.valueOf(63), settings.y());
        assertEquals(5, settings.lineWidth());
        assertEquals(0x3388ff, settings.fillColor());
        assertEquals(0.1f, settings.fillOpacity(), 0);
        assertEquals("", settings.icon());
        Path file = folder().resolve("config.yml");
        byte[] before = Files.readAllBytes(file);
        assertEquals(first, load(Set.of("creative.two")));
        assertArrayEquals(before, Files.readAllBytes(file));
    }

    @Test
    public void migrationOnlyFillsMissingValuesAndKeepsUnknownKeysAndComments() throws Exception
    {
        Path file = folder().resolve("config.yml");
        Files.writeString(file, """
                # local comment
                date-format: dd/MM/yyyy
                worlds:
                  builders:
                    override-y: false
                    bluemap-map-id: plots-map
                    custom-icon: marker_tower_red.png
                    custom-icon-anchor-x: 15
                    custom-icon-anchor-y: 33
                    fill-color: '#Ab34F0'
                    line-opacity: 0.25
                    line-width: 0
                    extra: leave-me
                """);
        var first = load(Set.of("builders"));
        var world = first.worlds().get("builders");
        assertNull(world.y());
        assertEquals("plots-map", world.mapId());
        assertEquals("marker_tower_red.png", world.icon());
        assertEquals(15, world.anchorX());
        assertEquals(33, world.anchorY());
        assertEquals(0xAB34F0, world.fillColor());
        assertEquals(0.25f, world.lineOpacity(), 0);
        assertEquals(0, world.lineWidth());
        assertEquals("dd/MM/yyyy", first.dateFormat());
        assertTrue(Files.readString(file).contains("# local comment"));
        assertTrue(Files.readString(file).contains("extra: leave-me"));
        assertEquals(first, load(Set.of("builders")));
    }

    @Test
    public void badScalarSettingsFallBackWithoutReplacingOperatorValues() throws Exception
    {
        Path file = folder().resolve("config.yml");
        String original = """
                date-format: "[invalid]"
                worlds:
                  builders:
                    fill-color: ''
                    line-color: '#12345678'
                    fill-opacity: .NaN
                    line-opacity: 1.01
                    line-width: -2
                """;
        Files.writeString(file, original);
        List<String> warnings = new ArrayList<>();
        var config = Config.load(folder(), Set.of(), warnings::add);
        var world = config.worlds().get("builders");
        assertEquals(6, warnings.size());
        assertEquals("MM/dd/yy", config.dateFormat());
        assertEquals(0x3388ff, world.fillColor());
        assertEquals(0x3388ff, world.lineColor());
        assertEquals(0.1f, world.fillOpacity(), 0);
        assertEquals(1f, world.lineOpacity(), 0);
        assertEquals(5, world.lineWidth());
        assertEquals(original, Files.readString(file));
    }

    @Test
    public void inspectionNamesMistypedSettingsAndUsesSafeDefaults() throws Exception
    {
        String original = """
                date-format: 42
                worlds:
                  builders:
                    override-y: "false"
                    y: 80.5
                    bluemap-map-id: [plots]
                    custom-icon: false
                    custom-icon-anchor-x: "4"
                    custom-icon-anchor-y: 4294967297
                """;
        Path file = folder().resolve("config.yml");
        Files.writeString(file, original);
        List<String> warnings = new ArrayList<>();
        Config config = Config.inspect(folder(), Set.of("builders"), warnings::add);
        var world = config.worlds().get("builders");
        assertEquals("MM/dd/yy", config.dateFormat());
        assertEquals(Integer.valueOf(63), world.y());
        assertEquals("", world.mapId());
        assertEquals("", world.icon());
        assertEquals(0, world.anchorX());
        assertEquals(0, world.anchorY());
        assertEquals(7, warnings.size());
        assertTrue(warnings.stream().anyMatch(message -> message.contains("date-format")));
        for (String key : List.of("override-y", "y", "bluemap-map-id", "custom-icon",
                                  "custom-icon-anchor-x", "custom-icon-anchor-y"))
        {
            assertTrue(key, warnings.stream().anyMatch(message -> message.contains(" " + key + " for builders")));
        }
        assertEquals(original, Files.readString(file));
    }

    @Test
    public void invalidYamlAndNonMappingSectionsStayUntouched() throws Exception
    {
        Path file = folder().resolve("config.yml");
        for (String invalid : List.of("worlds: [", "worlds: true", "worlds:\n  builders: 12\n"))
        {
            Files.writeString(file, invalid);
            assertThrows(InvalidConfigurationException.class,
                    () -> Config.inspect(folder(), Set.of("builders"), message -> fail(message)));
            assertThrows(InvalidConfigurationException.class, () -> load(Set.of("builders")));
            assertEquals(invalid, Files.readString(file));
        }
    }

    @Test
    public void malformedPrivacyFlagsDoNotPublishAndBadRangesAreReported() throws Exception
    {
        String yaml = """
                worlds:
                  private:
                    show-owner-name: 'false'
                    show-first-played: 1
                    show-last-seen: 'true'
                    show-alias: 9
                    markers-max-distance: .NaN
                    outlines-min-distance: 500
                    outlines-max-distance: 500
                    markers-title: '<img>'
                    outlines-title: '   '
                  public: {}
                """;
        Files.writeString(folder().resolve("config.yml"), yaml);
        var warnings = new ArrayList<String>();
        var settings = Config.inspect(folder(), Set.of("private", "public"), warnings::add);
        var restricted = settings.worlds().get("private");
        assertEquals(new Config.Privacy(false, false, false, false), restricted.privacy());
        assertEquals(Config.Privacy.DEFAULT, settings.worlds().get("public").privacy());
        assertEquals("Plots", restricted.markers().title());
        assertEquals("Shapes", restricted.outlines().title());
        assertEquals(10_000_000, restricted.markers().maxDistance(), 0);
        assertEquals(0, restricted.outlines().minDistance(), 0);
        assertEquals(warnings.toString(), 8, warnings.size());
        assertEquals(yaml, Files.readString(folder().resolve("config.yml")));
    }

    @Test
    public void newWorldGetsDiscoverableDefaultsWithoutRewritingExistingWorldOptions() throws Exception
    {
        var path = folder().resolve("config.yml");
        var settings = load(Set.of("build"));
        String created = Files.readString(path);
        assertTrue(created.contains("show-alias: false"));
        assertTrue(created.contains("one-pin-per-merge: false"));
        assertTrue(created.contains("markers-default-hidden: false"));
        assertEquals(Config.Layer.MARKERS, settings.worlds().get("build").markers());
        assertEquals(Config.Layer.OUTLINES, settings.worlds().get("build").outlines());
        String legacy = created.replace("    show-owner-name: true\n", "");
        Files.writeString(path, legacy);
        assertEquals(settings, load(Set.of("build")));
        assertEquals(legacy, Files.readString(path));
    }
}
