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

    private static void addIfMissing(Context context, List<String> missing, String permission) {
        if (!isGranted(context, permission)) {
            missing.add(permission);
        }
    }

    private static boolean isGranted(Context context, String permission) {
        return context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }
}
