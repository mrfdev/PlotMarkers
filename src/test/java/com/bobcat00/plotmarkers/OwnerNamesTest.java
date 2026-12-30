// PlotMarkers - Add plot markers to BlueMap map
// SPDX-License-Identifier: GPL-3.0-or-later

package com.bobcat00.plotmarkers;

import java.nio.file.Files;
import java.sql.SQLException;
import java.sql.Types;
import java.util.Locale;
import java.util.UUID;

import javax.sql.rowset.RowSetMetaDataImpl;
import javax.sql.rowset.RowSetProvider;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class OwnerNamesTest
{
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    private static final UUID JAVA = UUID.fromString("1234abcd-0000-4000-8000-0123456789ab");
    private static final UUID BEDROCK = UUID.fromString("00000000-0000-0000-0009-0123456789ab");

    // The JDK row set supplies the same two-column result as the local PlotSquared database.
    private static OwnerNames cache(String... fields) throws SQLException
    {
        try (var rows = RowSetProvider.newFactory().createCachedRowSet())
        {
            var schema = new RowSetMetaDataImpl();
            schema.setColumnCount(2);
            schema.setColumnType(1, Types.VARCHAR);
            schema.setColumnType(2, Types.VARCHAR);
            rows.setMetaData(schema);
            for (int i = 0; i < fields.length; i += 2)
            {
                rows.moveToInsertRow();
                rows.updateString(1, fields[i]);
                rows.updateString(2, fields[i + 1]);
                rows.insertRow();
                rows.moveToCurrentRow();
            }
            rows.beforeFirst();
            return OwnerNames.read(rows);
        }
    }

    @Test
    public void currentPaperNameWinsAndLocalFallbackPreservesFloodgatePrefix() throws Exception
    {
        var names = cache(JAVA.toString(), "Builder", BEDROCK.toString(), ".Builder");
        assertEquals("Renamed", names.resolve(JAVA, "Renamed"));
        assertEquals("Builder", names.resolve(JAVA, null));
        assertEquals(".Builder", names.resolve(BEDROCK, ""));
        assertNull(names.resolve(UUID.randomUUID(), null));
    }

    @Test
    public void sharedNamesAndConflictingNamesForOneUuidRemainUnknown() throws Exception
    {
        var other = UUID.randomUUID();
        var shared = cache(JAVA.toString(), "Alex", other.toString(), "aLEX");
        assertNull(shared.resolve(JAVA, null));
        assertNull(shared.resolve(other, null));
        assertEquals("Alex", shared.resolve(JAVA, "Alex"));
        var conflict = cache(JAVA.toString(), "Alex", JAVA.toString().toUpperCase(Locale.ROOT), "Steve");
        assertNull(conflict.resolve(JAVA, null));
    }

    @Test
    public void malformedRowsAndInvalidLabelsCannotExposeIdsOrHideOtherPlayers() throws Exception
    {
        var names = cache("invalid", "Alex", "1-1-1-1-1", "Short", JAVA.toString(), "<html>",
                BEDROCK.toString(), ".Builder");
        assertNull(names.resolve(UUID.fromString("00000001-0001-0001-0001-000000000001"), null));
        assertNull(names.resolve(JAVA, null));
        assertNull(names.resolve(JAVA, JAVA.toString()));
        assertEquals(".Builder", names.resolve(BEDROCK, null));
    }

    @Test
    public void renamedAccountsKeepDistinctIdentitiesWhenNamesAreReused() throws Exception
    {
        var names = cache(JAVA.toString(), "Original", BEDROCK.toString(), ".Original");
        assertEquals("NewName", names.resolve(JAVA, "NewName"));
        assertEquals(".NewName", names.resolve(BEDROCK, ".NewName"));
        assertEquals(".Original", names.resolve(BEDROCK, null));
        assertNull(names.resolve(UUID.randomUUID(), null));
    }

    @Test
    public void prefixedNamesAreNeverTruncatedOrNormalizedToAJavaAccount() throws Exception
    {
        var names = cache(JAVA.toString(), "Abcdefghijk12345", BEDROCK.toString(), ".Abcdefghijk12345");
        assertEquals(".Abcdefghijk12345", names.resolve(BEDROCK, null));
        assertEquals("Abcdefghijk12345", names.resolve(JAVA, null));
        for (String invalid : new String[]{".", "..Alex", ".Abcdefghijk123456", ".Alex ", ".<b>Alex"})
            assertNull(cache(BEDROCK.toString(), invalid).resolve(BEDROCK, invalid));
    }

    @Test
    public void absentCacheDoesNotCreateFilesOrBlockPaperNames()
    {
        var folder = temporary.getRoot().toPath();
        var names = OwnerNames.load(folder, message -> fail(message));
        assertFalse(Files.exists(folder.resolve("user_cache.db")));
        assertEquals("Alex", names.resolve(JAVA, "Alex"));
        assertNull(names.resolve(BEDROCK, null));
    }
}
