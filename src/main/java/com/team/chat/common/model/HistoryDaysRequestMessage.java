package com.team.chat.common.model;

import com.team.chat.common.protocol.MessageType;
import java.time.*;

/** Bounded month summary using the authenticated viewer's conversation and chosen time zone. */
public final class HistoryDaysRequestMessage extends ChatMessage {
    private static final long serialVersionUID = 1L;
    private final MessageType conversationType;
    private final String peerUsername, month, zoneId, keyword;
    private final long groupId;
    private final HistoryFilter.Kind kind;
    public HistoryDaysRequestMessage(String sender, MessageType type, String peer, long group,
            String month, String zoneId, String keyword, HistoryFilter.Kind kind) {
        super(MessageType.HISTORY_DAYS_REQUEST, sender);
        conversationType=type;peerUsername=peer;groupId=group;this.month=month;this.zoneId=zoneId;this.keyword=keyword;this.kind=kind;validateFields();
    }
    public void validateFields() {
        HistoryRequestMessage.validateTarget(conversationType,peerUsername,groupId);validateMonthZone(month,zoneId);
        if(keyword==null||keyword.length()>100||kind==null)throw new IllegalArgumentException("Invalid calendar filter");
    }
    public static void validateMonthZone(String month,String zoneId) {
        if(month==null||!month.matches("[0-9]{4}-(0[1-9]|1[0-2])")||YearMonth.parse(month).getYear()<1970
                ||zoneId==null||zoneId.length()>64)throw new IllegalArgumentException("Invalid calendar month or zone");
        try{ZoneId.of(zoneId);}catch(DateTimeException invalid){throw new IllegalArgumentException("Invalid calendar zone",invalid);}
    }
    public MessageType getConversationType(){return conversationType;}
    public String getPeerUsername(){return peerUsername;}
    public long getGroupId(){return groupId;}
    public String getMonth(){return month;}
    public String getZoneId(){return zoneId;}
    public String getKeyword(){return keyword;}
    public HistoryFilter.Kind getKind(){return kind;}
}
