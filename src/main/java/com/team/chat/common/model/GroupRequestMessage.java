package com.team.chat.common.model;

import com.team.chat.common.protocol.*;

/** Correlation uses the inherited messageId; sender never grants authority. */
public final class GroupRequestMessage extends ChatMessage {
    private static final long serialVersionUID = 1L;
    public static final int MAX_GROUPS = 100, MAX_MEMBERS = 100;
    private final GroupAction action;
    private final long groupId;
    private final String groupName;
    private final long readThroughSequence;
    public GroupRequestMessage(String sender, GroupAction action, long groupId, String groupName) {
        this(sender,action,groupId,groupName,0);
    }
    public GroupRequestMessage(String sender,GroupAction action,long groupId,String groupName,long readThroughSequence){
        super(MessageType.GROUP_REQUEST, sender);
        this.action = action; this.groupId = groupId; this.groupName = groupName;
        this.readThroughSequence=readThroughSequence;
        validateFields();
    }
    public void validateFields() {
        if (action == null) throw new IllegalArgumentException("Missing group action");
        if(action==GroupAction.MARK_READ?readThroughSequence<=0:readThroughSequence!=0)throw new IllegalArgumentException("Invalid group read cursor");
        if (action == GroupAction.CREATE) {
            if (groupId != 0 || groupName == null || groupName.isBlank() || groupName.length() > 40)
                throw new IllegalArgumentException("Invalid group creation");
        } else if (groupName != null || (action == GroupAction.LIST_MINE ? groupId != 0 : groupId <= 0)) {
            throw new IllegalArgumentException("Invalid group target");
        }
    }
    public GroupAction getAction() { return action; }
    public long getGroupId() { return groupId; }
    public String getGroupName() { return groupName; }
    public long getReadThroughSequence(){return readThroughSequence;}
}
