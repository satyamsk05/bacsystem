package com.smsforwarder.app.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class MessageFormatterTest {

    @Test
    public void formatSms_includesSimSenderAndBody() {
        String message = MessageFormatter.formatSms("+919876543210", "Hello <b>there</b> & bye", "SIM 2");
        assertTrue(message.contains("SIM: SIM 2"));
        assertTrue(message.contains("From: +919876543210"));
        assertTrue(message.contains("Message:\nHello <b>there</b> & bye"));
    }

    @Test
    public void formatSms_usesSafeDefaultsForMissingValues() {
        String message = MessageFormatter.formatSms(null, "   ", null);
        assertTrue(message.contains("SIM: Unknown SIM"));
        assertTrue(message.contains("From: Unknown sender"));
        assertTrue(message.contains("(empty message)"));
    }

    @Test
    public void formatNotification_includesAppTitleAndText() {
        String message = MessageFormatter.formatNotification("WhatsApp", "Asha", "Are you coming?");
        assertTrue(message.contains("App: WhatsApp"));
        assertTrue(message.contains("Title: Asha"));
        assertTrue(message.contains("Text:\nAre you coming?"));
    }

    @Test
    public void formatNotification_omitsEmptyParts() {
        String message = MessageFormatter.formatNotification("Gmail", "", "");
        assertEquals("🔔 Notification\nApp: Gmail", message);
    }

    @Test
    public void clamp_keepsShortMessagesUnchanged() {
        String shortMessage = "hello";
        assertEquals(shortMessage, MessageFormatter.clamp(shortMessage));
        assertEquals("", MessageFormatter.clamp(null));
    }

    @Test
    public void clamp_limitsLongMessagesAndRespectsSurrogatePairs() {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < 5000; i++) {
            builder.append('a');
        }
        String clamped = MessageFormatter.clamp(builder.toString());
        assertEquals(MessageFormatter.MAX_TELEGRAM_LENGTH, clamped.length());
        assertTrue(clamped.endsWith("(truncated)"));
        assertFalse(clamped.isEmpty());

        // Build a string where the cut would land right after a high surrogate.
        StringBuilder emojiHeavy = new StringBuilder();
        for (int i = 0; i < 3000; i++) {
            emojiHeavy.append("😀");
        }
        String clampedEmoji = MessageFormatter.clamp(emojiHeavy.toString());
        assertTrue(clampedEmoji.length() <= MessageFormatter.MAX_TELEGRAM_LENGTH);
        int suffixStart = clampedEmoji.length() - "\n… (truncated)".length();
        char beforeSuffix = clampedEmoji.charAt(suffixStart - 1);
        assertFalse(Character.isHighSurrogate(beforeSuffix));
    }
}
