package com.smsforwarder.app.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.smsforwarder.app.R;

import org.junit.Test;

public class TelegramConfigTest {

    @Test
    public void validate_acceptsTypicalBotFatherTokenAndNumericChatId() {
        assertEquals(0, TelegramConfig.validate("123456789:AAHdqTcvCH1vGWJxfSeofSAs0K5PALDsaw", "123456789"));
        assertEquals(0, TelegramConfig.validate("123456789:AAHdqTcvCH1vGWJxfSeofSAs0K5PALDsaw", "-1001234567890"));
        assertEquals(0, TelegramConfig.validate("123456789:AAHdqTcvCH1vGWJxfSeofSAs0K5PALDsaw", "@my_channel"));
        assertEquals(0, TelegramConfig.validate(" 123456789:AAHdqTcvCH1vGWJxfSeofSAs0K5PALDsaw ", " 12345 "));
    }

    @Test
    public void validate_rejectsMissingOrMalformedValues() {
        assertEquals(R.string.error_token_required, TelegramConfig.validate("", "12345"));
        assertEquals(R.string.error_token_invalid, TelegramConfig.validate("not-a-token", "12345"));
        assertEquals(R.string.error_token_invalid, TelegramConfig.validate("12345:", "12345"));
        assertEquals(R.string.error_chat_required, TelegramConfig.validate("123:abc", ""));
        assertEquals(R.string.error_chat_spaces, TelegramConfig.validate("123:abc", "12 345"));
        assertEquals(R.string.error_chat_url, TelegramConfig.validate("123:abc", "https://t.me/my_channel"));
        assertEquals(R.string.error_chat_url, TelegramConfig.validate("123:abc", "t.me/my_channel"));
    }

    @Test
    public void config_trimsValuesAndBuildsSendMessageUrl() {
        TelegramConfig config = new TelegramConfig(" 123:abc ", " @my_channel ");
        assertEquals("123:abc", config.getBotToken());
        assertEquals("@my_channel", config.getChatId());
        assertTrue(config.isComplete());
        assertEquals("https://api.telegram.org/bot123:abc/sendMessage", config.buildSendMessageUrl());

        assertFalse(new TelegramConfig("", "123").isComplete());
    }
}
