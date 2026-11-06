package com.team.chat.common.model;

import com.team.chat.common.protocol.*;
import java.util.*;

/** Correlated response with bounded, immutable views; failures disclose no group data. */
public final class GroupResultMessage extends ChatMessage {
    private static final long serialVersionUID = 1L;
    private final String requestId;
    private final GroupAction action;
    private final long groupId;
    private final ErrorCode code;
    private final String message;
    private final ArrayList<GroupSummary> groups;
    private final ArrayList<String> members;
    public GroupResultMessage(String requestId, GroupAction action, long groupId, ErrorCode code,
            String message, List<GroupSummary> groups, List<String> members) {
        super(MessageType.GROUP_RESULT, ProtocolConstants.SERVER_SENDER);
        this.requestId = requestId; this.action = action; this.groupId = groupId; this.code = code;
        this.message = message; this.groups = new ArrayList<>(groups); this.members = new ArrayList<>(members);
        validateFields();
    }
    public void validateFields() {
        UUID.fromString(requestId);
        if (!ProtocolConstants.SERVER_SENDER.equals(getSender()) || action == null || code == null
                || message == null || message.length() > 256 || groups == null || members == null
                || groups.size() > GroupRequestMessage.MAX_GROUPS || members.size() > GroupRequestMessage.MAX_MEMBERS
                || ((action == GroupAction.CREATE || action == GroupAction.LIST_MINE) ? groupId != 0 : groupId <= 0))
            throw new IllegalArgumentException("Invalid group response");
        if (code != ErrorCode.OK) {
            if (!groups.isEmpty() || !members.isEmpty()) throw new IllegalArgumentException("Error contains group data");
            return;
        }
        var ids = new HashSet<Long>();
        for (GroupSummary group : groups) {
            group.validateFields();
            if (!ids.add(group.groupId())) throw new IllegalArgumentException("Duplicate group");
        }
        var users = new HashSet<String>();
        for (String member : members) {
            if (member == null || member.isBlank() || member.length() > 100 || !users.add(member))
                throw new IllegalArgumentException("Invalid/duplicate group member");
        }
        boolean detail = action == GroupAction.CREATE || action == GroupAction.JOIN || action == GroupAction.MEMBERS||action==GroupAction.MARK_READ;
        if ((detail && groups.size() != 1)
                || ((action == GroupAction.LEAVE || action == GroupAction.DISBAND) && !groups.isEmpty())
                || (action != GroupAction.MEMBERS && !members.isEmpty()))
            throw new IllegalArgumentException("Unexpected group payload");
        if ((action == GroupAction.JOIN || action == GroupAction.MEMBERS||action==GroupAction.MARK_READ) && groups.get(0).groupId() != groupId)
            throw new IllegalArgumentException("Wrong response target");
        if (action == GroupAction.MEMBERS && !members.contains(groups.get(0).ownerUsername()))
            throw new IllegalArgumentException("Owner missing from membership");
    }
    public String getRequestId() { return requestId; }
    public GroupAction getAction() { return action; }
    /** Echoes request target; CREATE returns its new ID in groups[0]. */
    public long getGroupId() { return groupId; }
    public ErrorCode getCode() { return code; }
    public boolean isSuccess() { return code == ErrorCode.OK; }
    public String getMessage() { return message; }
    public List<GroupSummary> getGroups() { return Collections.unmodifiableList(groups); }
    public List<String> getMembers() { return Collections.unmodifiableList(members); }
}
