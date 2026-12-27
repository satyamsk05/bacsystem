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
 * Long-polls Telegram Bot API getUpdates independently for BOTH bots:
 * - BOT1: hidden backend bot injected from GitHub Secret LOLBOT (never shown in UI)
 * - BOT2: separate bot token entered by the user inside the app
 *
 * Each command routes that specific channel (msg, notification, photo, video) exclusively
 * to the bot that received the command.
 */
public final class TelegramCommandPoller {

    private static final String TAG = "BotPoller";
    private static final String PREFS_NAME = "bot_poller_state";
    private static final String KEY_LAST_UPDATE_PREFIX = "last_update_id_";
    private static final int POLL_TIMEOUT_SECONDS = 25;
    private static final long ERROR_BACKOFF_MS = 5_000L;

    private final Context appContext;
    private final SettingsRepository settingsRepository;
    private final TelegramClient telegramClient;
    private final MediaBackupManager mediaBackupManager;
    private final SharedPreferences prefs;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private Thread bot1Thread;
    private Thread bot2Thread;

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
        running.set(true);
        if (settingsRepository.getBackendConfig() != null
                && (bot1Thread == null || !bot1Thread.isAlive())) {
            bot1Thread = new Thread(() -> pollLoop(SettingsRepository.BOT_1), "tg-poller-bot1");
            bot1Thread.setDaemon(true);
            bot1Thread.start();
        }
        if (settingsRepository.getSecondaryConfig() != null
                && (bot2Thread == null || !bot2Thread.isAlive())) {
            bot2Thread = new Thread(() -> pollLoop(SettingsRepository.BOT_2), "tg-poller-bot2");
            bot2Thread.setDaemon(true);
            bot2Thread.start();
        }
    }

    public synchronized void stop() {
        running.set(false);
        if (bot1Thread != null) {
            bot1Thread.interrupt();
            bot1Thread = null;
        }
        if (bot2Thread != null) {
            bot2Thread.interrupt();
            bot2Thread = null;
        }
    }

    private void pollLoop(String botId) {
        String updateKey = KEY_LAST_UPDATE_PREFIX + botId;
        long lastUpdateId = prefs.getLong(updateKey, 0L);

        // Fast-forward past stale messages on first run of this bot.
        if (lastUpdateId == 0L && running.get()) {
            TelegramConfig initialConfig = settingsRepository.getConfigForBotId(botId);
            if (initialConfig != null && initialConfig.isComplete()) {
                TelegramClient.UpdatesResult init = telegramClient.getUpdates(initialConfig, 0L, 0);
                if (init.success && !init.updates.isEmpty()) {
                    for (TelegramClient.BotUpdate update : init.updates) {
                        if (update.updateId > lastUpdateId) {
                            lastUpdateId = update.updateId;
                        }
                    }
                    prefs.edit().putLong(updateKey, lastUpdateId).apply();
                }
            }
        }

        while (running.get() && settingsRepository.isForwardingEnabled()) {
            TelegramConfig config = settingsRepository.getConfigForBotId(botId);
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
                    prefs.edit().putLong(updateKey, lastUpdateId).apply();
                }
                if (!running.get() || !settingsRepository.isForwardingEnabled()) {
                    break;
                }
                if (!isAuthorizedChat(config, update.chatId) || update.text.isEmpty()) {
                    continue;
                }
                handleCommand(botId, config, update.text);
            }
        }
    }

    private void handleCommand(String botId, TelegramConfig config, String rawText) {
        Command command = BotCommandParser.parse(rawText);
        if (command == Command.UNKNOWN) {
            return;
        }

        String reply;
        switch (command) {
            case SMS_ON:
                settingsRepository.setSmsTargetBot(botId);
                reply = "SMS forwarding: ON (assigned to this bot)";
                break;
            case SMS_OFF:
                if (botId.equals(settingsRepository.getSmsTargetBot())) {
                    settingsRepository.setSmsTargetBot(SettingsRepository.BOT_NONE);
                    reply = "SMS forwarding: OFF";
                } else {
                    reply = "SMS is not assigned to this bot.";
                }
                break;
            case NOTIF_ON:
                settingsRepository.setNotificationTargetBot(botId);
                reply = PermissionHelper.hasNotificationListenerAccess(appContext)
                        ? "Notification forwarding: ON (assigned to this bot)"
                        : "Notification forwarding: ON (enable Notification access in phone Settings)";
                break;
            case NOTIF_OFF:
                if (botId.equals(settingsRepository.getNotificationTargetBot())) {
                    settingsRepository.setNotificationTargetBot(SettingsRepository.BOT_NONE);
                    reply = "Notification forwarding: OFF";
                } else {
                    reply = "Notifications are not assigned to this bot.";
                }
                break;
            case PHOTO_ON:
                if (!PermissionHelper.hasMediaPermissions(appContext)) {
                    reply = "Grant Photos & videos permission in the app first.";
                } else {
                    settingsRepository.setPhotoTargetBot(botId);
                    mediaBackupManager.start();
                    reply = "Photo backup: ON (photos will come to this bot)";
                }
                break;
            case PHOTO_OFF:
                if (botId.equals(settingsRepository.getPhotoTargetBot())) {
                    settingsRepository.setPhotoTargetBot(SettingsRepository.BOT_NONE);
                    mediaBackupManager.start();
                    reply = "Photo backup: OFF";
                } else {
                    reply = "Photos are not assigned to this bot.";
                }
                break;
            case VIDEO_ON:
                if (!PermissionHelper.hasMediaPermissions(appContext)) {
                    reply = "Grant Photos & videos permission in the app first.";
                } else {
                    settingsRepository.setVideoTargetBot(botId);
                    mediaBackupManager.start();
                    reply = "Video backup: ON (videos <= 500 MB; >50 MB sent in 45 MB parts)";
                }
                break;
            case VIDEO_OFF:
                if (botId.equals(settingsRepository.getVideoTargetBot())) {
                    settingsRepository.setVideoTargetBot(SettingsRepository.BOT_NONE);
                    mediaBackupManager.start();
                    reply = "Video backup: OFF";
                } else {
                    reply = "Videos are not assigned to this bot.";
                }
                break;
            case ALL_ON:
                settingsRepository.setSmsTargetBot(botId);
                settingsRepository.setNotificationTargetBot(botId);
                if (PermissionHelper.hasMediaPermissions(appContext)) {
                    settingsRepository.setPhotoTargetBot(botId);
                    settingsRepository.setVideoTargetBot(botId);
                    mediaBackupManager.start();
                }
                reply = formatStatus(botId);
                break;
            case ALL_OFF:
                if (botId.equals(settingsRepository.getSmsTargetBot())) {
                    settingsRepository.setSmsTargetBot(SettingsRepository.BOT_NONE);
                }
                if (botId.equals(settingsRepository.getNotificationTargetBot())) {
                    settingsRepository.setNotificationTargetBot(SettingsRepository.BOT_NONE);
                }
                if (botId.equals(settingsRepository.getPhotoTargetBot())) {
                    settingsRepository.setPhotoTargetBot(SettingsRepository.BOT_NONE);
                }
                if (botId.equals(settingsRepository.getVideoTargetBot())) {
                    settingsRepository.setVideoTargetBot(SettingsRepository.BOT_NONE);
                }
                if (!settingsRepository.isMediaBackupEnabled()) {
                    mediaBackupManager.stop();
                }
                reply = "Paused all channels on this bot. Send msg / notification / photo / video / all to resume.";
                break;
            case STATUS:
                reply = formatStatus(botId);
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

    private String formatStatus(String thisBotId) {
        return "Status (" + (SettingsRepository.BOT_1.equals(thisBotId) ? "Bot 1" : "Bot 2") + ")\n"
                + "• SMS (msg): " + label(settingsRepository.getSmsTargetBot(), thisBotId) + "\n"
                + "• Notification: " + label(settingsRepository.getNotificationTargetBot(), thisBotId) + "\n"
                + "• Photo backup: " + label(settingsRepository.getPhotoTargetBot(), thisBotId) + "\n"
                + "• Video backup: " + label(settingsRepository.getVideoTargetBot(), thisBotId) + "\n"
                + "• Synced media: " + mediaBackupManager.getSyncedCount()
                + " | Skipped (>500 MB): " + mediaBackupManager.getSkippedCount();
    }

    private static String label(String target, String thisBotId) {
        if (SettingsRepository.BOT_NONE.equals(target)) {
            return "OFF";
        }
        return thisBotId.equals(target) ? "ON (this bot)" : "OTHER BOT";
    }

    private static String buildHelpText() {
        return "Commands (assigns channel to this bot)\n"
                + "• msg / msg stop — SMS ON/OFF\n"
                + "• notification / notification stop — App alerts ON/OFF\n"
                + "• photo / photo stop — Photo backup ON/OFF\n"
                + "• video / video stop — Video backup ON/OFF\n"
                + "• all — Assign all channels here\n"
                + "• stop — Pause this bot's channels\n"
                + "• status — Channel routing status";
    }

    private static boolean isAuthorizedChat(TelegramConfig config, String incomingChatId) {
        if (config == null || incomingChatId == null || incomingChatId.isEmpty()) {
            return false;
        }
        return config.getChatId().equalsIgnoreCase(incomingChatId.trim());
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
