// PlotMarkers - Add plot markers to BlueMap map
// Copyright 2026 Bobcat00
//
// This program is free software: you can redistribute it and/or modify
// it under the terms of the GNU General Public License as published by
// the Free Software Foundation, either version 3 of the License, or
// (at your option) any later version.

package com.bobcat00.plotmarkers;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** Verifies the actual test worker and child processes, independently of Gradle metadata. */
public class ToolchainTest
{
    @Test
    public void testWorkerUsesSelectedOracle27() throws IOException
    {
        assertEquals(27, Runtime.version().feature());
        assertEquals("Oracle Corporation", System.getProperty("java.vendor"));
        assertEquals(expectedJavaHome(), Path.of(System.getProperty("java.home")).toRealPath());
        assertEquals(expectedJavaHome(), Path.of(System.getenv("JAVA_HOME")).toRealPath());
        System.out.printf("Test worker: %s; %s; %s%n", System.getProperty("java.home"),
                System.getProperty("java.runtime.version"), System.getProperty("java.vendor"));
    }

    @Test
    public void pluginAndTestBytecodeTargetJava25() throws IOException
    {
        verifyBytecode("/com/bobcat00/plotmarkers/PlotMarkers.class");
        verifyBytecode("/com/bobcat00/plotmarkers/ToolchainTest.class");
    }

    @Test
    public void childFromJavaHomeUsesSelectedOracle27() throws Exception
    {
        verifyChild(new ProcessBuilder(Path.of(System.getenv("JAVA_HOME"), "bin", "java").toString(),
                "-XshowSettings:properties", "-version"));
    }

    @Test
    public void childFromPathUsesSelectedOracle27() throws Exception
    {
        // A shell performs the same PATH lookup used by typical integration-test scripts.
        verifyChild(new ProcessBuilder("/bin/sh", "-c", "exec java -XshowSettings:properties -version"));
    }

    private static Path expectedJavaHome() throws IOException
    {
        String expected = System.getProperty("plotmarkers.expectedTestJavaHome");
        assertNotNull("Gradle must supply the validated test Java home", expected);
        return Path.of(expected).toRealPath();
    }

    private static void verifyBytecode(String resource) throws IOException
    {
        // Read the resource directly so no Paper classes need to load in this test worker.
        InputStream stream = ToolchainTest.class.getResourceAsStream(resource);
        assertNotNull("Missing compiled resource: " + resource, stream);
        try (DataInputStream input = new DataInputStream(stream))
        {
            assertEquals(resource + ": class magic", 0xCAFEBABE, input.readInt());
            assertEquals(resource + ": preview bytecode is forbidden", 0, input.readUnsignedShort());
            assertEquals(resource + ": Java 25 class major", 69, input.readUnsignedShort());
        }
    }

    private static void verifyChild(ProcessBuilder builder) throws Exception
    {
        Process process = builder.redirectErrorStream(true).start();
        try
        {
            assertTrue("Child Java did not finish", process.waitFor(30, TimeUnit.SECONDS));
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(output, 0, process.exitValue());
            assertEquals(output, "27", property(output, "java.specification.version"));
            assertEquals(output, "Oracle Corporation", property(output, "java.vendor"));
            assertEquals(output, expectedJavaHome(), Path.of(property(output, "java.home")).toRealPath());
            System.out.printf("Child JVM (%s): %s; %s; %s%n", builder.command().getFirst(),
                    property(output, "java.home"), property(output, "java.runtime.version"),
                    property(output, "java.vendor"));
        }
        finally
        {
            if (process.isAlive())
            {
                process.destroyForcibly();
                process.waitFor(5, TimeUnit.SECONDS);
            }
        }
    }

    private static String property(String output, String name)
    {
        Matcher match = Pattern.compile("^\\s*" + Pattern.quote(name) + " = (.+)$", Pattern.MULTILINE).matcher(output);
        assertTrue("Missing " + name + " in child JVM settings:\n" + output, match.find());
        return match.group(1).trim();
    }
}
