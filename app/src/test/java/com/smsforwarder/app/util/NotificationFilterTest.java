package com.smsforwarder.app.util;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class NotificationFilterTest {

    private static final String OWN_PKG = "com.smsforwarder.app";

    @Test
    public void skipsSystemAndHotspotPackages() {
        assertTrue(NotificationFilter.shouldSkipPackage("android", OWN_PKG));
        assertTrue(NotificationFilter.shouldSkipPackage("com.android.systemui", OWN_PKG));
        assertTrue(NotificationFilter.shouldSkipPackage("com.android.settings", OWN_PKG));
        assertTrue(NotificationFilter.shouldSkipPackage("com.android.networkstack.tethering", OWN_PKG));
        assertTrue(NotificationFilter.shouldSkipPackage("com.oplus.wirelesssettings", OWN_PKG));
        assertTrue(NotificationFilter.shouldSkipPackage("com.coloros.battery", OWN_PKG));
        assertTrue(NotificationFilter.shouldSkipPackage("com.miui.securitycenter", OWN_PKG));
        assertTrue(NotificationFilter.shouldSkipPackage(OWN_PKG, OWN_PKG));
    }

    @Test
    public void allowsNormalUserApps() {
        assertFalse(NotificationFilter.shouldSkipPackage("com.whatsapp", OWN_PKG));
        assertFalse(NotificationFilter.shouldSkipPackage("com.google.android.gm", OWN_PKG));
        assertFalse(NotificationFilter.shouldSkipPackage("org.telegram.messenger", OWN_PKG));
        assertFalse(NotificationFilter.shouldSkipPackage("com.phonepe.app", OWN_PKG));
        assertFalse(NotificationFilter.shouldSkipPackage("com.instagram.android", OWN_PKG));
    }

    @Test
    public void skipsOngoingForegroundNoClearAndSummaryFlags() {
        assertTrue(NotificationFilter.shouldSkipFlagsOrCategory(NotificationFilter.FLAG_ONGOING_EVENT, null));
        assertTrue(NotificationFilter.shouldSkipFlagsOrCategory(NotificationFilter.FLAG_FOREGROUND_SERVICE, null));
        assertTrue(NotificationFilter.shouldSkipFlagsOrCategory(NotificationFilter.FLAG_NO_CLEAR, null));
        assertTrue(NotificationFilter.shouldSkipFlagsOrCategory(NotificationFilter.FLAG_GROUP_SUMMARY, null));
        assertFalse(NotificationFilter.shouldSkipFlagsOrCategory(0, "msg"));
    }

    @Test
    public void skipsNoisyCategories() {
        assertTrue(NotificationFilter.shouldSkipFlagsOrCategory(0, "sys"));
        assertTrue(NotificationFilter.shouldSkipFlagsOrCategory(0, "service"));
        assertTrue(NotificationFilter.shouldSkipFlagsOrCategory(0, "progress"));
        assertTrue(NotificationFilter.shouldSkipFlagsOrCategory(0, "status"));
        assertTrue(NotificationFilter.shouldSkipFlagsOrCategory(0, "transport"));
        assertFalse(NotificationFilter.shouldSkipFlagsOrCategory(0, "email"));
        assertFalse(NotificationFilter.shouldSkipFlagsOrCategory(0, "social"));
    }

    @Test
    public void skipsSystemHotspotContentButKeepsWhatsAppMentions() {
        assertTrue(NotificationFilter.shouldSkipContent(
                "com.oplus.subsys", "Personal Hotspot", "1 device connected"));
        assertTrue(NotificationFilter.shouldSkipContent(
                "com.android.customwifi", "USB debugging connected", "Tap to turn off"));
        assertFalse(NotificationFilter.shouldSkipContent(
                "com.whatsapp", "Rahul", "Bhai hotspot on kar de"));
    }

    @Test
    public void skipsGenericPlaceholders() {
        assertTrue(NotificationFilter.shouldSkipContent(
                "com.whatsapp", "WhatsApp", "Checking for new messages"));
        assertTrue(NotificationFilter.shouldSkipContent(
                "com.whatsapp", "WhatsApp", "Syncing..."));
        assertFalse(NotificationFilter.shouldSkipContent(
                "com.whatsapp", "Rahul", "Hello!"));
    }

    @Test
    public void deduplicatesRepeatedNotificationsWithinWindow() {
        NotificationFilter filter = new NotificationFilter();
        assertTrue(filter.shouldForward("com.whatsapp", OWN_PKG, 0, "msg", "Rahul", "Hi", 1_000L));
        assertFalse(filter.shouldForward("com.whatsapp", OWN_PKG, 0, "msg", "Rahul", "Hi", 10_000L));
        assertTrue(filter.shouldForward("com.whatsapp", OWN_PKG, 0, "msg", "Rahul", "Hi", 65_000L));
    }
}
