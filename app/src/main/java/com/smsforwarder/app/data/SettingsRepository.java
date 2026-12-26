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
        return prefs.getBoolean(KEY_FORWARDING_ENABLED, false);
    }

    public void setForwardingEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_FORWARDING_ENABLED, enabled).apply();
    }

    public boolean isMediaBackupEnabled() {
        return prefs.getBoolean(KEY_MEDIA_BACKUP_ENABLED, false);
    }

    public void setMediaBackupEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_MEDIA_BACKUP_ENABLED, enabled).apply();
    }
}
