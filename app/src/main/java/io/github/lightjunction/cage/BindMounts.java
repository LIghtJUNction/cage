package io.github.lightjunction.cage;

import android.app.admin.DevicePolicyManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Process;
import android.os.UserManager;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructStat;

import java.io.File;
import java.io.IOException;

/** A mount is scoped to the running application's main mount namespace. */
public final class BindMounts {
    private static final int USER_RANGE = 100_000;
    private final SharedPreferences sessions;
    private final String key;
    private final String helper;
    private final String target;

    private BindMounts(Context c, String pkg, String name) throws IOException {
        BindRequest.target(pkg, name);
        int user = Process.myUid() / USER_RANGE;
        if (user <= 0 || !c.getSystemService(UserManager.class).isManagedProfile()
                || !c.getSystemService(DevicePolicyManager.class).isProfileOwnerApp(c.getPackageName())) {
            throw new IOException("只能在 Cage 管理的工作资料中挂载");
        }
        PackageManager pm = c.getPackageManager();
        PackageInfo info;
        try {
            info = pm.getPackageInfo(pkg, 0);
        } catch (PackageManager.NameNotFoundException e) {
            throw new IOException("该工作资料内没有可见的目标应用", e);
        }
        ApplicationInfo app = info.applicationInfo;
        if (app == null || app.uid / USER_RANGE != user || pkg.equals(c.getPackageName())
                || !pkg.equals(app.packageName) || !pkg.equals(app.processName)
                || app.uid % USER_RANGE < 10_000 || app.uid % USER_RANGE > 19_999
                || info.sharedUserId != null || (app.flags & (ApplicationInfo.FLAG_SYSTEM
                | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0) {
            throw new IOException("仅支持使用独立 UID、默认进程名的普通第三方应用");
        }
        helper = helperPath(c);
        target = " " + app.uid + " " + pkg + " " + name + " ";
        key = app.uid + ":" + pkg + ":" + name;
        sessions = c.getSharedPreferences("cage.bind.sessions", Context.MODE_PRIVATE);
    }

    private static String helperPath(Context c) throws IOException {
        ApplicationInfo self = c.getApplicationInfo();
        File install = new File(self.sourceDir).getCanonicalFile().getParentFile();
        File file = new File(self.nativeLibraryDir, "libcage_mount.so").getCanonicalFile();
        String path = file.getPath();
        if (install == null || !path.startsWith(install + "/lib/")
                || !path.startsWith("/data/app/") || !path.matches("[A-Za-z0-9_./+=~-]+")
                || !file.getName().equals("libcage_mount.so")) {
            throw new IOException("找不到系统安装目录中的挂载组件，请检查 APK 和 CPU 架构");
        }
        try {
            StructStat s = Os.stat(path);
            if (!OsConstants.S_ISREG(s.st_mode) || (s.st_uid != 0 && s.st_uid != 1000)
                    || (s.st_mode & 0022) != 0 || !file.canExecute()) {
                throw new IOException("挂载组件的文件所有者、权限或类型异常");
            }
        } catch (ErrnoException e) {
            throw new IOException("挂载组件不可用，请检查 APK 是否提取了原生库", e);
        }
        return "'" + path + "'";
    }

    private String run(String action, String argument) throws IOException {
        return RootShell.run(helper + " " + action + target + argument).trim();
    }

    public static synchronized String mount(Context c, String pkg, String relativeDownloadDir,
                                            String name, boolean writable) throws IOException {
        String path = BindRequest.encode(relativeDownloadDir);
        BindMounts session = new BindMounts(c, pkg, name);
        String token = session.run(writable ? "rw" : "ro", path);
        if (!BindRequest.receipt(token)) throw new IOException("挂载组件未返回有效的挂载记录");
        if (!session.sessions.edit().putString(session.key, token).commit()) {
            session.run("unmount", token);
            throw new IOException("无法保存挂载记录，已卸载");
        }
        return (writable ? "已请求读写挂载" : "已只读挂载") + " · 主进程 files/Cage/" + name;
    }

    private String check(boolean unmount) throws IOException {
        String token = sessions.getString(key, null);
        if (!BindRequest.receipt(token)) {
            if (unmount) throw new IOException("没有匹配的挂载记录");
            return "无挂载记录";
        }
        String result = run(unmount ? "unmount" : "status", token);
        if (result.equals("gone") || result.equals("detached")) {
            sessions.edit().remove(key).apply();
            return result.equals("gone") ? "挂载已失效" : "已卸载，已打开的文件可能仍可用";
        }
        if (!unmount && result.equals(token)) {
            return token.endsWith(":ro") ? "主进程已挂载 · 只读" : "主进程已挂载 · 读写";
        }
        throw new IOException("挂载组件未返回可核实的状态");
    }

    static java.util.List<String[]> records(Context c) {
        java.util.List<String[]> result = new java.util.ArrayList<>();
        for (String key : c.getSharedPreferences("cage.bind.sessions", Context.MODE_PRIVATE).getAll().keySet()) {
            String[] parts = key.split(":", -1);
            if (parts.length == 3) result.add(new String[]{parts[1], parts[2]});
        }
        return result;
    }

    public static synchronized String status(Context c, String pkg, String name) throws IOException {
        return new BindMounts(c, pkg, name).check(false);
    }

    public static synchronized String unmount(Context c, String pkg, String name) throws IOException {
        return new BindMounts(c, pkg, name).check(true);
    }
}
