// PlotMarkers - Add plot markers to BlueMap map
// SPDX-License-Identifier: GPL-3.0-or-later

package com.bobcat00.plotmarkers;

import java.util.List;

import org.junit.Test;

import static org.junit.Assert.*;

public class CommandTest
{
    @Test
    public void publicDiagnosticsHaveNoPermissionGateAndCompleteOnlyTheFirstArgument()
    {
        // Suggestions and access must not need a player, plugin state or any online services.
        var command = new PlotMarkersCommand(null);
        assertNull(command.permission());
        assertTrue(command.canUse(null));
        var all = List.of("info", "version", "status", "debug", "map", "mine", "here");
        assertEquals(all, command.suggest(null, new String[0]));
        assertEquals(all, command.suggest(null, new String[]{""}));
        assertEquals(List.of("version"), command.suggest(null, new String[]{"Ve"}));
        assertEquals(List.of("map", "mine"), command.suggest(null, new String[]{"M"}));
        assertTrue(command.suggest(null, new String[]{"status", ""}).isEmpty());
        assertTrue(command.suggest(null, new String[]{"unknown"}).isEmpty());
    }
}
