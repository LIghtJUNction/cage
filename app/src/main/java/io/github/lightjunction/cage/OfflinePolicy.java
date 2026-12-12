package io.github.lightjunction.cage;

import android.app.admin.DevicePolicyManager;
import android.content.Context;
import android.os.Process;
import android.os.UserManager;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Root operations are blocking. Call from a worker thread. */
public final class OfflinePolicy {
    private OfflinePolicy() {}

    public static final class Status {
        public final boolean locked;
        public final String message;

        private Status(boolean locked, String message) {
            this.locked = locked;
            this.message = message;
        }
    }

    public static List<String> interfaces() throws IOException {
        String output = RootShell.run("""
                for path in /sys/class/net/*; do
                    kind=$(cat "$path/type") || continue
                    if [ "$kind" != 772 ]; then echo "${path##*/}"; fi
                done
                """);
        List<String> names = new ArrayList<>();
        for (String name : output.split("\\n")) {
            if (FirewallRules.validInterface(name)) names.add(name);
        }
        return names;
    }

    public static synchronized Status status(Context context, String iface) {
        return change(context, iface, false);
    }

    public static synchronized Status apply(Context context, String iface) {
        return change(context, iface, true);
    }

    private static Status change(Context context, String iface, boolean write) {
        try {
            DevicePolicyManager dpm = context.getSystemService(DevicePolicyManager.class);
            UserManager users = context.getSystemService(UserManager.class);
            if (users == null || dpm == null || !users.isManagedProfile()
                    || !dpm.isProfileOwnerApp(context.getPackageName())) {
                return new Status(false, "仅可管理 Cage 工作资料的网络");
            }
            int userId = Process.myUid() / FirewallRules.USER_RANGE;
            String command = write ? FirewallRules.applyScript(userId, iface)
                    : FirewallRules.verifyScript(userId, iface);
            String result = RootShell.run(command);
            if (!result.trim().endsWith("CAGE_OK")) return new Status(false, "未收到防火墙校验结果");
            return new Status(true, iface.isEmpty() ? "IPv4 和 IPv6 已阻断"
                    : "IPv4 和 IPv6 仅允许经 " + iface + " 发出");
        } catch (IOException | RuntimeException ex) {
            return new Status(false, "请检查工作资料的 Root 授权、双栈防火墙和网卡。");
        }
    }
}
