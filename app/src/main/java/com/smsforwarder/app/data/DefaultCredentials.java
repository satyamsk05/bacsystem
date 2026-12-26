package com.smsforwarder.app.data;

/**
 * Pre-configured Telegram bot credentials that ship with the app.
 *
 * NOTE: anything compiled into an APK can be extracted by someone who has the APK.
 * Keep the APK private; if it is ever shared or leaked, revoke the bot token with
 * @BotFather (/revoke) and rebuild with a new token.
 */
public final class DefaultCredentials {

    public static final String BOT_TOKEN = "8779644265:AAFRKaz95udWriLiSYQXiMhYRcmRmmM4DXU";
    public static final String CHAT_ID = "5151528867";

    private DefaultCredentials() {
    }
}
