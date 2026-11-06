package com.team.chat.common.model;

import java.io.Serializable;

/** Wire summary, separate from the JDBC persistence entity ChatGroup. */
public record GroupSummary(long groupId, String name, String ownerUsername,long latestSequence,long readSequence,
        HistoryEntry lastMessage,UserSummary lastSender) implements Serializable {
    private static final long serialVersionUID = 1L;
    public GroupSummary(long groupId,String name,String ownerUsername){this(groupId,name,ownerUsername,0,0,null,null);}
    public GroupSummary(long groupId,String name,String ownerUsername,long latest,long read){this(groupId,name,ownerUsername,latest,read,null,null);}
    public GroupSummary { validate(groupId, name, ownerUsername,latestSequence,readSequence);validatePreview(groupId,lastMessage,lastSender); }
    public void validateFields() { validate(groupId, name, ownerUsername,latestSequence,readSequence);validatePreview(groupId,lastMessage,lastSender); }
    private static void validatePreview(long id,HistoryEntry entry,UserSummary sender){
        if((entry==null)!=(sender==null)||entry!=null&&(entry.type()!=com.team.chat.common.protocol.MessageType.GROUP_CHAT||entry.groupId()!=id||!entry.sender().equals(sender.username())))
            throw new IllegalArgumentException("Wrong group preview");
    }
    private static void validate(long id, String name, String owner,long latest,long read) {
        if (id <= 0 || name == null || name.isBlank() || name.length() > 40
                || owner == null || owner.isBlank() || owner.length() > 100||latest<0||read<0)
            throw new IllegalArgumentException("Invalid group summary");
    }
}
