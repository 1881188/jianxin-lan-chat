package com.team.chat.client.network;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.io.IOException;
import java.util.*;

/** Bounded correlation table. Cancelled, duplicate and late results cannot become UI events. */
final class HistoryRequests {
    private final Map<String, HistoryRequestMessage> pending = new HashMap<>();
    synchronized boolean add(HistoryRequestMessage request) {
        if (pending.size() >= 8 || pending.containsKey(request.getMessageId())) return false;
        pending.put(request.getMessageId(), request); return true;
    }
    synchronized HistoryRequestMessage remove(String id) { return pending.remove(id); }
    synchronized boolean contains(String id) { return pending.containsKey(id); }
    synchronized void clear() { pending.clear(); }
    synchronized boolean accept(HistoryResultMessage result, String self) throws IOException {
        var request = pending.remove(result.getRequestId());
        if (request == null) return false;
        if (result.getConversationType() != request.getConversationType()
                || !Objects.equals(result.getPeerUsername(), request.getPeerUsername())
                || result.getGroupId() != request.getGroupId() || result.getEntries().size() > request.getLimit())
            throw new IOException("历史响应目标或数量与请求不符");
        for (var entry : result.getEntries()) {
            if(entry.timestamp()<request.getFilter().fromInclusive()||entry.timestamp()>=request.getFilter().toExclusive())throw new IOException("历史响应超出日期范围");
            if (entry.type() == MessageType.PRIVATE_CHAT
                    && !((entry.sender().equals(self) && entry.receiver().equals(request.getPeerUsername()))
                    || (entry.receiver().equals(self) && entry.sender().equals(request.getPeerUsername()))))
                throw new IOException("历史响应包含其他会话");
            var before = request.getBefore();
            if (before != null && compare(entry.cursor(), before) >= 0)
                throw new IOException("历史响应未向更早记录推进");
        }
        if(result.isSuccess()&&request.getAnchorMessageId()!=null&&result.getEntries().stream().noneMatch(e->e.messageId().equals(request.getAnchorMessageId())))throw new IOException("历史定位缺少目标消息");
        return true;
    }
    static int compare(HistoryCursor a, HistoryCursor b) {
        int time = Long.compare(a.timestamp(), b.timestamp());
        return time != 0 ? time : a.messageId().compareTo(b.messageId());
    }
    static HistoryResultMessage failure(HistoryRequestMessage request, ErrorCode code, String message) {
        return new HistoryResultMessage(request.getMessageId(), request.getConversationType(), request.getPeerUsername(),
                request.getGroupId(), code, message, List.of(), false, null);
    }
}
