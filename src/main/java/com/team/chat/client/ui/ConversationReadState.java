package com.team.chat.client.ui;

import com.team.chat.common.model.ContactResultMessage;
import java.util.*;

/** EDT-confined monotonic state: delayed snapshots and duplicate deliveries cannot resurrect a dot. */
final class ConversationReadState {
    private final Map<String,Long> latest=new HashMap<>(),read=new HashMap<>();
    void observe(String peer,long sequence){latest.merge(peer,sequence,Math::max);}
    void apply(ContactResultMessage result){
        if(!result.isSuccess())return;
        long[] incoming=result.getLatestSequences(),seen=result.getReadSequences();
        for(int i=0;i<result.getContacts().size();i++){
            String peer=result.getContacts().get(i).username();observe(peer,incoming[i]);read.merge(peer,seen[i],Math::max);
        }
    }
    boolean unread(String peer){return latest.getOrDefault(peer,0L)>read.getOrDefault(peer,0L);}
    long through(String peer){return latest.getOrDefault(peer,0L);}
    void clear(){latest.clear();read.clear();}
}
