package com.team.chat.repository;

import com.team.chat.common.exception.DatabaseOperationException;
import com.team.chat.common.model.*;
import java.util.List;

/** Read-only, per-user recent conversations or exact public profile. No password fields. */
public interface ContactDirectory {
    record Snapshot(List<UserSummary> contacts,List<HistoryEntry> messages){
        public Snapshot{contacts=List.copyOf(contacts);messages=List.copyOf(messages);}
    }
    Snapshot find(String username,String peer) throws DatabaseOperationException;
}
