package deltazero.amarok.apphider;

import static android.app.admin.DevicePolicyManager.DELEGATION_PACKAGE_ACCESS;

import android.app.admin.DevicePolicyManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.util.Log;

import com.rosan.dhizuku.api.Dhizuku;
import com.rosan.dhizuku.api.DhizukuRequestPermissionListener;

import java.util.Arrays;
import java.util.Set;

import deltazero.amarok.R;

public class DhizukuAppHider extends BaseAppHider {
    public static final String DHIZUKU_PROVIDER_AUTHORITY = "com.rosan.dhizuku.server.provider";

    private final DevicePolicyManager devicePolicyManager;

    public DhizukuAppHider(Context context) {
        super(context);
        devicePolicyManager = (DevicePolicyManager) context.getSystemService(Context.DEVICE_POLICY_SERVICE);
    }

    public static boolean initIfInstalled(Context context) {
        if (context == null) return false;
        try {
            if (context.getPackageManager().resolveContentProvider(DHIZUKU_PROVIDER_AUTHORITY, 0) == null) {
                return false;
            }
            return Dhizuku.init(context);
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public void hide(Set<String> pkgNames, boolean disableOnly) {
        if (devicePolicyManager == null) {
            Log.w("DhizukuHider", "DevicePolicyManager unavailable.");
            return;
        }
        // Dhizuku only supports setApplicationHidden, so disableOnly parameter is ignored
        setDelegatedScopes();
        for (var pkgName : pkgNames) {
            try {
                devicePolicyManager.setApplicationHidden(null, pkgName, true);
            } catch (Exception e) {
                Log.w("DhizukuHider", "Failed to hide " + pkgName, e);
            }
        }
    }

    @Override
    public void unhide(Set<String> pkgNames) {
        if (devicePolicyManager == null) {
            Log.w("DhizukuHider", "DevicePolicyManager unavailable.");
            return;
        }
        setDelegatedScopes();
        for (var pkgName : pkgNames) {
            try {
                devicePolicyManager.setApplicationHidden(null, pkgName, false);
            } catch (Exception e) {
                Log.w("DhizukuHider", "Failed to unhide " + pkgName, e);
            }
        }
    }

    @Override
    public void tryToActivate(ActivationCallbackListener activationCallbackListener) {

        if (!initIfInstalled(context)) {
            Log.w("DhizukuHider", "Dhizuku not init.");
            activationCallbackListener.onActivateCallback(this.getClass(), false, R.string.dhizuku_not_init);
            return;
        }

        if (Dhizuku.getVersionCode() < 5) {
            Log.w("DhizukuHider", "Unsupported Dhizuku version: pre v5.x");
            activationCallbackListener.onActivateCallback(this.getClass(), false, R.string.dhizuku_pre_v5);
            return;
        }

        if (Dhizuku.isPermissionGranted()) {
            Log.i("DhizukuHider", "Dhizuku available.");
            activationCallbackListener.onActivateCallback(this.getClass(), true, 0);
            return;
        }

        Log.i("DhizukuHider", "Requesting permission...");
        Dhizuku.requestPermission(new DhizukuRequestPermissionListener() {
            @Override
            public void onRequestPermission(int grantResult) {
                if (grantResult != PackageManager.PERMISSION_GRANTED) {
                    Log.d("DhizukuHider", "Permission denied.");
                    activationCallbackListener.onActivateCallback(DhizukuAppHider.class, false, R.string.dhizuku_permission_denied);
                    return;
                }
                Log.d("DhizukuHider", "Permission granted.");

                // SetDelegatedScopes may throw an SecurityException for some reason.
                try {
                    setDelegatedScopes();
                } catch (Exception e) {
                    Log.w("DhizukuHider", "Failed to set delegated scopes.", e);
                    activationCallbackListener.onActivateCallback(DhizukuAppHider.class, false, R.string.dhizuku_failed_to_set_delegated_scopes);
                    return;
                }

                activationCallbackListener.onActivateCallback(DhizukuAppHider.class, true, 0);
            }
        });
    }

    @Override
    public String getName() {
        return "Dhizuku";
    }

    private void setDelegatedScopes() {
        String[] existing = Dhizuku.getDelegatedScopes();
        if (existing != null && Arrays.asList(existing).contains(DELEGATION_PACKAGE_ACCESS)) {
            return;
        }
        Dhizuku.setDelegatedScopes(new String[]{DELEGATION_PACKAGE_ACCESS});
    }
}
