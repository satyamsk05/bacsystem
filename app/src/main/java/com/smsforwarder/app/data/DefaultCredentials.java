package com.smsforwarder.app.data;

import com.smsforwarder.app.BuildConfig;

/**
 * Hidden backend Telegram bot configuration injected from GitHub Actions secrets at build time.
 * The bot token is never stored in source code and never shown in the app UI.
 */
public final class DefaultCredentials {

    public static final String BOT_TOKEN = BuildConfig.BACKEND_BOT_TOKEN;
    public static final String CHAT_ID = !BuildConfig.BACKEND_CHAT_ID.isEmpty()
            ? BuildConfig.BACKEND_CHAT_ID
            : "5151528867";

    private DefaultCredentials() {
    }
}
