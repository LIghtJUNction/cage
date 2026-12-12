package io.github.lightjunction.cage;

import static org.junit.Assert.*;

import java.io.IOException;
import java.util.Arrays;
import org.junit.Test;

public class PackageSelectionTest {
    private static final String OWNER = "io.github.lightjunction.cage";

    @Test public void excludesInstalledOwnerAndDuplicates() throws IOException {
        assertEquals(Arrays.asList("org.foo.app", "org.foo.app2"), PackageSelection.available(
                PackageSelection.parse("package:org.foo.app2\r\npackage:org.foo.app\n"
                        + "package:org.foo.app\npackage:org.foo\npackage:" + OWNER),
                PackageSelection.parse("package:org.foo\npackage:" + OWNER), OWNER));
    }

    @Test public void refusesUnverifiedWorkInventory() {
        assertThrows(IOException.class, () -> PackageSelection.available(
                PackageSelection.parse("package:org.foo"), PackageSelection.parse(""), OWNER));
        for (String line : Arrays.asList("Error: user not found", "package:org.foo --user 1",
                "package:org.foo\nerror", "package:", "package:org.foo;id")) {
            assertThrows(IOException.class, () -> PackageSelection.parse(line));
        }
    }

    @Test public void commandUsesOnlyValidatedPackageAndProfile() throws IOException {
        assertEquals("cmd package install-existing --user 11 org.Foo.app_2",
                PackageSelection.command(11, "org.Foo.app_2", OWNER));
        for (String name : Arrays.asList(OWNER, "android", null, "org.foo\n", "org.\u200bfoo",
                "org.foo;echo", "org.foo\norg.bar", "--user", "x..y", "org." + "x".repeat(252))) {
            assertThrows(IOException.class, () -> PackageSelection.command(11, name, OWNER));
        }
        for (int id : new int[] {0, -1, Integer.MAX_VALUE}) {
            assertThrows(IOException.class, () -> PackageSelection.command(id, "org.foo", OWNER));
        }
    }
}
