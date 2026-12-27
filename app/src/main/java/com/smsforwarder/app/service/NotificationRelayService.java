package com.smsforwarder.app.service;

import android.app.Notification;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Log;

import com.smsforwarder.app.ForwarderApplication;
import com.smsforwarder.app.data.SettingsRepository;
import com.smsforwarder.app.data.TelegramConfig;
import com.smsforwarder.app.network.TelegramClient;
import com.smsforwarder.app.util.MessageFormatter;
import com.smsforwarder.app.util.NotificationFilter;

/**
 * Forwards useful notifications posted by user apps (app name + title + text) to Telegram.
 * System apps, hotspot/tethering alerts, ongoing/progress/foreground-service notifications,
 * group summaries, and rapid duplicates are filtered out to prevent spam.
 */
public class NotificationRelayService extends NotificationListenerService {

    private static final String TAG = "NotificationRelay";

    private final NotificationFilter notificationFilter = new NotificationFilter();

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null || sbn.getNotification() == null) {
            return;
        }

        Context appContext = getApplicationContext();
        if (!(appContext instanceof ForwarderApplication)) {
            return;
        }
        ForwarderApplication app = (ForwarderApplication) appContext;

        Notification notification = sbn.getNotification();
        String packageName = sbn.getPackageName();

        // Fast-path filter before touching storage or extracting extras.
        if (sbn.isOngoing()
                || NotificationFilter.shouldSkipPackage(packageName, appContext.getPackageName())
                || NotificationFilter.shouldSkipFlagsOrCategory(notification.flags, notification.category)) {
            return;
        }

        SettingsRepository repository = app.getSettingsRepository();
        if (!repository.isForwardingEnabled() || !repository.isNotificationEnabled()) {
            return;
        }
        TelegramConfig config = repository.getConfigForBotId(repository.getNotificationTargetBot());
        if (config == null) {
            return;
        }

        Bundle extras = notification.extras;
        if (extras == null) {
            return;
        }
        String title = charSequenceToString(extras.getCharSequence(Notification.EXTRA_TITLE));
        String text = extractText(extras);
        if (!notificationFilter.shouldForward(
                packageName,
                appContext.getPackageName(),
                notification.flags,
                notification.category,
                title,
                text,
                System.currentTimeMillis())) {
            return;
        }

        String appName = resolveAppName(appContext, packageName);
        String message = MessageFormatter.formatNotification(appName, title, text);

        final TelegramClient client = app.getTelegramClient();
        try {
            app.execute(() -> {
                TelegramClient.SendResult result = client.sendMessage(config, message);
                if (!result.isSuccess()) {
                    // Error text is sanitized by TelegramClient; never log notification content.
                    Log.w(TAG, "Notification not forwarded: " + result.getErrorMessage());
                }
            });
        } catch (RuntimeException e) {
            Log.w(TAG, "Notification forwarding could not be scheduled.");
        }
    }

    private static String extractText(Bundle extras) {
        String text = charSequenceToString(extras.getCharSequence(Notification.EXTRA_TEXT));
        if (text.isEmpty()) {
            text = charSequenceToString(extras.getCharSequence(Notification.EXTRA_BIG_TEXT));
        }
        if (text.isEmpty()) {
            text = charSequenceToString(extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT));
        }
        if (text.isEmpty()) {
            CharSequence[] lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
            if (lines != null) {
                StringBuilder builder = new StringBuilder();
                for (CharSequence line : lines) {
                    String value = charSequenceToString(line);
                    if (!value.isEmpty()) {
                        if (builder.length() > 0) {
                            builder.append('\n');
                        }
                        builder.append(value);
                    }
                }
                text = builder.toString();
            }
        }
        return text;
    }

    private static String charSequenceToString(CharSequence value) {
        return value == null ? "" : value.toString().trim();
    }

    @SuppressWarnings("deprecation")
    private static String resolveAppName(Context context, String packageName) {
        PackageManager packageManager = context.getPackageManager();
        try {
            ApplicationInfo info = packageManager.getApplicationInfo(packageName, 0);
            CharSequence label = packageManager.getApplicationLabel(info);
            return label == null ? packageName : label.toString();
        } catch (PackageManager.NameNotFoundException e) {
            return packageName;
        }
    }
}
