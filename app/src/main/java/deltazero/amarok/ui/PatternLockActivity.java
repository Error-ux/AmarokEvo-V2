package deltazero.amarok.ui;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;

import java.util.List;

import deltazero.amarok.PrefMgr;
import deltazero.amarok.R;
import deltazero.amarok.ui.views.HexPatternView;
import deltazero.amarok.utils.HashUtil;

/**
 * Configures (draws + confirms) a 7-node hexagonal unlock pattern saved in PrefMgr.
 */
public class PatternLockActivity extends AppCompatActivity {

    public static final String EXTRA_MODE = "extra_mode";
    public static final int MODE_SETUP = 1;
    public static final int MODE_VERIFY = 2;

    @Nullable
    private static Runnable pendingVerifyCallback = null;

    private HexPatternView hexPatternView;
    private TextView tvTitle;
    private TextView tvSubtitle;
    private MaterialButton btnSecondary;

    private int mode = MODE_SETUP;
    private String firstAttemptSerialized = null;
    private final Handler handler = new Handler(Looper.getMainLooper());

    public static void startSetup(@NonNull Activity activity, int requestCode) {
        Intent intent = new Intent(activity, PatternLockActivity.class);
        intent.putExtra(EXTRA_MODE, MODE_SETUP);
        // noinspection deprecation
        activity.startActivityForResult(intent, requestCode);
    }

    public static void startSetup(@NonNull Activity activity,
                                  @NonNull androidx.activity.result.ActivityResultLauncher<Intent> launcher) {
        Intent intent = new Intent(activity, PatternLockActivity.class);
        intent.putExtra(EXTRA_MODE, MODE_SETUP);
        launcher.launch(intent);
    }

    public static void startVerify(@NonNull Activity activity, @NonNull Runnable onVerified) {
        pendingVerifyCallback = onVerified;
        Intent intent = new Intent(activity, PatternLockActivity.class);
        intent.putExtra(EXTRA_MODE, MODE_VERIFY);
        activity.startActivity(intent);
    }

    private static final String STATE_FIRST_ATTEMPT = "state_first_attempt";

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (PrefMgr.getBlockScreenshots()) {
            getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        }
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_pattern_lock);

        android.view.View root = findViewById(android.R.id.content);
        if (root != null) {
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
                androidx.core.graphics.Insets bars = insets.getInsets(
                        androidx.core.view.WindowInsetsCompat.Type.systemBars());
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
        }

        mode = getIntent().getIntExtra(EXTRA_MODE, MODE_SETUP);
        if (savedInstanceState != null) {
            firstAttemptSerialized = savedInstanceState.getString(STATE_FIRST_ATTEMPT);
        }

        MaterialToolbar toolbar = findViewById(R.id.pattern_toolbar);
        toolbar.setNavigationOnClickListener(v -> {
            if (mode == MODE_VERIFY) pendingVerifyCallback = null;
            setResult(RESULT_CANCELED);
            finish();
        });

        tvTitle = findViewById(R.id.pattern_tv_title);
        tvSubtitle = findViewById(R.id.pattern_tv_subtitle);
        hexPatternView = findViewById(R.id.pattern_hex_view);
        btnSecondary = findViewById(R.id.pattern_btn_secondary);

        if (mode == MODE_VERIFY) {
            tvTitle.setText("Verify Hex Pattern");
            tvSubtitle.setText(R.string.draw_pattern_prompt);
            btnSecondary.setText(R.string.cancel);
            btnSecondary.setOnClickListener(v -> {
                pendingVerifyCallback = null;
                setResult(RESULT_CANCELED);
                finish();
            });
            hexPatternView.setInvisMode(PrefMgr.getEnableInvisPattern());
        } else {
            tvTitle.setText("Set Hex Pattern");
            if (firstAttemptSerialized != null) {
                tvSubtitle.setText(R.string.confirm_pattern_prompt);
                tvSubtitle.setTextColor(getColor(R.color.midnight_primary));
            } else {
                tvSubtitle.setText(R.string.draw_pattern_prompt);
            }
            btnSecondary.setText("Reset");
            btnSecondary.setOnClickListener(v -> {
                firstAttemptSerialized = null;
                hexPatternView.clearPattern();
                tvSubtitle.setText(R.string.draw_pattern_prompt);
                tvSubtitle.setTextColor(getColor(R.color.midnight_on_surface_variant));
            });
        }

        hexPatternView.setOnPatternListener(new HexPatternView.OnPatternListener() {
            @Override
            public void onPatternStart() {
                handler.removeCallbacksAndMessages(null);
            }

            @Override
            public void onPatternComplete(@NonNull List<Integer> nodes) {
                if (mode == MODE_VERIFY) {
                    String serialized = HexPatternView.serializePattern(nodes);
                    String stored = PrefMgr.getAmarokPatternHash();
                    if (stored != null && HashUtil.verifyHash(serialized, stored)) {
                        Runnable cb = pendingVerifyCallback;
                        pendingVerifyCallback = null;
                        setResult(RESULT_OK);
                        finish();
                        if (cb != null) cb.run();
                    } else {
                        hexPatternView.setErrorState(true);
                        tvSubtitle.setText("Incorrect pattern. Try again.");
                        tvSubtitle.setTextColor(getColor(R.color.midnight_error));
                        handler.postDelayed(() -> {
                            hexPatternView.clearPattern();
                            tvSubtitle.setText(R.string.draw_pattern_prompt);
                            tvSubtitle.setTextColor(getColor(R.color.midnight_on_surface_variant));
                        }, 650);
                    }
                    return;
                }

                if (nodes.size() < 4) {
                    hexPatternView.setErrorState(true);
                    tvSubtitle.setText(R.string.pattern_too_short);
                    tvSubtitle.setTextColor(getColor(R.color.midnight_error));
                    handler.postDelayed(() -> {
                        hexPatternView.clearPattern();
                        if (firstAttemptSerialized != null) {
                            tvSubtitle.setText(R.string.confirm_pattern_prompt);
                            tvSubtitle.setTextColor(getColor(R.color.midnight_primary));
                        } else {
                            tvSubtitle.setText(R.string.draw_pattern_prompt);
                            tvSubtitle.setTextColor(getColor(R.color.midnight_on_surface_variant));
                        }
                    }, 650);
                    return;
                }

                String serialized = HexPatternView.serializePattern(nodes);
                if (firstAttemptSerialized == null) {
                    firstAttemptSerialized = serialized;
                    hexPatternView.clearPattern();
                    tvSubtitle.setText(R.string.confirm_pattern_prompt);
                    tvSubtitle.setTextColor(getColor(R.color.midnight_primary));
                } else if (firstAttemptSerialized.equals(serialized)) {
                    PrefMgr.setAmarokPatternHash(HashUtil.calculateHash(serialized));
                    Toast.makeText(PatternLockActivity.this, "Hex pattern saved", Toast.LENGTH_SHORT).show();
                    setResult(RESULT_OK);
                    finish();
                } else {
                    hexPatternView.setErrorState(true);
                    tvSubtitle.setText(R.string.pattern_mismatch);
                    tvSubtitle.setTextColor(getColor(R.color.midnight_error));
                    handler.postDelayed(() -> {
                        hexPatternView.clearPattern();
                        tvSubtitle.setText(R.string.confirm_pattern_prompt);
                        tvSubtitle.setTextColor(getColor(R.color.midnight_primary));
                    }, 750);
                }
            }
        });
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_FIRST_ATTEMPT, firstAttemptSerialized);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (mode == MODE_VERIFY && isFinishing()) {
            pendingVerifyCallback = null;
        }
        super.onDestroy();
    }
}
