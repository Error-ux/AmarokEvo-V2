package deltazero.amarok.ui;

import deltazero.amarok.Hider;

public class SecurityAuthForQSActivity extends SecurityAuthActivity {
    public static boolean shouldUnhideForOutcome(AuthOutcome outcome, boolean isDecoyMode) {
        return outcome == AuthOutcome.MASTER && !isDecoyMode;
    }

    @Override
    protected void onAuthSuccess(AuthOutcome outcome) {
        if (shouldUnhideForOutcome(outcome, deltazero.amarok.utils.SecurityUtil.isDecoyMode())) {
            Hider.unhide(this);
        }
        finishUnlock();
    }
}