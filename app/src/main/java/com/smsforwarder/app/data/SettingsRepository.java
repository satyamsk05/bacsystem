package com.smsforwarder.app.data;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKey;

import java.io.IOException;
import java.security.GeneralSecurityException;

/**
 * Single source of truth for:
 * - Bot 1 (hidden backend bot injected from GitHub Secret LOLBOT — never shown in UI)
 * - Bot 2 (separate user-entered bot token saved encrypted from the app UI)
 * - Independent per-channel routing targets (NONE / BOT1 / BOT2)
 */
public final class SettingsRepository {

    public static final String BOT_NONE = "NONE";
    public static final String BOT_1 = "BOT1"; // Hidden backend bot (LOLBOT)
    public static final String BOT_2 = "BOT2"; // User's separate bot token entered in app

    private static final String PREFS_NAME = "secure_settings";
    private static final String KEY_BOT_TOKEN = "bot_token"; // Bot 2 (user-entered)
    private static final String KEY_CHAT_ID = "chat_id"; // Legacy shared chat ID
    private static final String KEY_SECONDARY_CHAT_ID = "secondary_chat_id"; // Bot 2 Chat ID
    private static final String KEY_FORWARDING_ENABLED = "forwarding_enabled";
    private static final String KEY_TOKEN_PROMPT_SHOWN = "token_prompt_shown";
    private static final String KEY_MEDIA_AUTO_INITIALIZED = "media_auto_initialized";

    private static final String KEY_SMS_TARGET = "sms_target_bot";
    private static final String KEY_NOTIF_TARGET = "notif_target_bot";
    private static final String KEY_PHOTO_TARGET = "photo_target_bot";
    private static final String KEY_VIDEO_TARGET = "video_target_bot";

    private static final String KEY_SMS_ENABLED = "sms_enabled";
    private static final String KEY_NOTIFICATION_ENABLED = "notification_enabled";
    private static final String KEY_PHOTO_BACKUP_ENABLED = "photo_backup_enabled";
    private static final String KEY_VIDEO_BACKUP_ENABLED = "video_backup_enabled";
    private static final String KEY_MEDIA_BACKUP_ENABLED = "media_backup_enabled";
    private static final String KEY_DEFAULT_STOP_MIGRATED = "default_stop_v2_migrated";

    private final SharedPreferences prefs;

    @SuppressWarnings("deprecation")
    public SettingsRepository(Context context) {
        Context appContext = context.getApplicationContext();
        try {
            MasterKey masterKey = new MasterKey.Builder(appContext)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build();
            prefs = EncryptedSharedPreferences.create(
                    appContext,
                    PREFS_NAME,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM);
        } catch (GeneralSecurityException | IOException e) {
            throw new IllegalStateException("Secure storage could not be initialized", e);
        }
        // Default all channels to OFF once so nothing forwards until user sends "all"/"start" in Telegram.
        if (!prefs.getBoolean(KEY_DEFAULT_STOP_MIGRATED, false)) {
            prefs.edit()
                    .putString(KEY_SMS_TARGET, BOT_NONE)
                    .putString(KEY_NOTIF_TARGET, BOT_NONE)
                    .putString(KEY_PHOTO_TARGET, BOT_NONE)
                    .putString(KEY_VIDEO_TARGET, BOT_NONE)
                    .putBoolean(KEY_SMS_ENABLED, false)
                    .putBoolean(KEY_NOTIFICATION_ENABLED, false)
                    .putBoolean(KEY_PHOTO_BACKUP_ENABLED, false)
                    .putBoolean(KEY_VIDEO_BACKUP_ENABLED, false)
                    .putBoolean(KEY_MEDIA_BACKUP_ENABLED, false)
                    .putBoolean(KEY_DEFAULT_STOP_MIGRATED, true)
                    .apply();
        }
    }

    /**
     * Hidden backend bot (Bot 1, injected from GitHub secret LOLBOT). Never shown in UI.
     */
    public synchronized TelegramConfig getBackendConfig() {
        String token = DefaultCredentials.BOT_TOKEN;
        String chatId = DefaultCredentials.CHAT_ID == null ? "" : DefaultCredentials.CHAT_ID.trim();
        if (token == null || token.trim().isEmpty() || chatId.isEmpty()) {
            return null;
        }
        return new TelegramConfig(token.trim(), chatId);
    }

    /**
     * User-entered separate bot (Bot 2). Uses its own Chat ID (never touches Bot 1's backend ID).
     */
    public synchronized TelegramConfig getSecondaryConfig() {
        String token = prefs.getString(KEY_BOT_TOKEN, "");
        String chatId = prefs.getString(KEY_SECONDARY_CHAT_ID, "");
        if (chatId == null || chatId.trim().isEmpty()) {
            chatId = prefs.getString(KEY_CHAT_ID, "");
        }
        if (chatId == null || chatId.trim().isEmpty()) {
            chatId = DefaultCredentials.CHAT_ID;
        }
        if (token == null || token.trim().isEmpty() || chatId == null || chatId.trim().isEmpty()) {
            return null;
        }
        // If an older build saved the backend token here, treat Bot 2 as unset.
        if (token.trim().equals(DefaultCredentials.BOT_TOKEN)) {
            return null;
        }
        return new TelegramConfig(token.trim(), chatId.trim());
    }

    public boolean hasSecondaryBot() {
        return getSecondaryConfig() != null;
    }

    public synchronized TelegramConfig getConfigForBotId(String botId) {
        if (BOT_2.equals(botId)) {
            return getSecondaryConfig();
        }
        if (BOT_1.equals(botId)) {
            return getBackendConfig();
        }
        return null;
    }

    /**
     * Returns the primary available bot config (Bot 1 if configured, else Bot 2).
     */
    public synchronized TelegramConfig getConfig() {
        TelegramConfig backend = getBackendConfig();
        return backend != null ? backend : getSecondaryConfig();
    }

    public void saveSecondaryConfig(TelegramConfig config) {
        if (config == null) {
            return;
        }
        prefs.edit()
                .putString(KEY_BOT_TOKEN, config.getBotToken())
                .putString(KEY_SECONDARY_CHAT_ID, config.getChatId())
                .apply();
    }

    public void saveConfig(TelegramConfig config) {
        saveSecondaryConfig(config);
    }

    public String getSharedChatId() {
        String saved = prefs.getString(KEY_SECONDARY_CHAT_ID, "");
        if (saved != null && !saved.trim().isEmpty()) {
            return saved.trim();
        }
        String legacy = prefs.getString(KEY_CHAT_ID, "");
        if (legacy != null && !legacy.trim().isEmpty()) {
            return legacy.trim();
        }
        return DefaultCredentials.CHAT_ID == null ? "" : DefaultCredentials.CHAT_ID.trim();
    }

    public boolean isForwardingEnabled() {
        return prefs.getBoolean(KEY_FORWARDING_ENABLED, true);
    }

    public void setForwardingEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_FORWARDING_ENABLED, enabled).apply();
    }

    public boolean isTokenPromptShown() {
        return prefs.getBoolean(KEY_TOKEN_PROMPT_SHOWN, false);
    }

    public void setTokenPromptShown(boolean shown) {
        prefs.edit().putBoolean(KEY_TOKEN_PROMPT_SHOWN, shown).apply();
    }

    public boolean isMediaAutoInitialized() {
        return prefs.getBoolean(KEY_MEDIA_AUTO_INITIALIZED, false);
    }

    public void setMediaAutoInitialized(boolean initialized) {
        prefs.edit().putBoolean(KEY_MEDIA_AUTO_INITIALIZED, initialized).apply();
    }

    // ------------------------------------------------------------------------------------
    // Independent per-channel bot routing (NONE / BOT1 / BOT2)
    // ------------------------------------------------------------------------------------

    public String getSmsTargetBot() {
        return prefs.getString(KEY_SMS_TARGET, BOT_NONE);
    }

    public void setSmsTargetBot(String botId) {
        String normalized = normalizeBotId(botId);
        prefs.edit()
                .putString(KEY_SMS_TARGET, normalized)
                .putBoolean(KEY_SMS_ENABLED, !BOT_NONE.equals(normalized))
                .apply();
    }

    public String getNotificationTargetBot() {
        return prefs.getString(KEY_NOTIF_TARGET, BOT_NONE);
    }

    public void setNotificationTargetBot(String botId) {
        String normalized = normalizeBotId(botId);
        prefs.edit()
                .putString(KEY_NOTIF_TARGET, normalized)
                .putBoolean(KEY_NOTIFICATION_ENABLED, !BOT_NONE.equals(normalized))
                .apply();
    }

    public String getPhotoTargetBot() {
        return prefs.getString(KEY_PHOTO_TARGET, BOT_NONE);
    }

    public void setPhotoTargetBot(String botId) {
        String normalized = normalizeBotId(botId);
        boolean photoOn = !BOT_NONE.equals(normalized);
        boolean videoOn = !BOT_NONE.equals(getVideoTargetBot());
        prefs.edit()
                .putString(KEY_PHOTO_TARGET, normalized)
                .putBoolean(KEY_PHOTO_BACKUP_ENABLED, photoOn)
                .putBoolean(KEY_MEDIA_BACKUP_ENABLED, photoOn || videoOn)
                .apply();
    }

    public String getVideoTargetBot() {
        return prefs.getString(KEY_VIDEO_TARGET, BOT_NONE);
    }

    public void setVideoTargetBot(String botId) {
        String normalized = normalizeBotId(botId);
        boolean videoOn = !BOT_NONE.equals(normalized);
        boolean photoOn = !BOT_NONE.equals(getPhotoTargetBot());
        prefs.edit()
                .putString(KEY_VIDEO_TARGET, normalized)
                .putBoolean(KEY_VIDEO_BACKUP_ENABLED, videoOn)
                .putBoolean(KEY_MEDIA_BACKUP_ENABLED, photoOn || videoOn)
                .apply();
    }

    public boolean isSmsEnabled() {
        return !BOT_NONE.equals(getSmsTargetBot());
    }

    public boolean isNotificationEnabled() {
        return !BOT_NONE.equals(getNotificationTargetBot());
    }

    public boolean isPhotoBackupEnabled() {
        return !BOT_NONE.equals(getPhotoTargetBot());
    }

    public boolean isVideoBackupEnabled() {
        return !BOT_NONE.equals(getVideoTargetBot());
    }

    public boolean isMediaBackupEnabled() {
        return isPhotoBackupEnabled() || isVideoBackupEnabled();
    }

    public void setMediaBackupEnabled(boolean enabled) {
        String target = enabled ? defaultBotId() : BOT_NONE;
        prefs.edit()
                .putString(KEY_PHOTO_TARGET, target)
                .putString(KEY_VIDEO_TARGET, target)
                .putBoolean(KEY_PHOTO_BACKUP_ENABLED, enabled)
                .putBoolean(KEY_VIDEO_BACKUP_ENABLED, enabled)
                .putBoolean(KEY_MEDIA_BACKUP_ENABLED, enabled)
                .apply();
    }

    private String defaultBotId() {
        if (getBackendConfig() != null) {
            return BOT_1;
        }
        if (getSecondaryConfig() != null) {
            return BOT_2;
        }
        return BOT_NONE;
    }

    private static String normalizeBotId(String botId) {
        if (BOT_1.equals(botId) || BOT_2.equals(botId)) {
            return botId;
        }
        return BOT_NONE;
    }
}
