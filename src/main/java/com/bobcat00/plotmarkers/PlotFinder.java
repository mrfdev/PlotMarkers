// SPDX-License-Identifier: GPL-3.0-or-later
package com.bobcat00.plotmarkers;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Map;
import java.util.Objects;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import com.plotsquared.core.location.Location;
import com.plotsquared.core.plot.Plot;
import com.plotsquared.core.plot.world.PlotAreaManager;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;

/** Read current physical cells on the server thread, independently of name and marker caches. */
record PlotFinder(PlotAreaManager areas, Config config, Map<String, String> links)
{
    private static final int PAGE_SIZE = 5;

    void find(CommandSender sender, String action, String argument)
    {
        if (action.equals("map"))
        {
            String world = argument;
            if (world == null && sender instanceof Player player) world = player.getWorld().getName();
            if (world == null)
            {
                if (links.isEmpty()) sender.sendMessage("No public plot maps are available.");
                links.forEach((name, url) -> sendLink(sender, name, url));
            }
            else if (!links.containsKey(world)) sender.sendMessage("No public plot map is available for that world.");
            else sendLink(sender, world, links.get(world));
            return;
        }
        if (!(sender instanceof Player player))
        {
            sender.sendMessage("Only players can use /plotmarkers " + action + ".");
            return;
        }
        if (action.equals("here")) here(player);
        else mine(player, argument);
    }

    private void here(Player player)
    {
        var at = player.getLocation();
        String world = player.getWorld().getName();
        if (!links.containsKey(world))
        {
            player.sendMessage("No public plot map is available for that world.");
            return;
        }
        var location = Location.at(world, at.getBlockX(), at.getBlockY(), at.getBlockZ());
        var area = areas.getPlotArea(location);
        if (area == null || !world.equals(area.getWorldName()) || !area.contains(location))
        {
            player.sendMessage("You are outside a plot area.");
            return;
        }
        Plot plot = area.getPlotAbs(location);
        if (plot == null) player.sendMessage("You are on a road or outside a plot.");
        else if (plot.getOwnerAbs() == null) player.sendMessage("This plot is unclaimed.");
        else sendPlot(player, plot);
    }

    private void mine(Player player, String argument)
    {
        int page = pageNumber(argument);
        if (page < 1)
        {
            player.sendMessage("Usage: /plotmarkers mine [page] (start at 1)");
            return;
        }
        var id = player.getUniqueId();
        var owned = new ArrayList<Plot>();
        for (var area : areas.getAllPlotAreas())
        {
            if (!links.containsKey(area.getWorldName())) continue;
            for (var plot : area.getPlotsAbs(id))
                if (id.equals(plot.getOwnerAbs())) owned.add(plot);
        }
        if (owned.isEmpty())
        {
            player.sendMessage("You have no claimed plots on public maps.");
            return;
        }
        int pages = Math.ceilDiv(owned.size(), PAGE_SIZE);
        if (page > pages)
        {
            player.sendMessage("Choose a page from 1 to " + pages + ".");
            return;
        }
        owned.sort(Comparator.comparing(Plot::getWorldName)
                .thenComparing(p -> Objects.toString(p.getArea().getId(), ""))
                .thenComparingInt(p -> p.getId().getX()).thenComparingInt(p -> p.getId().getY()));
        player.sendMessage("Your plots on public maps (page " + page + "/" + pages + ")");
        int start = (page - 1) * PAGE_SIZE;
        owned.stream().skip(start).limit(PAGE_SIZE).forEach(plot -> sendPlot(player, plot));
        if (page > 1) player.sendMessage(pageButton("Previous", page - 1));
        if (page < pages) player.sendMessage(pageButton("Next", page + 1));
    }

    static int pageNumber(String arg)
    {
        if (arg == null) return 1;
        if (!arg.matches("[1-9][0-9]{0,9}")) return 0;
        long value = Long.parseLong(arg);
        return value <= Integer.MAX_VALUE ? (int) value : 0;
    }

    private static Component pageButton(String label, int page)
    {
        return Component.text("[" + label + "]", NamedTextColor.AQUA)
                .clickEvent(ClickEvent.runCommand("/plotmarkers mine " + page));
    }

    private void sendPlot(Player player, Plot plot)
    {
        var key = MarkerUpdates.key(plot);
        String url = links.get(key.world());
        if (url == null) return;
        var top = plot.getTopAbs();
        var bottom = plot.getBottomAbs();
        Integer y = config.worlds().get(key.world()).y();
        long height = y == null ? Math.floorDiv((long) top.getY() + bottom.getY(), 2) : y;
        long x = Math.floorDiv((long) top.getX() + bottom.getX() + 1, 2);
        long z = Math.floorDiv((long) top.getZ() + bottom.getZ() + 1, 2);
        String area = key.area() == null ? "" : "/" + key.area();
        sendLink(player, key.world() + area + " • Plot " + key.x() + ";" + key.z(),
                url + ":" + x + ":" + height + ":" + z + ":260:0:0:0:0:perspective");
    }

    private static void sendLink(CommandSender sender, String label, String url)
    {
        if (sender instanceof Player)
            sender.sendMessage(Component.text(label + "  [Open map]", NamedTextColor.AQUA)
                    .clickEvent(ClickEvent.openUrl(url)));
        else sender.sendMessage(label + " " + url);
    }
}
