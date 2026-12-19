package deltazero.amarok;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import java.util.List;

import deltazero.amarok.ui.CalendarActivity;
import deltazero.amarok.ui.SecurityAuthActivity;
import deltazero.amarok.utils.SecurityUtil;

public class AmarokActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
    }

    /**
     * Applies edge-to-edge system bar and display cutout insets cleanly without clipping.
     */
    protected void applyEdgeToEdgeInsets(View rootView) {
        if (rootView == null) return;
        final int padLeft = rootView.getPaddingLeft();
        final int padTop = rootView.getPaddingTop();
        final int padRight = rootView.getPaddingRight();
        final int padBottom = rootView.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(rootView, (v, windowInsets) -> {
            Insets bars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(
                    padLeft + bars.left,
                    padTop + bars.top,
                    padRight + bars.right,
                    padBottom + bars.bottom
            );
            return windowInsets;
        });
    }

    @Override
    protected void onStart() {
        if (PrefMgr.getBlockScreenshots()) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }

        ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        if (am != null) {
            List<ActivityManager.AppTask> tasks = am.getAppTasks();
            if (!tasks.isEmpty()) {
                tasks.get(0).setExcludeFromRecents(PrefMgr.getHideFromRecents());
            }
        }
        super.onStart();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (SecurityUtil.isDisguiseNeeded()) {
            startActivity(new Intent(this, CalendarActivity.class));
            return;
        }
        if (SecurityUtil.isUnlockRequired()) {
            startActivity(new Intent(this, SecurityAuthActivity.class));
            return;
        }
    }
}
