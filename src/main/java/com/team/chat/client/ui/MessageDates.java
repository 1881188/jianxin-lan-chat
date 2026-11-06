package com.team.chat.client.ui;

import java.time.*;
import java.time.format.DateTimeFormatter;

final class MessageDates {
    private MessageDates(){}
    static String day(long timestamp){return format(timestamp,"yyyy-MM-dd");}
    static String full(long timestamp){return format(timestamp,"yyyy-MM-dd HH:mm:ss");}
    private static String format(long timestamp,String pattern){return DateTimeFormatter.ofPattern(pattern).format(Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()));}
}
