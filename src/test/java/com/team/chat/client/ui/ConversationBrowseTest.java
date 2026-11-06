package com.team.chat.client.ui;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class ConversationBrowseTest {
    List<HistoryEntry> rows(int first,int last){var result=new ArrayList<HistoryEntry>();for(int i=first;i<=last;i++)result.add(new HistoryEntry(new UUID(0,i+1).toString(),MessageType.PRIVATE_CHAT,"alice","bob",0,"row "+i,i));return result;}
    HistoryResultMessage page(int first,int last){var rows=rows(first,last);return new HistoryResultMessage(UUID.randomUUID().toString(),MessageType.PRIVATE_CHAT,"bob",0,ErrorCode.OK,"ok",rows,first>0,first>0?rows.get(0).cursor():null);}
    @Test void olderPagesStayBoundedButCanReachBeyondTheLiveCacheWithoutLosingOldestCursor(){
        var live=rows(1000,1030);var browse=new ConversationBrowse();browse.seed(live);
        for(int last=999;last>=0;last-=50)browse.page(page(Math.max(0,last-49),last));
        assertEquals(300,browse.entries().size());assertEquals(0,browse.entries().get(0).timestamp());assertFalse(browse.hasMore());assertNull(browse.cursor());
        assertEquals(31,live.size());assertEquals(1000,live.get(0).timestamp());
    }
    @Test void repeatedPagesDeduplicateAndAnchorResetsOnlyHistoricalSlice(){
        var browse=new ConversationBrowse();browse.seed(rows(50,55));browse.page(page(30,49));browse.page(page(30,49));assertEquals(26,browse.entries().size());
        var result=page(2,6);String target=result.getEntries().get(2).messageId();browse.anchor(result,target);assertEquals(5,browse.entries().size());assertEquals(target,browse.highlight());assertTrue(browse.browsing());
        browse.latest();assertFalse(browse.browsing());assertTrue(browse.entries().isEmpty());assertNull(browse.highlight());
    }
}
