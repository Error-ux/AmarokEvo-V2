package deltazero.amarok.filehider;

import android.content.Context;
import android.util.Log;

import com.topjohnwu.superuser.Shell;

import java.util.HashSet;
import java.util.Set;

import deltazero.amarok.R;
import deltazero.amarok.utils.MediaStoreHelper;

public class ChmodFileHider extends BaseFileHider {
    public ChmodFileHider(Context context) {
        super(context);
    }

    public static String quoteShellArg(String arg) {
        if (arg == null) return "''";
        return "'" + arg.replace("'", "'\\''") + "'";
    }

    @Override
    protected void process(Set<String> targetDirs, ProcessMethod method) throws InterruptedException {
        var processDirs = new HashSet<String>();

        for (var d : targetDirs) {
            if (d != null && d.startsWith("/storage/emulated/")) {
                processDirs.add(d.replaceFirst("^/storage/emulated/", "/data/media/"));
            } else {
                Log.w("ChmodFileHider", String.format("Unsupported path: %s", d));
            }
        }

        if (processDirs.isEmpty()) return;

        String mode = (method == ProcessMethod.HIDE) ? "0" : "2770";
        Shell.Job processJob = Shell.getShell().newJob();
        for (String d : processDirs) {
            processJob.add("chmod -R " + mode + " " + quoteShellArg(d));
        }
        Shell.Result result = processJob.exec();
        if (!result.isSuccess()) {
            Log.w("ChmodFileHider", "chmod job failed (code=" + result.getCode() + "): " + result.getErr());
        }
        if (method != ProcessMethod.HIDE) {
            MediaStoreHelper.scan(context, targetDirs);
        }
    }

    @Override
    public void tryToActive(ActivationCallbackListener activationCallbackListener) {
        Shell.getShell(shell -> {
            if (shell.isRoot()) {
                activationCallbackListener.onActivateCallback(ChmodFileHider.this.getClass(), true, 0);
            } else {
                activationCallbackListener.onActivateCallback(ChmodFileHider.this.getClass(), false, R.string.root_not_ava);
            }
        });
    }

    @Override
    public String getName() {
        return "Chmod";
    }
}
