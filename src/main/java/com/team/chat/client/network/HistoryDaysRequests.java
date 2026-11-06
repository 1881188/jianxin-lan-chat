package com.team.chat.client.network;

import com.team.chat.common.model.*;
import java.io.IOException;
import java.util.*;

final class HistoryDaysRequests {
    private final Map<String,HistoryDaysRequestMessage> pending=new HashMap<>();
    synchronized boolean add(HistoryDaysRequestMessage request){if(pending.size()>=4||pending.containsKey(request.getMessageId()))return false;pending.put(request.getMessageId(),request);return true;}
    synchronized HistoryDaysRequestMessage remove(String id){return pending.remove(id);}
    synchronized boolean contains(String id){return pending.containsKey(id);}
    synchronized void clear(){pending.clear();}
    synchronized boolean accept(HistoryDaysResultMessage result)throws IOException {
        var request=pending.remove(result.getRequestId());if(request==null)return false;
        if(request.getConversationType()!=result.getConversationType()||!Objects.equals(request.getPeerUsername(),result.getPeerUsername())
                ||request.getGroupId()!=result.getGroupId()||!request.getMonth().equals(result.getMonth())||!request.getZoneId().equals(result.getZoneId()))
            throw new IOException("日期响应不属于请求的会话或月份");
        return true;
    }
}
