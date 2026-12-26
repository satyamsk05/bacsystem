package com.smsforwarder.app.util;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.PowerManager;

import androidx.core.app.NotificationManagerCompat;

import java.util.ArrayList;
import java.util.List;

public final class PermissionHelper {

    private PermissionHelper() {
    }

    /**
     * Runtime permissions needed before forwarding can be switched on:
     * RECEIVE_SMS, READ_SMS and (on Android 13+) POST_NOTIFICATIONS for the ongoing notification.
     */
    public static String[] getMissingRuntimePermissions(Context context) {
        List<String> missing = new ArrayList<>();
        addIfMissing(context, missing, Manifest.permission.RECEIVE_SMS);
        addIfMissing(context, missing, Manifest.permission.READ_SMS);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            addIfMissing(context, missing, Manifest.permission.POST_NOTIFICATIONS);
        }
        return missing.toArray(new String[0]);
    }

    public static boolean hasRuntimePermissions(Context context) {
        return getMissingRuntimePermissions(context).length == 0;
    }

    /**
     * Used by the SMS receiver: only SMS permissions matter for reading an incoming message.
     */
    public static boolean hasSmsPermissions(Context context) {
        return isGranted(context, Manifest.permission.RECEIVE_SMS)
                && isGranted(context, Manifest.permission.READ_SMS);
    }

    public static boolean hasNotificationListenerAccess(Context context) {
        return NotificationManagerCompat.getEnabledListenerPackages(context)
                .contains(context.getPackageName());
    }

    public static boolean isIgnoringBatteryOptimizations(Context context) {
        PowerManager powerManager = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        return powerManager != null
                && powerManager.isIgnoringBatteryOptimizations(context.getPackageName());
    }

    /**
     * Runtime permissions needed for backing up photos and videos to Telegram.
     * Supports Android 14+ partial access (READ_MEDIA_VISUAL_USER_SELECTED).
     */
    public static String[] getMissingMediaPermissions(Context context) {
        if (hasMediaPermissions(context)) {
            return new String[0];
        }
        List<String> missing = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            addIfMissing(context, missing, Manifest.permission.READ_MEDIA_IMAGES);
            addIfMissing(context, missing, Manifest.permission.READ_MEDIA_VIDEO);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                addIfMissing(context, missing, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED);
            }
        } else {
            addIfMissing(context, missing, Manifest.permission.READ_EXTERNAL_STORAGE);
        }
        return missing.toArray(new String[0]);
    }

    public static boolean hasMediaPermissions(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            boolean fullGranted = isGranted(context, Manifest.permission.READ_MEDIA_IMAGES)
                    && isGranted(context, Manifest.permission.READ_MEDIA_VIDEO);
            if (fullGranted) {
                return true;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                return isGranted(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED);
            }
            return false;
        }
        return isGranted(context, Manifest.permission.READ_EXTERNAL_STORAGE);
    }

    public static boolean hasPartialMediaAccessOnly(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return false;
        }
        boolean fullGranted = isGranted(context, Manifest.permission.READ_MEDIA_IMAGES)
                && isGranted(context, Manifest.permission.READ_MEDIA_VIDEO);
        return !fullGranted
                && isGranted(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED);
    }

    private static void addIfMissing(Context context, List<String> missing, String permission) {
        if (!isGranted(context, permission)) {
            missing.add(permission);
        }
    }

    private static boolean isGranted(Context context, String permission) {
        return context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }
}
