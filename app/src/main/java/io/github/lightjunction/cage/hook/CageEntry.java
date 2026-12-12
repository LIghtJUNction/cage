package io.github.lightjunction.cage.hook;

import android.app.Instrumentation;
import android.app.admin.DevicePolicyManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.Process;
import android.os.UserHandle;
import android.os.UserManager;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/** LSPosed supplies the selected packages. Never install clipboard hooks in the parent profile. */
public final class CageEntry implements IXposedHookLoadPackage {
    private static final String OWNER = "io.github.lightjunction.cage";
    private static final int SYSTEM_FLAGS = ApplicationInfo.FLAG_SYSTEM
            | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam load) throws NoSuchMethodException {
        ApplicationInfo app = load.appInfo;
        int uid = Process.myUid();
        if (!load.isFirstApplication || app == null || app.uid != uid
                || !Process.isApplicationUid(uid) || (app.flags & SYSTEM_FLAGS) != 0
                || Process.myUserHandle().equals(UserHandle.getUserHandleForUid(0))
                || load.packageName == null || !load.packageName.equals(app.packageName)
                || OWNER.equals(load.packageName) || "android".equals(load.packageName)) {
            return;
        }

        // The Context is available before Application.attachBaseContext and provider startup.
        String target = load.packageName;
        XposedBridge.hookMethod(Instrumentation.class.getDeclaredMethod("newApplication",
                ClassLoader.class, String.class, Context.class), new XC_MethodHook() {
            private boolean checked;

            @Override
            protected synchronized void beforeHookedMethod(MethodHookParam param) {
                if (checked) return;
                checked = true;
                Context context = (Context) param.args[2];
                try {
                    if (context == null || !target.equals(context.getPackageName())
                            || context.getApplicationInfo().uid != uid) return;
                    UserManager users = context.getSystemService(UserManager.class);
                    if (users == null || !users.isManagedProfile()) return;
                    DevicePolicyManager policy = context.getSystemService(DevicePolicyManager.class);
                    if (policy == null || !policy.isProfileOwnerApp(OWNER)) return;
                } catch (RuntimeException e) {
                    XposedBridge.log("Cage: profile check unavailable, clipboard hooks skipped.");
                    return;
                }
                ClipboardHook.install();
            }
        });
    }
}
