package com.team.chat.common.model;
import com.team.chat.common.protocol.*;
public final class HistoryRequestMessage extends ChatMessage {
    private static final long serialVersionUID = 1L;
    public static final int DEFAULT_LIMIT=30, MAX_LIMIT=100;
    private final MessageType conversationType;
    private final String peerUsername;
    private final long groupId;
    private final int limit;
    private final HistoryCursor before;
    public HistoryRequestMessage(String sender, MessageType conversationType, String peerUsername,
            long groupId, int limit, HistoryCursor before){
        super(MessageType.HISTORY_REQUEST,sender);
        this.conversationType=conversationType; this.peerUsername=peerUsername; this.groupId=groupId;
        this.limit=limit; this.before=before; validateFields();
    }
    public static void validateTarget(MessageType type,String peer,long group){
        if(type==MessageType.PRIVATE_CHAT && peer!=null && !peer.isBlank() && group==0) return;
        if(type==MessageType.GROUP_CHAT && peer==null && group>0) return;
        throw new IllegalArgumentException("Invalid history target");
    }
    public void validateFields(){
        validateTarget(conversationType,peerUsername,groupId);
        if(limit<1 || limit>MAX_LIMIT) throw new IllegalArgumentException("Invalid limit");
    }
    public MessageType getConversationType(){return conversationType;}
    public String getPeerUsername(){return peerUsername;}
    public long getGroupId(){return groupId;}
    public int getLimit(){return limit;}
    public HistoryCursor getBefore(){return before;}
}
