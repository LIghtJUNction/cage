package io.github.lightjunction.cage;

import java.util.Locale;
import java.util.regex.Pattern;

/** IDs expose only a relative path. A fresh UUID makes old grants inert after remount. */
final class MountPath {
    private static final Pattern UUID = Pattern.compile("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}");
    final String mount;
    final String relative;

    private MountPath(String mount, String relative) {
        this.mount = mount;
        this.relative = relative;
    }

    static MountPath parse(String id) {
        if (id == null || id.length() < 36 || !UUID.matcher(id.substring(0, 36)).matches()) {
            throw new IllegalArgumentException();
        }
        if (id.length() == 36) return new MountPath(id, "");
        if (id.charAt(36) != ':') throw new IllegalArgumentException();
        String relative = id.substring(37);
        for (String part : relative.split("/", -1)) {
            if (!validName(part)) throw new IllegalArgumentException();
        }
        return new MountPath(id.substring(0, 36), relative);
    }

    static boolean validName(String name) {
        return name != null && !name.isEmpty() && !name.equals(".") && !name.equals("..")
                && name.indexOf('/') < 0 && name.indexOf('\\') < 0 && name.indexOf('\0') < 0;
    }

    static String encode(String mount, String root, String source) {
        if (root.equals(source)) return mount;
        if (source == null || !source.startsWith(root + "/")) throw new IllegalArgumentException();
        String id = mount + ":" + source.substring(root.length() + 1);
        parse(id);
        return id;
    }

    String source(String root) {
        return relative.isEmpty() ? root : root + "/" + relative;
    }

    boolean below(MountPath parent) {
        return mount.equals(parent.mount) && !relative.isEmpty()
                && (parent.relative.isEmpty() || relative.startsWith(parent.relative + "/"));
    }

    static boolean overlaps(String first, String second) {
        String a = first.toLowerCase(Locale.ROOT) + "/";
        String b = second.toLowerCase(Locale.ROOT) + "/";
        return a.startsWith(b) || b.startsWith(a);
    }

    static boolean canOpen(boolean writable, String mode) {
        return "r".equals(mode) || writable && ("w".equals(mode) || "wa".equals(mode)
                || "wt".equals(mode) || "rw".equals(mode) || "rwt".equals(mode));
    }
}
