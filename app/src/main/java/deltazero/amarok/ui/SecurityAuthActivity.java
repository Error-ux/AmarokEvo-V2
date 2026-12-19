package deltazero.amarok.ui;

import android.content.res.ColorStateList;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.GridLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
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
import deltazero.amarok.ui.views.HexPatternView;
import deltazero.amarok.utils.AppExecutors;
import deltazero.amarok.utils.HashUtil;
import deltazero.amarok.utils.SecurityUtil;

public class SecurityAuthActivity extends AppCompatActivity {

    public enum AuthOutcome {
        MASTER,
        DECOY,
        DURESS
    }

    private BiometricPrompt biometricPrompt;
    private BiometricPrompt.PromptInfo biometricPromptInfo;

    private TextView tvTitle, tvSubtitle;
    private View modeToggleCard;
    private View dotsContainer;
    private View[] dots;
    private GridLayout pinKeypad;
    private HexPatternView hexPatternView;
    private MaterialButton btnModePin, btnModePattern, btnBioKey, btnPatternBio;

    private final StringBuilder pinBuffer = new StringBuilder();
    private boolean isPatternMode = false;
    private boolean bioReady = false;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final AtomicLong verifyGeneration = new AtomicLong(0);
    private volatile boolean authCompleted = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0);
        } else {
            overridePendingTransition(0, 0);
        }

        super.onCreate(savedInstanceState);
        if (PrefMgr.getBlockScreenshots()) {
            getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        }
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_security_auth);

        View root = findViewById(R.id.auth_root);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        tvTitle = findViewById(R.id.auth_tv_title);
        tvSubtitle = findViewById(R.id.auth_tv_subtitle);
        modeToggleCard = findViewById(R.id.auth_mode_toggle_card);
        btnModePin = findViewById(R.id.auth_btn_mode_pin);
        btnModePattern = findViewById(R.id.auth_btn_mode_pattern);
        dotsContainer = findViewById(R.id.auth_dots_container);
        pinKeypad = findViewById(R.id.auth_pin_keypad);
        hexPatternView = findViewById(R.id.auth_hex_pattern);
        btnBioKey = findViewById(R.id.auth_key_bio);
        btnPatternBio = findViewById(R.id.auth_btn_pattern_bio);

        dots = new View[]{
                findViewById(R.id.auth_dot_0),
                findViewById(R.id.auth_dot_1),
                findViewById(R.id.auth_dot_2),
                findViewById(R.id.auth_dot_3),
                findViewById(R.id.auth_dot_4),
                findViewById(R.id.auth_dot_5)
        };

        setupPinKeypad();
        setupHexPattern();
        setupBiometrics();

        boolean hasPattern = PrefMgr.getAmarokPatternHash() != null;
        boolean hasPin = PrefMgr.getAmarokPassword() != null || PrefMgr.getDecoyPasscode() != null;

        isPatternMode = hasPattern && !hasPin;
        modeToggleCard.setVisibility(hasPattern && hasPin ? View.VISIBLE : View.GONE);

        btnModePin.setOnClickListener(v -> {
            if (isPatternMode) {
                isPatternMode = false;
                applyModeUi();
            }
        });
        btnModePattern.setOnClickListener(v -> {
            if (!isPatternMode) {
                isPatternMode = true;
                applyModeUi();
            }
        });
        btnPatternBio.setOnClickListener(v -> biometricAuthenticate());

        applyModeUi();

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                onFail();
            }
        });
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

        btnModePin.setBackgroundTintList(ColorStateList.valueOf(isPatternMode ? inactiveBg : activeBg));
        btnModePin.setTextColor(isPatternMode ? inactiveText : activeText);
        btnModePattern.setBackgroundTintList(ColorStateList.valueOf(isPatternMode ? activeBg : inactiveBg));
        btnModePattern.setTextColor(isPatternMode ? activeText : inactiveText);

        if (isPatternMode) {
            dotsContainer.setVisibility(View.GONE);
            pinKeypad.setVisibility(View.GONE);
            hexPatternView.setVisibility(View.VISIBLE);
            btnPatternBio.setVisibility(bioReady ? View.VISIBLE : View.GONE);
            tvTitle.setText(R.string.pattern_lock);
            tvSubtitle.setText(PrefMgr.getEnableInvisPattern()
                    ? "Invisible pattern enabled"
                    : getString(R.string.draw_pattern_prompt));
            tvSubtitle.setTextColor(getColor(R.color.midnight_on_surface_variant));
        } else {
            dotsContainer.setVisibility(View.VISIBLE);
            pinKeypad.setVisibility(View.VISIBLE);
            hexPatternView.setVisibility(View.GONE);
            btnPatternBio.setVisibility(View.GONE);
            tvTitle.setText("Unlock AmarokEvo");
            tvSubtitle.setText("Enter your 6-digit PIN");
            tvSubtitle.setTextColor(getColor(R.color.midnight_on_surface_variant));
        }
    }

    private void setupPinKeypad() {
        int[] keyIds = {
                R.id.auth_key_0, R.id.auth_key_1, R.id.auth_key_2,
                R.id.auth_key_3, R.id.auth_key_4, R.id.auth_key_5,
                R.id.auth_key_6, R.id.auth_key_7, R.id.auth_key_8, R.id.auth_key_9
        };
        for (int digit = 0; digit < keyIds.length; digit++) {
            final String dStr = String.valueOf(digit);
            findViewById(keyIds[digit]).setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                onDigitPressed(dStr);
            });
        }
        findViewById(R.id.auth_key_backspace).setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            if (pinBuffer.length() > 0) {
                verifyGeneration.incrementAndGet();
                pinBuffer.deleteCharAt(pinBuffer.length() - 1);
                updateDots(false);
            }
        });
        btnBioKey.setOnClickListener(v -> biometricAuthenticate());
    }

    private void onDigitPressed(String d) {
        if (authCompleted || pinBuffer.length() >= SetPasswordFragment.PIN_LENGTH) return;
        pinBuffer.append(d);
        updateDots(false);
        if (pinBuffer.length() == SetPasswordFragment.PIN_LENGTH) {
            verifySixDigitPin();
        }
    }

    private void verifySixDigitPin() {
        if (authCompleted) return;
        final String entered = pinBuffer.toString();
        final long gen = verifyGeneration.incrementAndGet();

        final String duressHash = PrefMgr.getDuressPasscode();
        final String decoyHash = PrefMgr.getDecoyPasscode();
        final String passwordHash = PrefMgr.getAmarokPassword();

        AppExecutors.io().execute(() -> {
            if (authCompleted || gen != verifyGeneration.get()) return;

            if (duressHash != null && HashUtil.verifyHash(entered, duressHash)) {
                AppExecutors.postToMain(() -> {
                    if (isFinishing() || isDestroyed() || authCompleted || gen != verifyGeneration.get()) return;
                    authCompleted = true;
                    PrefMgr.executeWipe(this);
                    Toast.makeText(this, "Vault wiped successfully", Toast.LENGTH_LONG).show();
                    onAuthSuccess(AuthOutcome.DURESS);
                });
                return;
            }

            if (authCompleted || gen != verifyGeneration.get()) return;

            if (decoyHash != null && HashUtil.verifyHash(entered, decoyHash)) {
                if (HashUtil.isLegacyHash(decoyHash)) {
                    PrefMgr.setDecoyPasscode(HashUtil.calculateHash(entered));
                }
                AppExecutors.postToMain(() -> {
                    if (isFinishing() || isDestroyed() || authCompleted || gen != verifyGeneration.get()) return;
                    authCompleted = true;
                    SecurityUtil.setDecoyMode(true);
                    onAuthSuccess(AuthOutcome.DECOY);
                });
                return;
            }

            if (authCompleted || gen != verifyGeneration.get()) return;

            if (passwordHash != null && HashUtil.verifyHash(entered, passwordHash)) {
                if (HashUtil.isLegacyHash(passwordHash)) {
                    PrefMgr.setAmarokPassword(HashUtil.calculateHash(entered));
                }
                AppExecutors.postToMain(() -> {
                    if (isFinishing() || isDestroyed() || authCompleted || gen != verifyGeneration.get()) return;
                    authCompleted = true;
                    SecurityUtil.setDecoyMode(false);
                    onSuccess();
                });
                return;
            }

            AppExecutors.postToMain(() -> {
                if (isFinishing() || isDestroyed() || authCompleted || gen != verifyGeneration.get()) return;
                updateDots(true);
                shakeView(dotsContainer);
                dotsContainer.performHapticFeedback(HapticFeedbackConstants.REJECT);
                tvSubtitle.setText(R.string.password_incorrect);
                tvSubtitle.setTextColor(getColor(R.color.midnight_error));
                handler.postDelayed(() -> {
                    if (isFinishing() || isDestroyed() || authCompleted) return;
                    pinBuffer.setLength(0);
                    updateDots(false);
                    tvSubtitle.setText("Enter your 6-digit PIN");
                    tvSubtitle.setTextColor(getColor(R.color.midnight_on_surface_variant));
                }, 600);
            });
        });
    }

    private void updateDots(boolean error) {
        int filledColor = getColor(error ? R.color.midnight_error : R.color.midnight_primary);
        int emptyColor = getColor(R.color.midnight_outline_variant);
        for (int i = 0; i < dots.length; i++) {
            boolean filled = i < pinBuffer.length();
            dots[i].setBackgroundTintList(ColorStateList.valueOf(filled ? filledColor : emptyColor));
            float targetScale = filled ? 1.18f : 0.85f;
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

    private void setupHexPattern() {
        hexPatternView.setInvisMode(PrefMgr.getEnableInvisPattern());
        hexPatternView.setOnPatternListener(new HexPatternView.OnPatternListener() {
            @Override
            public void onPatternStart() {
                handler.removeCallbacksAndMessages(null);
            }

            @Override
            public void onPatternComplete(@NonNull List<Integer> nodes) {
                if (authCompleted) return;
                final String serialized = HexPatternView.serializePattern(nodes);
                final String stored = PrefMgr.getAmarokPatternHash();
                final long gen = verifyGeneration.incrementAndGet();
                AppExecutors.io().execute(() -> {
                    boolean ok = stored != null && HashUtil.verifyHash(serialized, stored);
                    AppExecutors.postToMain(() -> {
                        if (isFinishing() || isDestroyed() || authCompleted || gen != verifyGeneration.get()) return;
                        if (ok) {
                            authCompleted = true;
                            SecurityUtil.setDecoyMode(false);
                            onSuccess();
                        } else {
                            hexPatternView.setErrorState(true);
                            hexPatternView.performHapticFeedback(HapticFeedbackConstants.REJECT);
                            tvSubtitle.setText("Incorrect pattern. Try again.");
                            tvSubtitle.setTextColor(getColor(R.color.midnight_error));
                            handler.postDelayed(() -> {
                                if (isFinishing() || isDestroyed() || authCompleted) return;
                                hexPatternView.clearPattern();
                                tvSubtitle.setText(PrefMgr.getEnableInvisPattern()
                                        ? "Invisible pattern enabled"
                                        : getString(R.string.draw_pattern_prompt));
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
                    public void onAuthenticationError(int errorCode, @NonNull CharSequence errString) {
                        // Fall back quietly to 6-digit PIN / pattern entry
                    }

                    @Override
                    public void onAuthenticationSucceeded(@NonNull BiometricPrompt.AuthenticationResult result) {
                        authCompleted = true;
                        SecurityUtil.setDecoyMode(false);
                        onSuccess();
                    }
                });

        biometricPromptInfo = new BiometricPrompt.PromptInfo.Builder()
                .setTitle(getString(R.string.unlock_required))
                .setNegativeButtonText(getString(R.string.cancel))
                .build();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!SecurityUtil.isUnlockRequired()) {
            finish();
            return;
        }
        bioReady = PrefMgr.getEnableAmarokBiometricAuth()
                && BiometricManager.from(this).canAuthenticate(
                        BiometricManager.Authenticators.BIOMETRIC_WEAK)
                == BiometricManager.BIOMETRIC_SUCCESS;
        btnBioKey.setVisibility(bioReady ? View.VISIBLE : View.INVISIBLE);
        btnPatternBio.setVisibility(bioReady && isPatternMode ? View.VISIBLE : View.GONE);
        if (bioReady) {
            biometricAuthenticate();
        }
    }

    protected void onAuthSuccess(AuthOutcome outcome) {
        finishUnlock();
    }

    protected void onSuccess() {
        onAuthSuccess(SecurityUtil.isDecoyMode() ? AuthOutcome.DECOY : AuthOutcome.MASTER);
    }

    protected final void finishUnlock() {
        SecurityUtil.unlock();
        finish();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, android.R.anim.fade_out);
        } else {
            overridePendingTransition(0, android.R.anim.fade_out);
        }
    }

    protected void onFail() {
        finishAffinity();
    }

    private void biometricAuthenticate() {
        if (biometricPrompt != null && biometricPromptInfo != null) {
            biometricPrompt.authenticate(biometricPromptInfo);
        }
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}