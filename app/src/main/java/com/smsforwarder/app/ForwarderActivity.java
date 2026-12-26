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
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputEditText;
import com.smsforwarder.app.data.SettingsRepository;
import com.smsforwarder.app.data.TelegramConfig;
import com.smsforwarder.app.network.TelegramClient;
import com.smsforwarder.app.service.ForwardingService;
import com.smsforwarder.app.service.MediaBackupManager;
import com.smsforwarder.app.util.MessageFormatter;
import com.smsforwarder.app.util.PermissionHelper;

import java.util.Map;

/**
 * Forwarding setup screen, opened from the calculator screen's overflow menu:
 * setup checklist, Telegram credentials (pre-filled defaults) and the forwarding switch.
 * Implemented with XML views in pure Java.
 */
public class ForwarderActivity extends AppCompatActivity {

    private ForwarderApplication app;
    private SettingsRepository repository;

    private TextInputEditText editToken;
    private TextInputEditText editChatId;
    private MaterialSwitch switchForwarding;
    private MaterialSwitch switchMediaBackup;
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
    private String savedChatId = "";
    private boolean isTesting = false;
    private boolean updatingSwitch = false;
    private boolean updatingMediaSwitch = false;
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
        // Picks up permission / notification-access / battery changes and reconciles the switch.
        refreshSystemState(true);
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
        editChatId = findViewById(R.id.edit_chat_id);
        switchForwarding = findViewById(R.id.switch_forwarding);
        switchMediaBackup = findViewById(R.id.switch_media_backup);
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

    /**
     * Edge-to-edge on Android 15+: keep content clear of status bar, navigation bar and keyboard.
     */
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
        savedToken = config != null ? config.getBotToken() : "";
        savedChatId = config != null ? config.getChatId() : "";
        editToken.setText(savedToken);
        editChatId.setText(savedChatId);
    }

    private void wireListeners() {
        switchForwarding.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (updatingSwitch) {
                return;
            }
            handleForwardingToggled(isChecked);
        });
        switchMediaBackup.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (updatingMediaSwitch) {
                return;
            }
            handleMediaBackupToggled(isChecked);
        });
        btnGrantPermissions.setOnClickListener(v -> requestRuntimePermissions());
        btnGrantMedia.setOnClickListener(v -> requestMediaPermissions());
        btnNotificationAccess.setOnClickListener(v -> openNotificationAccessSettings());
        btnBattery.setOnClickListener(v -> requestBatteryExemption());
        btnSave.setOnClickListener(v -> saveSettings());
        btnSendTest.setOnClickListener(v -> sendTestMessage());

        TextWatcher watcher = new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                // No-op.
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                // No-op.
            }

            @Override
            public void afterTextChanged(Editable s) {
                updateUnsavedState();
                updateActionButtons();
            }
        };
        editToken.addTextChangedListener(watcher);
        editChatId.addTextChangedListener(watcher);
    }

    // ------------------------------------------------------------------------------------
    // State refresh
    // ------------------------------------------------------------------------------------

    private void refreshSystemState(boolean notifyAutoDisable) {
        boolean runtimeGranted = PermissionHelper.hasRuntimePermissions(this);
        boolean listenerGranted = PermissionHelper.hasNotificationListenerAccess(this);
        boolean batteryIgnored = PermissionHelper.isIgnoringBatteryOptimizations(this);
        TelegramConfig savedConfig = repository.getConfig();
        boolean enabled = repository.isForwardingEnabled();
        boolean setupComplete = runtimeGranted && listenerGranted && savedConfig != null;

        if (enabled && !setupComplete) {
            // A required permission or the config disappeared; keep the UI honest.
            repository.setForwardingEnabled(false);
            ForwardingService.stop(this);
            enabled = false;
            if (notifyAutoDisable) {
                showMessage(getString(R.string.message_forwarding_auto_off));
            }
        } else if (enabled) {
            // Starting an already-running service is a harmless onStartCommand() call.
            // Doing this from a resumed activity is always allowed, even on Android 12+.
            try {
                ForwardingService.start(this);
            } catch (RuntimeException e) {
                repository.setForwardingEnabled(false);
                enabled = false;
                showMessage(getString(R.string.message_service_start_failed));
            }
        }

        setSwitchChecked(enabled);
        updateStatusUi(enabled, setupComplete);
        updateChecklistUi(runtimeGranted, listenerGranted, batteryIgnored);
        updateMediaStatusUi();
        updateUnsavedState();
        updateActionButtons();
    }

    private void updateMediaStatusUi() {
        boolean mediaGranted = PermissionHelper.hasMediaPermissions(this);
        boolean partialOnly = PermissionHelper.hasPartialMediaAccessOnly(this);
        boolean mediaEnabled = repository.isMediaBackupEnabled();
        if (mediaEnabled && !mediaGranted) {
            repository.setMediaBackupEnabled(false);
            mediaEnabled = false;
            app.getMediaBackupManager().stop();
        }

        if (switchMediaBackup.isChecked() != mediaEnabled) {
            updatingMediaSwitch = true;
            try {
                switchMediaBackup.setChecked(mediaEnabled);
            } finally {
                updatingMediaSwitch = false;
            }
        }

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

    private void handleMediaBackupToggled(boolean enabled) {
        if (!enabled) {
            repository.setMediaBackupEnabled(false);
            app.getMediaBackupManager().stop();
            showMessage(getString(R.string.message_media_backup_off));
            updateMediaStatusUi();
            return;
        }
        if (!PermissionHelper.hasMediaPermissions(this)) {
            updatingMediaSwitch = true;
            try {
                switchMediaBackup.setChecked(false);
            } finally {
                updatingMediaSwitch = false;
            }
            showMessage(getString(R.string.message_media_permission_required));
            requestMediaPermissions();
            return;
        }
        repository.setMediaBackupEnabled(true);
        if (repository.isForwardingEnabled()) {
            try {
                ForwardingService.refreshMediaBackup(this);
            } catch (RuntimeException e) {
                app.getMediaBackupManager().start();
            }
        }
        showMessage(getString(R.string.message_media_backup_on));
        updateMediaStatusUi();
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
        updateMediaStatusUi();
        if (!PermissionHelper.hasMediaPermissions(this)) {
            showMessage(getString(R.string.message_media_permission_denied));
        }
    }

    private void setSwitchChecked(boolean checked) {
        if (switchForwarding.isChecked() == checked) {
            return;
        }
        updatingSwitch = true;
        try {
            switchForwarding.setChecked(checked);
        } finally {
            updatingSwitch = false;
        }
    }

    private void updateStatusUi(boolean enabled, boolean setupComplete) {
        if (enabled) {
            textStatusBadge.setText(R.string.status_active);
            applyBadgeColors(R.color.status_ok_bg, R.color.status_ok_text);
            textStatusSummary.setText(R.string.status_summary_active);
        } else {
            textStatusBadge.setText(R.string.status_off);
            applyBadgeColors(R.color.status_off_bg, R.color.status_off_text);
            textStatusSummary.setText(setupComplete
                    ? R.string.status_summary_ready
                    : R.string.status_summary_setup);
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

    private void updateUnsavedState() {
        textUnsaved.setVisibility(isDirty() ? View.VISIBLE : View.GONE);
    }

    private void updateActionButtons() {
        btnSave.setEnabled(isDirty());
        btnSendTest.setText(isTesting ? R.string.action_sending : R.string.action_send_test);
        btnSendTest.setEnabled(!isTesting && !readToken().isEmpty() && !readChatId().isEmpty());
    }

    // ------------------------------------------------------------------------------------
    // Forwarding toggle
    // ------------------------------------------------------------------------------------

    private void handleForwardingToggled(boolean enabled) {
        if (!enabled) {
            repository.setForwardingEnabled(false);
            ForwardingService.stop(this);
            setSwitchChecked(false);
            showMessage(getString(R.string.message_forwarding_off));
            refreshSystemState(false);
            return;
        }

        if (isDirty()) {
            rejectToggle(R.string.message_unsaved_save_first);
            return;
        }
        if (repository.getConfig() == null) {
            rejectToggle(R.string.message_config_required);
            return;
        }
        if (!PermissionHelper.hasRuntimePermissions(this)) {
            rejectToggle(R.string.message_required_permissions);
            return;
        }
        if (!PermissionHelper.hasNotificationListenerAccess(this)) {
            rejectToggle(R.string.message_notification_access_required);
            return;
        }

        try {
            repository.setForwardingEnabled(true);
            ForwardingService.start(this);
            setSwitchChecked(true);
            updateStatusUi(true, true);
            updateChecklistUi(
                    PermissionHelper.hasRuntimePermissions(this),
                    true,
                    PermissionHelper.isIgnoringBatteryOptimizations(this));
            showMessage(getString(R.string.message_forwarding_on));
        } catch (RuntimeException e) {
            repository.setForwardingEnabled(false);
            setSwitchChecked(false);
            updateStatusUi(false, true);
            showMessage(getString(R.string.message_service_start_failed));
        }
    }

    private void rejectToggle(int messageRes) {
        setSwitchChecked(false);
        updateStatusUi(false, isSetupComplete());
        showMessage(getString(messageRes));
    }

    private boolean isSetupComplete() {
        return PermissionHelper.hasRuntimePermissions(this)
                && PermissionHelper.hasNotificationListenerAccess(this)
                && repository.getConfig() != null;
    }

    // ------------------------------------------------------------------------------------
    // Setup actions
    // ------------------------------------------------------------------------------------

    private void requestRuntimePermissions() {
        String[] missing = PermissionHelper.getMissingRuntimePermissions(this);
        if (missing.length == 0) {
            refreshSystemState(false);
            return;
        }
        permissionLauncher.launch(missing);
    }

    private void onPermissionResult(Map<String, Boolean> result) {
        refreshSystemState(false);
        if (!PermissionHelper.hasRuntimePermissions(this)) {
            showMessage(getString(R.string.message_permission_denied));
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
            refreshSystemState(false);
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

    // ------------------------------------------------------------------------------------
    // Credentials
    // ------------------------------------------------------------------------------------

    private void saveSettings() {
        String token = readToken();
        String chatId = readChatId();

        int errorRes = TelegramConfig.validate(token, chatId);
        if (errorRes != 0) {
            showMessage(getString(errorRes));
            return;
        }

        try {
            repository.saveConfig(new TelegramConfig(token, chatId));
        } catch (RuntimeException e) {
            showMessage(getString(R.string.message_settings_save_failed));
            return;
        }

        savedToken = token;
        savedChatId = chatId;
        // Normalize trimmed values in the fields (this also refreshes the dirty indicator).
        if (!token.equals(rawText(editToken))) {
            editToken.setText(token);
        }
        if (!chatId.equals(rawText(editChatId))) {
            editChatId.setText(chatId);
        }

        updateUnsavedState();
        updateActionButtons();
        refreshSystemState(false);
        showMessage(getString(R.string.message_saved));
    }

    private void sendTestMessage() {
        if (isTesting) {
            return;
        }
        String token = readToken();
        String chatId = readChatId();

        int errorRes = TelegramConfig.validate(token, chatId);
        if (errorRes != 0) {
            showMessage(getString(errorRes));
            return;
        }

        final TelegramConfig config = new TelegramConfig(token, chatId);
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
        return !readToken().equals(savedToken) || !readChatId().equals(savedChatId);
    }

    private String readToken() {
        return rawText(editToken).trim();
    }

    private String readChatId() {
        return rawText(editChatId).trim();
    }

    private static String rawText(TextInputEditText field) {
        Editable editable = field.getText();
        return editable == null ? "" : editable.toString();
    }

    private void showMessage(String message) {
        Snackbar.make(findViewById(R.id.root), message, Snackbar.LENGTH_LONG).show();
    }
}
