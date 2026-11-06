package com.team.chat.common.model;

import com.team.chat.common.protocol.*;
import java.time.YearMonth;
import java.util.*;

/** Daily counts only; error responses contain no dates or message data. */
public final class HistoryDaysResultMessage extends ChatMessage {
    private static final long serialVersionUID=1L;
    private final String requestId,peerUsername,month,zoneId,message;
    private final MessageType conversationType;
    private final long groupId;
    private final ErrorCode code;
    private final long[] dayCounts;
    public HistoryDaysResultMessage(HistoryDaysRequestMessage request,ErrorCode code,String message,long[] counts){
        super(MessageType.HISTORY_DAYS_RESULT,ProtocolConstants.SERVER_SENDER);
        requestId=request.getMessageId();conversationType=request.getConversationType();peerUsername=request.getPeerUsername();groupId=request.getGroupId();
        month=request.getMonth();zoneId=request.getZoneId();this.code=code;this.message=message;dayCounts=counts.clone();validateFields();
    }
    public void validateFields(){
        UUID.fromString(requestId);HistoryRequestMessage.validateTarget(conversationType,peerUsername,groupId);HistoryDaysRequestMessage.validateMonthZone(month,zoneId);
        if(!ProtocolConstants.SERVER_SENDER.equals(getSender())||code==null||message==null||message.length()>256||dayCounts==null
                ||dayCounts.length!=(code==ErrorCode.OK?YearMonth.parse(month).lengthOfMonth():0))throw new IllegalArgumentException("Invalid calendar response");
        for(long count:dayCounts)if(count<0)throw new IllegalArgumentException("Negative day count");
    }
    public String getRequestId(){return requestId;}
    public MessageType getConversationType(){return conversationType;}
    public String getPeerUsername(){return peerUsername;}
    public long getGroupId(){return groupId;}
    public String getMonth(){return month;}
    public String getZoneId(){return zoneId;}
    public ErrorCode getCode(){return code;}
    public boolean isSuccess(){return code==ErrorCode.OK;}
    public String getMessage(){return message;}
    public long[] getDayCounts(){return dayCounts.clone();}
}
