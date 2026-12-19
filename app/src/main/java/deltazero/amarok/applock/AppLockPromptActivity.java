package deltazero.amarok.applock;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.WindowManager;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.button.MaterialButton;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import deltazero.amarok.PrefMgr;
import deltazero.amarok.R;
import deltazero.amarok.ui.SetPasswordFragment;
import deltazero.amarok.ui.views.HexPatternView;
import deltazero.amarok.utils.AppExecutors;
import deltazero.amarok.utils.HashUtil;

/**
 * Per-app configurable Midnight Violet M3 lock screen supporting 6-digit PIN,
 * 7-node Hex Pattern, and optional BiometricPrompt.
 */
public class AppLockPromptActivity extends AppCompatActivity {
    public static final String EXTRA_TARGET_PACKAGE = "extra_target_package";

    private String targetPackage;
    private PerAppLockRule appRule;

    private ImageView ivAppIcon;
    private TextView tvAppName;
    private TextView tvSubtitle;
    private View modeToggleCard;
    private MaterialButton btnModePin;
    private MaterialButton btnModePattern;
    private View dotsContainer;
    private View[] dots;
    private GridLayout keypad;
    private HexPatternView hexPatternView;
    private MaterialButton btnBioKey;
    private MaterialButton btnPatternBio;

    private BiometricPrompt biometricPrompt;
    private BiometricPrompt.PromptInfo promptInfo;
    private volatile boolean unlocked = false;
    private boolean patternMode = false;
    private boolean biometricCapable = false;
    private final StringBuilder pinBuffer = new StringBuilder();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final AtomicLong verifyGeneration = new AtomicLong(0);

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_applock_prompt);

        View root = findViewById(R.id.applock_prompt_root);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        ivAppIcon = findViewById(R.id.applock_prompt_iv_icon);
        tvAppName = findViewById(R.id.applock_prompt_tv_app_name);
        tvSubtitle = findViewById(R.id.applock_prompt_tv_subtitle);
        modeToggleCard = findViewById(R.id.applock_prompt_mode_toggle_card);
        btnModePin = findViewById(R.id.applock_prompt_btn_mode_pin);
        btnModePattern = findViewById(R.id.applock_prompt_btn_mode_pattern);
        dotsContainer = findViewById(R.id.applock_prompt_dots_container);
        keypad = findViewById(R.id.applock_prompt_keypad);
        hexPatternView = findViewById(R.id.applock_prompt_hex_pattern);
        btnBioKey = findViewById(R.id.al_key_bio);
        btnPatternBio = findViewById(R.id.applock_prompt_btn_pattern_bio);

        dots = new View[]{
                findViewById(R.id.applock_dot_0),
                findViewById(R.id.applock_dot_1),
                findViewById(R.id.applock_dot_2),
                findViewById(R.id.applock_dot_3),
                findViewById(R.id.applock_dot_4),
                findViewById(R.id.applock_dot_5)
        };

        setupKeypad();
        setupPattern();

        btnModePin.setOnClickListener(v -> {
            if (patternMode) {
                patternMode = false;
                applyModeUi();
            }
        });
        btnModePattern.setOnClickListener(v -> {
            if (!patternMode) {
                patternMode = true;
                applyModeUi();
            }
        });
        btnPatternBio.setOnClickListener(v -> triggerBiometric());
        findViewById(R.id.applock_prompt_btn_cancel).setOnClickListener(v -> navigateHome());

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                navigateHome();
            }
        });

        if (!bindTargetIntent(getIntent())) {
            finish();
        }
    }

    @Override
    protected void onNewIntent(@NonNull Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (!bindTargetIntent(intent)) {
            finish();
        }
    }

    private boolean bindTargetIntent(@Nullable Intent intent) {
        String newPkg = intent != null ? intent.getStringExtra(EXTRA_TARGET_PACKAGE) : null;
        if (newPkg == null || newPkg.isEmpty()) {
            return false;
        }
        if (targetPackage != null && !targetPackage.equals(newPkg) && !unlocked) {
            AppLockManager.clearPendingPrompt(targetPackage);
        }

        verifyGeneration.incrementAndGet();
        handler.removeCallbacksAndMessages(null);
        unlocked = false;
        targetPackage = newPkg;
        appRule = PrefMgr.getPerAppLockRule(targetPackage);

        if (appRule.blurPreview || PrefMgr.getBlockScreenshots()) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }

        ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        if (am != null) {
            List<ActivityManager.AppTask> tasks = am.getAppTasks();
            if (!tasks.isEmpty()) {
                tasks.get(0).setExcludeFromRecents(appRule.hideFromRecents);
            }
        }

        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo appInfo = pm.getApplicationInfo(targetPackage, 0);
            tvAppName.setText(pm.getApplicationLabel(appInfo));
            Drawable icon = pm.getApplicationIcon(appInfo);
            ivAppIcon.setImageDrawable(icon);
        } catch (Exception e) {
            tvAppName.setText(targetPackage);
            ivAppIcon.setImageResource(R.drawable.lock_black_24dp);
        }

        boolean hasPattern = PrefMgr.getAmarokPatternHash() != null;
        boolean hasPin = PrefMgr.getAmarokPassword() != null;
        if (PerAppLockRule.METHOD_PATTERN.equals(appRule.method) && hasPattern) {
            patternMode = true;
        } else if (PerAppLockRule.METHOD_PIN.equals(appRule.method) && hasPin) {
            patternMode = false;
        } else {
            patternMode = hasPattern && !hasPin;
        }

        modeToggleCard.setVisibility(hasPattern && hasPin ? View.VISIBLE : View.GONE);

        biometricCapable = (PrefMgr.isAppLockBiometricEnabled()
                || PerAppLockRule.METHOD_BIOMETRIC.equals(appRule.method))
                && BiometricManager.from(this).canAuthenticate(
                        BiometricManager.Authenticators.BIOMETRIC_WEAK)
                == BiometricManager.BIOMETRIC_SUCCESS;

        if (biometricCapable) {
            btnBioKey.setVisibility(View.VISIBLE);
            setupBiometrics();
            btnBioKey.setOnClickListener(v -> triggerBiometric());
            triggerBiometric();
        } else {
            btnBioKey.setVisibility(View.INVISIBLE);
            btnBioKey.setOnClickListener(null);
        }

        applyModeUi();
        return true;
    }

    private void applyModeUi() {
        handler.removeCallbacksAndMessages(null);
        verifyGeneration.incrementAndGet();
        pinBuffer.setLength(0);
        updateDots(false);
        hexPatternView.clearPattern();

        int activeBg = getColor(R.color.midnight_primary_container);
        int activeText = getColor(R.color.midnight_on_primary_container);
        int inactiveBg = getColor(android.R.color.transparent);
        int inactiveText = getColor(R.color.midnight_on_surface_variant);

        btnModePin.setBackgroundTintList(ColorStateList.valueOf(patternMode ? inactiveBg : activeBg));
        btnModePin.setTextColor(patternMode ? inactiveText : activeText);
        btnModePattern.setBackgroundTintList(ColorStateList.valueOf(patternMode ? activeBg : inactiveBg));
        btnModePattern.setTextColor(patternMode ? activeText : inactiveText);

        if (patternMode) {
            dotsContainer.setVisibility(View.GONE);
            keypad.setVisibility(View.GONE);
            hexPatternView.setVisibility(View.VISIBLE);
            btnPatternBio.setVisibility(biometricCapable ? View.VISIBLE : View.GONE);
            tvSubtitle.setText(PrefMgr.getEnableInvisPattern()
                    ? "Invisible pattern enabled"
                    : "Draw Hex Pattern to unlock");
            tvSubtitle.setTextColor(getColor(R.color.midnight_on_surface_variant));
        } else {
            dotsContainer.setVisibility(View.VISIBLE);
            keypad.setVisibility(View.VISIBLE);
            hexPatternView.setVisibility(View.GONE);
            btnPatternBio.setVisibility(View.GONE);
            tvSubtitle.setText("Enter your 6-digit PIN");
            tvSubtitle.setTextColor(getColor(R.color.midnight_on_surface_variant));
        }
    }

    private void setupKeypad() {
        int[] keyIds = {
                R.id.al_key_0, R.id.al_key_1, R.id.al_key_2,
                R.id.al_key_3, R.id.al_key_4, R.id.al_key_5,
                R.id.al_key_6, R.id.al_key_7, R.id.al_key_8, R.id.al_key_9
        };
        for (int d = 0; d < keyIds.length; d++) {
            final String dStr = String.valueOf(d);
            findViewById(keyIds[d]).setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                if (!unlocked && pinBuffer.length() < SetPasswordFragment.PIN_LENGTH) {
                    pinBuffer.append(dStr);
                    updateDots(false);
                    if (pinBuffer.length() == SetPasswordFragment.PIN_LENGTH) {
                        verifySixDigitPin();
                    }
                }
            });
        }
        findViewById(R.id.al_key_backspace).setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            if (!unlocked && pinBuffer.length() > 0) {
                verifyGeneration.incrementAndGet();
                pinBuffer.deleteCharAt(pinBuffer.length() - 1);
                updateDots(false);
            }
        });
    }

    private void verifySixDigitPin() {
        if (unlocked || appRule == null) return;
        final String entered = pinBuffer.toString();
        final long gen = verifyGeneration.incrementAndGet();

        final String storedHash = PrefMgr.getAmarokPassword();
        if (storedHash == null) {
            if (!PrefMgr.hasAnyVaultLockConfigured()) {
                onUnlockSuccess();
            } else {
                tvSubtitle.setText("Switch to Pattern or use Biometrics");
                tvSubtitle.setTextColor(getColor(R.color.midnight_error));
                pinBuffer.setLength(0);
                updateDots(true);
            }
            return;
        }

        AppExecutors.io().execute(() -> {
            if (unlocked || gen != verifyGeneration.get()) return;
            boolean ok = HashUtil.verifyHash(entered, storedHash);
            if (ok && HashUtil.isLegacyHash(storedHash)) {
                PrefMgr.setAmarokPassword(HashUtil.calculateHash(entered));
            }
            AppExecutors.postToMain(() -> {
                if (isFinishing() || isDestroyed() || unlocked || gen != verifyGeneration.get()) return;
                if (ok) {
                    onUnlockSuccess();
                } else {
                    updateDots(true);
                    shakeView(dotsContainer);
                    dotsContainer.performHapticFeedback(HapticFeedbackConstants.REJECT);
                    tvSubtitle.setText(R.string.password_incorrect);
                    tvSubtitle.setTextColor(getColor(R.color.midnight_error));
                    handler.postDelayed(() -> {
                        if (isFinishing() || isDestroyed() || unlocked) return;
                        pinBuffer.setLength(0);
                        updateDots(false);
                        tvSubtitle.setText("Enter your 6-digit PIN");
                        tvSubtitle.setTextColor(getColor(R.color.midnight_on_surface_variant));
                    }, 600);
                }
            });
        });
    }

    private void updateDots(boolean error) {
        int filled = getColor(error ? R.color.midnight_error : R.color.midnight_primary);
        int empty = getColor(R.color.midnight_outline_variant);
        for (int i = 0; i < dots.length; i++) {
            boolean on = i < pinBuffer.length();
            dots[i].setBackgroundTintList(ColorStateList.valueOf(on ? filled : empty));
            float targetScale = on ? 1.18f : 0.85f;
            dots[i].animate().scaleX(targetScale).scaleY(targetScale).setDuration(110).start();
        }
    }

    private void shakeView(@NonNull View target) {
        target.animate().cancel();
        target.setTranslationX(0f);
        target.animate()
                .translationX(-18f).setDuration(45)
                .withEndAction(() -> target.animate()
                        .translationX(18f).setDuration(60)
                        .withEndAction(() -> target.animate()
                                .translationX(-10f).setDuration(55)
                                .withEndAction(() -> target.animate()
                                        .translationX(0f).setDuration(50)
                                        .start())
                                .start())
                        .start())
                .start();
    }

    private void setupPattern() {
        hexPatternView.setInvisMode(PrefMgr.getEnableInvisPattern());
        hexPatternView.setOnPatternListener(new HexPatternView.OnPatternListener() {
            @Override
            public void onPatternStart() {
                handler.removeCallbacksAndMessages(null);
            }

            @Override
            public void onPatternComplete(@NonNull List<Integer> nodes) {
                if (unlocked) return;
                final String serialized = HexPatternView.serializePattern(nodes);
                final String stored = PrefMgr.getAmarokPatternHash();
                final long gen = verifyGeneration.incrementAndGet();
                AppExecutors.io().execute(() -> {
                    boolean ok = stored != null && HashUtil.verifyHash(serialized, stored);
                    AppExecutors.postToMain(() -> {
                        if (isFinishing() || isDestroyed() || unlocked || gen != verifyGeneration.get()) return;
                        if (ok) {
                            onUnlockSuccess();
                        } else {
                            hexPatternView.setErrorState(true);
                            hexPatternView.performHapticFeedback(HapticFeedbackConstants.REJECT);
                            tvSubtitle.setText(stored == null ? "No pattern configured" : "Incorrect pattern. Try again.");
                            tvSubtitle.setTextColor(getColor(R.color.midnight_error));
                            handler.postDelayed(() -> {
                                if (isFinishing() || isDestroyed() || unlocked) return;
                                hexPatternView.clearPattern();
                                tvSubtitle.setText(PrefMgr.getEnableInvisPattern()
                                        ? "Invisible pattern enabled"
                                        : "Draw Hex Pattern to unlock");
                                tvSubtitle.setTextColor(getColor(R.color.midnight_on_surface_variant));
                            }, 600);
                        }
                    });
                });
            }
        });
    }

    private void setupBiometrics() {
        biometricPrompt = new BiometricPrompt(
                this,
                ContextCompat.getMainExecutor(this),
                new BiometricPrompt.AuthenticationCallback() {
                    @Override
                    public void onAuthenticationSucceeded(@NonNull BiometricPrompt.AuthenticationResult result) {
                        onUnlockSuccess();
                    }

                    @Override
                    public void onAuthenticationError(int errorCode, @NonNull CharSequence errString) {
                        // Fall back quietly
                    }
                }
        );
        promptInfo = new BiometricPrompt.PromptInfo.Builder()
                .setTitle("Unlock Protected App")
                .setSubtitle("Verify your identity to continue")
                .setNegativeButtonText("Use PIN / Pattern")
                .build();
    }

    private void triggerBiometric() {
        if (biometricPrompt != null && promptInfo != null) {
            biometricPrompt.authenticate(promptInfo);
        }
    }

    private void onUnlockSuccess() {
        if (unlocked) return;
        unlocked = true;
        verifyGeneration.incrementAndGet();
        AppLockManager.markPackageUnlocked(targetPackage);
        finish();
    }

    private void navigateHome() {
        AppLockManager.onPromptDismissedHome();
        Intent home = new Intent(Intent.ACTION_MAIN);
        home.addCategory(Intent.CATEGORY_HOME);
        home.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(home);
        finish();
    }

    @Override
    protected void onDestroy() {
        verifyGeneration.incrementAndGet();
        handler.removeCallbacksAndMessages(null);
        if (!unlocked) {
            AppLockManager.clearPendingPrompt(targetPackage);
        }
        super.onDestroy();
    }
}
