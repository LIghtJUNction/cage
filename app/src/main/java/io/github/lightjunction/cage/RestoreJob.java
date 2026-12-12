package io.github.lightjunction.cage;

import android.app.job.JobParameters;
import android.app.job.JobService;

/** Best effort after boot. Android may run applications before it dispatches this job. */
public final class RestoreJob extends JobService {
    private volatile JobParameters current;

    @Override public boolean onStartJob(JobParameters params) {
        current = params;
        RestoreReceiver.IO.execute(() -> {
            try {
                if (current != params || !CageAdminReceiver.owns(this)
                        || !RestoreReceiver.preferences(this).getBoolean("restore", false)) return;
                String selected = RestoreReceiver.selection(this);
                if (OfflinePolicy.apply(this, "").locked && !selected.isEmpty() && current == params) {
                    OfflinePolicy.apply(this, selected);
                }
            } finally {
                if (current == params) jobFinished(params, false);
            }
        });
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) {
        current = null;
        return true;
    }
}
