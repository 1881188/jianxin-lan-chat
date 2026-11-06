package com.team.chat.client.ui;

import com.team.chat.common.model.GroupMessage;
import java.util.*;

/** EDT-confined, session-only group conversations. No membership or delivery claims. */
final class GroupConversationStore {
    static final int MAX_GROUPS = 100, MAX_MESSAGES = 500;
    static final class Conversation {
        final long id;
        String title, draft = "";
        int unread;
        long latestSequence,readSequence;
        final LinkedHashMap<String, GroupMessage> messages = new LinkedHashMap<>();
        Conversation(long id, String title) { this.id = id; this.title = title; }
        @Override public String toString() { return title; }
    }
    private final Map<Long, Conversation> conversations = new LinkedHashMap<>();
    Conversation open(long id, String title) {
        if (id <= 0) throw new IllegalArgumentException("群 ID 必须为正整数");
        Conversation found = conversations.get(id);
        if (found != null) return found;
        if (conversations.size() >= MAX_GROUPS) throw new IllegalStateException("当前最多打开 100 个群会话");
        var result = new Conversation(id, title == null || title.isBlank() ? "群聊 " + id : title.strip());
        conversations.put(id, result);
        return result;
    }
    List<Conversation> all() { return List.copyOf(conversations.values()); }
    void remove(long id) { conversations.remove(id); }
    void updateState(com.team.chat.common.model.GroupSummary summary){
        var group=open(summary.groupId(),summary.name());
        group.latestSequence=Math.max(group.latestSequence,summary.latestSequence());
        group.readSequence=Math.max(group.readSequence,summary.readSequence());
    }
    void observe(long id,long sequence){var group=open(id,null);group.latestSequence=Math.max(group.latestSequence,sequence);}
    boolean unread(long id){var group=conversations.get(id);return group!=null&&(group.unread>0||group.latestSequence>group.readSequence);}
    boolean hasUnread(){return conversations.keySet().stream().anyMatch(this::unread);}
    boolean unreadFromSequence(long id){var group=conversations.get(id);return group!=null&&group.latestSequence>group.readSequence;}
    boolean hasUnreadFromSequence(){return conversations.keySet().stream().anyMatch(this::unreadFromSequence);}
    void viewed(long id){var group=conversations.get(id);if(group!=null)group.unread=0;}
    void restore(long id,List<com.team.chat.common.model.HistoryEntry> entries){
        if(entries.stream().anyMatch(e->e.type()!=com.team.chat.common.protocol.MessageType.GROUP_CHAT||e.groupId()!=id))
            throw new IllegalArgumentException("Wrong group history");
        var group=open(id,null);
        for(var entry:entries)group.messages.putIfAbsent(entry.messageId(),new GroupMessage(entry.messageId(),entry.sender(),id,entry.content(),entry.timestamp(),com.team.chat.common.protocol.ProtocolConstants.PROTOCOL_VERSION));
        while(group.messages.size()>MAX_MESSAGES){
            var oldest=group.messages.values().stream().min(Comparator.comparingLong(GroupMessage::getTimestamp).thenComparing(GroupMessage::getMessageId)).orElseThrow();
            group.messages.remove(oldest.getMessageId());
        }
    }
    boolean receive(GroupMessage message, Long selected, boolean visible, String self) {
        var conversation = open(message.getGroupId(), null);
        if (conversation.messages.putIfAbsent(message.getMessageId(), message) != null) return false;
        if (conversation.messages.size() > MAX_MESSAGES)
            conversation.messages.remove(conversation.messages.keySet().iterator().next());
        if (!message.getSender().equals(self) && (!visible || !Objects.equals(selected, conversation.id)))
            conversation.unread++;
        return true;
    }
}
