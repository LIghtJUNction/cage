package io.github.lightjunction.cage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** All strings passed through the root shell must use a closed alphabet. */
final class BindRequest {
    private BindRequest() {}

    static void target(String pkg, String name) throws IOException {
        if (pkg == null || pkg.length() > 200
                || !pkg.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")) {
            throw new IOException("请输入完整的第三方应用包名");
        }
        if (name == null || !name.matches("[A-Za-z0-9][A-Za-z0-9_-]{0,47}")) {
            throw new IOException("挂载名限 1–48 个英文字母、数字、下划线或短横线，以字母或数字开头");
        }
    }

    static String encode(String relative) throws IOException {
        if (relative == null || relative.isEmpty() || relative.length() > 512) {
            throw new IOException("请输入 Download 下的相对目录名");
        }
        byte[] path = relative.getBytes(StandardCharsets.UTF_8);
        String[] parts = relative.split("/", -1);
        if (path.length > 512 || parts.length > 8
                || !new String(path, StandardCharsets.UTF_8).equals(relative)) {
            throw new IOException("目录最多 8 层、512 字节，请检查目录名");
        }
        for (String part : parts) {
            if (part.isEmpty() || part.startsWith(".") || part.indexOf('\\') >= 0
                    || part.getBytes(StandardCharsets.UTF_8).length > 180
                    || part.chars().anyMatch(Character::isISOControl)) {
                throw new IOException("源目录不能含空段、隐藏目录、反斜杠或控制字符，单层最多 180 字节");
            }
        }
        String alphabet = "0123456789abcdef";
        StringBuilder encoded = new StringBuilder(path.length * 2);
        for (byte b : path) {
            encoded.append(alphabet.charAt((b & 255) >>> 4)).append(alphabet.charAt(b & 15));
        }
        return encoded.toString();
    }

    static boolean receipt(String value) {
        return value != null && value.matches("[1-9][0-9]{0,19}:[1-9][0-9]{0,9}:(ro|rw)");
    }
}
