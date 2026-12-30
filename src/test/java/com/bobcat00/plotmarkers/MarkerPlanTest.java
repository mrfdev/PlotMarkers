// SPDX-License-Identifier: GPL-3.0-or-later
package com.bobcat00.plotmarkers;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import de.bluecolored.bluemap.api.BlueMapAPI;
import de.bluecolored.bluemap.api.BlueMapMap;
import de.bluecolored.bluemap.api.BlueMapWorld;
import de.bluecolored.bluemap.api.RenderManager;
import de.bluecolored.bluemap.api.WebApp;
import de.bluecolored.bluemap.api.plugin.Plugin;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class MarkerPlanTest
{
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    // A check only needs a BlueMap directory. Any access to mutable map state fails the test.
    private final BlueMapAPI api = new BlueMapAPI()
    {
        final BlueMapMap map = (BlueMapMap) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{BlueMapMap.class}, (proxy, method, args) -> {
                    if (method.getName().equals("getId")) return "builders";
                    throw new AssertionError(method.getName());
                });

        @Override public Optional<BlueMapMap> getMap(String id)
        {
            return Optional.of(map).filter(m -> m.getId().equals(id));
        }

        @Override public Collection<BlueMapMap> getMaps() { return List.of(map); }
        @Override public Optional<BlueMapWorld> getWorld(Object id) { return Optional.empty(); }
        @Override public Collection<BlueMapWorld> getWorlds() { return List.of(); }
        @Override public Plugin getPlugin() { throw new AssertionError(); }
        @Override public String getBlueMapVersion() { throw new AssertionError(); }
        @Override public WebApp getWebApp() { throw new AssertionError(); }
        @Override public RenderManager getRenderManager() { throw new AssertionError(); }
    };

    private MarkerPlan check(String yaml, String... worlds) throws Exception
    {
        Path folder = temporary.newFolder().toPath();
        Path file = folder.resolve("config.yml");
        Files.writeString(file, yaml);
        var plan = MarkerPlan.prepare(MarkerPlan.Mode.CHECK, folder, folder, Set.of(worlds),
                api, Config.EMPTY, () -> true);
        assertEquals(yaml, Files.readString(file));
        return plan;
    }

    @Test
    public void invalidPublicMapLinksAreRejectedWithoutEchoingTheInput() throws Exception
    {
        for (String url : List.of("http://map.example.org/", "https://localhost/", "https://127.0.0.1/",
                "https://name:secret@map.example.org", "https://map.example.org/?token=secret",
                "https://map.example.org/#secret", "https://map.example.org/../admin", "https://map.example.org/%23secret",
                "https://map.example.org:70000/"))
        {
            var plan = check("public-map-url: '" + url + "'\nworlds:\n  builders: {public-map-id: builders}\n", "builders");
            assertTrue(url, plan.problems().stream().anyMatch(w -> w.contains("public-map-url")));
            assertFalse(plan.problems().toString().contains("secret"));
        }
    }

    @Test
    public void publicIdsMustBeSafeAndBelongToTheirOwnWorld() throws Exception
    {
        for (String id : List.of("not_here", "builders:1:2", "builders#hidden", "../builders", " ", "BUILDERS"))
        {
            var plan = check("public-map-url: https://maps.example.org\nworlds:\n  builders: {public-map-id: '"
                    + id + "'}\n", "builders");
            assertTrue(id, plan.problems().stream().anyMatch(w -> w.contains("public-map-id")));
        }
    }

    @Test
    public void linksRequireAnExplicitPublicMapAndNeverUseFallbacks() throws Exception
    {
        String root = "public-map-url: https://maps.example.org:8443/server/map\n";
        String world = "worlds:\n  builders: {public-map-id: builders}\n";
        var allowed = check(root + world, "builders");
        assertTrue(allowed.problems().isEmpty());
        assertEquals("https://maps.example.org:8443/server/map/#builders", allowed.targets().getFirst().publicUrl());
        assertNull(check(root, "builders").targets().getFirst().publicUrl());
        assertNull(check(world, "builders").targets().getFirst().publicUrl());
        assertNull(check(root + world.replace("public-map-id", "bluemap-map-id: removed, public-map-id"),
                "builders").targets().getFirst().publicUrl());
        assertTrue(check(root + world + "  extra: {bluemap-map-id: builders}\n", "builders", "extra").targets().isEmpty());
    }

    @Test
    public void twoLoadedWorldsCannotClaimTheSameMap() throws Exception
    {
        var plan = check("worlds:\n  extra: {bluemap-map-id: builders}\n", "extra", "builders");
        assertTrue(plan.targets().isEmpty());
        assertTrue(plan.problems().getFirst().contains("matches both builders and extra"));
    }

    @Test
    public void aStaleWorldCannotTakeAMapFromALoadedWorld() throws Exception
    {
        var plan = check("worlds:\n  extra: {bluemap-map-id: builders}\n", "builders");
        assertEquals("builders -> builders", plan.targets().getFirst().mapping());
        assertEquals(List.of("No loaded PlotSquared area for extra."), plan.problems());
    }

    @Test
    public void unresolvedMapOffersKnownIdsEvenWhenNoLayersWereCreated() throws Exception
    {
        var plan = check("worlds: {}", "creative");
        assertTrue(plan.targets().isEmpty());
        assertTrue(plan.problems().contains("Known BlueMap map ids: [builders]"));
    }

    @Test
    public void disabledWorldsAndUnusedIconsDoNotBlockTheOtherLayer() throws Exception
    {
        var plan = check("worlds:\n  dormant: {enabled: false, bluemap-map-id: builders}\n"
                + "  builders: {markers-enabled: false, custom-icon: gone.png}\n", "builders");
        assertEquals(List.of(), plan.problems());
        assertEquals("builders -> builders", plan.targets().getFirst().mapping());
        for (String flags : List.of("enabled: false", "markers-enabled: false, outlines-enabled: false"))
        {
            var off = check("worlds:\n  builders: {" + flags + "}\n", "builders");
            assertTrue(off.targets().isEmpty());
            assertTrue(off.problems().isEmpty());
        }
    }
}
