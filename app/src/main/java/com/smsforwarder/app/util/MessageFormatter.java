package com.smsforwarder.app.util;

/**
 * Formats outgoing Telegram messages as plain text (no parse_mode), so characters such as
 * '<', '&' or '*' in SMS bodies cannot break Telegram's formatting.
 */
public final class MessageFormatter {

    /** Telegram's hard limit for a single message is 4096 characters. */
    public static final int MAX_TELEGRAM_LENGTH = 4096;
    private static final String TRUNCATION_SUFFIX = "\n… (truncated)";

    private MessageFormatter() {
    }

    public static String formatSms(String sender, String body, String simLabel) {
        String safeSender = isBlank(sender) ? "Unknown sender" : sender.trim();
        String safeSim = isBlank(simLabel) ? "Unknown SIM" : simLabel.trim();
        String safeBody = isBlank(body) ? "(empty message)" : body;

        return "📩 SMS received\n"
                + "SIM: " + safeSim + "\n"
                + "From: " + safeSender + "\n"
                + "Message:\n"
                + safeBody;
    }

    public static String formatNotification(String appName, String title, String text) {
        String safeApp = isBlank(appName) ? "Unknown app" : appName.trim();
        String safeTitle = isBlank(title) ? "" : title.trim();
        String safeText = isBlank(text) ? "" : text.trim();

        StringBuilder builder = new StringBuilder();
        builder.append("🔔 Notification\n");
        builder.append("App: ").append(safeApp).append('\n');
        if (!safeTitle.isEmpty()) {
            builder.append("Title: ").append(safeTitle).append('\n');
        }
        if (!safeText.isEmpty()) {
            builder.append("Text:\n").append(safeText);
        }
        return builder.toString().trim();
    }

    public static String formatTest() {
        return "✅ Test message from SMS Forwarder. Your bot token and Chat ID work.";
    }

    /**
     * Clamps a message to Telegram's limit without splitting a surrogate pair.
     */
    public static String clamp(String text) {
        if (text == null) {
            return "";
        }
        if (text.length() <= MAX_TELEGRAM_LENGTH) {
            return text;
        }
        int keep = MAX_TELEGRAM_LENGTH - TRUNCATION_SUFFIX.length();
        if (keep > 0 && Character.isHighSurrogate(text.charAt(keep - 1))) {
            keep--;
        }
        return text.substring(0, keep) + TRUNCATION_SUFFIX;
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
