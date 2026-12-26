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

/**
 * Forwards notifications posted by other apps (app name + title + text) to Telegram.
 * Group-summary notifications and this app's own notifications are skipped.
 */
public class NotificationRelayService extends NotificationListenerService {

    private static final String TAG = "NotificationRelay";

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

        // Never forward our own foreground-service notification.
        if (appContext.getPackageName().equals(sbn.getPackageName())) {
            return;
        }
        // A group summary repeats the content of its child notifications; skip duplicates.
        if ((sbn.getNotification().flags & Notification.FLAG_GROUP_SUMMARY) != 0) {
            return;
        }

        SettingsRepository repository = app.getSettingsRepository();
        if (!repository.isForwardingEnabled()) {
            return;
        }
        TelegramConfig config = repository.getConfig();
        if (config == null) {
            return;
        }

        Bundle extras = sbn.getNotification().extras;
        if (extras == null) {
            return;
        }
        String title = charSequenceToString(extras.getCharSequence(Notification.EXTRA_TITLE));
        String text = extractText(extras);
        if (title.isEmpty() && text.isEmpty()) {
            return;
        }

        String appName = resolveAppName(appContext, sbn.getPackageName());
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
