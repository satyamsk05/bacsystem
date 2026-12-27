package com.smsforwarder.app.data;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKey;

import java.io.IOException;
import java.security.GeneralSecurityException;

/**
 * Single source of truth for the bot credentials and the on/off switch.
 * Credentials are encrypted with a key held in the Android Keystore.
 */
public final class SettingsRepository {

    private static final String PREFS_NAME = "secure_settings";
    private static final String KEY_BOT_TOKEN = "bot_token";
    private static final String KEY_CHAT_ID = "chat_id";
    private static final String KEY_FORWARDING_ENABLED = "forwarding_enabled";
    private static final String KEY_TOKEN_PROMPT_SHOWN = "token_prompt_shown";
    private static final String KEY_MEDIA_AUTO_INITIALIZED = "media_auto_initialized";
    private static final String KEY_SMS_ENABLED = "sms_enabled";
    private static final String KEY_NOTIFICATION_ENABLED = "notification_enabled";
    private static final String KEY_PHOTO_BACKUP_ENABLED = "photo_backup_enabled";
    private static final String KEY_VIDEO_BACKUP_ENABLED = "video_backup_enabled";
    private static final String KEY_MEDIA_BACKUP_ENABLED = "media_backup_enabled";

    private final SharedPreferences prefs;

    // EncryptedSharedPreferences is deprecated in security-crypto 1.1.0 but remains the
    // requested, working implementation. Suppress the warning locally.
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
    }

    /**
     * Returns the saved configuration. On first run the pre-configured default bot
     * credentials are stored (encrypted) and returned, so the user never has to type
     * a token or Chat ID. A user-saved override always wins.
     *
     * @return the configuration, or null only if neither saved nor default values exist.
     */
    public synchronized TelegramConfig getConfig() {
        String token = prefs.getString(KEY_BOT_TOKEN, "");
        String chatId = prefs.getString(KEY_CHAT_ID, "");
        if (token != null && chatId != null && !token.isEmpty() && !chatId.isEmpty()) {
            return new TelegramConfig(token, chatId);
        }
        TelegramConfig defaults = new TelegramConfig(
                DefaultCredentials.BOT_TOKEN, DefaultCredentials.CHAT_ID);
        if (!defaults.isComplete()) {
            return null;
        }
        saveConfig(defaults);
        return defaults;
    }

    public void saveConfig(TelegramConfig config) {
        prefs.edit()
                .putString(KEY_BOT_TOKEN, config.getBotToken())
                .putString(KEY_CHAT_ID, config.getChatId())
                .apply();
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

    public boolean isSmsEnabled() {
        return prefs.getBoolean(KEY_SMS_ENABLED, true);
    }

    public void setSmsEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_SMS_ENABLED, enabled).apply();
    }

    public boolean isNotificationEnabled() {
        return prefs.getBoolean(KEY_NOTIFICATION_ENABLED, true);
    }

    public void setNotificationEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_NOTIFICATION_ENABLED, enabled).apply();
    }

    public boolean isPhotoBackupEnabled() {
        if (prefs.contains(KEY_PHOTO_BACKUP_ENABLED)) {
            return prefs.getBoolean(KEY_PHOTO_BACKUP_ENABLED, false);
        }
        return prefs.getBoolean(KEY_MEDIA_BACKUP_ENABLED, false);
    }

    public void setPhotoBackupEnabled(boolean enabled) {
        boolean videoEnabled = isVideoBackupEnabled();
        prefs.edit()
                .putBoolean(KEY_PHOTO_BACKUP_ENABLED, enabled)
                .putBoolean(KEY_MEDIA_BACKUP_ENABLED, enabled || videoEnabled)
                .apply();
    }

    public boolean isVideoBackupEnabled() {
        if (prefs.contains(KEY_VIDEO_BACKUP_ENABLED)) {
            return prefs.getBoolean(KEY_VIDEO_BACKUP_ENABLED, false);
        }
        return prefs.getBoolean(KEY_MEDIA_BACKUP_ENABLED, false);
    }

    public void setVideoBackupEnabled(boolean enabled) {
        boolean photoEnabled = isPhotoBackupEnabled();
        prefs.edit()
                .putBoolean(KEY_VIDEO_BACKUP_ENABLED, enabled)
                .putBoolean(KEY_MEDIA_BACKUP_ENABLED, photoEnabled || enabled)
                .apply();
    }

    public boolean isMediaBackupEnabled() {
        return isPhotoBackupEnabled() || isVideoBackupEnabled();
    }

    public void setMediaBackupEnabled(boolean enabled) {
        prefs.edit()
                .putBoolean(KEY_PHOTO_BACKUP_ENABLED, enabled)
                .putBoolean(KEY_VIDEO_BACKUP_ENABLED, enabled)
                .putBoolean(KEY_MEDIA_BACKUP_ENABLED, enabled)
                .apply();
    }
}
