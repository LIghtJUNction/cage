package io.github.lightjunction.cage;

import static android.app.admin.DevicePolicyManager.*;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import java.util.ArrayList;

/** No whole-device enrollment. The administrator controls only a managed profile. */
public final class ProvisionActivity extends Activity {
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        Intent request = getIntent();
        String action = request.getAction();
        setResult(RESULT_CANCELED);
        if (ACTION_GET_PROVISIONING_MODE.equals(action)) {
            ArrayList<Integer> modes = android.os.Build.VERSION.SDK_INT >= 31
                    ? request.getIntegerArrayListExtra(EXTRA_PROVISIONING_ALLOWED_PROVISIONING_MODES) : null;
            if (android.os.Build.VERSION.SDK_INT >= 31 && modes != null
                    && modes.contains(PROVISIONING_MODE_MANAGED_PROFILE_ON_PERSONAL_DEVICE)) {
                setResult(RESULT_OK, new Intent().putExtra(EXTRA_PROVISIONING_MODE,
                        PROVISIONING_MODE_MANAGED_PROFILE_ON_PERSONAL_DEVICE));
            } else if (modes == null || modes.contains(PROVISIONING_MODE_MANAGED_PROFILE)) {
                setResult(RESULT_OK, new Intent().putExtra(EXTRA_PROVISIONING_MODE,
                        PROVISIONING_MODE_MANAGED_PROFILE));
            }
        } else if (ACTION_ADMIN_POLICY_COMPLIANCE.equals(action) && CageAdminReceiver.configure(this)) {
            setResult(RESULT_OK);
        }
        finish();
    }
}
