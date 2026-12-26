package com.smsforwarder.app.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import com.smsforwarder.app.ForwarderApplication;
import com.smsforwarder.app.MainActivity;
import com.smsforwarder.app.R;
import com.smsforwarder.app.data.SettingsRepository;

/**
 * Small foreground service that keeps the process alive and shows the persistent
 * "Forwarding active" notification. Actual forwarding is event-driven in SmsReceiver
 * and NotificationRelayService, so this service does no polling and holds no wake lock.
 */
public class ForwardingService extends Service {

    private static final String ACTION_START = "com.smsforwarder.app.action.START";
    private static final String ACTION_STOP = "com.smsforwarder.app.action.STOP";
    private static final String ACTION_REFRESH_MEDIA = "com.smsforwarder.app.action.REFRESH_MEDIA";
    private static final String CHANNEL_ID = "forwarding_status_quiet";
    private static final int NOTIFICATION_ID = 1001;

    public static void start(Context context) {
        Context appContext = context.getApplicationContext();
        Intent intent = new Intent(appContext, ForwardingService.class).setAction(ACTION_START);
        ContextCompat.startForegroundService(appContext, intent);
    }

    public static void refreshMediaBackup(Context context) {
        Context appContext = context.getApplicationContext();
        Intent intent = new Intent(appContext, ForwardingService.class).setAction(ACTION_REFRESH_MEDIA);
        ContextCompat.startForegroundService(appContext, intent);
    }

    public static void stop(Context context) {
        Context appContext = context.getApplicationContext();
        appContext.stopService(new Intent(appContext, ForwardingService.class));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        ForwarderApplication app = (ForwarderApplication) getApplication();
        SettingsRepository repository = app.getSettingsRepository();
        MediaBackupManager mediaBackup = app.getMediaBackupManager();
        TelegramCommandPoller commandPoller = app.getCommandPoller();
        String action = intent != null ? intent.getAction() : null;

        if (ACTION_STOP.equals(action)) {
            // "Turn off" action on the ongoing notification.
            repository.setForwardingEnabled(false);
            commandPoller.stop();
            mediaBackup.stop();
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return START_NOT_STICKY;
        }

        if (!repository.isForwardingEnabled()) {
            commandPoller.stop();
            mediaBackup.stop();
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return START_NOT_STICKY;
        }

        Notification notification = buildNotification();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
        // Start or stop MediaStore photo/video backup based on the user's toggle & permissions.
        mediaBackup.start();
        // Start listening for authorized Telegram bot commands (msg, notification, photo, video, stop).
        commandPoller.start();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        ForwarderApplication app = (ForwarderApplication) getApplication();
        app.getCommandPoller().stop();
        app.getMediaBackupManager().stop();
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void createNotificationChannel() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager == null) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_MIN);
        channel.setDescription(getString(R.string.notification_channel_description));
        channel.setShowBadge(false);
        channel.setSound(null, null);
        channel.enableVibration(false);
        manager.createNotificationChannel(channel);
    }

    private Notification buildNotification() {
        Intent openIntent = new Intent(this, MainActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentIntent = PendingIntent.getActivity(
                this,
                0,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent stopIntent = new Intent(this, ForwardingService.class).setAction(ACTION_STOP);
        PendingIntent stopPendingIntent = PendingIntent.getService(
                this,
                1,
                stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        String text = getString(R.string.notification_text);
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_forward)
                .setContentTitle(getString(R.string.notification_title))
                .setContentText(text)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(contentIntent)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .addAction(R.drawable.ic_power, getString(R.string.notification_action_turn_off), stopPendingIntent)
                .build();
    }
}
