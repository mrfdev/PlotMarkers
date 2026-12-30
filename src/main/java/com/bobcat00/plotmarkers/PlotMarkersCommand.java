// PlotMarkers - Add plot markers to BlueMap map
// Copyright 2026 Bobcat00
//
// This program is free software: you can redistribute it and/or modify
// it under the terms of the GNU General Public License as published by
// the Free Software Foundation, either version 3 of the License, or
// (at your option) any later version.

package com.bobcat00.plotmarkers;

import java.util.Collections;
import java.util.List;
import java.util.Locale;

import org.bukkit.command.CommandSender;

import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;

public final class PlotMarkersCommand implements BasicCommand
{
    private static final String DOCS_URL = "https://docs.1moreblock.com/player-guides/custom-server-plugins/plotmarkers/";
    private static final List<String> SUBCOMMANDS = List.of("info", "version", "status", "debug", "map", "mine", "here");

    static final String INSPECT_USAGE = "Usage: /plotmarkers inspect <x;z> [world [area]]";
    static final String ADMIN = "plotmarkers.admin";
    private static final List<String> ADMIN_COMMANDS = List.of("info", "version", "status", "debug", "map", "mine", "here",
            "check", "reload", "worlds", "inspect", "refresh");

    private final PlotMarkers plugin;

    public PlotMarkersCommand(PlotMarkers plugin)
    {
        this.plugin = plugin;
    }

    @Override
    public void execute(CommandSourceStack source, String[] args)
    {
        CommandSender sender = source.getSender();
        String label = "plotmarkers";
        if (args.length == 0)
        {
            sendInfo(sender, label);
            return;
        }

        String action = args[0].toLowerCase(Locale.ROOT);
        if (ADMIN_COMMANDS.contains(action) && !SUBCOMMANDS.contains(action) && !sender.hasPermission(ADMIN))
        {
            sender.sendMessage("You do not have permission to use this command.");
            return;
        }
        if (action.equals("inspect"))
        {
            if (args.length < 2 || args.length > 4) sender.sendMessage(INSPECT_USAGE);
            else plugin.listeners().inspect(sender, args[1], args.length >= 3 ? args[2] : null,
                    args.length == 4 ? args[3] : null);
            return;
        }
        if (action.equals("refresh"))
        {
            if (args.length > 2) sender.sendMessage("Usage: /plotmarkers refresh [world]");
            else plugin.listeners().refresh(sender, args.length == 2 ? args[1] : null);
            return;
        }
        if (action.equals("map") || action.equals("mine") || action.equals("here"))
        {
            if (args.length > (action.equals("here") ? 1 : 2)) sendUsage(sender, label);
            else plugin.listeners().find(sender, action, args.length == 2 ? args[1] : null);
            return;
        }
        if (args.length != 1)
        {
            sendUsage(sender, label);
            return;
        }

        switch (action)
        {
            case "info" -> sendInfo(sender, label);
            case "version" -> sendVersion(sender);
            case "status" -> sendStatus(sender);
            case "debug" -> sendDebug(sender);
            case "worlds" -> plugin.listeners().listWorlds(sender);
            case "check", "reload" -> plugin.listeners().request(sender,
                    action.equals("check") ? MarkerPlan.Mode.CHECK : MarkerPlan.Mode.RELOAD);
            default -> sendUsage(sender, label);
        }
    }

    @Override
    public List<String> suggest(CommandSourceStack source, String[] args)
    {
        var commands = source != null && source.getSender().hasPermission(ADMIN) ? ADMIN_COMMANDS : SUBCOMMANDS;
        if (args.length == 0)
        {
            return commands;
        }
        if (args.length != 1)
        {
            if (plugin == null || source == null) return Collections.emptyList();
            return plugin.listeners().suggest(args, source.getSender().hasPermission(ADMIN));
        }

        String prefix = args[0].toLowerCase(Locale.ROOT);
        return commands.stream()
                .filter(subcommand -> subcommand.startsWith(prefix))
                .toList();
    }

    private void sendInfo(CommandSender sender, String label)
    {
        sendVersionHeader(sender);
        sender.sendMessage(Component.text("Shows PlotSquared plot owners and borders on BlueMap.", NamedTextColor.WHITE));
        sender.sendMessage("Find plots with /plotmarkers map [world], /plotmarkers mine [page] or /plotmarkers here.");
        sender.sendMessage(Component.text("Target: Paper " + metadata().paperTarget()
                + " / Java " + metadata().javaTarget(), NamedTextColor.GRAY));
        sender.sendMessage(Component.text("Use /" + label + " status for integration health or /"
                + label + " debug for release details.", NamedTextColor.WHITE));
        if (sender.hasPermission(ADMIN))
        {
            sender.sendMessage("Use /plotmarkers check before /plotmarkers reload.");
            sender.sendMessage("Admin: /plotmarkers worlds, inspect <x;z> [world [area]], refresh [world]");
        }
        sender.sendMessage(Component.text("Docs: ", NamedTextColor.GRAY)
                .append(Component.text(DOCS_URL, NamedTextColor.GREEN)
                        .clickEvent(ClickEvent.openUrl(DOCS_URL))));
    }

    private void sendVersion(CommandSender sender)
    {
        sendVersionHeader(sender);
        sender.sendMessage(Component.text("Artifact: " + metadata().artifactFilename(), NamedTextColor.GRAY));
    }

    private void sendStatus(CommandSender sender)
    {
        sendVersionHeader(sender);
        sender.sendMessage(Component.text("Status: enabled", NamedTextColor.GRAY));
        plugin.listeners().status(sender);
        sender.sendMessage(Component.text("Configured worlds: " + plugin.config.worlds().size(), NamedTextColor.WHITE));
        sender.sendMessage(Component.text("BlueMap: " + pluginStatus("BlueMap"), NamedTextColor.WHITE));
        sender.sendMessage(Component.text("PlotSquared: " + pluginStatus("PlotSquared"), NamedTextColor.WHITE));
        sender.sendMessage(Component.text("Multiverse-Core: " + pluginStatus("Multiverse-Core"), NamedTextColor.WHITE));
    }

    private void sendDebug(CommandSender sender)
    {
        sendVersionHeader(sender);
        sender.sendMessage(Component.text("Artifact: " + metadata().artifactFilename(), NamedTextColor.GRAY));
        sender.sendMessage(Component.text("Compiled Paper API: io.papermc.paper:paper-api:"
                + metadata().paperApi(), NamedTextColor.GRAY));
        sender.sendMessage(Component.text("Paper channel: " + metadata().paperChannel(), NamedTextColor.GRAY));
        sender.sendMessage(Component.text("Java target: " + metadata().javaTarget()
                + "; runtime: " + System.getProperty("java.version"), NamedTextColor.GRAY));
        sender.sendMessage(Component.text("Server: " + plugin.getServer().getVersion(), NamedTextColor.GRAY));
        sender.sendMessage(Component.text("Configured worlds: " + plugin.config.worlds().size(), NamedTextColor.GRAY));
        sender.sendMessage(Component.text("BlueMap: " + pluginStatus("BlueMap")
                + "; PlotSquared: " + pluginStatus("PlotSquared")
                + "; Multiverse-Core: " + pluginStatus("Multiverse-Core"), NamedTextColor.GRAY));
    }

    private void sendVersionHeader(CommandSender sender)
    {
        sender.sendMessage(Component.text("PlotMarkers", NamedTextColor.AQUA)
                .append(Component.text(" v" + metadata().pluginVersion()
                        + " build " + metadata().releaseBuild(), NamedTextColor.GRAY)));
    }

    private void sendUsage(CommandSender sender, String label)
    {
        var choices = sender.hasPermission(ADMIN) ? ADMIN_COMMANDS : SUBCOMMANDS;
        sender.sendMessage(Component.text("Usage: /" + label + " [" + String.join("|", choices) + "]", NamedTextColor.RED));
    }

    private String pluginStatus(String pluginName)
    {
        return plugin.getServer().getPluginManager().isPluginEnabled(pluginName) ? "enabled" : "not enabled";
    }

    private ReleaseMetadata metadata()
    {
        return plugin.getReleaseMetadata();
    }
}
