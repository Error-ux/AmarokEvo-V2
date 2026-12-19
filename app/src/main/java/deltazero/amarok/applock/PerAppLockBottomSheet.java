package deltazero.amarok.applock;

import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.chip.Chip;
import com.google.android.material.materialswitch.MaterialSwitch;

import deltazero.amarok.PrefMgr;
import deltazero.amarok.R;

/**
 * Per-app lock customizer modal bottom sheet (6-digit PIN, Hex Pattern, or Biometric).
 */
public class PerAppLockBottomSheet extends BottomSheetDialogFragment {

    public interface OnRuleSavedListener {
        void onRuleSaved(@NonNull PerAppLockRule rule);
    }

    private static final String ARG_PKG = "arg_pkg";
    private static final String ARG_LABEL = "arg_label";

    private OnRuleSavedListener listener;

    public static PerAppLockBottomSheet newInstance(@NonNull String pkgName, @NonNull String label) {
        PerAppLockBottomSheet sheet = new PerAppLockBottomSheet();
        Bundle args = new Bundle();
        args.putString(ARG_PKG, pkgName);
        args.putString(ARG_LABEL, label);
        sheet.setArguments(args);
        return sheet;
    }

    public PerAppLockBottomSheet setListener(@Nullable OnRuleSavedListener listener) {
        this.listener = listener;
        return this;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.bottom_sheet_per_app_lock, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        Bundle args = getArguments();
        String pkgName = args != null ? args.getString(ARG_PKG, "") : "";
        String label = args != null ? args.getString(ARG_LABEL, pkgName) : pkgName;

        PerAppLockRule rule = PrefMgr.getPerAppLockRule(pkgName);

        ImageView ivIcon = view.findViewById(R.id.per_app_iv_icon);
        TextView tvName = view.findViewById(R.id.per_app_tv_name);
        TextView tvPkg = view.findViewById(R.id.per_app_tv_pkg);

        tvName.setText(label);
        tvPkg.setText(pkgName);
        try {
            PackageManager pm = requireContext().getPackageManager();
            ivIcon.setImageDrawable(pm.getApplicationIcon(pkgName));
        } catch (Exception e) {
            ivIcon.setImageResource(R.drawable.ic_null);
        }

        Chip mGlobal = view.findViewById(R.id.per_app_method_global);
        Chip mPin = view.findViewById(R.id.per_app_method_pin);
        Chip mPattern = view.findViewById(R.id.per_app_method_pattern);
        Chip mBio = view.findViewById(R.id.per_app_method_bio);

        boolean hasPattern = PrefMgr.getAmarokPatternHash() != null;
        boolean hasPin = PrefMgr.getAmarokPassword() != null;
        mPattern.setEnabled(hasPattern);
        mPin.setEnabled(hasPin);
        if (!hasPattern) mPattern.setAlpha(0.45f);
        if (!hasPin) mPin.setAlpha(0.45f);

        switch (rule.method) {
            case PerAppLockRule.METHOD_PATTERN -> {
                if (hasPattern) mPattern.setChecked(true);
                else mGlobal.setChecked(true);
            }
            case PerAppLockRule.METHOD_PIN -> {
                if (hasPin) mPin.setChecked(true);
                else mGlobal.setChecked(true);
            }
            case PerAppLockRule.METHOD_BIOMETRIC -> mBio.setChecked(true);
            default -> mGlobal.setChecked(true);
        }

        Chip rGlobal = view.findViewById(R.id.per_app_relock_global);
        Chip rImmediate = view.findViewById(R.id.per_app_relock_immediate);
        Chip r30s = view.findViewById(R.id.per_app_relock_30s);
        Chip rScreenOff = view.findViewById(R.id.per_app_relock_screen_off);

        switch (rule.relockMode) {
            case PerAppLockRule.RELOCK_IMMEDIATE -> rImmediate.setChecked(true);
            case PerAppLockRule.RELOCK_30S -> r30s.setChecked(true);
            case PerAppLockRule.RELOCK_SCREEN_OFF -> rScreenOff.setChecked(true);
            default -> rGlobal.setChecked(true);
        }

        MaterialSwitch swRecents = view.findViewById(R.id.per_app_sw_recents);
        MaterialSwitch swBlur = view.findViewById(R.id.per_app_sw_blur);
        swRecents.setChecked(rule.hideFromRecents);
        swBlur.setChecked(rule.blurPreview);

        view.findViewById(R.id.per_app_btn_cancel).setOnClickListener(v -> dismiss());
        view.findViewById(R.id.per_app_btn_save).setOnClickListener(v -> {
            if (mPattern.isChecked()) rule.method = PerAppLockRule.METHOD_PATTERN;
            else if (mPin.isChecked()) rule.method = PerAppLockRule.METHOD_PIN;
            else if (mBio.isChecked()) rule.method = PerAppLockRule.METHOD_BIOMETRIC;
            else rule.method = PerAppLockRule.METHOD_GLOBAL;

            if (rImmediate.isChecked()) rule.relockMode = PerAppLockRule.RELOCK_IMMEDIATE;
            else if (r30s.isChecked()) rule.relockMode = PerAppLockRule.RELOCK_30S;
            else if (rScreenOff.isChecked()) rule.relockMode = PerAppLockRule.RELOCK_SCREEN_OFF;
            else rule.relockMode = PerAppLockRule.RELOCK_GLOBAL;

            rule.hideFromRecents = swRecents.isChecked();
            rule.blurPreview = swBlur.isChecked();

            PrefMgr.setPerAppLockRule(rule);
            AppLockManager.clearAllUnlocks();
            Toast.makeText(getContext(), "Saved rule for " + label, Toast.LENGTH_SHORT).show();
            if (listener != null) listener.onRuleSaved(rule);
            dismiss();
        });
    }
}
