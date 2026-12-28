// PlotMarkers - Add plot markers to BlueMap map
// SPDX-License-Identifier: GPL-3.0-or-later

package com.bobcat00.plotmarkers;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.UUID;

/** Values shared by the two layers for one physical plot. */
record MarkerData(Key plot, double centerX, double y, double centerZ, Owner owner)
{
    record Key(String world, String area, int x, int z)
    {
        String id()
        {
            // IDs are local to a map. Delimit both coordinates and distinguish plot areas.
            return (area == null ? "" : area) + ":" + x + ":" + z;
        }
    }

    record Owner(String label, String first, String last)
    {
        static Owner of(UUID uuid, String name, long first, long last, SimpleDateFormat format)
        {
            if (uuid == null) return new Owner("Unowned", "Unknown", "Unknown");
            String firstDate = first > 0 ? format.format(new Date(first)) : "Unknown";
            return new Owner(name == null || name.isBlank() ? uuid.toString() : name, firstDate,
                    last > 0 ? format.format(new Date(last)) : firstDate);
        }
    }

    String detail()
    {
        return escape(owner.label()) + "<br>" + plot.x() + ";" + plot.z() + "<br>"
                + escape(owner.first()) + "<br>" + escape(owner.last());
    }

    private static String escape(String text)
    {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }
}
