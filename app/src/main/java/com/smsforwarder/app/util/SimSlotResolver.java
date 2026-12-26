package com.smsforwarder.app.util;

import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;

/**
 * Resolves the SIM slot (0-based) that received an SMS.
 *
 * SMS_RECEIVED broadcasts usually carry a "subscription" extra (subId). On Android 10+
 * SubscriptionManager.getSlotIndex(subId) maps it to a slot without extra permissions.
 * Some vendor ROMs add a "slot"/"simSlot" or "phone" extra; those are used as fallbacks.
 */
public final class SimSlotResolver {

    private SimSlotResolver() {
    }

    /**
     * @return 0-based SIM slot index, or null when the broadcast does not identify a SIM.
     */
    public static Integer resolveSlotIndex(Context context, Intent intent) {
        if (intent == null) {
            return null;
        }

        int directSlot = intent.getIntExtra("slot", -1);
        if (directSlot < 0) {
            directSlot = intent.getIntExtra("simSlot", -1);
        }
        if (directSlot >= 0) {
            return directSlot;
        }

        int subId = intent.getIntExtra("subscription", SubscriptionManager.INVALID_SUBSCRIPTION_ID);
        if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            try {
                int mappedSlot;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    mappedSlot = SubscriptionManager.getSlotIndex(subId);
                } else {
                    SubscriptionManager manager = (SubscriptionManager) context
                            .getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE);
                    SubscriptionInfo info = manager != null
                            ? manager.getActiveSubscriptionInfo(subId)
                            : null;
                    mappedSlot = info != null
                            ? info.getSimSlotIndex()
                            : SubscriptionManager.INVALID_SIM_SLOT_INDEX;
                }
                if (mappedSlot >= 0) {
                    return mappedSlot;
                }
            } catch (RuntimeException ignored) {
                // Fall through to the remaining hints. Never let SIM detection block forwarding.
            }
        }

        int phoneId = intent.getIntExtra("phone", -1);
        if (phoneId >= 0) {
            return phoneId;
        }
        return null;
    }

    public static String label(Integer slotIndex) {
        return slotIndex == null ? "Unknown SIM" : "SIM " + (slotIndex + 1);
    }
}
