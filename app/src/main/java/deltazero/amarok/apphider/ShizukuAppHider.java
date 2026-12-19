package deltazero.amarok.apphider;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.IBinder;
import android.system.Os;
import android.util.Log;
import android.widget.Toast;

import java.lang.reflect.Method;
import java.util.Set;

import deltazero.amarok.BuildConfig;
import deltazero.amarok.R;
import deltazero.amarok.utils.AppExecutors;
import rikka.shizuku.Shizuku;
import rikka.shizuku.ShizukuBinderWrapper;
import rikka.shizuku.ShizukuProvider;
import rikka.shizuku.SystemServiceHelper;

public class ShizukuAppHider extends BaseAppHider {
    public static final int shizukuReqCode = 600;

    private static volatile Method cachedAsInterfaceMethod;
    private static volatile Method cachedSetEnabledMethod;
    private static volatile Method cachedSetHiddenMethod;

    static {
        ShizukuProvider.enableMultiProcessSupport(false);
    }

    public ShizukuAppHider(Context context) {
        super(context);
    }

    @SuppressLint("PrivateApi")
    private static synchronized void ensureReflectionCached() throws Exception {
        if (cachedAsInterfaceMethod == null) {
            Class<?> iPmClass = Class.forName("android.content.pm.IPackageManager");
            Class<?> iPmStub = Class.forName("android.content.pm.IPackageManager$Stub");
            cachedAsInterfaceMethod = iPmStub.getMethod("asInterface", IBinder.class);
            cachedSetEnabledMethod = iPmClass.getMethod(
                    "setApplicationEnabledSetting",
                    String.class, int.class, int.class, int.class, String.class
            );
            cachedSetHiddenMethod = iPmClass.getMethod(
                    "setApplicationHiddenSettingAsUser",
                    String.class, boolean.class, int.class
            );
        }
    }

    private void setAppDisabled(boolean disabled, Set<String> pkgNames) {
        Object iPmInstance;
        try {
            ensureReflectionCached();
            iPmInstance = cachedAsInterfaceMethod.invoke(
                    null, new ShizukuBinderWrapper(SystemServiceHelper.getSystemService("package")));
        } catch (Exception e) {
            Log.e("ShizukuHider", e.toString());
            AppExecutors.postToMain(() ->
                    Toast.makeText(context, R.string.shizuku_hidden_api_error, Toast.LENGTH_LONG).show());
            return;
        }

        int userId = Os.getuid() / 100000;
        int state = disabled
                ? PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER
                : PackageManager.COMPONENT_ENABLED_STATE_DEFAULT;

        for (String p : pkgNames) {
            try {
                cachedSetEnabledMethod.invoke(iPmInstance, p, state, 0, userId, BuildConfig.APPLICATION_ID);
                Log.i("ShizukuHider", "Set disabled=" + disabled + " for app: " + p);
            } catch (Exception e) {
                Log.w("ShizukuHider", e.toString());
            }
        }
    }

    private void setAppHidden(boolean hidden, Set<String> pkgNames) {
        Object iPmInstance;
        try {
            ensureReflectionCached();
            iPmInstance = cachedAsInterfaceMethod.invoke(
                    null, new ShizukuBinderWrapper(SystemServiceHelper.getSystemService("package")));
        } catch (Exception e) {
            Log.e("ShizukuHider", e.toString());
            AppExecutors.postToMain(() ->
                    Toast.makeText(context, R.string.shizuku_hidden_api_error, Toast.LENGTH_LONG).show());
            return;
        }

        int userId = Os.getuid() / 100000;
        for (String p : pkgNames) {
            try {
                cachedSetHiddenMethod.invoke(iPmInstance, p, hidden, userId);
                Log.i("ShizukuHider", "Set hidden=" + hidden + " for app: " + p);
            } catch (Exception e) {
                Log.w("ShizukuHider", e.toString());
            }
        }
    }

    @Override
    public void hide(Set<String> pkgNames, boolean disableOnly) {
        if (!Shizuku.pingBinder()) {
            Log.w("ShizukuHider", "Binder not available.");
            return;
        }
        setAppDisabled(true, pkgNames);
        if (!disableOnly) {
            setAppHidden(true, pkgNames);
        }
    }

    @Override
    public void unhide(Set<String> pkgNames) {
        if (!Shizuku.pingBinder()) {
            Log.w("ShizukuHider", "Binder not available.");
            return;
        }
        setAppDisabled(false, pkgNames);
        setAppHidden(false, pkgNames);
    }

    @Override
    public void tryToActivate(ActivationCallbackListener activationCallbackListener) {
        try {
            if (Shizuku.isPreV11()) {
                Log.w("ShizukuHider", "checkAvailability: Shizuku is running pre v11.");
                activationCallbackListener.onActivateCallback(this.getClass(), false, R.string.shizuku_pre_v11);
                return;
            }

            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                if (Shizuku.pingBinder()) {
                    Log.i("ShizukuHider", "checkAvailability: Shizuku available.");
                    activationCallbackListener.onActivateCallback(this.getClass(), true, 0);
                } else {
                    Log.w("ShizukuHider", "checkAvailability: Binder not available.");
                    activationCallbackListener.onActivateCallback(this.getClass(), false, R.string.shizuku_service_not_running);
                }
                return;
            }

            if (Shizuku.shouldShowRequestPermissionRationale()) {
                Log.w("ShizukuHider", "checkAvailability: permission denied.");
                activationCallbackListener.onActivateCallback(this.getClass(), false, R.string.shizuku_permission_denied);
                return;
            }

            var listener = new Shizuku.OnRequestPermissionResultListener() {
                @Override
                public void onRequestPermissionResult(int requestCode, int grantResult) {
                    if (requestCode != shizukuReqCode) return;
                    Shizuku.removeRequestPermissionResultListener(this);
                    if (grantResult == PackageManager.PERMISSION_GRANTED) {
                        Log.i("ShizukuHider", "Permission granted. Set hider to ShizukuHider.");
                        activationCallbackListener.onActivateCallback(ShizukuAppHider.class, true, 0);
                    } else {
                        Log.i("ShizukuHider", "Permission denied.");
                        activationCallbackListener.onActivateCallback(ShizukuAppHider.class, false, R.string.shizuku_permission_denied);
                    }
                }
            };
            Shizuku.addRequestPermissionResultListener(listener);
            try {
                Shizuku.requestPermission(shizukuReqCode);
            } catch (Exception reqErr) {
                Shizuku.removeRequestPermissionResultListener(listener);
                Log.w("ShizukuHider", "Failed requesting Shizuku permission", reqErr);
                activationCallbackListener.onActivateCallback(this.getClass(), false, R.string.shizuku_not_working);
            }

        } catch (IllegalStateException e) {
            Log.w("ShizukuHider", "checkAvailability: Shizuku not available: ", e);
            activationCallbackListener.onActivateCallback(this.getClass(), false, R.string.shizuku_not_working);
        }
    }

    @Override
    public String getName() {
        return "Shizuku";
    }
}
