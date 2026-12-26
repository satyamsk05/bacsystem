package com.smsforwarder.app.util;

import com.smsforwarder.app.util.BotCommandParser.Command;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class BotCommandParserTest {

    @Test
    public void parsesSingleChannelOnCommands() {
        assertEquals(Command.SMS_ON, BotCommandParser.parse("msg"));
        assertEquals(Command.SMS_ON, BotCommandParser.parse("/SMS"));
        assertEquals(Command.NOTIF_ON, BotCommandParser.parse("notification"));
        assertEquals(Command.NOTIF_ON, BotCommandParser.parse("notif"));
        assertEquals(Command.PHOTO_ON, BotCommandParser.parse("photo"));
        assertEquals(Command.PHOTO_ON, BotCommandParser.parse("Photos"));
        assertEquals(Command.VIDEO_ON, BotCommandParser.parse("video"));
        assertEquals(Command.VIDEO_ON, BotCommandParser.parse("vido"));
    }

    @Test
    public void parsesStopAndOffCommandsInBothOrders() {
        assertEquals(Command.SMS_OFF, BotCommandParser.parse("msg stop"));
        assertEquals(Command.SMS_OFF, BotCommandParser.parse("stop msg"));
        assertEquals(Command.SMS_OFF, BotCommandParser.parse("sms off"));
        assertEquals(Command.NOTIF_OFF, BotCommandParser.parse("notification stop"));
        assertEquals(Command.NOTIF_OFF, BotCommandParser.parse("notif off"));
        assertEquals(Command.PHOTO_OFF, BotCommandParser.parse("photo stop"));
        assertEquals(Command.VIDEO_OFF, BotCommandParser.parse("video stop"));
        assertEquals(Command.ALL_OFF, BotCommandParser.parse("stop"));
        assertEquals(Command.ALL_OFF, BotCommandParser.parse("stop all"));
        assertEquals(Command.ALL_OFF, BotCommandParser.parse("all off"));
    }

    @Test
    public void parsesGlobalAndUtilityCommands() {
        assertEquals(Command.ALL_ON, BotCommandParser.parse("all"));
        assertEquals(Command.ALL_ON, BotCommandParser.parse("/start"));
        assertEquals(Command.STATUS, BotCommandParser.parse("status"));
        assertEquals(Command.HELP, BotCommandParser.parse("/help@my_bot"));
        assertEquals(Command.UNKNOWN, BotCommandParser.parse("hello world"));
        assertEquals(Command.UNKNOWN, BotCommandParser.parse(""));
    }
}
