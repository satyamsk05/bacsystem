package com.smsforwarder.app.receiver;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.telephony.SmsMessage;
import android.util.Log;

import com.smsforwarder.app.ForwarderApplication;
import com.smsforwarder.app.data.SettingsRepository;
import com.smsforwarder.app.data.TelegramConfig;
import com.smsforwarder.app.network.TelegramClient;
import com.smsforwarder.app.util.MessageFormatter;
import com.smsforwarder.app.util.PermissionHelper;
import com.smsforwarder.app.util.SimSlotResolver;

/**
 * Forwards every incoming SMS (on any SIM) to Telegram. Registered in the manifest for
 * android.provider.Telephony.SMS_RECEIVED.
 */
public class SmsReceiver extends BroadcastReceiver {

    private static final String TAG = "SmsReceiver";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !android.provider.Telephony.Sms.Intents.SMS_RECEIVED_ACTION.equals(intent.getAction())) {
            return;
        }

        Context appContext = context.getApplicationContext();
        if (!(appContext instanceof ForwarderApplication)) {
            return;
        }
        ForwarderApplication app = (ForwarderApplication) appContext;
        SettingsRepository repository = app.getSettingsRepository();

        if (!repository.isForwardingEnabled()
                || !repository.isSmsEnabled()
                || !PermissionHelper.hasSmsPermissions(appContext)) {
            return;
        }
        TelegramConfig config = repository.getConfigForBotId(repository.getSmsTargetBot());
        if (config == null) {
            return;
        }

        SmsMessage[] parts = android.provider.Telephony.Sms.Intents.getMessagesFromIntent(intent);
        if (parts == null || parts.length == 0) {
            return;
        }

        String sender = null;
        StringBuilder body = new StringBuilder();
        for (SmsMessage part : parts) {
            if (part == null) {
                continue;
            }
            if (sender == null) {
                String address = part.getDisplayOriginatingAddress();
                if (address == null || address.trim().isEmpty()) {
                    address = part.getOriginatingAddress();
                }
                if (address != null && !address.trim().isEmpty()) {
                    sender = address.trim();
                }
            }
            String partBody = part.getDisplayMessageBody();
            if (partBody == null) {
                partBody = part.getMessageBody();
            }
            if (partBody != null) {
                body.append(partBody);
            }
        }

        String simLabel = SimSlotResolver.label(SimSlotResolver.resolveSlotIndex(appContext, intent));
        String text = MessageFormatter.formatSms(sender, body.toString(), simLabel);

        final PendingResult pendingResult = goAsync();
        final TelegramClient client = app.getTelegramClient();
        try {
            app.execute(() -> {
                try {
                    TelegramClient.SendResult result = client.sendMessage(config, text);
                    if (!result.isSuccess()) {
                        // Error text is sanitized by TelegramClient; never log SMS content or the token.
                        Log.w(TAG, "SMS not forwarded: " + result.getErrorMessage());
                    }
                } finally {
                    pendingResult.finish();
                }
            });
        } catch (RuntimeException e) {
            pendingResult.finish();
            Log.w(TAG, "SMS forwarding could not be scheduled.");
        }
    }
}
