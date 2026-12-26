package com.smsforwarder.app;

import android.app.Application;

import com.smsforwarder.app.data.SettingsRepository;
import com.smsforwarder.app.network.TelegramClient;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Holds a single secure settings store, a single OkHttp-backed Telegram client and a
 * single background sender thread. All Telegram calls are serialized through this one
 * thread, so messages are delivered in order without spawning threads per event.
 */
public class ForwarderApplication extends Application {

    private SettingsRepository settingsRepository;
    private TelegramClient telegramClient;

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

    /**
     * Queues background work on the single sender thread. Never call this from the
     * main thread expecting a result on the main thread without posting back to a Handler.
     */
    public void execute(Runnable task) {
        senderExecutor.execute(task);
    }
}
