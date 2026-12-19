package deltazero.amarok.ui;

import android.content.DialogInterface;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import deltazero.amarok.R;

public class SetPasswordFragment extends BottomSheetDialogFragment {

    public static final int PIN_LENGTH = 6;

    public interface OnSetPasswordCallback {
        void onSetPassword(@Nullable String password);
    }

    private TextInputLayout etlPassword;
    private TextInputLayout etlConfirmPassword;
    private TextInputEditText etPassword;
    private TextInputEditText etConfirmPassword;
    private MaterialButton btOk, btCancel;
    private OnSetPasswordCallback callback;

    @NonNull
    @Override
    public android.app.Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        BottomSheetDialog dialog = (BottomSheetDialog) super.onCreateDialog(savedInstanceState);
        dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        dialog.getBehavior().setSkipCollapsed(true);
        return dialog;
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        if (getDialog() != null && getDialog().getWindow() != null) {
            getDialog().getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        return inflater.inflate(R.layout.dialog_set_password, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        etlPassword = view.findViewById(R.id.set_password_dialog_til_password);
        etlConfirmPassword = view.findViewById(R.id.set_password_dialog_til_confirm_password);
        etPassword = view.findViewById(R.id.set_password_dialog_et_password);
        etConfirmPassword = view.findViewById(R.id.set_password_dialog_et_confirm_password);
        btCancel = view.findViewById(R.id.set_password_dialog_bt_cancel);
        btOk = view.findViewById(R.id.set_password_dialog_bt_ok);

        btOk.setOnClickListener(v -> submitPin());
        btCancel.setOnClickListener(v -> {
            if (callback != null) callback.onSetPassword(null);
            dismiss();
        });

        etPassword.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                etlPassword.setError(null);
                etlConfirmPassword.setError(null);
                etlPassword.setErrorEnabled(false);
                etlConfirmPassword.setErrorEnabled(false);
                if (s != null && s.length() == PIN_LENGTH) {
                    etConfirmPassword.requestFocus();
                }
            }
        });

        etConfirmPassword.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                etlConfirmPassword.setError(null);
                etlConfirmPassword.setErrorEnabled(false);
            }
        });

        etPassword.requestFocus();
    }

    private void submitPin() {
        Editable textPass = etPassword.getText();
        Editable textConfirm = etConfirmPassword.getText();
        String pin = textPass != null ? textPass.toString() : "";
        String confirmPin = textConfirm != null ? textConfirm.toString() : "";

        if (!isValidSixDigitPin(pin)) {
            etlPassword.setError(getString(R.string.password_length_error));
            return;
        }

        if (!pin.equals(confirmPin)) {
            etlConfirmPassword.setError(getString(R.string.password_mismatch_error));
            return;
        }

        if (callback != null) {
            callback.onSetPassword(pin);
        }
        dismiss();
    }

    public static boolean isValidSixDigitPin(@Nullable String pin) {
        if (pin == null || pin.length() != PIN_LENGTH) {
            return false;
        }
        for (int i = 0; i < pin.length(); i++) {
            char c = pin.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    public SetPasswordFragment setCallback(OnSetPasswordCallback callback) {
        this.callback = callback;
        return this;
    }

    @Override
    public void onCancel(@NonNull DialogInterface dialog) {
        if (callback != null) callback.onSetPassword(null);
        super.onCancel(dialog);
    }
}
