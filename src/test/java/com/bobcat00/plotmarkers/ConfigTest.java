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
    public void invalidYamlAndNonMappingSectionsStayUntouched() throws Exception
    {
        Path file = folder().resolve("config.yml");
        for (String invalid : List.of("worlds: [", "worlds: true", "worlds:\n  builders: 12\n"))
        {
            Files.writeString(file, invalid);
            assertThrows(InvalidConfigurationException.class, () -> load(Set.of("builders")));
            assertEquals(invalid, Files.readString(file));
        }
    }
}
