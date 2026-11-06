package com.team.chat.client.network;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.util.*;

/** Local demonstration only, never used by ChatClient or the server. */
final class DemoGroups {
    private final Map<Long, GroupSummary> groups = new TreeMap<>();
    private final Set<Long> joined = new HashSet<>();
    private long nextId = 10;
    synchronized void reset(String self) {
        groups.clear(); joined.clear(); nextId=10;
        groups.put(1L,new GroupSummary(1,"项目讨论室","zhangsan"));
        groups.put(2L,new GroupSummary(2,"灵感交流站",self));
        groups.put(3L,new GroupSummary(3,"可加入的演示群","lisi"));
        joined.addAll(List.of(1L,2L));
    }
    synchronized boolean contains(long id) { return joined.contains(id); }
    synchronized GroupResultMessage apply(GroupRequestMessage request, String self) {
        long id=request.getGroupId(); var group=groups.get(id);
        var summaries=new ArrayList<GroupSummary>(); List<String> members=List.of();
        switch(request.getAction()) {
            case CREATE -> {
                if(joined.size()>=100)return denied(request,"已达到群数量上限");
                var created=new GroupSummary(nextId++,request.getGroupName(),self);
                groups.put(created.groupId(),created);joined.add(created.groupId());summaries.add(created);
            }
            case LIST_MINE -> groups.forEach((key,value)->{if(joined.contains(key))summaries.add(value);});
            case JOIN -> {
                if(group==null)return denied(request,"演示群不存在，可尝试群号 3");
                if(!joined.contains(id)&&joined.size()>=100)return denied(request,"已达到群数量上限");
                joined.add(id);summaries.add(group);
            }
            case MEMBERS -> {
                if(!joined.contains(id))return denied(request,"当前不是该群成员");
                summaries.add(group); members=new TreeSet<>(List.of(self,group.ownerUsername(),"zhangsan")).stream().toList();
            }
            case LEAVE -> {
                if(!joined.contains(id)||group.ownerUsername().equals(self))return denied(request,"群主不能直接退出，请先解散");
                joined.remove(id);
            }
            case DISBAND -> {
                if(!joined.contains(id)||!group.ownerUsername().equals(self))return denied(request,"只有群主可以解散");
                joined.remove(id);groups.remove(id);
            }
            case MARK_READ -> {if(!joined.contains(id))return denied(request,"当前不是该群成员");summaries.add(group);}
        }
        return new GroupResultMessage(request.getMessageId(),request.getAction(),id,ErrorCode.OK,
                "演示操作成功，仅在本次登录有效",summaries,members);
    }
    private GroupResultMessage denied(GroupRequestMessage request,String message) {
        return GroupRequests.failure(request,ErrorCode.GROUP_PERMISSION_DENIED,message);
    }
}
