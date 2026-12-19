package deltazero.amarok.ui;

import android.app.Dialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import deltazero.amarok.PrefMgr;
import deltazero.amarok.R;
import deltazero.amarok.utils.HashUtil;
import deltazero.amarok.utils.SecurityUtil;

public class PasswordAuthFragment extends BottomSheetDialogFragment {

    private TextInputEditText etPassword;
    private TextInputLayout tilPassword;

    public interface OnVerifiedCallback {
        void onVerified(boolean succeed);
    }

    public interface OnVerifiedOutcomeCallback {
        void onVerified(boolean succeed, SecurityAuthActivity.AuthOutcome outcome);
    }

    private OnVerifiedCallback onVerifiedCallback = null;
    private OnVerifiedOutcomeCallback onVerifiedOutcomeCallback = null;

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        BottomSheetDialog dialog = (BottomSheetDialog) super.onCreateDialog(savedInstanceState);
        dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        dialog.getBehavior().setSkipCollapsed(true);
        return dialog;
    }

    @Override
    public void onCancel(@NonNull DialogInterface dialog) {
        super.onCancel(dialog);
        if (onVerifiedCallback != null) onVerifiedCallback.onVerified(false);
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View fragmentView = inflater.inflate(R.layout.dialog_security, container, false);

        if (getDialog() != null && getDialog().getWindow() != null) {
            getDialog().getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }

        fragmentView.findViewById(R.id.security_dialog_bt_unlock)
                .setOnClickListener(v -> verify());
        fragmentView.findViewById(R.id.security_dialog_bt_cancel)
                .setOnClickListener(v -> {
                    if (onVerifiedCallback != null) onVerifiedCallback.onVerified(false);
                    dismiss();
                });

        etPassword = fragmentView.findViewById(R.id.security_dialog_et_password_input);
        etPassword.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                verify();
                return true;
            }
            return false;
        });
        etPassword.requestFocus();

        tilPassword = fragmentView.findViewById(R.id.security_dialog_til_password_input);

        etPassword.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                tilPassword.setError(null);
                tilPassword.setErrorEnabled(false);
            }
        });

        return fragmentView;
    }

    public PasswordAuthFragment setOnVerifiedCallback(OnVerifiedCallback onVerifiedCallback) {
        this.onVerifiedCallback = onVerifiedCallback;
        return this;
    }

    public PasswordAuthFragment setOnVerifiedOutcomeCallback(OnVerifiedOutcomeCallback callback) {
        this.onVerifiedOutcomeCallback = callback;
        return this;
    }

    private void notifyResult(boolean success, SecurityAuthActivity.AuthOutcome outcome) {
        if (onVerifiedOutcomeCallback != null) {
            onVerifiedOutcomeCallback.onVerified(success, outcome);
        } else if (onVerifiedCallback != null) {
            onVerifiedCallback.onVerified(success);
        }
    }

    /**
     * Requires master authentication (6-digit PIN or Hex Pattern) before executing a sensitive
     * security change.
     */
    public static void verifyMasterOrRun(@NonNull FragmentActivity activity,
                                         @NonNull Runnable onAuthorized) {
        if (!PrefMgr.hasAnyVaultLockConfigured()) {
            onAuthorized.run();
            return;
        }
        if (PrefMgr.getAmarokPassword() != null) {
            new PasswordAuthFragment()
                    .setOnVerifiedOutcomeCallback((succeed, outcome) -> {
                        if (succeed && outcome == SecurityAuthActivity.AuthOutcome.MASTER) {
                            onAuthorized.run();
                        }
                    })
                    .show(activity.getSupportFragmentManager(), "verify_master_gate");
            return;
        }
        PatternLockActivity.startVerify(activity, onAuthorized);
    }

    private void verify() {
        Editable text = etPassword.getText();
        String enteredPass = text != null ? text.toString() : "";

        if (!SetPasswordFragment.isValidSixDigitPin(enteredPass)) {
            tilPassword.setError(getString(R.string.password_length_error));
            return;
        }

        String duressHash = PrefMgr.getDuressPasscode();
        if (duressHash != null && HashUtil.verifyHash(enteredPass, duressHash)) {
            PrefMgr.executeWipe(getContext());
            Toast.makeText(getContext(), "Vault wiped successfully", Toast.LENGTH_LONG).show();
            notifyResult(true, SecurityAuthActivity.AuthOutcome.DURESS);
            dismiss();
            return;
        }

        String decoyHash = PrefMgr.getDecoyPasscode();
        if (decoyHash != null && HashUtil.verifyHash(enteredPass, decoyHash)) {
            if (HashUtil.isLegacyHash(decoyHash)) {
                PrefMgr.setDecoyPasscode(HashUtil.calculateHash(enteredPass));
            }
            SecurityUtil.setDecoyMode(true);
            notifyResult(true, SecurityAuthActivity.AuthOutcome.DECOY);
            dismiss();
            return;
        }

        String passwordHash = PrefMgr.getAmarokPassword();
        if (passwordHash != null && HashUtil.verifyHash(enteredPass, passwordHash)) {
            if (HashUtil.isLegacyHash(passwordHash)) {
                PrefMgr.setAmarokPassword(HashUtil.calculateHash(enteredPass));
            }
            SecurityUtil.setDecoyMode(false);
            notifyResult(true, SecurityAuthActivity.AuthOutcome.MASTER);
            dismiss();
        } else if (!PrefMgr.hasAnyVaultLockConfigured()) {
            SecurityUtil.setDecoyMode(false);
            notifyResult(true, SecurityAuthActivity.AuthOutcome.MASTER);
            dismiss();
        } else {
            tilPassword.setError(getText(R.string.password_incorrect));
        }
    }
}
