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
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.regex.Pattern;

import de.bluecolored.bluemap.api.AssetStorage;
import de.bluecolored.bluemap.api.markers.POIMarker;

final class PoiMarkers
{
    private static final Pattern IMAGE = Pattern.compile("(?i)[\\p{L}\\p{N}_ .+@-]+\\.(?:png|jpe?g|gif|webp|svg|ico|avif)");

    private PoiMarkers() {}

    static POIMarker create(MarkerData data, MarkerData position, int cells,
                            Config.WorldSettings settings, String iconUrl)
    {
        POIMarker marker = POIMarker.builder()
                .position(position.centerX(), position.y(), position.centerZ())
                .label(data.label(settings.privacy()))
                .detail(data.detail(settings.privacy(), cells))
                .build();
        marker.setMinDistance(settings.markers().minDistance());
        marker.setMaxDistance(settings.markers().maxDistance());
        if (iconUrl != null)
        {
            marker.setIcon(iconUrl, settings.anchorX(), settings.anchorY());
        }
        return marker;
    }

    // Read a local image completely before opening the public asset for writing.
    static String copyIcon(Path folder, String icon, AssetStorage assets) throws IOException
    {
        return copyIcon(icon, readIcon(folder, icon), assets);
    }

    private static void validateFilename(String icon) throws IOException
    {
        if (!IMAGE.matcher(icon).matches())
        {
            throw new IOException("Expected an image filename in the PlotMarkers folder");
        }
    }

    static byte[] readIcon(Path folder, String icon) throws IOException
    {
        validateFilename(icon);
        Path file = folder.resolve(icon);
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
        {
            throw new IOException("Missing image or symbolic link");
        }
        byte[] image;
        try (var input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS))
        {
            image = input.readAllBytes();
        }
        if (image.length == 0) throw new IOException("Empty image");
        return image;
    }

    // Leave the currently displayed URL untouched until the replacement layers are ready.
    static String stageIcon(String icon, byte[] image, AssetStorage assets) throws IOException
    {
        validateFilename(icon);
        if (matches(assets, icon, image)) return assets.getAssetUrl(icon);
        try
        {
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(image));
            String versioned = "plotmarkers-" + hash + icon.substring(icon.lastIndexOf('.'));
            if (matches(assets, versioned, image)) return assets.getAssetUrl(versioned);
            return copyIcon(versioned, image, assets);
        }
        catch (NoSuchAlgorithmException ex)
        {
            throw new IOException(ex);
        }
    }

    private static boolean matches(AssetStorage assets, String name, byte[] image) throws IOException
    {
        var stored = assets.readAsset(name);
        if (stored.isEmpty()) return false;
        try (var input = stored.get())
        {
            return Arrays.equals(image, input.readNBytes(image.length)) && input.read() == -1;
        }
    }

    static String copyIcon(String icon, byte[] image, AssetStorage assets) throws IOException
    {
        validateFilename(icon);
        if (image.length == 0) throw new IOException("Empty image");
        try (OutputStream output = assets.writeAsset(icon))
        {
            output.write(image);
        }
        return assets.getAssetUrl(icon);
    }
}
