package com.team.chat.client.network;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.io.IOException;
import java.util.*;

/** Bounded, one-shot correlation for management operations, independent of authentication. */
final class GroupRequests {
    private final Map<String, GroupRequestMessage> pending = new HashMap<>();
    synchronized boolean add(GroupRequestMessage request) {
        if (pending.size() >= 8 || pending.containsKey(request.getMessageId())) return false;
        pending.put(request.getMessageId(), request); return true;
    }
    synchronized GroupRequestMessage remove(String id) { return pending.remove(id); }
    synchronized boolean contains(String id) { return pending.containsKey(id); }
    synchronized List<GroupRequestMessage> drain() {
        var result = List.copyOf(pending.values()); pending.clear(); return result;
    }
    synchronized boolean accept(GroupResultMessage result, String self) throws IOException {
        var request = pending.get(result.getRequestId());
        if (request == null) return false;
        if (request.getAction() != result.getAction() || request.getGroupId() != result.getGroupId())
            throw new IOException("群管理响应与请求不匹配");
        if (result.isSuccess() && result.getAction() == GroupAction.MEMBERS && !result.getMembers().contains(self))
            throw new IOException("群成员响应缺少当前账号");
        if (result.isSuccess() && result.getAction() == GroupAction.CREATE
                && !result.getGroups().get(0).ownerUsername().equals(self))
            throw new IOException("创建群响应的群主不匹配");
        pending.remove(result.getRequestId()); return true;
    }
    static GroupResultMessage failure(GroupRequestMessage request, ErrorCode code, String message) {
        return new GroupResultMessage(request.getMessageId(), request.getAction(), request.getGroupId(),
                code, message, List.of(), List.of());
    }
}
