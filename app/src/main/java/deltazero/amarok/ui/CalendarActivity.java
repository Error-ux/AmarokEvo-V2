package deltazero.amarok.ui;

import static com.kizitonwose.calendar.core.ExtensionsKt.firstDayOfWeekFromLocale;
import static deltazero.amarok.utils.SwitchLocaleUtil.getActiveLocale;

import android.annotation.SuppressLint;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.google.android.material.textfield.TextInputEditText;
import com.kizitonwose.calendar.core.CalendarDay;
import com.kizitonwose.calendar.core.CalendarMonth;
import com.kizitonwose.calendar.core.DayPosition;
import com.kizitonwose.calendar.core.ExtensionsKt;
import com.kizitonwose.calendar.view.CalendarView;
import com.kizitonwose.calendar.view.MonthDayBinder;
import com.kizitonwose.calendar.view.ViewContainer;
import com.takusemba.spotlight.Spotlight;
import com.takusemba.spotlight.Target;
import com.takusemba.spotlight.shape.Circle;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import deltazero.amarok.PrefMgr;
import deltazero.amarok.R;
import deltazero.amarok.utils.SecurityUtil;

public class CalendarActivity extends AppCompatActivity {

    private static class AgendaEvent {
        String id;
        String dateIso;
        String title;
        String timeRange;
        String location;
    }

    private CalendarView calendarView;
    private TextView tvYear, tvMonth, tvAgendaHeader;
    private View searchCard, emptyEventsView;
    private EditText etSearch;
    private RecyclerView rvEvents;
    private AgendaAdapter agendaAdapter;

    private LocalDate selectedDate = LocalDate.now();
    private CalendarDay selectedDateDay = null;
    private final List<AgendaEvent> allEvents = new ArrayList<>();
    private final Set<String> datesWithEvents = new HashSet<>();
    private String searchQuery = "";

    private static final DateTimeFormatter AGENDA_HEADER_FMT =
            DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault());

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0);
        else
            overridePendingTransition(0, 0);

        super.onCreate(savedInstanceState);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_calendar);

        applyInsets();

        calendarView = findViewById(R.id.calendar_view);
        tvMonth = findViewById(R.id.calendar_tv_month_text);
        tvYear = findViewById(R.id.calendar_tv_year_text);
        tvAgendaHeader = findViewById(R.id.calendar_tv_agenda_header);
        searchCard = findViewById(R.id.calendar_search_card);
        etSearch = findViewById(R.id.calendar_et_search);
        emptyEventsView = findViewById(R.id.calendar_empty_events);
        rvEvents = findViewById(R.id.calendar_rv_events);

        loadEventsFromPrefs();

        agendaAdapter = new AgendaAdapter();
        rvEvents.setLayoutManager(new LinearLayoutManager(this));
        rvEvents.setAdapter(agendaAdapter);

        YearMonth currentMonth = YearMonth.now();
        calendarView.setup(currentMonth.minusMonths(100), currentMonth.plusMonths(100), firstDayOfWeekFromLocale());
        setupDayBinder(currentMonth);
        setupMonthHeader();
        updateTitle();
        refreshAgendaList();

        calendarView.setMonthScrollListener(calendarMonth -> {
            updateTitle();
            return null;
        });

        // Year long-press exits disguise (preserving original Spotlight hint & muscle memory)
        tvYear.setOnLongClickListener(v -> {
            exitDisguise();
            return true;
        });

        findViewById(R.id.calendar_btn_today).setOnClickListener(v -> {
            LocalDate today = LocalDate.now();
            LocalDate prev = selectedDate;
            selectedDate = today;
            if (selectedDateDay != null) {
                calendarView.notifyDayChanged(selectedDateDay);
                selectedDateDay = null;
            }
            calendarView.scrollToMonth(YearMonth.now());
            calendarView.notifyDateChanged(prev);
            calendarView.notifyDateChanged(today);
            updateTitle();
            refreshAgendaList();
        });

        findViewById(R.id.calendar_btn_search).setOnClickListener(v -> {
            boolean show = searchCard.getVisibility() != View.VISIBLE;
            searchCard.setVisibility(show ? View.VISIBLE : View.GONE);
            if (!show) {
                etSearch.setText("");
                searchQuery = "";
                android.view.inputmethod.InputMethodManager imm =
                        (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) {
                    imm.hideSoftInputFromWindow(etSearch.getWindowToken(), 0);
                }
                etSearch.clearFocus();
                refreshAgendaList();
            }
        });

        etSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                searchQuery = s != null ? s.toString().trim().toLowerCase(Locale.ROOT) : "";
                refreshAgendaList();
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });

        FloatingActionButton fabAdd = findViewById(R.id.calendar_fab_add);
        fabAdd.setOnClickListener(v -> showEventDialog(null));

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                finishAffinity();
            }
        });

        if (PrefMgr.getDoShowQuitDisguiseInstuct()) {
            showInstruction();
        }
    }

    private void applyInsets() {
        View root = findViewById(R.id.calendar_root);
        View topBar = findViewById(R.id.calendar_top_bar);
        View fab = findViewById(R.id.calendar_fab_add);
        final int initPadLeft = topBar.getPaddingLeft();
        final int initPadTop = topBar.getPaddingTop();
        final int initPadRight = topBar.getPaddingRight();
        final int initPadBottom = topBar.getPaddingBottom();
        final int fabBottom = ((ViewGroup.MarginLayoutParams) fab.getLayoutParams()).bottomMargin;
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            topBar.setPadding(bars.left + initPadLeft, bars.top + initPadTop,
                    bars.right + initPadRight, initPadBottom);
            ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) fab.getLayoutParams();
            lp.bottomMargin = fabBottom + bars.bottom;
            fab.setLayoutParams(lp);
            return WindowInsetsCompat.CONSUMED;
        });
    }

    private void exitDisguise() {
        SecurityUtil.dismissDisguise();
        finish();
    }

    @SuppressLint("MissingInflatedId")
    private void showInstruction() {
        tvYear.post(() -> {
            if (isFinishing() || isDestroyed()) return;
            float circleRadius = TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP, 180, getResources().getDisplayMetrics());

            View spotlightLayout = getLayoutInflater().inflate(R.layout.spotlight_layout, null);
            Target target = new Target.Builder()
                    .setAnchor(tvYear)
                    .setShape(new Circle(circleRadius))
                    .setOverlay(spotlightLayout)
                    .build();

            Spotlight spotlight = new Spotlight.Builder(this)
                    .setTargets(target)
                    .setBackgroundColor(0xCC000000)
                    .setDuration(800L)
                    .build();

            spotlightLayout.setOnClickListener(v -> spotlight.finish());
            spotlightLayout.findViewById(R.id.calendar_bt_spotlight_do_not_show_again).setOnClickListener(v -> {
                spotlight.finish();
                PrefMgr.setDoShowQuitDisguiseInstuct(false);
            });
            spotlight.start();
        });
    }

    private void updateTitle() {
        CalendarMonth calendarMonth = calendarView.findFirstVisibleMonth();
        if (calendarMonth != null) {
            tvMonth.setText(calendarMonth.getYearMonth().getMonth()
                    .getDisplayName(TextStyle.FULL, getActiveLocale(this)));
            tvYear.setText(String.valueOf(calendarMonth.getYearMonth().getYear()));
        }
    }

    private void setupMonthHeader() {
        ViewGroup titlesContainer = findViewById(R.id.titlesContainer);
        List<DayOfWeek> daysOfWeek = ExtensionsKt.daysOfWeek(firstDayOfWeekFromLocale());
        for (int i = 0; i < titlesContainer.getChildCount(); i++) {
            TextView textView = (TextView) titlesContainer.getChildAt(i);
            DayOfWeek dayOfWeek = daysOfWeek.get(i);
            textView.setText(dayOfWeek.getDisplayName(TextStyle.SHORT, getActiveLocale(this)));
            textView.setTextColor(getColor(R.color.midnight_on_surface_variant));
        }
    }

    private void setupDayBinder(YearMonth currentMonth) {
        calendarView.setDayBinder(new MonthDayBinder<DayViewContainer>() {
            @NonNull
            @Override
            public DayViewContainer create(@NonNull View view) {
                return new DayViewContainer(view);
            }

            @Override
            public void bind(@NonNull DayViewContainer container, CalendarDay day) {
                container.day = day;
                TextView tvDate = container.textView;
                View dot = container.dotView;

                LocalDate date = day.getDate();
                LocalDate today = LocalDate.now();
                tvDate.setText(String.valueOf(date.getDayOfMonth()));
                dot.setVisibility(datesWithEvents.contains(date.toString()) ? View.VISIBLE : View.INVISIBLE);

                if (day.getPosition() != DayPosition.MonthDate) {
                    tvDate.setTextColor(getColor(R.color.calendar_inactive_text_color));
                    tvDate.setBackgroundResource(0);
                } else if (date.equals(selectedDate)) {
                    tvDate.setTextColor(getColor(R.color.midnight_on_primary));
                    tvDate.setBackgroundResource(R.drawable.calendar_selected_bg);
                } else if (date.equals(today)) {
                    tvDate.setTextColor(getColor(R.color.midnight_on_primary_container));
                    tvDate.setBackgroundResource(R.drawable.calendar_today_bg);
                } else {
                    tvDate.setTextColor(getColor(R.color.midnight_on_surface));
                    tvDate.setBackgroundResource(0);
                }
            }
        });

        calendarView.scrollToMonth(currentMonth);
    }

    private void loadEventsFromPrefs() {
        allEvents.clear();
        datesWithEvents.clear();
        try {
            JSONArray arr = new JSONArray(PrefMgr.getCalendarEventsJson());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject obj = arr.getJSONObject(i);
                AgendaEvent e = new AgendaEvent();
                e.id = obj.optString("id", UUID.randomUUID().toString());
                e.dateIso = obj.optString("date", LocalDate.now().toString());
                e.title = obj.optString("title", "");
                e.timeRange = obj.optString("time", "");
                e.location = obj.optString("location", "");
                allEvents.add(e);
                datesWithEvents.add(e.dateIso);
            }
        } catch (JSONException ignored) {}
    }

    private void saveEventsToPrefs() {
        datesWithEvents.clear();
        JSONArray arr = new JSONArray();
        for (AgendaEvent e : allEvents) {
            datesWithEvents.add(e.dateIso);
            JSONObject obj = new JSONObject();
            try {
                obj.put("id", e.id);
                obj.put("date", e.dateIso);
                obj.put("title", e.title);
                obj.put("time", e.timeRange);
                obj.put("location", e.location);
                arr.put(obj);
            } catch (JSONException ignored) {}
        }
        PrefMgr.setCalendarEventsJson(arr.toString());
        calendarView.notifyCalendarChanged();
    }

    private void refreshAgendaList() {
        String selectedIso = selectedDate.toString();
        tvAgendaHeader.setText(searchQuery.isEmpty()
                ? ("AGENDA · " + selectedDate.format(AGENDA_HEADER_FMT).toUpperCase(Locale.getDefault()))
                : "SEARCH RESULTS");

        List<AgendaEvent> filtered = new ArrayList<>();
        for (AgendaEvent e : allEvents) {
            if (!searchQuery.isEmpty()) {
                if (e.title.toLowerCase(Locale.ROOT).contains(searchQuery)
                        || e.location.toLowerCase(Locale.ROOT).contains(searchQuery)) {
                    filtered.add(e);
                }
            } else if (selectedIso.equals(e.dateIso)) {
                filtered.add(e);
            }
        }
        agendaAdapter.setItems(filtered);
        emptyEventsView.setVisibility(filtered.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void showEventDialog(@Nullable AgendaEvent toEdit) {
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_calendar_event, null);
        TextInputEditText etTitle = view.findViewById(R.id.dialog_cal_et_title);
        TextInputEditText etTime = view.findViewById(R.id.dialog_cal_et_time);
        TextInputEditText etLocation = view.findViewById(R.id.dialog_cal_et_location);

        if (toEdit != null) {
            etTitle.setText(toEdit.title);
            etTime.setText(toEdit.timeRange);
            etLocation.setText(toEdit.location);
        }

        new MaterialAlertDialogBuilder(this)
                .setTitle(toEdit != null ? "Edit event" : ("Add event · " + selectedDate.format(AGENDA_HEADER_FMT)))
                .setView(view)
                .setPositiveButton("Save", (d, w) -> {
                    String title = etTitle.getText() != null ? etTitle.getText().toString().trim() : "";
                    if (title.isEmpty()) return;
                    String time = etTime.getText() != null ? etTime.getText().toString().trim() : "";
                    String location = etLocation.getText() != null ? etLocation.getText().toString().trim() : "";

                    AgendaEvent target = toEdit != null ? toEdit : new AgendaEvent();
                    if (toEdit == null) {
                        target.id = UUID.randomUUID().toString();
                        target.dateIso = selectedDate.toString();
                        allEvents.add(target);
                    }
                    target.title = title;
                    target.timeRange = time.isEmpty() ? "All day" : time;
                    target.location = location;

                    saveEventsToPrefs();
                    refreshAgendaList();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private class DayViewContainer extends ViewContainer {
        CalendarDay day;
        final TextView textView;
        final View dotView;

        DayViewContainer(View view) {
            super(view);
            textView = view.findViewById(R.id.calendar_tv_day_text);
            dotView = view.findViewById(R.id.calendar_day_dot);

            view.setOnClickListener(v -> {
                if (day == null) return;
                LocalDate prev = selectedDate;
                selectedDate = day.getDate();
                if (selectedDateDay != null) {
                    calendarView.notifyDayChanged(selectedDateDay);
                }
                calendarView.notifyDateChanged(prev);
                selectedDateDay = day;
                calendarView.notifyDayChanged(day);
                refreshAgendaList();
            });

            view.setOnLongClickListener(v -> {
                if (day != null && day.getDate().equals(LocalDate.now())) {
                    exitDisguise();
                    return true;
                }
                return false;
            });
        }
    }

    private class AgendaAdapter extends RecyclerView.Adapter<AgendaAdapter.VH> {
        private List<AgendaEvent> items = new ArrayList<>();

        void setItems(List<AgendaEvent> list) {
            this.items = list;
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_calendar_event, parent, false);
            return new VH(v);
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {
            AgendaEvent e = items.get(position);
            holder.tvTitle.setText(e.title);
            StringBuilder meta = new StringBuilder();
            if (!searchQuery.isEmpty()) meta.append(e.dateIso).append(" · ");
            meta.append(e.timeRange);
            if (!e.location.isEmpty()) meta.append(" · ").append(e.location);
            holder.tvMeta.setText(meta.toString());

            holder.itemView.setOnClickListener(v -> showEventDialog(e));
            holder.btnDelete.setOnClickListener(v -> {
                allEvents.removeIf(item -> item.id.equals(e.id));
                saveEventsToPrefs();
                refreshAgendaList();
            });
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        class VH extends RecyclerView.ViewHolder {
            final TextView tvTitle, tvMeta;
            final MaterialButton btnDelete;

            VH(@NonNull View itemView) {
                super(itemView);
                tvTitle = itemView.findViewById(R.id.cal_event_title);
                tvMeta = itemView.findViewById(R.id.cal_event_meta);
                btnDelete = itemView.findViewById(R.id.cal_event_btn_delete);
            }
        }
    }
}