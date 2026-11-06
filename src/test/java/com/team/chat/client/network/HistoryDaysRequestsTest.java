package com.team.chat.client.network;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.io.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class HistoryDaysRequestsTest {
    HistoryDaysRequestMessage request(String month){return new HistoryDaysRequestMessage("alice",MessageType.PRIVATE_CHAT,"bob",0,month,"Asia/Shanghai","",HistoryFilter.Kind.ALL);}
    @Test void cancelledAndDuplicateMonthResponsesAreIgnored()throws Exception {
        var pending=new HistoryDaysRequests();var r=request("2026-11");assertTrue(pending.add(r));var result=new HistoryDaysResultMessage(r,ErrorCode.OK,"ok",new long[30]);
        pending.remove(r.getMessageId());assertFalse(pending.accept(result));assertTrue(pending.add(r));assertTrue(pending.accept(result));assertFalse(pending.accept(result));
        for(int i=0;i<4;i++)assertTrue(pending.add(request("2026-11")));assertFalse(pending.add(r));pending.clear();assertFalse(pending.accept(result));
    }
    @Test void anotherMonthWithForgedCorrelationIsRejected()throws Exception {
        var pending=new HistoryDaysRequests();var r=request("2026-11");pending.add(r);
        var result=new HistoryDaysResultMessage(request("2026-12"),ErrorCode.OK,"ok",new long[31]);
        var field=HistoryDaysResultMessage.class.getDeclaredField("requestId");field.setAccessible(true);field.set(result,r.getMessageId());
        assertThrows(IOException.class,()->pending.accept(result));
    }
    @Test void invalidMonthsZonesAndResponseShapeAreRejectedAndCountsAreDefensive(){
        for(String month:new String[]{"1969-12","2026-13","2026-1","10000-01"})assertThrows(IllegalArgumentException.class,()->request(month));
        assertThrows(IllegalArgumentException.class,()->new HistoryDaysRequestMessage("a",MessageType.PRIVATE_CHAT,"b",0,"2026-11","not-a-zone","",HistoryFilter.Kind.ALL));
        var r=request("2026-11");assertThrows(IllegalArgumentException.class,()->new HistoryDaysResultMessage(r,ErrorCode.OK,"ok",new long[31]));
        assertThrows(IllegalArgumentException.class,()->new HistoryDaysResultMessage(r,ErrorCode.GROUP_PERMISSION_DENIED,"no",new long[30]));
        var counts=new long[30];counts[0]=2;var result=new HistoryDaysResultMessage(r,ErrorCode.OK,"ok",counts);counts[0]=9;assertEquals(2,result.getDayCounts()[0]);result.getDayCounts()[0]=8;assertEquals(2,result.getDayCounts()[0]);
    }
}
