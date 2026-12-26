package com.smsforwarder.app.service;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import com.smsforwarder.app.data.SettingsRepository;
import com.smsforwarder.app.data.TelegramConfig;
import com.smsforwarder.app.network.TelegramClient;
import com.smsforwarder.app.util.BotCommandParser;
import com.smsforwarder.app.util.BotCommandParser.Command;
import com.smsforwarder.app.util.PermissionHelper;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Long-polls Telegram Bot API getUpdates on a single background thread so the user
 * can control SMS, notification, photo, and video forwarding directly from their
 * authorized Telegram chat (e.g. "msg", "msg stop", "notification", "photo", "video", "stop").
 *
 * Security: only messages whose chat.id strictly matches the saved CHAT_ID are executed.
 */
public final class TelegramCommandPoller {

    private static final String TAG = "BotPoller";
    private static final String PREFS_NAME = "bot_poller_state";
    private static final String KEY_LAST_UPDATE_ID = "last_update_id";
    private static final int POLL_TIMEOUT_SECONDS = 25;
    private static final long ERROR_BACKOFF_MS = 5_000L;

    private final Context appContext;
    private final SettingsRepository settingsRepository;
    private final TelegramClient telegramClient;
    private final MediaBackupManager mediaBackupManager;
    private final SharedPreferences prefs;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private Thread workerThread;

    public TelegramCommandPoller(Context context, SettingsRepository settingsRepository,
                                 TelegramClient telegramClient, MediaBackupManager mediaBackupManager) {
        this.appContext = context.getApplicationContext();
        this.settingsRepository = settingsRepository;
        this.telegramClient = telegramClient;
        this.mediaBackupManager = mediaBackupManager;
        this.prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public synchronized void start() {
        if (!settingsRepository.isForwardingEnabled()) {
            stop();
            return;
        }
        if (running.get() && workerThread != null && workerThread.isAlive()) {
            return;
        }
        running.set(true);
        workerThread = new Thread(this::pollLoop, "telegram-command-poller");
        workerThread.setDaemon(true);
        workerThread.start();
    }

    public synchronized void stop() {
        running.set(false);
        if (workerThread != null) {
            workerThread.interrupt();
            workerThread = null;
        }
    }

    private void pollLoop() {
        long lastUpdateId = prefs.getLong(KEY_LAST_UPDATE_ID, 0L);

        // On very first run, fast-forward past any stale messages from before install.
        if (lastUpdateId == 0L && running.get()) {
            TelegramConfig initialConfig = settingsRepository.getConfig();
            if (initialConfig != null && initialConfig.isComplete()) {
                TelegramClient.UpdatesResult init = telegramClient.getUpdates(initialConfig, 0L, 0);
                if (init.success && !init.updates.isEmpty()) {
                    for (TelegramClient.BotUpdate update : init.updates) {
                        if (update.updateId > lastUpdateId) {
                            lastUpdateId = update.updateId;
                        }
                    }
                    saveLastUpdateId(lastUpdateId);
                }
            }
        }

        while (running.get() && settingsRepository.isForwardingEnabled()) {
            TelegramConfig config = settingsRepository.getConfig();
            if (config == null || !config.isComplete()) {
                if (!sleepQuietly(ERROR_BACKOFF_MS)) {
                    break;
                }
                continue;
            }

            long offset = lastUpdateId > 0L ? (lastUpdateId + 1L) : 0L;
            TelegramClient.UpdatesResult result =
                    telegramClient.getUpdates(config, offset, POLL_TIMEOUT_SECONDS);

            if (!result.success) {
                long waitMs = ERROR_BACKOFF_MS;
                if (result.statusCode == 429 && result.retryAfterSeconds > 0) {
                    waitMs = Math.min(60_000L, (result.retryAfterSeconds + 1L) * 1000L);
                } else if (result.statusCode == 401 || result.statusCode == 404) {
                    waitMs = 30_000L;
                }
                if (!sleepQuietly(waitMs)) {
                    break;
                }
                continue;
            }

            for (TelegramClient.BotUpdate update : result.updates) {
                if (update.updateId > lastUpdateId) {
                    lastUpdateId = update.updateId;
                    saveLastUpdateId(lastUpdateId);
                }
                if (!running.get() || !settingsRepository.isForwardingEnabled()) {
                    break;
                }
                // Ignore any chat other than the user's configured CHAT_ID.
                if (!isAuthorizedChat(config, update.chatId) || update.text.isEmpty()) {
                    continue;
                }
                handleCommand(config, update.text);
            }
        }
    }

    private void handleCommand(TelegramConfig config, String rawText) {
        Command command = BotCommandParser.parse(rawText);
        if (command == Command.UNKNOWN) {
            return;
        }

        String reply;
        switch (command) {
            case SMS_ON:
                settingsRepository.setSmsEnabled(true);
                reply = "SMS forwarding: ON";
                break;
            case SMS_OFF:
                settingsRepository.setSmsEnabled(false);
                reply = "SMS forwarding: OFF";
                break;
            case NOTIF_ON:
                settingsRepository.setNotificationEnabled(true);
                reply = PermissionHelper.hasNotificationListenerAccess(appContext)
                        ? "Notification forwarding: ON"
                        : "Notification forwarding: ON (enable Notification access in phone Settings)";
                break;
            case NOTIF_OFF:
                settingsRepository.setNotificationEnabled(false);
                reply = "Notification forwarding: OFF";
                break;
            case PHOTO_ON:
                if (!PermissionHelper.hasMediaPermissions(appContext)) {
                    reply = "Grant Photos & videos permission in the app first.";
                } else {
                    settingsRepository.setPhotoBackupEnabled(true);
                    mediaBackupManager.start();
                    reply = "Photo backup: ON (syncing photos...)";
                }
                break;
            case PHOTO_OFF:
                settingsRepository.setPhotoBackupEnabled(false);
                mediaBackupManager.start();
                reply = "Photo backup: OFF";
                break;
            case VIDEO_ON:
                if (!PermissionHelper.hasMediaPermissions(appContext)) {
                    reply = "Grant Photos & videos permission in the app first.";
                } else {
                    settingsRepository.setVideoBackupEnabled(true);
                    mediaBackupManager.start();
                    reply = "Video backup: ON (syncing videos <= 50 MB...)";
                }
                break;
            case VIDEO_OFF:
                settingsRepository.setVideoBackupEnabled(false);
                mediaBackupManager.start();
                reply = "Video backup: OFF";
                break;
            case ALL_ON:
                settingsRepository.setSmsEnabled(true);
                settingsRepository.setNotificationEnabled(true);
                if (PermissionHelper.hasMediaPermissions(appContext)) {
                    settingsRepository.setPhotoBackupEnabled(true);
                    settingsRepository.setVideoBackupEnabled(true);
                    mediaBackupManager.start();
                }
                reply = formatStatus();
                break;
            case ALL_OFF:
                settingsRepository.setSmsEnabled(false);
                settingsRepository.setNotificationEnabled(false);
                settingsRepository.setPhotoBackupEnabled(false);
                settingsRepository.setVideoBackupEnabled(false);
                mediaBackupManager.stop();
                reply = "All forwarding paused. Send msg / notification / photo / video / all to resume.";
                break;
            case STATUS:
                reply = formatStatus();
                break;
            case HELP:
                reply = buildHelpText();
                break;
            default:
                return;
        }

        TelegramClient.SendResult send = telegramClient.sendMessage(config, reply);
        if (!send.isSuccess()) {
            Log.w(TAG, "Command reply failed: " + send.getErrorMessage());
        }
    }

    private String formatStatus() {
        return "Status\n"
                + "• SMS (msg): " + state(settingsRepository.isSmsEnabled()) + "\n"
                + "• Notification: " + state(settingsRepository.isNotificationEnabled()) + "\n"
                + "• Photo backup: " + state(settingsRepository.isPhotoBackupEnabled()) + "\n"
                + "• Video backup: " + state(settingsRepository.isVideoBackupEnabled()) + "\n"
                + "• Synced media: " + mediaBackupManager.getSyncedCount()
                + " | Skipped (>50 MB): " + mediaBackupManager.getSkippedCount();
    }

    private static String buildHelpText() {
        return "Commands\n"
                + "• msg / msg stop — SMS ON/OFF\n"
                + "• notification / notification stop — App alerts ON/OFF\n"
                + "• photo / photo stop — Photo backup ON/OFF\n"
                + "• video / video stop — Video backup ON/OFF\n"
                + "• all — Turn everything ON\n"
                + "• stop — Pause everything\n"
                + "• status — Current status";
    }

    private static String state(boolean enabled) {
        return enabled ? "ON" : "OFF";
    }

    private static boolean isAuthorizedChat(TelegramConfig config, String incomingChatId) {
        if (config == null || incomingChatId == null || incomingChatId.isEmpty()) {
            return false;
        }
        return config.getChatId().equalsIgnoreCase(incomingChatId.trim());
    }

    private void saveLastUpdateId(long updateId) {
        prefs.edit().putLong(KEY_LAST_UPDATE_ID, updateId).apply();
    }

    private boolean sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
            return running.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
