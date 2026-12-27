package com.smsforwarder.app.service;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.Log;

import com.smsforwarder.app.data.SettingsRepository;
import com.smsforwarder.app.data.TelegramConfig;
import com.smsforwarder.app.network.TelegramClient;
import com.smsforwarder.app.util.PermissionHelper;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Watches MediaStore for photos and videos and uploads them sequentially to Telegram
 * on a dedicated background thread (separate from SMS/notification text forwarding).
 *
 * Telegram Bot API limits:
 * - sendPhoto: 10 MB (larger photos up to 50 MB are sent via sendDocument)
 * - sendVideo / sendDocument: 50 MB (larger files are skipped and recorded)
 */
public final class MediaBackupManager {

    private static final String TAG = "MediaBackup";
    private static final String PREFS_NAME = "media_backup_state";
    private static final String KEY_SENT_IDS = "sent_media_ids";
    private static final String KEY_SKIPPED_IDS = "skipped_media_ids";
    private static final String KEY_SYNCED_COUNT = "synced_count";
    private static final String KEY_SKIPPED_COUNT = "skipped_count";

    private static final long MAX_PHOTO_BYTES = 10L * 1024L * 1024L;
    private static final long MAX_TELEGRAM_BYTES = 50L * 1024L * 1024L;
    private static final long DEBOUNCE_DELAY_MS = 3_000L;
    private static final long UPLOAD_DELAY_MS = 1_500L;
    private static final int MAX_ITEMS_PER_PASS = 200;

    private final Context appContext;
    private final SettingsRepository settingsRepository;
    private final TelegramClient telegramClient;
    private final SharedPreferences statePrefs;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "media-backup");
        thread.setDaemon(true);
        return thread;
    });

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean scanInFlight = new AtomicBoolean(false);
    private final AtomicBoolean rescanRequested = new AtomicBoolean(false);
    private boolean observersRegistered = false;

    private volatile int syncedCount;
    private volatile int skippedCount;
    private volatile boolean uploadingNow;

    private final Runnable debouncedScan = this::triggerScan;

    private final ContentObserver mediaObserver = new ContentObserver(mainHandler) {
        @Override
        public void onChange(boolean selfChange) {
            onChange(selfChange, null);
        }

        @Override
        public void onChange(boolean selfChange, Uri uri) {
            if (!running.get()) {
                return;
            }
            mainHandler.removeCallbacks(debouncedScan);
            mainHandler.postDelayed(debouncedScan, DEBOUNCE_DELAY_MS);
        }
    };

    public MediaBackupManager(Context context, SettingsRepository settingsRepository,
                              TelegramClient telegramClient) {
        this.appContext = context.getApplicationContext();
        this.settingsRepository = settingsRepository;
        this.telegramClient = telegramClient;
        this.statePrefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        this.syncedCount = statePrefs.getInt(KEY_SYNCED_COUNT, 0);
        this.skippedCount = statePrefs.getInt(KEY_SKIPPED_COUNT, 0);
    }

    public synchronized void start() {
        if (!settingsRepository.isForwardingEnabled()
                || !settingsRepository.isMediaBackupEnabled()
                || !PermissionHelper.hasMediaPermissions(appContext)) {
            stop();
            return;
        }
        running.set(true);
        if (!observersRegistered) {
            ContentResolver resolver = appContext.getContentResolver();
            resolver.registerContentObserver(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, mediaObserver);
            resolver.registerContentObserver(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, mediaObserver);
            observersRegistered = true;
        }
        triggerScan();
    }

    public synchronized void stop() {
        running.set(false);
        mainHandler.removeCallbacks(debouncedScan);
        if (observersRegistered) {
            try {
                appContext.getContentResolver().unregisterContentObserver(mediaObserver);
            } catch (RuntimeException ignored) {
                // Already unregistered.
            }
            observersRegistered = false;
        }
    }

    public void triggerScan() {
        if (!running.get()) {
            return;
        }
        if (!scanInFlight.compareAndSet(false, true)) {
            rescanRequested.set(true);
            return;
        }
        executor.execute(() -> {
            try {
                do {
                    rescanRequested.set(false);
                    runSyncPass();
                } while (running.get() && rescanRequested.get());
            } finally {
                uploadingNow = false;
                scanInFlight.set(false);
            }
        });
    }

    public int getSyncedCount() {
        return syncedCount;
    }

    public int getSkippedCount() {
        return skippedCount;
    }

    public boolean isUploading() {
        return uploadingNow;
    }

    private void runSyncPass() {
        if (!isActive()) {
            return;
        }

        Set<String> sentIds = new HashSet<>(getStringSet(KEY_SENT_IDS));
        Set<String> skippedIds = new HashSet<>(getStringSet(KEY_SKIPPED_IDS));

        List<MediaItem> pending = new ArrayList<>();
        if (settingsRepository.getConfigForBotId(settingsRepository.getPhotoTargetBot()) != null) {
            collectMedia(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, false, sentIds, skippedIds, pending);
        }
        if (settingsRepository.getConfigForBotId(settingsRepository.getVideoTargetBot()) != null) {
            collectMedia(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, sentIds, skippedIds, pending);
        }

        if (pending.isEmpty()) {
            return;
        }

        // Upload newest photos and videos first so recent media arrives right away.
        pending.sort((a, b) -> Long.compare(b.dateAddedSec, a.dateAddedSec));

        int processed = 0;
        for (MediaItem item : pending) {
            if (!isActive() || processed >= MAX_ITEMS_PER_PASS) {
                break;
            }
            processed++;

            if (item.sizeBytes <= 0) {
                continue;
            }
            if (item.sizeBytes > MAX_TELEGRAM_BYTES) {
                skippedIds.add(item.key);
                skippedCount++;
                saveSetAndCounts(KEY_SKIPPED_IDS, skippedIds);
                continue;
            }

            String targetBot = item.isVideo
                    ? settingsRepository.getVideoTargetBot()
                    : settingsRepository.getPhotoTargetBot();
            TelegramConfig config = settingsRepository.getConfigForBotId(targetBot);
            if (config == null) {
                continue;
            }
            uploadingNow = true;
            TelegramClient.SendResult result = uploadItem(config, item);
            if (!result.isSuccess() && result.getStatusCode() == 429) {
                int waitSec = Math.min(60, Math.max(2, result.getRetryAfterSeconds() + 1));
                if (!sleepQuietly(waitSec * 1000L)) {
                    break;
                }
                if (!isActive()) {
                    break;
                }
                result = uploadItem(config, item);
            }

            if (result.isSuccess()) {
                sentIds.add(item.key);
                syncedCount++;
                saveSetAndCounts(KEY_SENT_IDS, sentIds);
            } else {
                Log.w(TAG, "Media upload failed: " + result.getErrorMessage());
                // Stop current pass on auth/chat errors instead of hammering the API.
                if (result.getStatusCode() == 401
                        || result.getStatusCode() == 403
                        || result.getStatusCode() == 404) {
                    break;
                }
                if (result.getStatusCode() == 413) {
                    skippedIds.add(item.key);
                    skippedCount++;
                    saveSetAndCounts(KEY_SKIPPED_IDS, skippedIds);
                }
            }

            if (!sleepQuietly(UPLOAD_DELAY_MS)) {
                break;
            }
        }

        // If more items remain beyond the pass cap, schedule another pass shortly.
        if (isActive() && pending.size() > MAX_ITEMS_PER_PASS) {
            rescanRequested.set(true);
        }
    }

    private TelegramClient.SendResult uploadItem(TelegramConfig config, MediaItem item) {
        ContentResolver resolver = appContext.getContentResolver();
        TelegramClient.InputStreamProvider provider = () -> resolver.openInputStream(item.uri);
        String prefix = item.isVideo ? "Video: " : "Photo: ";
        String caption = prefix + item.displayName;

        if (item.isVideo) {
            return telegramClient.sendVideo(
                    config, item.displayName, item.mimeType, caption, item.sizeBytes, provider);
        }
        if (item.sizeBytes <= MAX_PHOTO_BYTES) {
            return telegramClient.sendPhoto(
                    config, item.displayName, item.mimeType, caption, item.sizeBytes, provider);
        }
        return telegramClient.sendDocument(
                config, item.displayName, item.mimeType, caption, item.sizeBytes, provider);
    }

    private void collectMedia(Uri collectionUri, boolean isVideo,
                              Set<String> sentIds, Set<String> skippedIds,
                              List<MediaItem> out) {
        String keyPrefix = isVideo ? "vid:" : "img:";
        List<String> columns = new ArrayList<>();
        columns.add(MediaStore.MediaColumns._ID);
        columns.add(MediaStore.MediaColumns.DISPLAY_NAME);
        columns.add(MediaStore.MediaColumns.MIME_TYPE);
        columns.add(MediaStore.MediaColumns.SIZE);
        columns.add(MediaStore.MediaColumns.DATE_ADDED);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            columns.add(MediaStore.MediaColumns.IS_PENDING);
        }

        String sortOrder = MediaStore.MediaColumns.DATE_ADDED + " DESC";
        try (Cursor cursor = appContext.getContentResolver().query(
                collectionUri,
                columns.toArray(new String[0]),
                null,
                null,
                sortOrder)) {
            if (cursor == null) {
                return;
            }
            int idIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID);
            int nameIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME);
            int mimeIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE);
            int sizeIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE);
            int dateIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED);
            int pendingIdx = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                    ? cursor.getColumnIndex(MediaStore.MediaColumns.IS_PENDING)
                    : -1;

            int countForType = 0;
            while (cursor.moveToNext() && countForType < MAX_ITEMS_PER_PASS) {
                if (pendingIdx >= 0 && cursor.getInt(pendingIdx) != 0) {
                    continue; // Skip files still being written by Camera/apps.
                }
                long id = cursor.getLong(idIdx);
                String key = keyPrefix + id;
                if (sentIds.contains(key) || skippedIds.contains(key)) {
                    continue;
                }
                String name = cursor.getString(nameIdx);
                if (name == null || name.trim().isEmpty()) {
                    name = isVideo ? ("video_" + id + ".mp4") : ("photo_" + id + ".jpg");
                }
                String mime = cursor.getString(mimeIdx);
                if (mime == null || mime.trim().isEmpty()) {
                    mime = isVideo ? "video/mp4" : "image/jpeg";
                }
                long size = cursor.getLong(sizeIdx);
                long dateAdded = cursor.getLong(dateIdx);
                Uri contentUri = ContentUris.withAppendedId(collectionUri, id);
                out.add(new MediaItem(key, contentUri, name, mime, size, dateAdded, isVideo));
                countForType++;
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Could not query MediaStore.");
        }
    }

    private boolean isActive() {
        return running.get()
                && settingsRepository.isForwardingEnabled()
                && settingsRepository.isMediaBackupEnabled()
                && PermissionHelper.hasMediaPermissions(appContext);
    }

    private Set<String> getStringSet(String key) {
        Set<String> existing = statePrefs.getStringSet(key, null);
        return existing == null ? new HashSet<>() : existing;
    }

    private void saveSetAndCounts(String setKey, Set<String> values) {
        statePrefs.edit()
                .putStringSet(setKey, new HashSet<>(values))
                .putInt(KEY_SYNCED_COUNT, syncedCount)
                .putInt(KEY_SKIPPED_COUNT, skippedCount)
                .apply();
    }

    private boolean sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
            return running.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static final class MediaItem {
        final String key;
        final Uri uri;
        final String displayName;
        final String mimeType;
        final long sizeBytes;
        final long dateAddedSec;
        final boolean isVideo;

        MediaItem(String key, Uri uri, String displayName, String mimeType,
                  long sizeBytes, long dateAddedSec, boolean isVideo) {
            this.key = key;
            this.uri = uri;
            this.displayName = displayName;
            this.mimeType = mimeType;
            this.sizeBytes = sizeBytes;
            this.dateAddedSec = dateAddedSec;
            this.isVideo = isVideo;
        }
    }
}
