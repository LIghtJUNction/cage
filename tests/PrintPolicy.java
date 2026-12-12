import io.github.lightjunction.cage.FirewallRules;
import java.nio.file.Files;
import java.nio.file.Path;

class PrintPolicy {
    public static void main(String[] args) throws Exception {
        Path out = Path.of(args[0]);
        Files.writeString(out.resolve("block"), FirewallRules.applyScript(10, ""));
        Files.writeString(out.resolve("allow"), FirewallRules.applyScript(10, "cageqa"));
        Files.writeString(out.resolve("verify"), FirewallRules.verifyScript(10, "cageqa"));
        Files.writeString(out.resolve("remove"), FirewallRules.removeScript(10));
    }
}
