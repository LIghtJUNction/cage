package io.github.lightjunction.cage;

import android.app.admin.DeviceAdminReceiver;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.UserManager;

public final class CageAdminReceiver extends DeviceAdminReceiver {
    static ComponentName component(Context c) {
        return new ComponentName(c, CageAdminReceiver.class);
    }

    static boolean owns(Context c) {
        return c.getSystemService(UserManager.class).isManagedProfile()
                && c.getSystemService(DevicePolicyManager.class).isProfileOwnerApp(c.getPackageName());
    }

    static boolean configure(Context c) {
        if (!owns(c)) return false;
        DevicePolicyManager dpm = c.getSystemService(DevicePolicyManager.class);
        ComponentName admin = component(c);
        dpm.setProfileName(admin, "Cage");
        dpm.addUserRestriction(admin, UserManager.DISALLOW_CROSS_PROFILE_COPY_PASTE);
        dpm.addUserRestriction(admin, UserManager.DISALLOW_SHARE_INTO_MANAGED_PROFILE);
        dpm.setCrossProfileContactsSearchDisabled(admin, true);
        dpm.setCrossProfileCallerIdDisabled(admin, true);
        dpm.setProfileEnabled(admin);
        return true;
    }

    @Override public void onProfileProvisioningComplete(Context c, Intent intent) {
        configure(c);
    }
}
