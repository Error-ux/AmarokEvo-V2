package deltazero.amarok.ui;

import android.app.TimePickerDialog;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.TextInputEditText;

import java.util.List;
import java.util.Locale;

import deltazero.amarok.PrefMgr;
import deltazero.amarok.R;
import deltazero.amarok.StealthRule;
import deltazero.amarok.utils.StealthScheduler;

public class StealthRuleBottomSheet extends BottomSheetDialogFragment {

    private static final String ARG_RULE_ID = "arg_rule_id";

    public interface OnRulesChangedListener {
        void onRulesChanged();
    }

    @Nullable
    private OnRulesChangedListener listener;

    private String editRuleId;
    private int selectedHour = 23;
    private int selectedMinute = 0;
    private int actionType = StealthRule.ACTION_HIDE;
    private int triggerType = StealthRule.TRIGGER_TIME;
    private int screenOffDelaySec = 0;

    public static StealthRuleBottomSheet newInstance(@Nullable String ruleId) {
        StealthRuleBottomSheet sheet = new StealthRuleBottomSheet();
        if (ruleId != null) {
            Bundle b = new Bundle();
            b.putString(ARG_RULE_ID, ruleId);
            sheet.setArguments(b);
        }
        return sheet;
    }

    public StealthRuleBottomSheet setOnRulesChangedListener(@Nullable OnRulesChangedListener listener) {
        this.listener = listener;
        return this;
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getArguments() != null) {
            editRuleId = getArguments().getString(ARG_RULE_ID);
        }
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.bottom_sheet_stealth_rule, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        TextView tvTitle = view.findViewById(R.id.sheet_rule_title);
        TextInputEditText etName = view.findViewById(R.id.sheet_rule_et_name);
        MaterialButton btnActionHide = view.findViewById(R.id.sheet_rule_btn_action_hide);
        MaterialButton btnActionUnhide = view.findViewById(R.id.sheet_rule_btn_action_unhide);
        ChipGroup triggerGroup = view.findViewById(R.id.sheet_rule_trigger_group);
        Chip chipTime = view.findViewById(R.id.sheet_rule_chip_time);
        Chip chipScreenOff = view.findViewById(R.id.sheet_rule_chip_screen_off);
        View cardTime = view.findViewById(R.id.sheet_rule_card_time);
        TextView tvTime = view.findViewById(R.id.sheet_rule_tv_time);
        View cardScreenOff = view.findViewById(R.id.sheet_rule_card_screen_off);
        ChipGroup delayGroup = view.findViewById(R.id.sheet_rule_delay_group);
        View repeatSection = view.findViewById(R.id.sheet_rule_repeat_section);

        CheckBox cbSun = view.findViewById(R.id.sheet_rule_cb_sun);
        CheckBox cbMon = view.findViewById(R.id.sheet_rule_cb_mon);
        CheckBox cbTue = view.findViewById(R.id.sheet_rule_cb_tue);
        CheckBox cbWed = view.findViewById(R.id.sheet_rule_cb_wed);
        CheckBox cbThu = view.findViewById(R.id.sheet_rule_cb_thu);
        CheckBox cbFri = view.findViewById(R.id.sheet_rule_cb_fri);
        CheckBox cbSat = view.findViewById(R.id.sheet_rule_cb_sat);
        CheckBox[] dayBoxes = new CheckBox[]{cbSun, cbMon, cbTue, cbWed, cbThu, cbFri, cbSat};

        MaterialSwitch swApps = view.findViewById(R.id.sheet_rule_sw_apps);
        MaterialSwitch swFiles = view.findViewById(R.id.sheet_rule_sw_files);
        MaterialButton btnDelete = view.findViewById(R.id.sheet_rule_btn_delete);
        MaterialButton btnCancel = view.findViewById(R.id.sheet_rule_btn_cancel);
        MaterialButton btnSave = view.findViewById(R.id.sheet_rule_btn_save);
        MaterialButton btnClose = view.findViewById(R.id.sheet_rule_btn_close);

        List<StealthRule> rules = PrefMgr.getStealthRules();
        StealthRule existing = null;
        if (editRuleId != null) {
            for (StealthRule r : rules) {
                if (editRuleId.equals(r.id)) {
                    existing = r;
                    break;
                }
            }
        }

        if (existing != null) {
            tvTitle.setText("Edit schedule rule");
            etName.setText(existing.name);
            selectedHour = existing.startHour;
            selectedMinute = existing.startMinute;
            actionType = existing.actionType;
            triggerType = existing.triggerType;
            screenOffDelaySec = existing.screenOffDelaySec;
            swApps.setChecked(existing.includeApps);
            swFiles.setChecked(existing.includeFiles);
            for (int i = 0; i < 7 && i < existing.weekdays.length; i++) {
                dayBoxes[i].setChecked(existing.weekdays[i]);
            }
            btnDelete.setVisibility(View.VISIBLE);
        } else {
            tvTitle.setText("New schedule rule");
            for (CheckBox cb : dayBoxes) cb.setChecked(true);
        }

        tvTime.setText(String.format(Locale.getDefault(), "%02d:%02d", selectedHour, selectedMinute));

        Runnable syncActionPills = () -> {
            int activeBg = requireContext().getColor(R.color.midnight_secondary_container);
            int activeFg = requireContext().getColor(R.color.midnight_on_secondary_container);
            int inactiveBg = requireContext().getColor(android.R.color.transparent);
            int inactiveFg = requireContext().getColor(R.color.midnight_on_surface_variant);

            boolean hideSelected = actionType == StealthRule.ACTION_HIDE;
            btnActionHide.setBackgroundTintList(ColorStateList.valueOf(hideSelected ? activeBg : inactiveBg));
            btnActionHide.setTextColor(hideSelected ? activeFg : inactiveFg);
            btnActionHide.setIconTint(ColorStateList.valueOf(hideSelected ? activeFg : inactiveFg));

            btnActionUnhide.setBackgroundTintList(ColorStateList.valueOf(!hideSelected ? activeBg : inactiveBg));
            btnActionUnhide.setTextColor(!hideSelected ? activeFg : inactiveFg);
            btnActionUnhide.setIconTint(ColorStateList.valueOf(!hideSelected ? activeFg : inactiveFg));
        };

        Runnable syncTriggerUi = () -> {
            boolean isScreenOff = triggerType == StealthRule.TRIGGER_SCREEN_OFF;
            cardTime.setVisibility(isScreenOff ? View.GONE : View.VISIBLE);
            repeatSection.setVisibility(isScreenOff ? View.GONE : View.VISIBLE);
            cardScreenOff.setVisibility(isScreenOff ? View.VISIBLE : View.GONE);
        };

        if (triggerType == StealthRule.TRIGGER_SCREEN_OFF) {
            chipScreenOff.setChecked(true);
        } else {
            chipTime.setChecked(true);
        }

        if (screenOffDelaySec >= 60) delayGroup.check(R.id.sheet_rule_delay_60);
        else if (screenOffDelaySec >= 30) delayGroup.check(R.id.sheet_rule_delay_30);
        else if (screenOffDelaySec >= 15) delayGroup.check(R.id.sheet_rule_delay_15);
        else delayGroup.check(R.id.sheet_rule_delay_0);

        syncActionPills.run();
        syncTriggerUi.run();

        btnActionHide.setOnClickListener(v -> {
            actionType = StealthRule.ACTION_HIDE;
            syncActionPills.run();
        });
        btnActionUnhide.setOnClickListener(v -> {
            actionType = StealthRule.ACTION_UNHIDE;
            syncActionPills.run();
        });

        triggerGroup.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (checkedIds.contains(R.id.sheet_rule_chip_screen_off)) {
                triggerType = StealthRule.TRIGGER_SCREEN_OFF;
            } else {
                triggerType = StealthRule.TRIGGER_TIME;
            }
            syncTriggerUi.run();
        });

        delayGroup.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (checkedIds.contains(R.id.sheet_rule_delay_60)) screenOffDelaySec = 60;
            else if (checkedIds.contains(R.id.sheet_rule_delay_30)) screenOffDelaySec = 30;
            else if (checkedIds.contains(R.id.sheet_rule_delay_15)) screenOffDelaySec = 15;
            else screenOffDelaySec = 0;
        });

        cardTime.setOnClickListener(v -> {
            new TimePickerDialog(requireContext(), (picker, h, m) -> {
                selectedHour = h;
                selectedMinute = m;
                tvTime.setText(String.format(Locale.getDefault(), "%02d:%02d", h, m));
            }, selectedHour, selectedMinute, true).show();
        });

        btnClose.setOnClickListener(v -> dismiss());
        btnCancel.setOnClickListener(v -> dismiss());

        final StealthRule targetRule = existing;
        btnDelete.setOnClickListener(v -> {
            if (targetRule == null) return;
            new MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.delete_rule)
                    .setMessage("Remove \"" + targetRule.name + "\"?")
                    .setPositiveButton(R.string.confirm, (d, w) -> {
                        List<StealthRule> current = PrefMgr.getStealthRules();
                        current.removeIf(r -> targetRule.id.equals(r.id));
                        PrefMgr.setStealthRules(current);
                        StealthScheduler.updateAlarms(requireContext());
                        if (listener != null) listener.onRulesChanged();
                        Toast.makeText(requireContext(), "Rule deleted", Toast.LENGTH_SHORT).show();
                        dismiss();
                    })
                    .setNegativeButton(R.string.cancel, null)
                    .show();
        });

        btnSave.setOnClickListener(v -> {
            String name = etName.getText() != null ? etName.getText().toString().trim() : "";
            if (name.isEmpty()) {
                name = actionType == StealthRule.ACTION_UNHIDE ? "Scheduled Reveal" : "Stealth Hide";
            }

            if (!swApps.isChecked() && !swFiles.isChecked()) {
                Toast.makeText(requireContext(), "Select apps or files target scope", Toast.LENGTH_SHORT).show();
                return;
            }

            if (triggerType == StealthRule.TRIGGER_TIME) {
                boolean anyDay = false;
                for (CheckBox cb : dayBoxes) {
                    if (cb.isChecked()) {
                        anyDay = true;
                        break;
                    }
                }
                if (!anyDay) {
                    Toast.makeText(requireContext(), "Select at least one day to repeat", Toast.LENGTH_SHORT).show();
                    return;
                }
            }

            List<StealthRule> current = PrefMgr.getStealthRules();
            StealthRule toSave = null;
            if (editRuleId != null) {
                for (StealthRule r : current) {
                    if (editRuleId.equals(r.id)) {
                        toSave = r;
                        break;
                    }
                }
            }
            if (toSave == null) {
                toSave = new StealthRule();
                current.add(toSave);
            }

            toSave.name = name;
            if (editRuleId == null) {
                toSave.ruleMode = StealthRule.MODE_SINGLE;
            }
            toSave.triggerType = triggerType;
            toSave.actionType = actionType;
            toSave.startHour = selectedHour;
            toSave.startMinute = selectedMinute;
            toSave.screenOffDelaySec = screenOffDelaySec;
            toSave.includeApps = swApps.isChecked();
            toSave.includeFiles = swFiles.isChecked();
            for (int i = 0; i < 7; i++) {
                toSave.weekdays[i] = dayBoxes[i].isChecked();
            }

            PrefMgr.setStealthRules(current);
            StealthScheduler.updateAlarms(requireContext());
            if (listener != null) listener.onRulesChanged();
            Toast.makeText(requireContext(), editRuleId != null ? "Rule updated" : "Rule created", Toast.LENGTH_SHORT).show();
            dismiss();
        });
    }
}
