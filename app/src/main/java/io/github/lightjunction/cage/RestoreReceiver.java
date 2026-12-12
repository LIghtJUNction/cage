package io.github.lightjunction.cage;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class RestoreReceiver extends BroadcastReceiver {
    static final ExecutorService IO = Executors.newSingleThreadExecutor();

    static SharedPreferences preferences(Context c) {
        return c.createDeviceProtectedStorageContext().getSharedPreferences("network", Context.MODE_PRIVATE);
    }

    static String selection(Context c) {
        return preferences(c).getString("interface", "");
    }

    @Override public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (!Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(action)
                && !Intent.ACTION_BOOT_COMPLETED.equals(action)
                && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) return;
        if (!CageAdminReceiver.owns(context) || !preferences(context).getBoolean("restore", false)) return;
        // A root prompt can outlast the broadcast. Schedule work outside its timeout.
        android.app.job.JobInfo job = new android.app.job.JobInfo.Builder(41,
                new android.content.ComponentName(context, RestoreJob.class))
                .setOverrideDeadline(0).build();
        context.getSystemService(android.app.job.JobScheduler.class).schedule(job);
    }
}
