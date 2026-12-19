package deltazero.amarok.applock;

import android.accessibilityservice.AccessibilityService;
import android.view.accessibility.AccessibilityEvent;

/**
 * Optional zero-latency AccessibilityService trigger for AppLock.
 * Fires immediately when a locked app's window enters the foreground, eliminating polling delay.
 */
public class AppLockAccessibilityService extends AccessibilityService {

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            return;
        }
        CharSequence pkgSeq = event.getPackageName();
        if (pkgSeq == null) return;
        String pkg = pkgSeq.toString();
        AppLockManager.handleForegroundPackageDetected(this, pkg);
    }

    @Override
    public void onInterrupt() {
        // No-op
    }
}
