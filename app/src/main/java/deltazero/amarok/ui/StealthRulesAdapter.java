package deltazero.amarok.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.materialswitch.MaterialSwitch;

import java.util.List;

import deltazero.amarok.PrefMgr;
import deltazero.amarok.R;
import deltazero.amarok.StealthRule;
import deltazero.amarok.utils.StealthScheduler;

public class StealthRulesAdapter extends RecyclerView.Adapter<StealthRulesAdapter.ViewHolder> {

    public interface OnRuleActionListener {
        void onEditRule(@NonNull StealthRule rule);
        void onRulesUpdated();
    }

    private final Context context;
    private List<StealthRule> rules;
    private final OnRuleActionListener listener;

    public StealthRulesAdapter(@NonNull Context context, @NonNull List<StealthRule> rules,
                               @NonNull OnRuleActionListener listener) {
        this.context = context;
        this.rules = rules;
        this.listener = listener;
    }

    public void updateRules(@NonNull List<StealthRule> newRules) {
        this.rules = newRules;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_stealth_rule, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        StealthRule rule = rules.get(position);
        holder.tvTime.setText(rule.getPrimaryTimeText());
        holder.tvAction.setText(rule.getActionBadgeText());
        holder.tvName.setText(rule.name == null || rule.name.isEmpty() ? "Stealth Rule" : rule.name);

        String subtitle = rule.isScreenOffTrigger()
                ? (rule.screenOffDelaySec <= 0 ? "Trigger immediately on screen off" : ("Trigger after " + rule.screenOffDelaySec + "s screen timeout")) + " · " + rule.getScopeText()
                : rule.formatWeekdays() + " · " + rule.getScopeText();
        holder.tvDays.setText(subtitle);

        if (rule.enabled) {
            holder.itemView.setAlpha(1.0f);
            holder.tvTime.setTextColor(context.getColor(R.color.midnight_on_surface));
            if (rule.actionType == StealthRule.ACTION_UNHIDE) {
                holder.tvAction.setBackgroundTintList(ColorStateList.valueOf(context.getColor(R.color.midnight_surface_container_highest)));
                holder.tvAction.setTextColor(context.getColor(R.color.midnight_on_surface));
            } else {
                holder.tvAction.setBackgroundTintList(ColorStateList.valueOf(context.getColor(R.color.midnight_secondary_container)));
                holder.tvAction.setTextColor(context.getColor(R.color.midnight_on_secondary_container));
            }
        } else {
            holder.itemView.setAlpha(0.7f);
            holder.tvTime.setTextColor(context.getColor(R.color.midnight_on_surface_variant));
            holder.tvAction.setBackgroundTintList(ColorStateList.valueOf(context.getColor(R.color.midnight_surface_container_highest)));
            holder.tvAction.setTextColor(context.getColor(R.color.midnight_on_surface_variant));
        }

        holder.swEnabled.setOnCheckedChangeListener(null);
        holder.swEnabled.setChecked(rule.enabled);
        holder.swEnabled.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (!buttonView.isPressed()) return;
            rule.enabled = isChecked;
            PrefMgr.setStealthRules(rules);
            StealthScheduler.updateAlarms(context);
            notifyItemChanged(holder.getBindingAdapterPosition());
            listener.onRulesUpdated();
        });

        holder.itemView.setOnClickListener(v -> listener.onEditRule(rule));
    }

    @Override
    public int getItemCount() {
        return rules.size();
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {
        final TextView tvTime, tvAction, tvName, tvDays;
        final MaterialSwitch swEnabled;

        public ViewHolder(@NonNull View itemView) {
            super(itemView);
            tvTime = itemView.findViewById(R.id.item_rule_tv_time);
            tvAction = itemView.findViewById(R.id.item_rule_tv_action);
            tvName = itemView.findViewById(R.id.item_rule_tv_name);
            tvDays = itemView.findViewById(R.id.item_rule_tv_days);
            swEnabled = itemView.findViewById(R.id.item_rule_switch);
        }
    }
}
