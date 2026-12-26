package com.smsforwarder.app.network;

import com.smsforwarder.app.data.TelegramConfig;
import com.smsforwarder.app.util.MessageFormatter;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

import okhttp3.FormBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * The only network client in the app. It talks exclusively to the Telegram Bot API
 * endpoint https://api.telegram.org/bot&lt;token&gt;/sendMessage.
 *
 * Calls are synchronous and must run on a background thread. Error messages are sanitized
 * so the bot token never ends up in UI text or logs.
 */
public final class TelegramClient {

    private static final int CONNECT_TIMEOUT_SECONDS = 5;
    private static final int IO_TIMEOUT_SECONDS = 8;
    private static final int CALL_TIMEOUT_SECONDS = 10;

    private final OkHttpClient httpClient;

    public TelegramClient() {
        httpClient = new OkHttpClient.Builder()
                .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .readTimeout(IO_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .writeTimeout(IO_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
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

        try (Response response = httpClient.newCall(request).execute()) {
            ResponseBody responseBody = response.body();
            String responseText = responseBody == null ? "" : responseBody.string();
            if (response.isSuccessful()) {
                return SendResult.success();
            }
            return SendResult.failure(describeError(response.code(), responseText));
        } catch (IOException e) {
            // Deliberately not using e.getMessage(): transport errors can contain the URL,
            // which includes the bot token.
            return SendResult.failure("Network error while contacting Telegram. Check your internet connection.");
        } catch (RuntimeException e) {
            return SendResult.failure("Could not contact Telegram.");
        }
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
            case 429:
                return "Telegram rate limit reached (429). Try again shortly.";
            default:
                return "Telegram error (" + statusCode + ")"
                        + (description != null ? ": " + description : "") + ".";
        }
    }

    public static final class SendResult {
        private final boolean success;
        private final String errorMessage;

        private SendResult(boolean success, String errorMessage) {
            this.success = success;
            this.errorMessage = errorMessage;
        }

        public static SendResult success() {
            return new SendResult(true, null);
        }

        public static SendResult failure(String message) {
            return new SendResult(false, message);
        }

        public boolean isSuccess() {
            return success;
        }

        public String getErrorMessage() {
            return errorMessage;
        }
    }
}
