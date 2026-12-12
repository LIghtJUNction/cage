package io.github.lightjunction.cage;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

public final class FirewallRulesTest {
    @Rule public final TemporaryFolder state = new TemporaryFolder();

    @Test public void rejectsHostWildcardsAndCommandsBeforeCallingRoot() {
        for (int id : new int[]{-1, 0, 21474, Integer.MAX_VALUE}) {
            assertThrows(IllegalArgumentException.class, () -> FirewallRules.applyScript(id, ""));
            assertThrows(IllegalArgumentException.class, () -> FirewallRules.removeScript(id));
        }
        for (String name : Arrays.asList(null, "lo", "wlan+", "wlan0 ", "-o", "a/b", "x'y",
                "a;id", "x\n", "wlan0$(id)", "a123456789012345")) {
            assertThrows(IllegalArgumentException.class, () -> FirewallRules.applyScript(10, name));
            assertThrows(IllegalArgumentException.class, () -> FirewallRules.verifyScript(10, name));
        }
        assertTrue(FirewallRules.applyScript(10, "rmnet_data0").contains("ids=1000000-1099999\n"));
        assertTrue(FirewallRules.validInterface("eth0.2"));
    }

    @Test public void switchesInterfacesAndRestoresDefaultWithoutEditingForeignRules() throws Exception {
        execute(FirewallRules.applyScript(10, ""), true);
        execute(FirewallRules.applyScript(10, ""), true);
        execute(FirewallRules.verifyScript(10, ""), true);
        execute(FirewallRules.applyScript(10, "wlan0"), true);
        execute(FirewallRules.verifyScript(10, ""), false);
        execute(FirewallRules.verifyScript(10, "wlan0"), true);
        execute(FirewallRules.applyScript(10, "eth0.2"), true);
        execute(FirewallRules.verifyScript(10, "wlan0"), false);
        for (String f : FAMILIES) {
            assertEquals("-N CAGE_P10\n-A CAGE_P10 -o eth0.2 -j RETURN\n-A CAGE_P10 -j DROP\n",
                    read(f + ".CAGE_P10"));
            assertEquals("-A OUTPUT -m owner --uid-owner 1000000-1099999 -j CAGE_P10\n"
                    + FOREIGN, read(f + ".OUTPUT"));
        }
        execute(FirewallRules.applyScript(10, ""), true);
        execute(FirewallRules.removeScript(10), true);
        execute(FirewallRules.removeScript(10), true);
        for (String f : FAMILIES) {
            assertEquals(FOREIGN, read(f + ".OUTPUT"));
            assertFalse(file(f + ".CAGE_P10").exists());
            assertFalse(file(f + ".CAGE_G10").exists());
        }
    }

    @Test public void missingDeviceAndPartialFailureLeaveBothGuardsUp() throws Exception {
        execute(FirewallRules.applyScript(10, "wlan0"), true);
        execute(FirewallRules.applyScript(10, "gone0"), false);
        checkGuards();
        execute(FirewallRules.applyScript(10, ""), true);
        file("reject_v6").createNewFile();
        execute(FirewallRules.applyScript(10, "wlan0"), false);
        checkGuards();
        execute(FirewallRules.applyScript(10, ""), true);
    }

    @Test public void refusesUnfamiliarContentsAndDetectsRuleOrderChanges() throws Exception {
        execute(FirewallRules.applyScript(10, ""), true);
        write("iptables.OUTPUT", FOREIGN + read("iptables.OUTPUT"));
        execute(FirewallRules.verifyScript(10, ""), false);
        execute(FirewallRules.applyScript(10, ""), true);
        String changed = read("ip6tables.CAGE_P10") + "-A CAGE_P10 -j another_chain\n";
        write("ip6tables.CAGE_P10", changed);
        execute(FirewallRules.verifyScript(10, ""), false);
        execute(FirewallRules.applyScript(10, ""), false);
        checkGuards();
        assertEquals(changed, read("ip6tables.CAGE_P10"));
    }

    private void checkGuards() throws Exception {
        for (String f : FAMILIES) {
            assertTrue(read(f + ".OUTPUT").startsWith(
                    "-A OUTPUT -m owner --uid-owner 1000000-1099999 -j CAGE_G10\n"));
            assertEquals("-N CAGE_G10\n-A CAGE_G10 -j DROP\n", read(f + ".CAGE_G10"));
        }
    }

    private static final String[] FAMILIES = {"iptables", "ip6tables"};
    private static final String FOREIGN = "-A OUTPUT -j netd_example\n";
    private File file(String name) { return new File(state.getRoot(), name); }
    private String read(String name) throws Exception { return new String(Files.readAllBytes(file(name).toPath()), StandardCharsets.UTF_8); }
    private void write(String name, String body) throws Exception { Files.write(file(name).toPath(), body.getBytes(StandardCharsets.UTF_8)); }

    private void execute(String program, boolean success) throws Exception {
        assumeTrue(new File("/bin/sh").canExecute());
        for (String f : FAMILIES) if (!file(f + ".OUTPUT").exists()) write(f + ".OUTPUT", FOREIGN);
        // Never execute the real firewall. Substitute a small file-backed model of -S and edits.
        String fake = program.replace("xt() { \"$family\" -w 2 -t filter \"$@\"; }", MODEL)
                .replace("/sys/class/net/", "./");
        assertFalse(fake.contains("\"$family\" -w"));
        assertTrue(fake.contains(MODEL));
        for (String name : new String[]{"wlan0", "eth0.2"}) {
            file(name).mkdir();
            write(name + "/type", "1\n");
        }
        Process command = new ProcessBuilder("/bin/sh", "-c", fake)
                .directory(state.getRoot()).redirectErrorStream(true).start();
        String output = new String(command.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(output, success ? 0 : 1, command.waitFor());
        assertEquals(output, success, output.contains("CAGE_OK"));
    }

    private static final String MODEL = """
            xt() {
                (
                    op=$1
                    table=$family.$2
                    name=$2
                    case "$op" in
                        -S) if [ "$#" = 1 ]; then cat "$family".*; else cat "$table"; fi ;;
                        -N) [ ! -e "$table" ] && echo "-N $name" > "$table" ;;
                        -X) [ "$(cat "$table")" = "-N $name" ] && rm "$table" ;;
                        -A) shift 2; echo "-A $name $*" >> "$table" ;;
                        -I) pos=$3; shift 3
                            if [ "$family.$name" = ip6tables.CAGE_P10 ] && [ -f reject_v6 ]; then exit 1; fi
                            if [ "$name" != OUTPUT ]; then pos=$((pos+1)); fi
                            sed "${pos}i\\\\-A $name $*" "$table" > temp && mv temp "$table" ;;
                        -D) shift 2; n=$(grep -nFx -- "-A $name $*" "$table" | head -n 1 | cut -d: -f1)
                            [ -n "$n" ] && sed "${n}d" "$table" > temp && mv temp "$table" ;;
                        *) exit 2 ;;
                    esac
                )
            }
            """;
}
