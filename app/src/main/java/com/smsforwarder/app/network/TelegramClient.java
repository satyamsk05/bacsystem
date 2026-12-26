package com.smsforwarder.app.network;

import com.smsforwarder.app.data.TelegramConfig;
import com.smsforwarder.app.util.MessageFormatter;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

import okhttp3.FormBody;
import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.BufferedSink;
import okio.Okio;
import okio.Source;

/**
 * The only network client in the app. It talks exclusively to Telegram Bot API endpoints
 * under https://api.telegram.org/bot&lt;token&gt;/ (sendMessage, sendPhoto, sendVideo, sendDocument).
 *
 * Calls are synchronous and must run on a background thread. Error messages are sanitized
 * so the bot token never ends up in UI text or logs.
 */
public final class TelegramClient {

    private static final int CONNECT_TIMEOUT_SECONDS = 5;
    private static final int IO_TIMEOUT_SECONDS = 8;
    private static final int CALL_TIMEOUT_SECONDS = 10;

    private static final int MEDIA_CONNECT_TIMEOUT_SECONDS = 15;
    private static final int MEDIA_WRITE_TIMEOUT_SECONDS = 90;
    private static final int MEDIA_READ_TIMEOUT_SECONDS = 60;
    private static final int MEDIA_CALL_TIMEOUT_SECONDS = 120;

    private static final int POLL_CONNECT_TIMEOUT_SECONDS = 10;
    private static final int POLL_READ_TIMEOUT_SECONDS = 35;
    private static final int POLL_CALL_TIMEOUT_SECONDS = 40;

    private final OkHttpClient httpClient;
    private final OkHttpClient mediaHttpClient;
    private final OkHttpClient pollingHttpClient;

    public TelegramClient() {
        httpClient = new OkHttpClient.Builder()
                .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .readTimeout(IO_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .writeTimeout(IO_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build();
        mediaHttpClient = new OkHttpClient.Builder()
                .connectTimeout(MEDIA_CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .readTimeout(MEDIA_READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .writeTimeout(MEDIA_WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .callTimeout(MEDIA_CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build();
        pollingHttpClient = new OkHttpClient.Builder()
                .connectTimeout(POLL_CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .readTimeout(POLL_READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .writeTimeout(IO_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .callTimeout(POLL_CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build();
    }

    public SendResult sendMessage(TelegramConfig config, String rawText) {
        if (config == null || !config.isComplete()) {
            return SendResult.failure("Telegram is not configured.");
        }
        String text = MessageFormatter.clamp(rawText);
        if (text.trim().isEmpty()) {
            return SendResult.failure("Nothing to send.");
        }

        RequestBody body = new FormBody.Builder()
                .add("chat_id", config.getChatId())
                .add("text", text)
                .add("disable_web_page_preview", "true")
                .build();
        Request request = new Request.Builder()
                .url(config.buildSendMessageUrl())
                .post(body)
                .build();

        return execute(httpClient, request);
    }

    public SendResult sendPhoto(TelegramConfig config, String fileName, String mimeType,
                                String caption, long contentLength, InputStreamProvider streamProvider) {
        return sendMedia(config, config.buildSendPhotoUrl(), "photo",
                fileName, mimeType, caption, contentLength, streamProvider, false);
    }

    public SendResult sendVideo(TelegramConfig config, String fileName, String mimeType,
                                String caption, long contentLength, InputStreamProvider streamProvider) {
        return sendMedia(config, config.buildSendVideoUrl(), "video",
                fileName, mimeType, caption, contentLength, streamProvider, true);
    }

    public SendResult sendDocument(TelegramConfig config, String fileName, String mimeType,
                                   String caption, long contentLength, InputStreamProvider streamProvider) {
        return sendMedia(config, config.buildSendDocumentUrl(), "document",
                fileName, mimeType, caption, contentLength, streamProvider, false);
    }

    public UpdatesResult getUpdates(TelegramConfig config, long offset, int timeoutSeconds) {
        if (config == null || !config.isComplete()) {
            return UpdatesResult.failure(0, 0);
        }
        Request request = new Request.Builder()
                .url(config.buildGetUpdatesUrl(offset, timeoutSeconds))
                .get()
                .build();
        try (Response response = pollingHttpClient.newCall(request).execute()) {
            ResponseBody body = response.body();
            String text = body == null ? "" : body.string();
            if (!response.isSuccessful()) {
                return UpdatesResult.failure(response.code(), parseRetryAfter(response.code(), text));
            }
            JSONObject json = new JSONObject(text);
            if (!json.optBoolean("ok", false)) {
                return UpdatesResult.failure(response.code(), 0);
            }
            JSONArray array = json.optJSONArray("result");
            if (array == null || array.length() == 0) {
                return UpdatesResult.success(Collections.emptyList());
            }
            List<BotUpdate> updates = new ArrayList<>(array.length());
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item == null) {
                    continue;
                }
                long updateId = item.optLong("update_id", -1L);
                if (updateId < 0) {
                    continue;
                }
                JSONObject message = item.optJSONObject("message");
                if (message == null) {
                    updates.add(new BotUpdate(updateId, "", ""));
                    continue;
                }
                JSONObject chat = message.optJSONObject("chat");
                String chatId = chat != null ? String.valueOf(chat.optLong("id", 0L)) : "";
                if ("0".equals(chatId) && chat != null) {
                    String username = chat.optString("username", "").trim();
                    if (!username.isEmpty()) {
                        chatId = "@" + username;
                    }
                }
                String msgText = message.optString("text", "").trim();
                updates.add(new BotUpdate(updateId, chatId, msgText));
            }
            return UpdatesResult.success(updates);
        } catch (IOException | JSONException | RuntimeException e) {
            return UpdatesResult.failure(0, 0);
        }
    }

    private SendResult sendMedia(TelegramConfig config, String url, String fieldName,
                                 String fileName, String mimeType, String caption,
                                 long contentLength, InputStreamProvider streamProvider,
                                 boolean supportsStreaming) {
        if (config == null || !config.isComplete()) {
            return SendResult.failure("Telegram is not configured.");
        }
        if (streamProvider == null) {
            return SendResult.failure("No media stream provided.");
        }

        final MediaType mediaType = MediaType.parse(
                mimeType != null && !mimeType.trim().isEmpty()
                        ? mimeType
                        : "application/octet-stream");
        final RequestBody fileBody = new RequestBody() {
            @Override
            public MediaType contentType() {
                return mediaType;
            }

            @Override
            public long contentLength() {
                return contentLength > 0 ? contentLength : -1L;
            }

            @Override
            public void writeTo(BufferedSink sink) throws IOException {
                try (InputStream in = streamProvider.open()) {
                    if (in == null) {
                        throw new IOException("Could not open media stream");
                    }
                    try (Source source = Okio.source(in)) {
                        sink.writeAll(source);
                    }
                }
            }
        };

        MultipartBody.Builder form = new MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("chat_id", config.getChatId())
                .addFormDataPart(fieldName, fileName != null && !fileName.isEmpty() ? fileName : "media", fileBody);

        if (caption != null && !caption.trim().isEmpty()) {
            String trimmed = caption.trim();
            if (trimmed.length() > 1000) {
                trimmed = trimmed.substring(0, 997) + "…";
            }
            form.addFormDataPart("caption", trimmed);
        }
        if (supportsStreaming) {
            form.addFormDataPart("supports_streaming", "true");
        }

        Request request = new Request.Builder()
                .url(url)
                .post(form.build())
                .build();

        return execute(mediaHttpClient, request);
    }

    private SendResult execute(OkHttpClient client, Request request) {
        try (Response response = client.newCall(request).execute()) {
            ResponseBody responseBody = response.body();
            String responseText = responseBody == null ? "" : responseBody.string();
            if (response.isSuccessful()) {
                return SendResult.success();
            }
            int retryAfter = parseRetryAfter(response.code(), responseText);
            return SendResult.failure(describeError(response.code(), responseText), response.code(), retryAfter);
        } catch (IOException e) {
            // Deliberately not using e.getMessage(): transport errors can contain the URL,
            // which includes the bot token.
            return SendResult.failure("Network error while contacting Telegram. Check your internet connection.");
        } catch (RuntimeException e) {
            return SendResult.failure("Could not contact Telegram.");
        }
    }

    private static int parseRetryAfter(int statusCode, String responseText) {
        if (statusCode != 429) {
            return 0;
        }
        try {
            JSONObject json = new JSONObject(responseText);
            JSONObject params = json.optJSONObject("parameters");
            if (params != null) {
                return Math.max(0, params.optInt("retry_after", 0));
            }
        } catch (JSONException ignored) {
            // Fall back to 0.
        }
        return 0;
    }

    private static String describeError(int statusCode, String responseText) {
        String description = null;
        try {
            JSONObject json = new JSONObject(responseText);
            String value = json.optString("description", "").trim();
            if (!value.isEmpty()) {
                description = value.length() > 160 ? value.substring(0, 157) + "…" : value;
            }
        } catch (JSONException ignored) {
            // Response was not JSON; fall back to a generic message.
        }

        switch (statusCode) {
            case 400:
                return "Telegram rejected the request (400)"
                        + (description != null ? ": " + description : "")
                        + ". Check the Chat ID.";
            case 401:
            case 404:
                return "Telegram rejected the bot token (" + statusCode + "). Check the token and try again.";
            case 403:
                return "Telegram refused delivery (403)"
                        + (description != null ? ": " + description : "")
                        + ". Make sure the bot can message this chat.";
            case 413:
                return "File is too large for Telegram Bot API (limit: 50 MB).";
            case 429:
                return "Telegram rate limit reached (429). Try again shortly.";
            default:
                return "Telegram error (" + statusCode + ")"
                        + (description != null ? ": " + description : "") + ".";
        }
    }

    public interface InputStreamProvider {
        InputStream open() throws IOException;
    }

    public static final class BotUpdate {
        public final long updateId;
        public final String chatId;
        public final String text;

        public BotUpdate(long updateId, String chatId, String text) {
            this.updateId = updateId;
            this.chatId = chatId == null ? "" : chatId.trim();
            this.text = text == null ? "" : text.trim();
        }
    }

    public static final class UpdatesResult {
        public final boolean success;
        public final List<BotUpdate> updates;
        public final int statusCode;
        public final int retryAfterSeconds;

        private UpdatesResult(boolean success, List<BotUpdate> updates, int statusCode, int retryAfterSeconds) {
            this.success = success;
            this.updates = updates;
            this.statusCode = statusCode;
            this.retryAfterSeconds = retryAfterSeconds;
        }

        public static UpdatesResult success(List<BotUpdate> updates) {
            return new UpdatesResult(true, updates, 200, 0);
        }

        public static UpdatesResult failure(int statusCode, int retryAfterSeconds) {
            return new UpdatesResult(false, Collections.emptyList(), statusCode, retryAfterSeconds);
        }
    }

    public static final class SendResult {
        private final boolean success;
        private final String errorMessage;
        private final int statusCode;
        private final int retryAfterSeconds;

        private SendResult(boolean success, String errorMessage, int statusCode, int retryAfterSeconds) {
            this.success = success;
            this.errorMessage = errorMessage;
            this.statusCode = statusCode;
            this.retryAfterSeconds = retryAfterSeconds;
        }

        public static SendResult success() {
            return new SendResult(true, null, 200, 0);
        }

        public static SendResult failure(String message) {
            return new SendResult(false, message, 0, 0);
        }

        public static SendResult failure(String message, int statusCode, int retryAfterSeconds) {
            return new SendResult(false, message, statusCode, retryAfterSeconds);
        }

        public boolean isSuccess() {
            return success;
        }

        public String getErrorMessage() {
            return errorMessage;
        }

        public int getStatusCode() {
            return statusCode;
        }

        public int getRetryAfterSeconds() {
            return retryAfterSeconds;
        }
    }
}
