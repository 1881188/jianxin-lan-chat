package com.team.chat.client.ui;

import java.time.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MessageDatesTest {
    @Test void messagesOnDifferentDaysKeepTheFullDateAndSecondsInTheLocalTimezone(){
        long a=LocalDateTime.of(2026,11,5,23,59,59).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        long b=LocalDateTime.of(2026,11,6,0,0,1).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        assertEquals("2026-11-05",MessageDates.day(a));assertEquals("2026-11-06",MessageDates.day(b));
        assertEquals("2026-11-05 23:59:59",MessageDates.full(a));assertEquals("2026-11-06 00:00:01",MessageDates.full(b));
    }
}
