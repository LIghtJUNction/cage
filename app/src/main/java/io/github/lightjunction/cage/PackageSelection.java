package io.github.lightjunction.cage;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/** Exact package names, never filters, paths, options, or arbitrary shell fragments. */
final class PackageSelection {
    private static final Pattern PACKAGE = Pattern.compile(
            "[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)+");

    private PackageSelection() {}

    static boolean valid(String name) {
        return name != null && name.length() <= 255 && PACKAGE.matcher(name).matches();
    }

    static Set<String> parse(String output) throws IOException {
        Set<String> packages = new TreeSet<>();
        for (String line : output.split("\\r?\\n")) {
            if (line.isEmpty()) continue;
            if (!line.startsWith("package:") || !valid(line.substring(8))) {
                throw new IOException("系统返回的第三方应用列表不完整");
            }
            packages.add(line.substring(8));
        }
        return packages;
    }

    static List<String> available(Set<String> source, Set<String> installed, String owner)
            throws IOException {
        if (!installed.contains(owner)) throw new IOException("无法确认工作资料的应用列表");
        Set<String> candidates = new TreeSet<>(source);
        candidates.removeAll(installed);
        return new ArrayList<>(candidates);
    }

    static String command(int workId, String name, String owner) throws IOException {
        if (workId <= 0 || workId > 21473 || !valid(name) || name.equals(owner)) {
            throw new IOException("无效的工作资料或应用包名");
        }
        return "cmd package install-existing --user " + workId + " " + name;
    }
}
