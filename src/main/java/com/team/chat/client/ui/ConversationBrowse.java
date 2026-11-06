package com.team.chat.client.ui;

import com.team.chat.common.model.*;
import java.util.*;

/** A bounded historical slice, separate from live delivery models. Older pages keep the older end. */
final class ConversationBrowse {
    static final int MAX_VISIBLE=300;
    private final Map<String,HistoryEntry> entries=new HashMap<>();
    private boolean browsing,hasMore=true;private HistoryCursor cursor;private String highlight;
    boolean browsing(){return browsing;}boolean hasMore(){return hasMore;}HistoryCursor cursor(){return cursor;}String highlight(){return highlight;}
    void latest(){entries.clear();browsing=false;hasMore=true;cursor=null;highlight=null;}
    void seed(List<HistoryEntry> current){if(browsing)return;browsing=true;merge(current);cursor=oldest();}
    void page(HistoryResultMessage result){browsing=true;merge(result.getEntries());hasMore=result.hasMore();cursor=result.getNextCursor();}
    void anchor(HistoryResultMessage result,String id){entries.clear();highlight=id;page(result);}
    private void merge(List<HistoryEntry> rows){
        for(var row:rows)entries.putIfAbsent(row.messageId(),row);
        while(entries.size()>MAX_VISIBLE){var newest=entries.values().stream().max(order()).orElseThrow();entries.remove(newest.messageId());}
    }
    List<HistoryEntry> entries(){return entries.values().stream().sorted(order()).toList();}
    private HistoryCursor oldest(){return entries.values().stream().min(order()).map(HistoryEntry::cursor).orElse(null);}
    static Comparator<HistoryEntry> order(){return Comparator.comparingLong(HistoryEntry::timestamp).thenComparing(HistoryEntry::messageId);}
}
