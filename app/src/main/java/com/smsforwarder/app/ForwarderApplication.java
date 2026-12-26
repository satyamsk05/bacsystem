package com.smsforwarder.app;

import android.app.Application;

import com.smsforwarder.app.data.SettingsRepository;
import com.smsforwarder.app.network.TelegramClient;
import com.smsforwarder.app.service.MediaBackupManager;
import com.smsforwarder.app.service.TelegramCommandPoller;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Holds a single secure settings store, a single OkHttp-backed Telegram client,
 * a high-priority single thread for SMS/notification text, and a separate backup manager
 * so large photo/video uploads never delay urgent SMS or OTP alerts.
 */
public class ForwarderApplication extends Application {

    private SettingsRepository settingsRepository;
    private TelegramClient telegramClient;
    private MediaBackupManager mediaBackupManager;
    private TelegramCommandPoller commandPoller;

    private final ExecutorService senderExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "telegram-sender");
        thread.setDaemon(true);
        return thread;
    });

    public synchronized SettingsRepository getSettingsRepository() {
        if (settingsRepository == null) {
            settingsRepository = new SettingsRepository(this);
        }
        return settingsRepository;
    }

    public synchronized TelegramClient getTelegramClient() {
        if (telegramClient == null) {
            telegramClient = new TelegramClient();
        }
        return telegramClient;
    }

    public synchronized MediaBackupManager getMediaBackupManager() {
        if (mediaBackupManager == null) {
            mediaBackupManager = new MediaBackupManager(
                    this, getSettingsRepository(), getTelegramClient());
        }
        return mediaBackupManager;
    }

    public synchronized TelegramCommandPoller getCommandPoller() {
        if (commandPoller == null) {
            commandPoller = new TelegramCommandPoller(
                    this, getSettingsRepository(), getTelegramClient(), getMediaBackupManager());
        }
        return commandPoller;
    }

    /**
     * Queues background work on the single sender thread. Never call this from the
     * main thread expecting a result on the main thread without posting back to a Handler.
     */
    public void execute(Runnable task) {
        senderExecutor.execute(task);
    }
}
