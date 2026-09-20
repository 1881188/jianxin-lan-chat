package com.team.chat.common.model;
import com.team.chat.common.protocol.*;
import java.util.*;
/** Correlated page. Failure carries no data; terminal pages carry no next cursor. */
public final class HistoryResultMessage extends ChatMessage {
    private static final long serialVersionUID = 1L;
    private final String requestId;
    private final MessageType conversationType;
    private final String peerUsername;
    private final long groupId;
    private final ErrorCode code;
    private final String message;
    private final ArrayList<HistoryEntry> entries;
    private final boolean hasMore;
    private final HistoryCursor nextCursor;
    public HistoryResultMessage(String requestId,MessageType conversationType,String peerUsername,
            long groupId,ErrorCode code,String message,List<HistoryEntry> entries,boolean hasMore,HistoryCursor nextCursor){
        super(MessageType.HISTORY_RESULT,ProtocolConstants.SERVER_SENDER);
        this.requestId=requestId; this.conversationType=conversationType; this.peerUsername=peerUsername;
        this.groupId=groupId; this.code=code; this.message=message; this.entries=new ArrayList<>(entries);
        this.hasMore=hasMore; this.nextCursor=nextCursor; validateFields();
    }
    public void validateFields(){
        UUID.fromString(requestId); HistoryRequestMessage.validateTarget(conversationType,peerUsername,groupId);
        Objects.requireNonNull(code); Objects.requireNonNull(message); Objects.requireNonNull(entries);
        if(entries.size()>HistoryRequestMessage.MAX_LIMIT) throw new IllegalArgumentException("Oversized page");
        if(code!=ErrorCode.OK && (!entries.isEmpty() || hasMore || nextCursor!=null)) throw new IllegalArgumentException("Error contains data");
        if(hasMore!=(nextCursor!=null) || (hasMore && entries.isEmpty())) throw new IllegalArgumentException("Invalid cursor");
        HistoryEntry previous=null;
        for(HistoryEntry e:entries){
            Objects.requireNonNull(e);
            if(e.type()!=conversationType || (conversationType==MessageType.GROUP_CHAT && e.groupId()!=groupId)
                    || (conversationType==MessageType.PRIVATE_CHAT && !peerUsername.equals(e.sender()) && !peerUsername.equals(e.receiver())))
                throw new IllegalArgumentException("Wrong conversation");
            if(previous!=null && (previous.timestamp()>e.timestamp() || (previous.timestamp()==e.timestamp()
                    && previous.messageId().compareTo(e.messageId())>=0))) throw new IllegalArgumentException("Unsorted page");
            previous=e;
        }
        if(hasMore && !entries.get(0).cursor().equals(nextCursor)) throw new IllegalArgumentException("Cursor must match oldest entry");
    }
    public String getRequestId(){return requestId;}
    public MessageType getConversationType(){return conversationType;}
    public String getPeerUsername(){return peerUsername;}
    public long getGroupId(){return groupId;}
    public boolean isSuccess(){return code==ErrorCode.OK;}
    public ErrorCode getCode(){return code;}
    public String getMessage(){return message;}
    public List<HistoryEntry> getEntries(){return Collections.unmodifiableList(entries);}
    public boolean hasMore(){return hasMore;}
    public HistoryCursor getNextCursor(){return nextCursor;}
}
