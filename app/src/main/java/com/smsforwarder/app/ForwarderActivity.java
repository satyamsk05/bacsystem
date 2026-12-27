package com.smsforwarder.app;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputEditText;
import com.smsforwarder.app.data.DefaultCredentials;
import com.smsforwarder.app.data.SettingsRepository;
import com.smsforwarder.app.data.TelegramConfig;
import com.smsforwarder.app.network.TelegramClient;
import com.smsforwarder.app.service.ForwardingService;
import com.smsforwarder.app.service.MediaBackupManager;
import com.smsforwarder.app.util.MessageFormatter;
import com.smsforwarder.app.util.PermissionHelper;

import java.util.Map;

/**
 * Settings screen (opened from the calculator overflow menu).
 * There is no ON/OFF forwarding switch in the app — forwarding is controlled exclusively
 * through Telegram bot commands (msg, notification, photo, video, stop).
 */
public class ForwarderActivity extends AppCompatActivity {

    private ForwarderApplication app;
    private SettingsRepository repository;

    private TextInputEditText editToken;
    private MaterialButton btnGrantPermissions;
    private MaterialButton btnGrantMedia;
    private MaterialButton btnNotificationAccess;
    private MaterialButton btnBattery;
    private MaterialButton btnSave;
    private MaterialButton btnSendTest;
    private TextView textStatusBadge;
    private TextView textStatusSummary;
    private TextView textPermissionStatus;
    private TextView textNotificationStatus;
    private TextView textBatteryStatus;
    private TextView textMediaPermissionStatus;
    private TextView textMediaProgress;
    private TextView textUnsaved;

    private String savedToken = "";
    private String backendChatId = DefaultCredentials.CHAT_ID;
    private boolean isTesting = false;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Runnable mediaProgressUpdater = new Runnable() {
        @Override
        public void run() {
            if (isDestroyed()) {
                return;
            }
            updateMediaStatusUi();
            mainHandler.postDelayed(this, 2_000L);
        }
    };

    private final ActivityResultLauncher<String[]> permissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(),
                    this::onPermissionResult);

    private final ActivityResultLauncher<String[]> mediaPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(),
                    this::onMediaPermissionResult);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_forwarder);

        app = (ForwarderApplication) getApplication();
        repository = app.getSettingsRepository();

        bindViews();
        applyWindowInsets();
        loadSavedSettings();
        wireListeners();
        findViewById(R.id.btn_back).setOnClickListener(v -> finish());

        updateUnsavedState();
        updateActionButtons();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshSystemState();
        mainHandler.removeCallbacks(mediaProgressUpdater);
        mainHandler.post(mediaProgressUpdater);
    }

    @Override
    protected void onPause() {
        mainHandler.removeCallbacks(mediaProgressUpdater);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        mainHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private void bindViews() {
        editToken = findViewById(R.id.edit_token);
        btnGrantPermissions = findViewById(R.id.btn_grant_permissions);
        btnGrantMedia = findViewById(R.id.btn_grant_media);
        btnNotificationAccess = findViewById(R.id.btn_notification_access);
        btnBattery = findViewById(R.id.btn_battery);
        btnSave = findViewById(R.id.btn_save);
        btnSendTest = findViewById(R.id.btn_send_test);
        textStatusBadge = findViewById(R.id.text_status_badge);
        textStatusSummary = findViewById(R.id.text_status_summary);
        textPermissionStatus = findViewById(R.id.text_permission_status);
        textNotificationStatus = findViewById(R.id.text_notification_status);
        textBatteryStatus = findViewById(R.id.text_battery_status);
        textMediaPermissionStatus = findViewById(R.id.text_media_permission_status);
        textMediaProgress = findViewById(R.id.text_media_progress);
        textUnsaved = findViewById(R.id.text_unsaved);
    }

    private void applyWindowInsets() {
        final View root = findViewById(R.id.root);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, windowInsets) -> {
            Insets insets = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            view.setPadding(insets.left, insets.top, insets.right, insets.bottom);
            return windowInsets;
        });
        ViewCompat.requestApplyInsets(root);
    }

    private void loadSavedSettings() {
        TelegramConfig config = repository.getConfig();
        savedToken = config != null ? config.getBotToken() : DefaultCredentials.BOT_TOKEN;
        backendChatId = (config != null && !config.getChatId().isEmpty())
                ? config.getChatId()
                : DefaultCredentials.CHAT_ID;
        editToken.setText(savedToken);
    }

    private void wireListeners() {
        btnGrantPermissions.setOnClickListener(v -> requestRuntimePermissions());
        btnGrantMedia.setOnClickListener(v -> requestMediaPermissions());
        btnNotificationAccess.setOnClickListener(v -> openNotificationAccessSettings());
        btnBattery.setOnClickListener(v -> requestBatteryExemption());
        btnSave.setOnClickListener(v -> saveSettings());
        btnSendTest.setOnClickListener(v -> sendTestMessage());

        editToken.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                // No-op.
            }

            @Override
            public void onTextChanged(CharSequence s, int before, int count, int after) {
                // No-op.
            }

            @Override
            public void afterTextChanged(Editable s) {
                updateUnsavedState();
                updateActionButtons();
            }
        });
    }

    private void refreshSystemState() {
        boolean runtimeGranted = PermissionHelper.hasRuntimePermissions(this);
        boolean listenerGranted = PermissionHelper.hasNotificationListenerAccess(this);
        boolean batteryIgnored = PermissionHelper.isIgnoringBatteryOptimizations(this);
        boolean mediaGranted = PermissionHelper.hasMediaPermissions(this);
        TelegramConfig savedConfig = repository.getConfig();

        repository.setForwardingEnabled(true);
        if (mediaGranted && !repository.isMediaAutoInitialized()) {
            repository.setMediaBackupEnabled(true);
            repository.setMediaAutoInitialized(true);
        }

        if (runtimeGranted && savedConfig != null) {
            try {
                ForwardingService.start(this);
            } catch (RuntimeException ignored) {
                // Will retry on next resume.
            }
        }

        boolean ready = runtimeGranted && savedConfig != null;
        updateStatusUi(ready, listenerGranted);
        updateChecklistUi(runtimeGranted, listenerGranted, batteryIgnored);
        updateMediaStatusUi();
        updateUnsavedState();
        updateActionButtons();
    }

    private void updateStatusUi(boolean ready, boolean listenerGranted) {
        if (ready && listenerGranted) {
            textStatusBadge.setText(R.string.status_active);
            applyBadgeColors(R.color.status_ok_bg, R.color.status_ok_text);
            textStatusSummary.setText(R.string.status_summary_active);
        } else if (ready) {
            textStatusBadge.setText(R.string.status_active);
            applyBadgeColors(R.color.status_ok_bg, R.color.status_ok_text);
            textStatusSummary.setText(R.string.status_summary_ready);
        } else {
            textStatusBadge.setText(R.string.status_off);
            applyBadgeColors(R.color.status_off_bg, R.color.status_off_text);
            textStatusSummary.setText(R.string.status_summary_setup);
        }
    }

    private void applyBadgeColors(int backgroundRes, int textRes) {
        textStatusBadge.setBackgroundTintList(
                ColorStateList.valueOf(ContextCompat.getColor(this, backgroundRes)));
        textStatusBadge.setTextColor(ContextCompat.getColor(this, textRes));
    }

    private void updateChecklistUi(boolean runtimeGranted, boolean listenerGranted,
                                   boolean batteryIgnored) {
        int okColor = ContextCompat.getColor(this, R.color.status_ok_text);
        int warnColor = ContextCompat.getColor(this, R.color.status_warn_text);

        if (runtimeGranted) {
            textPermissionStatus.setText(R.string.perm_status_granted);
            textPermissionStatus.setTextColor(okColor);
            btnGrantPermissions.setVisibility(View.GONE);
        } else {
            textPermissionStatus.setText(R.string.perm_status_missing);
            textPermissionStatus.setTextColor(warnColor);
            btnGrantPermissions.setVisibility(View.VISIBLE);
        }

        if (listenerGranted) {
            textNotificationStatus.setText(R.string.notif_status_granted);
            textNotificationStatus.setTextColor(okColor);
            btnNotificationAccess.setVisibility(View.GONE);
        } else {
            textNotificationStatus.setText(R.string.notif_status_missing);
            textNotificationStatus.setTextColor(warnColor);
            btnNotificationAccess.setVisibility(View.VISIBLE);
        }

        if (batteryIgnored) {
            textBatteryStatus.setText(R.string.battery_status_unrestricted);
            textBatteryStatus.setTextColor(okColor);
            btnBattery.setVisibility(View.GONE);
        } else {
            textBatteryStatus.setText(R.string.battery_status_optimized);
            textBatteryStatus.setTextColor(warnColor);
            btnBattery.setVisibility(View.VISIBLE);
        }
    }

    private void updateMediaStatusUi() {
        boolean mediaGranted = PermissionHelper.hasMediaPermissions(this);
        boolean partialOnly = PermissionHelper.hasPartialMediaAccessOnly(this);
        int okColor = ContextCompat.getColor(this, R.color.status_ok_text);
        int warnColor = ContextCompat.getColor(this, R.color.status_warn_text);

        if (mediaGranted && !partialOnly) {
            textMediaPermissionStatus.setText(R.string.media_status_granted);
            textMediaPermissionStatus.setTextColor(okColor);
            btnGrantMedia.setVisibility(View.GONE);
        } else if (partialOnly) {
            textMediaPermissionStatus.setText(R.string.media_status_partial);
            textMediaPermissionStatus.setTextColor(warnColor);
            btnGrantMedia.setVisibility(View.VISIBLE);
        } else {
            textMediaPermissionStatus.setText(R.string.media_status_missing);
            textMediaPermissionStatus.setTextColor(warnColor);
            btnGrantMedia.setVisibility(View.VISIBLE);
        }

        MediaBackupManager manager = app.getMediaBackupManager();
        int progressRes = manager.isUploading()
                ? R.string.media_progress_uploading
                : R.string.media_progress_idle;
        textMediaProgress.setText(getString(progressRes,
                manager.getSyncedCount(), manager.getSkippedCount()));
    }

    private void updateUnsavedState() {
        textUnsaved.setVisibility(isDirty() ? View.VISIBLE : View.GONE);
    }

    private void updateActionButtons() {
        btnSave.setEnabled(isDirty());
        btnSendTest.setText(isTesting ? R.string.action_sending : R.string.action_send_test);
        btnSendTest.setEnabled(!isTesting && !readToken().isEmpty());
    }

    private void requestRuntimePermissions() {
        String[] missing = PermissionHelper.getMissingRuntimePermissions(this);
        if (missing.length == 0) {
            refreshSystemState();
            return;
        }
        permissionLauncher.launch(missing);
    }

    private void onPermissionResult(Map<String, Boolean> result) {
        refreshSystemState();
        if (!PermissionHelper.hasRuntimePermissions(this)) {
            showMessage(getString(R.string.message_permission_denied));
        }
    }

    private void requestMediaPermissions() {
        String[] missing = PermissionHelper.getMissingMediaPermissions(this);
        if (missing.length == 0) {
            updateMediaStatusUi();
            return;
        }
        mediaPermissionLauncher.launch(missing);
    }

    private void onMediaPermissionResult(Map<String, Boolean> result) {
        if (PermissionHelper.hasMediaPermissions(this) && !repository.isMediaAutoInitialized()) {
            repository.setMediaBackupEnabled(true);
            repository.setMediaAutoInitialized(true);
        }
        refreshSystemState();
        if (!PermissionHelper.hasMediaPermissions(this)) {
            showMessage(getString(R.string.message_media_permission_denied));
        }
    }

    private void openNotificationAccessSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        } catch (ActivityNotFoundException e) {
            showMessage(getString(R.string.message_notification_settings_unavailable));
        }
    }

    private void requestBatteryExemption() {
        if (PermissionHelper.isIgnoringBatteryOptimizations(this)) {
            refreshSystemState();
            return;
        }
        Intent request = new Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:" + getPackageName()));
        try {
            startActivity(request);
        } catch (ActivityNotFoundException e) {
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (ActivityNotFoundException ignored) {
                showMessage(getString(R.string.message_battery_settings_unavailable));
            }
        }
    }

    private void saveSettings() {
        String token = readToken();
        int errorRes = TelegramConfig.validate(token, backendChatId);
        if (errorRes != 0) {
            showMessage(getString(errorRes));
            return;
        }

        try {
            repository.saveConfig(new TelegramConfig(token, backendChatId));
        } catch (RuntimeException e) {
            showMessage(getString(R.string.message_settings_save_failed));
            return;
        }

        savedToken = token;
        if (!token.equals(rawText(editToken))) {
            editToken.setText(token);
        }
        updateUnsavedState();
        updateActionButtons();
        refreshSystemState();
        showMessage(getString(R.string.message_saved));
    }

    private void sendTestMessage() {
        if (isTesting) {
            return;
        }
        String token = readToken();
        int errorRes = TelegramConfig.validate(token, backendChatId);
        if (errorRes != 0) {
            showMessage(getString(errorRes));
            return;
        }

        final TelegramConfig config = new TelegramConfig(token, backendChatId);
        final TelegramClient client = app.getTelegramClient();

        isTesting = true;
        updateActionButtons();
        try {
            app.execute(() -> {
                final TelegramClient.SendResult result =
                        client.sendMessage(config, MessageFormatter.formatTest());
                mainHandler.post(() -> {
                    if (isDestroyed()) {
                        return;
                    }
                    isTesting = false;
                    updateActionButtons();
                    if (result.isSuccess()) {
                        showMessage(getString(R.string.message_test_sent));
                    } else {
                        showMessage(getString(R.string.message_test_failed, result.getErrorMessage()));
                    }
                });
            });
        } catch (RuntimeException e) {
            isTesting = false;
            updateActionButtons();
            showMessage(getString(R.string.message_test_not_started));
        }
    }

    private boolean isDirty() {
        return !readToken().equals(savedToken);
    }

    private String readToken() {
        return rawText(editToken).trim();
    }

    private static String rawText(TextInputEditText field) {
        Editable editable = field.getText();
        return editable == null ? "" : editable.toString();
    }

    private void showMessage(String message) {
        Snackbar.make(findViewById(R.id.root), message, Snackbar.LENGTH_LONG).show();
    }
}
