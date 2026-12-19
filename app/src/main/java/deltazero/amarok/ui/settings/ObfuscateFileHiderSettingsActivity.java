package deltazero.amarok.ui.settings;

import android.os.Bundle;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.materialswitch.MaterialSwitch;

import deltazero.amarok.AmarokActivity;
import deltazero.amarok.PrefMgr;
import deltazero.amarok.R;

public class ObfuscateFileHiderSettingsActivity extends AmarokActivity {

    private MaterialSwitch swObfuscateFileHeader, swObfuscateTextFile, swObfuscateTextFileEnhanced;
    private MaterialCardView cardObfuscateHeader, cardObfuscateText, cardObfuscateTextEnhanced;
    private MaterialToolbar tbToolBar;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_obfuscate_filehider_settings);
        applyEdgeToEdgeInsets(findViewById(android.R.id.content));

        swObfuscateFileHeader = findViewById(R.id.switch_filehider_sw_obfuscate_header);
        swObfuscateTextFile = findViewById(R.id.switch_filehider_sw_obfuscate_text);
        swObfuscateTextFileEnhanced = findViewById(R.id.switch_filehider_sw_obfuscate_text_enhanced);
        cardObfuscateHeader = findViewById(R.id.switch_filehider_card_obfuscate_header);
        cardObfuscateText = findViewById(R.id.switch_filehider_card_obfuscate_text);
        cardObfuscateTextEnhanced = findViewById(R.id.switch_filehider_card_obfuscate_text_enhanced);
        tbToolBar = findViewById(R.id.switch_filehider_tb_toolbar);

        // Init UI
        swObfuscateFileHeader.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (!buttonView.isPressed()) return;
            PrefMgr.setEnableObfuscateFileHeader(isChecked);
            if (!isChecked) {
                PrefMgr.setEnableObfuscateTextFile(false);
                PrefMgr.setEnableObfuscateTextFileEnhanced(false);
            }
            updateUI();
        });
        swObfuscateTextFile.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (!buttonView.isPressed()) return;
            PrefMgr.setEnableObfuscateTextFile(isChecked);
            if (!isChecked) {
                PrefMgr.setEnableObfuscateTextFileEnhanced(false);
            }
            updateUI();
        });
        swObfuscateTextFileEnhanced.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (!buttonView.isPressed()) return;
            PrefMgr.setEnableObfuscateTextFileEnhanced(isChecked);
            updateUI();
        });

        // Make whole cards clickable for better usability
        if (cardObfuscateHeader != null) {
            cardObfuscateHeader.setOnClickListener(v -> swObfuscateFileHeader.toggle());
        }
        if (cardObfuscateText != null) {
            cardObfuscateText.setOnClickListener(v -> {
                if (swObfuscateTextFile.isEnabled()) swObfuscateTextFile.toggle();
            });
        }
        if (cardObfuscateTextEnhanced != null) {
            cardObfuscateTextEnhanced.setOnClickListener(v -> {
                if (swObfuscateTextFileEnhanced.isEnabled()) swObfuscateTextFileEnhanced.toggle();
            });
        }

        // Enable back button
        tbToolBar.setNavigationOnClickListener(v -> finish());

        // Update UI
        updateUI();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateUI();
    }

    private void updateUI() {
        boolean headerEnabled = PrefMgr.getEnableObfuscateFileHeader();
        boolean textEnabled = PrefMgr.getEnableObfuscateTextFile();
        boolean textEnhancedEnabled = PrefMgr.getEnableObfuscateTextFileEnhanced();

        swObfuscateFileHeader.setChecked(headerEnabled);
        swObfuscateTextFile.setChecked(textEnabled);
        swObfuscateTextFileEnhanced.setChecked(textEnhancedEnabled);

        boolean textAvailable = headerEnabled;
        boolean textEnhancedAvailable = headerEnabled && textEnabled;

        swObfuscateTextFile.setEnabled(textAvailable);
        swObfuscateTextFileEnhanced.setEnabled(textEnhancedAvailable);

        if (cardObfuscateText != null) {
            cardObfuscateText.setEnabled(textAvailable);
            cardObfuscateText.setAlpha(textAvailable ? 1.0f : 0.45f);
        }
        if (cardObfuscateTextEnhanced != null) {
            cardObfuscateTextEnhanced.setEnabled(textEnhancedAvailable);
            cardObfuscateTextEnhanced.setAlpha(textEnhancedAvailable ? 1.0f : 0.45f);
        }
    }
}