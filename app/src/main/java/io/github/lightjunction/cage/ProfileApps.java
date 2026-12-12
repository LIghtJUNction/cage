package io.github.lightjunction.cage;

import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Process;
import android.os.UserHandle;
import android.os.UserManager;

import java.io.IOException;
import java.text.Collator;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Blocking operations. Never pass an externally supplied user ID to the package manager. */
public final class ProfileApps {
    private ProfileApps() {}

    public static final class App {
        public final String packageName;
        public final String label;
        private final ComponentName component;

        private App(ActivityInfo activity, PackageManager pm) {
            packageName = activity.packageName;
            label = activity.applicationInfo.loadLabel(pm).toString();
            component = new ComponentName(packageName, activity.name);
        }
    }

    private static int requireProfile(Context context) throws IOException {
        UserManager users = context.getSystemService(UserManager.class);
        DevicePolicyManager policy = context.getSystemService(DevicePolicyManager.class);
        int user = Process.myUid() / FirewallRules.USER_RANGE;
        if (user <= 0 || users == null || !users.isManagedProfile() || policy == null
                || !policy.isProfileOwnerApp(context.getPackageName())) {
            throw new IOException("请在 Cage 管理的工作资料内操作");
        }
        if (!users.getUserProfiles().contains(UserHandle.getUserHandleForUid(0))) {
            throw new IOException("只支持主用户 0 下的工作资料");
        }
        return user;
    }

    private static Set<String> workPackages(int user) throws IOException {
        // Disabled installations count as present. Never re-enable them as a side effect.
        return PackageSelection.parse(RootShell.run("pm list packages -3 --user " + user));
    }

    public static List<String> available(Context context) throws IOException {
        int user = requireProfile(context);
        Set<String> source = PackageSelection.parse(RootShell.run("pm list packages -3 -e --user 0"));
        return PackageSelection.available(source, workPackages(user), context.getPackageName());
    }

    private static void requireNetwork(Context context, String iface) throws IOException {
        OfflinePolicy.Status status = OfflinePolicy.status(context, iface);
        if (!status.locked) throw new IOException(status.message);
    }

    public static synchronized String install(Context context, String pkg, String iface)
            throws IOException {
        int user = requireProfile(context);
        String command = PackageSelection.command(user, pkg, context.getPackageName());
        // Recheck at confirmation time. An earlier UI list can be stale.
        if (!available(context).contains(pkg)) {
            throw new IOException("此应用已添加，或已不在个人空间的可用第三方应用中");
        }
        synchronized (OfflinePolicy.class) {
            requireNetwork(context, iface);
            RootShell.run(command);
        }
        if (!workPackages(user).contains(pkg)) throw new IOException("未能在工作资料中确认安装结果");
        return "已添加到工作资料 · " + pkg;
    }

    public static List<App> installed(Context context) throws IOException {
        requireProfile(context);
        PackageManager pm = context.getPackageManager();
        Intent query = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        Map<String, App> apps = new HashMap<>();
        for (ResolveInfo info : pm.queryIntentActivities(query, 0)) {
            ActivityInfo activity = info.activityInfo;
            if (activity == null || !activity.enabled || !activity.exported) continue;
            ApplicationInfo app = activity.applicationInfo;
            if (app == null || !app.enabled || !activity.packageName.equals(app.packageName)
                    || !UserHandle.getUserHandleForUid(app.uid).equals(Process.myUserHandle())
                    || (app.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP
                    | ApplicationInfo.FLAG_SUSPENDED)) != 0
                    || context.getPackageName().equals(app.packageName)) continue;
            apps.putIfAbsent(app.packageName, new App(activity, pm));
        }
        List<App> results = new ArrayList<>(apps.values());
        Collator collator = Collator.getInstance();
        results.sort((a, b) -> collator.compare(a.label, b.label));
        return results;
    }

    public static void launch(Context context, String pkg, String iface) throws IOException {
        for (App app : installed(context)) {
            if (!app.packageName.equals(pkg)) continue;
            synchronized (OfflinePolicy.class) {
                requireNetwork(context, iface);
                try {
                    context.startActivity(Intent.makeMainActivity(app.component)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (RuntimeException failure) {
                    throw new IOException("应用启动失败，请检查它是否仍可用", failure);
                }
            }
            return;
        }
        throw new IOException("工作资料内没有可用的应用入口");
    }
}
