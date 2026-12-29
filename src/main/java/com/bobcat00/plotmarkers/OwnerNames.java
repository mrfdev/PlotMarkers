// PlotMarkers - Add plot markers to BlueMap map
// SPDX-License-Identifier: GPL-3.0-or-later

package com.bobcat00.plotmarkers;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/** Display names only. Ownership always comes from the plot's server UUID. */
final class OwnerNames
{
    static final OwnerNames EMPTY = new OwnerNames(Map.of());
    private static final Pattern USERNAME = Pattern.compile("[.]?[A-Za-z0-9_]{1,16}");
    private final Map<UUID, String> cached;

    private OwnerNames(Map<UUID, String> cached)
    {
        this.cached = Map.copyOf(cached);
    }

    // Called on the file worker. The general PlotSquared UUID pipeline may invoke remote services.
    static OwnerNames load(Path plotSquaredFolder, Consumer<String> warning)
    {
        Path file = plotSquaredFolder.resolve("user_cache.db");
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return EMPTY;
        String url = "jdbc:sqlite:" + file.toUri().toASCIIString() + "?mode=ro&busy_timeout=250";
        try (var db = DriverManager.getConnection(url);
             var query = db.prepareStatement("SELECT uuid, username FROM usercache");
             var rows = query.executeQuery())
        {
            return read(rows);
        }
        catch (SQLException ex)
        {
            warning.accept("Cannot read the PlotSquared name cache. Using Paper names only.");
            return EMPTY;
        }
    }

    static OwnerNames read(ResultSet rows) throws SQLException
    {
        Map<UUID, String> names = new HashMap<>();
        Map<String, UUID> accounts = new HashMap<>();
        Set<UUID> ambiguous = new HashSet<>();
        while (rows.next())
        {
            String raw = rows.getString(1);
            String name = rows.getString(2);
            if (raw == null || raw.length() != 36 || name == null || !USERNAME.matcher(name).matches()) continue;
            UUID id;
            try
            {
                id = UUID.fromString(raw);
            }
            catch (IllegalArgumentException ex)
            {
                continue;
            }
            if (!id.toString().equalsIgnoreCase(raw)) continue;
            String previous = names.putIfAbsent(id, name);
            if (previous != null && !previous.equals(name)) ambiguous.add(id);
            UUID other = accounts.putIfAbsent(name.toLowerCase(Locale.ROOT), id);
            if (other != null && !other.equals(id))
            {
                ambiguous.add(other);
                ambiguous.add(id);
            }
        }
        names.keySet().removeAll(ambiguous);
        return new OwnerNames(names);
    }

    String resolve(UUID owner, String paperName)
    {
        return paperName != null && USERNAME.matcher(paperName).matches() ? paperName : cached.get(owner);
    }
}
