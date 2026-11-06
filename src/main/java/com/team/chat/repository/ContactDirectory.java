package com.team.chat.repository;

import com.team.chat.common.exception.DatabaseOperationException;
import com.team.chat.common.model.*;
import java.util.List;

/** Per-user saved contacts and independent read state. No password fields or delivery ACK writes. */
public interface ContactDirectory {
    record Snapshot(List<UserSummary> contacts,List<HistoryEntry> messages,long[] latestSequences,long[] readSequences,String nextPeer){
        public Snapshot{contacts=List.copyOf(contacts);messages=List.copyOf(messages);latestSequences=latestSequences.clone();readSequences=readSequences.clone();}
        public Snapshot(List<UserSummary> contacts,List<HistoryEntry> messages){this(contacts,messages,new long[contacts.size()],new long[contacts.size()],null);}
        @Override public long[] latestSequences(){return latestSequences.clone();}
        @Override public long[] readSequences(){return readSequences.clone();}
    }
    Snapshot find(String username,String peer) throws DatabaseOperationException;
    default Snapshot list(String username,String afterPeer)throws DatabaseOperationException{
        if(afterPeer!=null)throw new IllegalArgumentException("Pagination unavailable");return find(username,null);
    }
    default Snapshot markRead(String username,String peer,long through)throws DatabaseOperationException{throw new IllegalArgumentException("Read state unavailable");}
    default Snapshot profile(String username,String peer)throws DatabaseOperationException{return find(username,peer);}
    default Snapshot search(String username,String query,String afterPeer)throws DatabaseOperationException{throw new IllegalArgumentException("Search unavailable");}
    default Snapshot remark(String username,String peer,String remark)throws DatabaseOperationException{throw new IllegalArgumentException("Remarks unavailable");}
}
