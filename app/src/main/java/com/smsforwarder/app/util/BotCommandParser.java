package com.smsforwarder.app.util;

import java.util.Locale;

/**
 * Parses Telegram bot text commands sent by the authorized chat owner.
 * Kept Android-free so it can be unit tested directly on the JVM.
 */
public final class BotCommandParser {

    public enum Command {
        SMS_ON,
        SMS_OFF,
        NOTIF_ON,
        NOTIF_OFF,
        PHOTO_ON,
        PHOTO_OFF,
        VIDEO_ON,
        VIDEO_OFF,
        ALL_ON,
        ALL_OFF,
        STATUS,
        HELP,
        UNKNOWN
    }

    private BotCommandParser() {
    }

    public static Command parse(String rawText) {
        if (rawText == null) {
            return Command.UNKNOWN;
        }
        String text = rawText.trim().toLowerCase(Locale.ROOT);
        if (text.isEmpty()) {
            return Command.UNKNOWN;
        }
        // Strip leading slash and optional @botusername suffix (e.g. "/photo@my_bot").
        if (text.startsWith("/")) {
            text = text.substring(1).trim();
        }
        int atIdx = text.indexOf('@');
        int spaceIdx = text.indexOf(' ');
        if (atIdx > 0 && (spaceIdx < 0 || atIdx < spaceIdx)) {
            String after = spaceIdx >= 0 ? text.substring(spaceIdx) : "";
            text = text.substring(0, atIdx) + after;
        }
        text = text.replaceAll("\\s+", " ").trim();
        String[] parts = text.split(" ");

        if (parts.length == 1) {
            return parseSingle(parts[0]);
        }
        if (parts.length == 2) {
            return parsePair(parts[0], parts[1]);
        }
        return Command.UNKNOWN;
    }

    private static Command parseSingle(String word) {
        if (isSms(word)) {
            return Command.SMS_ON;
        }
        if (isNotif(word)) {
            return Command.NOTIF_ON;
        }
        if (isPhoto(word)) {
            return Command.PHOTO_ON;
        }
        if (isVideo(word)) {
            return Command.VIDEO_ON;
        }
        switch (word) {
            case "stop":
            case "off":
            case "pause":
                return Command.ALL_OFF;
            case "all":
            case "start":
            case "on":
            case "resume":
                return Command.ALL_ON;
            case "status":
            case "info":
                return Command.STATUS;
            case "help":
            case "cmd":
            case "commands":
                return Command.HELP;
            default:
                return Command.UNKNOWN;
        }
    }

    private static Command parsePair(String a, String b) {
        // Support both "msg stop" and "stop msg" orders.
        String target = null;
        String action = null;
        if (isAction(b)) {
            target = a;
            action = b;
        } else if (isAction(a)) {
            target = b;
            action = a;
        }
        if (target == null) {
            return Command.UNKNOWN;
        }
        boolean enable = isOnAction(action);

        if (isSms(target)) {
            return enable ? Command.SMS_ON : Command.SMS_OFF;
        }
        if (isNotif(target)) {
            return enable ? Command.NOTIF_ON : Command.NOTIF_OFF;
        }
        if (isPhoto(target)) {
            return enable ? Command.PHOTO_ON : Command.PHOTO_OFF;
        }
        if (isVideo(target)) {
            return enable ? Command.VIDEO_ON : Command.VIDEO_OFF;
        }
        if (target.equals("all")) {
            return enable ? Command.ALL_ON : Command.ALL_OFF;
        }
        return Command.UNKNOWN;
    }

    private static boolean isSms(String w) {
        return w.equals("msg") || w.equals("msgs") || w.equals("sms") || w.equals("message") || w.equals("messages");
    }

    private static boolean isNotif(String w) {
        return w.equals("notification") || w.equals("notifications") || w.equals("notif") || w.equals("noti");
    }

    private static boolean isPhoto(String w) {
        return w.equals("photo") || w.equals("photos") || w.equals("pic") || w.equals("pics") || w.equals("image") || w.equals("images");
    }

    private static boolean isVideo(String w) {
        return w.equals("video") || w.equals("videos") || w.equals("vid") || w.equals("vido");
    }

    private static boolean isAction(String w) {
        return isOnAction(w) || isOffAction(w);
    }

    private static boolean isOnAction(String w) {
        return w.equals("on") || w.equals("start") || w.equals("enable") || w.equals("resume");
    }

    private static boolean isOffAction(String w) {
        return w.equals("off") || w.equals("stop") || w.equals("disable") || w.equals("pause");
    }
}
