// PlotMarkers - Add plot markers to BlueMap map
// SPDX-License-Identifier: GPL-3.0-or-later

package com.bobcat00.plotmarkers;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import de.bluecolored.bluemap.api.AssetStorage;

import static org.junit.Assert.*;

public class IconTest
{
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    private static class Assets implements AssetStorage
    {
        final ByteArrayOutputStream data = new ByteArrayOutputStream();
        int opened;
        boolean closed;
        boolean fail;

        @Override public OutputStream writeAsset(String name)
        {
            opened++;
            return new OutputStream()
            {
                @Override public void write(int value) throws IOException
                {
                    if (fail) throw new IOException("Synthetic storage failure");
                    data.write(value);
                }
                @Override public void close() { closed = true; }
            };
        }

        @Override public String getAssetUrl(String name) { return "maps/example/assets/" + name; }
        @Override public Optional<InputStream> readAsset(String name) { return Optional.empty(); }
        @Override public boolean assetExists(String name) { return false; }
        @Override public void deleteAsset(String name) { throw new AssertionError("Unexpected deletion"); }
    }

    @Test
    public void reloadRepairsATruncatedVersionedIconAndReusesVerifiedBytes() throws Exception
    {
        byte[] source = {5, 6, 7};
        Assets assets = new Assets()
        {
            @Override public boolean assetExists(String name) { return true; }
            @Override public Optional<InputStream> readAsset(String name)
            {
                return Optional.of(new ByteArrayInputStream(name.equals("icon.png") || opened == 0
                        ? new byte[]{5} : data.toByteArray()));
            }
        };
        String url = PoiMarkers.stageIcon("icon.png", source, assets);
        assertTrue(url.startsWith("maps/example/assets/plotmarkers-"));
        assertArrayEquals(source, assets.data.toByteArray());
        assertEquals(url, PoiMarkers.stageIcon("icon.png", source, assets));
        assertEquals(1, assets.opened);
    }

    @Test
    public void publishingUsesTheImageCheckedDuringInspection() throws Exception
    {
        Path dir = temporary.newFolder().toPath();
        Path icon = dir.resolve("icon.png");
        byte[] source = {5, 6, 7};
        Files.write(icon, source);
        byte[] inspected = PoiMarkers.readIcon(dir, "icon.png");
        assertArrayEquals(source, inspected);
        assertArrayEquals(source, Files.readAllBytes(icon));
        Files.write(icon, new byte[]{8, 9});

        Assets assets = new Assets();
        assertEquals("maps/example/assets/icon.png", PoiMarkers.copyIcon("icon.png", inspected, assets));
        assertArrayEquals(source, assets.data.toByteArray());
    }

    @Test
    public void rejectedFilesNeverOpenAnAsset() throws Exception
    {
        Path dir = temporary.newFolder().toPath();
        Path outside = temporary.newFile("outside.png").toPath();
        Files.writeString(outside, "private");
        Files.createSymbolicLink(dir.resolve("link.png"), outside);
        Files.createFile(dir.resolve("empty.png"));
        Files.writeString(dir.resolve("config.yml"), "private");
        Assets assets = new Assets();
        for (String file : new String[]{"../outside.png", outside.toString(), "link.png", "config.yml",
                                       "empty.png", "missing.png", "http://example.invalid/icon.png"})
        {
            assertThrows(IOException.class, () -> PoiMarkers.readIcon(dir, file));
            assertThrows(IOException.class, () -> PoiMarkers.copyIcon(dir, file, assets));
        }
        assertThrows(IOException.class, () -> PoiMarkers.copyIcon("../outside.png", new byte[]{1}, assets));
        assertThrows(IOException.class, () -> PoiMarkers.copyIcon("empty.png", new byte[0], assets));
        assertEquals(0, assets.opened);
    }

    @Test
    public void closeOnStorageFailureAndPreserveSourceBytesOnRetry() throws Exception
    {
        Path dir = temporary.newFolder().toPath();
        byte[] source = {1, 2, 3, 4};
        Files.write(dir.resolve("icon.png"), source);
        Assets assets = new Assets();
        assets.fail = true;
        assertThrows(IOException.class, () -> PoiMarkers.copyIcon(dir, "icon.png", assets));
        assertTrue(assets.closed);
        assets.fail = false;
        assets.closed = false;
        assertEquals("maps/example/assets/icon.png", PoiMarkers.copyIcon(dir, "icon.png", assets));
        assertTrue(assets.closed);
        assertArrayEquals(source, assets.data.toByteArray());
        assertArrayEquals(source, Files.readAllBytes(dir.resolve("icon.png")));
    }
}
