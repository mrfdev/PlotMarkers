// PlotMarkers - Add plot markers to BlueMap map
// SPDX-License-Identifier: GPL-3.0-or-later

package com.bobcat00.plotmarkers;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.UUID;
import java.util.regex.Pattern;

/** Values shared by the two layers for one physical plot. */
record MarkerData(Key plot, double centerX, double y, double centerZ, Owner owner, String alias)
{
    private static final Pattern UUID_TEXT = Pattern.compile("(?i)[0-9a-f]{8}(?:-?[0-9a-f]{4}){3}-?[0-9a-f]{12}");

    MarkerData(Key plot, double centerX, double y, double centerZ, Owner owner)
    {
        this(plot, centerX, y, centerZ, owner, "");
    }

    MarkerData
    {
        alias = safeAlias(alias);
    }

    static String safeAlias(String value)
    {
        if (value == null || value.isBlank()) return "";
        StringBuilder text = new StringBuilder();
        value.codePoints().filter(c -> !Character.isISOControl(c) && Character.getType(c) != Character.FORMAT
                && Character.getType(c) != Character.LINE_SEPARATOR && Character.getType(c) != Character.PARAGRAPH_SEPARATOR)
                .limit(64).forEach(text::appendCodePoint);
        String clean = text.toString().strip();
        return UUID_TEXT.matcher(clean).find() ? "" : clean;
    }

    record Key(String world, String area, int x, int z)
    {
        static Key parse(String world, String area, String coordinates)
        {
            if (!coordinates.matches("-?[0-9]{1,10};-?[0-9]{1,10}")) return null;
            int separator = coordinates.indexOf(';');
            try
            {
                return new Key(world, area, Integer.parseInt(coordinates.substring(0, separator)),
                        Integer.parseInt(coordinates.substring(separator + 1)));
            }
            catch (NumberFormatException ignored) { return null; }
        }

        String id()
        {
            // IDs are local to a map. Delimit both coordinates and distinguish plot areas.
            return (area == null ? "" : area) + ":" + x + ":" + z;
        }
    }

    record Owner(UUID uuid, String label, String first, String last)
    {
        static Owner of(UUID uuid, String name, long first, long last, SimpleDateFormat format)
        {
            return new Owner(uuid, name == null || name.isBlank() ? "Unknown owner" : name,
                    first > 0 ? format.format(new Date(first)) : null,
                    last > 0 ? format.format(new Date(last)) : null);
        }
    }

    String label(Config.Privacy privacy)
    {
        return privacy.ownerName() ? owner.label() : "Plot " + plot.x() + ";" + plot.z();
    }

    String detail()
    {
        return detail(Config.Privacy.DEFAULT, 1);
    }

    String detail(Config.Privacy privacy, int cells)
    {
        return popup((privacy.ownerName() ? "Owner: <b>" + escape(owner.label()) + "</b><br>" : "")
                + "Plot: " + plot.x() + ";" + plot.z()
                + (privacy.alias() && !alias.isEmpty() ? "<br>Alias: " + escape(alias) : "")
                + (cells > 1 ? "<br>Merged plots: " + cells : "")
                + (!privacy.firstPlayed() || owner.first() == null ? "" : "<br>First played: " + escape(owner.first()))
                + (!privacy.lastSeen() || owner.last() == null ? "" : "<br>Last seen: " + escape(owner.last())));
    }

    // BlueMap otherwise shrinks the label to its longest word, splitting short dates from their labels.
    static String popup(String html)
    {
        return "<span style='display:inline-block;width:max-content;max-width:min(15em,75vw);line-height:1.35;overflow-wrap:anywhere'>"
                + html + "</span>";
    }

    private static String escape(String text)
    {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }
}
