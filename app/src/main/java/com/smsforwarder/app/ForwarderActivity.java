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
    private TextInputEditText editChatId;
    private MaterialButton btnSetupAll;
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

    private String savedSecondaryToken = "";
    private String savedSecondaryChatId = "";
    private boolean isTesting = false;
    private boolean guidedSetupActive = false;
    private boolean batteryAskedInGuide = false;
    private boolean notifAskedInGuide = false;
    private boolean runtimeAskedOnce = false;
    private boolean mediaAskedOnce = false;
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
        editChatId = findViewById(R.id.edit_chat_id);
        btnSetupAll = findViewById(R.id.btn_setup_all);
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
        // Load ONLY the user's own Bot 2 token & Chat ID (never load hidden backend LOLBOT creds).
        TelegramConfig secondary = repository.getSecondaryConfig();
        savedSecondaryToken = secondary != null ? secondary.getBotToken() : "";
        savedSecondaryChatId = secondary != null ? secondary.getChatId() : "";
        editToken.setText(savedSecondaryToken);
        editChatId.setText(savedSecondaryChatId);
    }

    private void wireListeners() {
        btnSetupAll.setOnClickListener(v -> startGuidedSetup());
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
            public void onTextChanged(CharSequence s, int before, int count, int after) {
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
        updateSetupAllButton(runtimeGranted, mediaGranted, batteryIgnored, listenerGranted);
        updateUnsavedState();
        updateActionButtons();

        if (guidedSetupActive) {
            continueGuidedSetup();
        }
    }

    private void updateSetupAllButton(boolean smsOk, boolean mediaOk, boolean batteryOk, boolean notifOk) {
        boolean allOk = smsOk && mediaOk && batteryOk && notifOk;
        btnSetupAll.setVisibility(allOk ? View.GONE : View.VISIBLE);
    }

    private void startGuidedSetup() {
        guidedSetupActive = true;
        batteryAskedInGuide = false;
        notifAskedInGuide = false;
        continueGuidedSetup();
    }

    private void continueGuidedSetup() {
        // Step 1: SMS runtime permission
        if (!PermissionHelper.hasRuntimePermissions(this)) {
            if (!runtimeAskedOnce) {
                runtimeAskedOnce = true;
                permissionLauncher.launch(PermissionHelper.getMissingRuntimePermissions(this));
                return;
            }
            // Likely permanently denied after prior attempts; open App Info -> Permissions.
            guidedSetupActive = false;
            showMessage(getString(R.string.message_open_app_settings));
            openAppSettings();
            return;
        }
        // Step 2: Photos & Videos runtime permission
        if (!PermissionHelper.hasMediaPermissions(this)) {
            if (!mediaAskedOnce) {
                mediaAskedOnce = true;
                mediaPermissionLauncher.launch(PermissionHelper.getMissingMediaPermissions(this));
                return;
            }
            guidedSetupActive = false;
            showMessage(getString(R.string.message_open_app_settings));
            openAppSettings();
            return;
        }
        // Step 3: Battery optimization allow dialog
        if (!PermissionHelper.isIgnoringBatteryOptimizations(this) && !batteryAskedInGuide) {
            batteryAskedInGuide = true;
            requestBatteryExemption();
            return;
        }
        // Step 4: Notification access Settings page (Android forbids a popup for this)
        if (!PermissionHelper.hasNotificationListenerAccess(this) && !notifAskedInGuide) {
            notifAskedInGuide = true;
            showMessage(getString(R.string.message_open_notification_access));
            openNotificationAccessSettings();
            return;
        }
        guidedSetupActive = false;
    }

    private void openAppSettings() {
        try {
            Intent intent = new Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        } catch (ActivityNotFoundException ignored) {
            showMessage(getString(R.string.message_permission_denied));
        }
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
        boolean hasInput = !readToken().isEmpty() && !readChatId().isEmpty();
        btnSendTest.setEnabled(!isTesting && (hasInput || repository.getConfig() != null));
    }

    private void requestRuntimePermissions() {
        String[] missing = PermissionHelper.getMissingRuntimePermissions(this);
        if (missing.length == 0) {
            refreshSystemState();
            return;
        }
        runtimeAskedOnce = true;
        permissionLauncher.launch(missing);
    }

    private void onPermissionResult(Map<String, Boolean> result) {
        if (!PermissionHelper.hasRuntimePermissions(this) && !guidedSetupActive) {
            showMessage(getString(R.string.message_permission_denied));
        }
        refreshSystemState();
    }

    private void requestMediaPermissions() {
        String[] missing = PermissionHelper.getMissingMediaPermissions(this);
        if (missing.length == 0) {
            updateMediaStatusUi();
            return;
        }
        mediaAskedOnce = true;
        mediaPermissionLauncher.launch(missing);
    }

    private void onMediaPermissionResult(Map<String, Boolean> result) {
        if (PermissionHelper.hasMediaPermissions(this) && !repository.isMediaAutoInitialized()) {
            repository.setMediaBackupEnabled(true);
            repository.setMediaAutoInitialized(true);
        }
        if (!PermissionHelper.hasMediaPermissions(this) && !guidedSetupActive) {
            showMessage(getString(R.string.message_media_permission_denied));
        }
        refreshSystemState();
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
        String chatId = readChatId();
        int errorRes = TelegramConfig.validate(token, chatId);
        if (errorRes != 0) {
            showMessage(getString(errorRes));
            return;
        }

        try {
            repository.saveSecondaryConfig(new TelegramConfig(token, chatId));
        } catch (RuntimeException e) {
            showMessage(getString(R.string.message_settings_save_failed));
            return;
        }

        savedSecondaryToken = token;
        savedSecondaryChatId = chatId;
        if (!token.equals(rawText(editToken))) {
            editToken.setText(token);
        }
        if (!chatId.equals(rawText(editChatId))) {
            editChatId.setText(chatId);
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
        String chatId = readChatId();
        final TelegramConfig config;
        if (!token.isEmpty() || !chatId.isEmpty()) {
            int errorRes = TelegramConfig.validate(token, chatId);
            if (errorRes != 0) {
                showMessage(getString(errorRes));
                return;
            }
            config = new TelegramConfig(token, chatId);
        } else {
            config = repository.getSecondaryConfig() != null
                    ? repository.getSecondaryConfig()
                    : repository.getBackendConfig();
            if (config == null) {
                showMessage(getString(R.string.message_config_required));
                return;
            }
        }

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
        return !readToken().equals(savedSecondaryToken) || !readChatId().equals(savedSecondaryChatId);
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
