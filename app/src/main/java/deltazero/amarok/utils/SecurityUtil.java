package deltazero.amarok.utils;

import deltazero.amarok.Hider;
import deltazero.amarok.PrefMgr;

public class SecurityUtil {
    private static volatile boolean locked = true;
    private static volatile boolean disguised = true;
    private static volatile boolean decoyMode = false;
    private static volatile boolean manualLock = false;

    public static void lockAndDisguise() {
        locked = true;
        disguised = true;
        decoyMode = false;
        manualLock = true;
    }

    public static void lock() {
        locked = true;
        decoyMode = false;
        manualLock = true;
    }

    public static void unlock() {
        locked = false;
        manualLock = false;
    }

    public static void dismissDisguise() {
        disguised = false;
    }

    public static boolean isDecoyMode() {
        return decoyMode;
    }

    public static void setDecoyMode(boolean decoy) {
        decoyMode = decoy;
    }

    public static boolean isDisguiseNeeded() {
        if (!manualLock && PrefMgr.getDisableSecurityWhenUnhidden() && Hider.getState() == Hider.State.VISIBLE)
            return false;
        return PrefMgr.getEnableDisguise() && disguised;
    }

    public static boolean isUnlockRequired() {
        if (!locked)
            return false;
        if (!PrefMgr.hasAnyVaultLockConfigured())
            return false;
        if (!manualLock && PrefMgr.getDisableSecurityWhenUnhidden() && Hider.getState() == Hider.State.VISIBLE)
            return false;
        return true;
    }
}
