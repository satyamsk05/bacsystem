package com.smsforwarder.app.receiver;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import com.smsforwarder.app.ForwarderApplication;
import com.smsforwarder.app.data.SettingsRepository;
import com.smsforwarder.app.service.ForwardingService;
import com.smsforwarder.app.util.PermissionHelper;

/**
 * Restarts the foreground service after a reboot or an app update, but only when the user
 * left forwarding switched on and all prerequisites are still satisfied.
 */
public class BootReceiver extends BroadcastReceiver {

    private static final String TAG = "BootReceiver";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) {
            return;
        }
        String action = intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action)
                && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            return;
        }

        Context appContext = context.getApplicationContext();
        if (!(appContext instanceof ForwarderApplication)) {
            return;
        }
        ForwarderApplication app = (ForwarderApplication) appContext;
        SettingsRepository repository = app.getSettingsRepository();

        if (!repository.isForwardingEnabled() || repository.getConfig() == null) {
            return;
        }
        if (!PermissionHelper.hasRuntimePermissions(appContext)
                || !PermissionHelper.hasNotificationListenerAccess(appContext)) {
            return;
        }
        try {
            ForwardingService.start(appContext);
        } catch (RuntimeException e) {
            // Some OEMs or Android versions may refuse a background foreground-service start.
            Log.w(TAG, "Could not restart forwarding service after boot.");
        }
    }
}
