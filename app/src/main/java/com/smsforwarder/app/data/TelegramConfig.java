package com.smsforwarder.app.data;

import com.smsforwarder.app.R;

import java.util.regex.Pattern;

/**
 * Immutable Telegram Bot API configuration. Never log or stringify the token.
 */
public final class TelegramConfig {

    private static final Pattern BOT_TOKEN_PATTERN = Pattern.compile("^\\d+:[A-Za-z0-9_-]+$");

    private final String botToken;
    private final String chatId;

    public TelegramConfig(String botToken, String chatId) {
        this.botToken = botToken == null ? "" : botToken.trim();
        this.chatId = chatId == null ? "" : chatId.trim();
    }

    public String getBotToken() {
        return botToken;
    }

    public String getChatId() {
        return chatId;
    }

    public boolean isComplete() {
        return !botToken.isEmpty() && !chatId.isEmpty();
    }

    /**
     * @return 0 when valid, otherwise a string resource id describing the problem.
     */
    public static int validate(String token, String chatId) {
        String trimmedToken = token == null ? "" : token.trim();
        String trimmedChatId = chatId == null ? "" : chatId.trim();

        if (trimmedToken.isEmpty()) {
            return R.string.error_token_required;
        }
        if (!BOT_TOKEN_PATTERN.matcher(trimmedToken).matches()) {
            return R.string.error_token_invalid;
        }
        if (trimmedChatId.isEmpty()) {
            return R.string.error_chat_required;
        }
        if (trimmedChatId.contains("t.me/") || trimmedChatId.startsWith("http://")
                || trimmedChatId.startsWith("https://")) {
            return R.string.error_chat_url;
        }
        for (int i = 0; i < trimmedChatId.length(); i++) {
            if (Character.isWhitespace(trimmedChatId.charAt(i))) {
                return R.string.error_chat_spaces;
            }
        }
        return 0;
    }

    /**
     * Builds the sendMessage endpoint. The token is placed in the URL as required by
     * the Telegram Bot API; callers must never log this value.
     */
    public String buildSendMessageUrl() {
        return buildEndpointUrl("sendMessage");
    }

    public String buildSendPhotoUrl() {
        return buildEndpointUrl("sendPhoto");
    }

    public String buildSendVideoUrl() {
        return buildEndpointUrl("sendVideo");
    }

    public String buildSendDocumentUrl() {
        return buildEndpointUrl("sendDocument");
    }

    public String buildGetUpdatesUrl(long offset, int timeoutSeconds) {
        return buildEndpointUrl("getUpdates")
                + "?offset=" + offset
                + "&timeout=" + timeoutSeconds
                + "&allowed_updates=%5B%22message%22%5D";
    }

    private String buildEndpointUrl(String method) {
        return "https://api.telegram.org/bot" + botToken + "/" + method;
    }
}
