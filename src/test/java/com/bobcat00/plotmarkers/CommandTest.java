// PlotMarkers - Add plot markers to BlueMap map
// SPDX-License-Identifier: GPL-3.0-or-later

package com.bobcat00.plotmarkers;

import java.util.List;

import org.junit.Test;

import static org.junit.Assert.*;

public class CommandTest
{
    @Test
    public void inspectKeepsTheExactWorldAndAreaAndRejectsBadCoordinates()
    {
        assertEquals(new MarkerData.Key("a.b", "south", -3, 0), MarkerData.Key.parse("a.b", "south", "-3;0"));
        for (String id : List.of("0", "1:2", "1;2;3", "1; 0", "2147483648;0", "1;1.0", "1;-"))
            assertNull(id, MarkerData.Key.parse("plots", null, id));
    }

    @Test
    public void pagesArePositiveAndDoNotWrapOnLargeInput()
    {
        assertEquals(1, PlotFinder.pageNumber(null));
        assertEquals(23, PlotFinder.pageNumber("23"));
        for (String page : List.of("0", "2.5", "-1", "2147483648", "99999999999999999999", ""))
            assertEquals(0, PlotFinder.pageNumber(page));
    }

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
