package deltazero.amarok.apphider;

import android.content.Context;
import android.util.Log;

import com.topjohnwu.superuser.Shell;

import java.util.Set;
import java.util.regex.Pattern;

import deltazero.amarok.R;

public class RootAppHider extends BaseAppHider {
    private static final Pattern VALID_PKG_PATTERN =
            Pattern.compile("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+$");

    public RootAppHider(Context context) {
        super(context);
    }

    public static boolean isValidPackageName(String pkg) {
        return pkg != null && VALID_PKG_PATTERN.matcher(pkg).matches();
    }

    @Override
    public void hide(Set<String> pkgNames, boolean disableOnly) {
        Shell.Job job = Shell.getShell().newJob();
        for (String p : pkgNames) {
            if (!isValidPackageName(p)) {
                Log.w("RootAppHider", "Skipping invalid package name: " + p);
                continue;
            }
            if (disableOnly) {
                job.add(String.format("pm disable-user %s", p));
            } else {
                job.add(String.format("pm disable-user %s && pm hide %s", p, p));
            }
        }
        Shell.Result result = job.exec();
        if (!result.isSuccess()) {
            Log.w("RootAppHider", "Root hide command failed (code=" + result.getCode() + "): " + result.getErr());
        }
    }

    @Override
    public void unhide(Set<String> pkgNames) {
        Shell.Job job = Shell.getShell().newJob();
        for (String p : pkgNames) {
            if (!isValidPackageName(p)) {
                Log.w("RootAppHider", "Skipping invalid package name: " + p);
                continue;
            }
            job.add(String.format("pm unhide %s; pm enable %s", p, p));
        }
        Shell.Result result = job.exec();
        if (!result.isSuccess()) {
            Log.w("RootAppHider", "Root unhide command failed (code=" + result.getCode() + "): " + result.getErr());
        }
    }

    @Override
    public void tryToActivate(ActivationCallbackListener activationCallbackListener) {
        Shell.getShell(shell -> {
            if (shell.isRoot()) {
                activationCallbackListener.onActivateCallback(RootAppHider.class, true, 0);
            } else {
                activationCallbackListener.onActivateCallback(RootAppHider.class, false, R.string.root_not_ava);
            }
        });
    }

    @Override
    public String getName() {
        return "Root";
    }
}
