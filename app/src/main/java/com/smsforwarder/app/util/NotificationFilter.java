package com.smsforwarder.app.util;

import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Filters out noisy system, hotspot, ongoing, foreground-service, progress, and duplicate
 * notifications so only genuinely useful app notifications are forwarded to Telegram.
 *
 * Kept Android-free so it can be unit tested directly on the JVM.
 */
public final class NotificationFilter {

    // Mirrors android.app.Notification flag bitmasks so unit tests run without Android SDK.
    public static final int FLAG_ONGOING_EVENT = 0x00000002;
    public static final int FLAG_NO_CLEAR = 0x00000020;
    public static final int FLAG_FOREGROUND_SERVICE = 0x00000040;
    public static final int FLAG_GROUP_SUMMARY = 0x00000200;

    private static final long DEDUPE_WINDOW_MS = 60_000L;
    private static final int MAX_DEDUPE_ENTRIES = 128;

    private static final Set<String> BLOCKED_PACKAGES = new HashSet<>(Arrays.asList(
            "android",
            "com.android.systemui",
            "com.android.settings",
            "com.android.bluetooth",
            "com.android.nfc",
            "com.android.hotspot2",
            "com.android.networkstack",
            "com.android.networkstack.tethering",
            "com.android.networkstack.inprocess",
            "com.android.providers.downloads",
            "com.android.providers.downloads.ui",
            "com.android.providers.media",
            "com.android.providers.settings",
            "com.android.providers.telephony",
            "com.android.inputmethod.latin",
            "com.android.incallui",
            "com.android.vending",
            "com.android.updater",
            "com.android.stk",
            "com.google.android.gms",
            "com.google.android.networkstack",
            "com.google.android.networkstack.tethering",
            "com.google.android.setupwizard",
            "com.google.android.apps.wellbeing",
            "com.google.android.inputmethod.latin",
            "com.google.android.projection.gearhead",
            "com.coloros.safecenter",
            "com.coloros.oppoguardelf",
            "com.coloros.battery",
            "com.coloros.phonemanager",
            "com.coloros.notificationmanager",
            "com.coloros.ota",
            "com.oplus.battery",
            "com.oplus.safecenter",
            "com.oplus.wirelesssettings",
            "com.oplus.ota",
            "com.oplus.athena",
            "com.oplus.exsystemservice",
            "com.heytap.market",
            "com.heytap.cloud",
            "com.samsung.android.app.smartcapture",
            "com.samsung.android.lool",
            "com.samsung.android.sm",
            "com.samsung.android.fmm",
            "com.samsung.android.net.wifi",
            "com.samsung.android.forest",
            "com.miui.securitycenter",
            "com.miui.powerkeeper",
            "com.miui.daemon",
            "com.xiaomi.joyose"
    ));

    private static final String[] BLOCKED_PACKAGE_PREFIXES = {
            "com.android.networkstack",
            "com.android.wifi",
            "com.android.bluetooth",
            "com.android.providers.",
            "com.android.internal.",
            "com.qualcomm.",
            "com.mediatek.",
            "com.oplus.wirelesssettings",
            "com.coloros.oppoguardelf",
            "com.coloros.battery",
            "com.oplus.battery",
            "com.google.android.overlay"
    };

    private static final String[] SYSTEM_PACKAGE_PREFIXES = {
            "android.",
            "com.android.",
            "com.oplus.",
            "com.coloros.",
            "com.realme.",
            "com.oneplus.",
            "com.heytap.",
            "com.miui.",
            "com.xiaomi.",
            "com.samsung.android.",
            "com.vivo.",
            "com.iqoo.",
            "com.huawei."
    };

    private static final Set<String> BLOCKED_CATEGORIES = new HashSet<>(Arrays.asList(
            "sys",        // Notification.CATEGORY_SYSTEM
            "service",    // Notification.CATEGORY_SERVICE
            "progress",   // Notification.CATEGORY_PROGRESS
            "status",     // Notification.CATEGORY_STATUS
            "transport",  // Notification.CATEGORY_TRANSPORT
            "navigation", // Notification.CATEGORY_NAVIGATION
            "location_sharing",
            "stopwatch",
            "workout"
    ));

    private static final String[] SYSTEM_NOISE_PHRASES = {
            "hotspot",
            "tethering",
            "usb debugging",
            "charging this device",
            "battery saver",
            "low battery",
            "battery is",
            "power saving",
            "device connected",
            "devices connected",
            "connected to wi-fi",
            "connected to wifi",
            "wi-fi calling",
            "wifi calling",
            "turn off hotspot",
            "mobile data is",
            "no sim",
            "data saver",
            "software update",
            "system update",
            "app is running",
            "displaying over other apps",
            "running in background",
            "using battery"
    };

    private static final String[] GENERIC_PLACEHOLDER_TEXTS = {
            "checking for new messages",
            "checking for messages",
            "syncing",
            "updating",
            "loading",
            "downloading",
            "uploading",
            "backup in progress"
    };

    private final Map<String, Long> recentMessages = new LinkedHashMap<String, Long>(32, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Long> eldest) {
            return size() > MAX_DEDUPE_ENTRIES;
        }
    };

    public boolean shouldForward(String packageName, String ownPackageName, int flags,
                                 String category, String title, String text, long nowMs) {
        if (shouldSkipPackage(packageName, ownPackageName)) {
            return false;
        }
        if (shouldSkipFlagsOrCategory(flags, category)) {
            return false;
        }
        if (shouldSkipContent(packageName, title, text)) {
            return false;
        }
        String dedupeKey = (packageName == null ? "" : packageName)
                + '\0' + normalize(title)
                + '\0' + normalize(text);
        return !isDuplicate(dedupeKey, nowMs);
    }

    public static boolean shouldSkipPackage(String packageName, String ownPackageName) {
        if (packageName == null || packageName.trim().isEmpty()) {
            return true;
        }
        String pkg = packageName.trim().toLowerCase(Locale.ROOT);
        if (ownPackageName != null && pkg.equals(ownPackageName.trim().toLowerCase(Locale.ROOT))) {
            return true;
        }
        if (BLOCKED_PACKAGES.contains(pkg)) {
            return true;
        }
        for (String prefix : BLOCKED_PACKAGE_PREFIXES) {
            if (pkg.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    public static boolean shouldSkipFlagsOrCategory(int flags, String category) {
        if ((flags & FLAG_GROUP_SUMMARY) != 0) {
            return true;
        }
        if ((flags & FLAG_ONGOING_EVENT) != 0) {
            return true;
        }
        if ((flags & FLAG_FOREGROUND_SERVICE) != 0) {
            return true;
        }
        if ((flags & FLAG_NO_CLEAR) != 0) {
            return true;
        }
        if (category != null && BLOCKED_CATEGORIES.contains(category.toLowerCase(Locale.ROOT))) {
            return true;
        }
        return false;
    }

    public static boolean shouldSkipContent(String packageName, String title, String text) {
        String normTitle = normalize(title);
        String normText = normalize(text);
        if (normTitle.isEmpty() && normText.isEmpty()) {
            return true;
        }

        for (String phrase : GENERIC_PLACEHOLDER_TEXTS) {
            if (normText.equals(phrase) || normText.equals(phrase + "…") || normText.equals(phrase + "...")) {
                return true;
            }
        }

        if (isSystemNamespace(packageName)) {
            String combined = normTitle + " " + normText;
            for (String phrase : SYSTEM_NOISE_PHRASES) {
                if (combined.contains(phrase)) {
                    return true;
                }
            }
        }
        return false;
    }

    public synchronized boolean isDuplicate(String key, long nowMs) {
        Long lastSeen = recentMessages.get(key);
        if (lastSeen != null && nowMs - lastSeen >= 0 && nowMs - lastSeen < DEDUPE_WINDOW_MS) {
            return true;
        }
        recentMessages.put(key, nowMs);
        return false;
    }

    private static boolean isSystemNamespace(String packageName) {
        if (packageName == null) {
            return false;
        }
        String pkg = packageName.toLowerCase(Locale.ROOT);
        if (pkg.equals("android")) {
            return true;
        }
        for (String prefix : SYSTEM_PACKAGE_PREFIXES) {
            if (pkg.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}
