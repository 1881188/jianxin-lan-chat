package com.team.chat.server.group;

import com.team.chat.common.exception.*;
import com.team.chat.common.model.ChatGroup;
import com.team.chat.service.GroupService;
import java.util.*;

/** Production adapter over B's real service. No reflection, local cache or SQL. */
public final class ServiceGroupManagementOperations implements GroupManagementOperations {
    private final GroupService service;
    public ServiceGroupManagementOperations(GroupService service) { this.service = Objects.requireNonNull(service); }
    public ChatGroup createGroup(String actor,String name) throws DatabaseOperationException,GroupPermissionException { return service.createGroup(actor,name); }
    public List<ChatGroup> listMyGroups(String actor) throws DatabaseOperationException,GroupPermissionException { return service.listMyGroups(actor); }
    public List<String> listMembers(String actor,long id) throws DatabaseOperationException,GroupPermissionException { return service.listMembers(actor,id); }
    public ChatGroup joinGroup(String actor,long id) throws DatabaseOperationException,GroupPermissionException { return service.joinGroup(actor,id); }
    public void leaveGroup(String actor,long id) throws DatabaseOperationException,GroupPermissionException { service.leaveGroup(actor,id); }
    public void disbandGroup(String actor,long id) throws DatabaseOperationException,GroupPermissionException { service.disbandGroup(actor,id); }
}
