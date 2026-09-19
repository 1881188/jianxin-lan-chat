package com.team.chat.service;

import com.team.chat.common.exception.DatabaseOperationException;
import com.team.chat.common.model.FileRecord;
import com.team.chat.common.model.GroupMessage;
import com.team.chat.common.model.MessageRecord;
import com.team.chat.common.model.PrivateMessage;
import com.team.chat.repository.MessageRepository;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/** Converts authenticated network messages into persistence records. */
public final class MessageService {
    private final MessageRepository messageRepository;

    public MessageService(MessageRepository messageRepository) {
        this.messageRepository = Objects.requireNonNull(messageRepository, "messageRepository");
    }

    /**
     * Persists a newly accepted private message as pending. The caller must replace the
     * client-supplied sender with ClientSession.username first, then mark it delivered only
     * after the recipient socket write succeeds.
     */
    public void savePrivate(PrivateMessage message) throws DatabaseOperationException {
        Objects.requireNonNull(message, "message");
        requireContent(message.getContent());
        messageRepository.save(new MessageRecord(
                message.getMessageId(),
                message.getSender(),
                message.getReceiver(),
                null,
                message.getType().name(),
                message.getContent(),
                message.getTimestamp(),
                false));
    }

    public void saveGroup(GroupMessage message) throws DatabaseOperationException {
        Objects.requireNonNull(message, "message");
        requireContent(message.getContent());
        messageRepository.save(new MessageRecord(
                message.getMessageId(),
                message.getSender(),
                null,
                message.getGroupId(),
                message.getType().name(),
                message.getContent(),
                message.getTimestamp(),
                false));
    }

    public List<MessageRecord> findUnreadMessages(String username)
            throws DatabaseOperationException {
        return messageRepository.findUnreadMessages(username);
    }

    public void markDelivered(Collection<String> messageIds)
            throws DatabaseOperationException {
        messageRepository.markDelivered(messageIds);
    }

    public void saveFileRecord(FileRecord file) throws DatabaseOperationException {
        messageRepository.saveFileRecord(file);
    }

    private static void requireContent(String content) {
        if (content.isBlank()) throw new IllegalArgumentException("message content must not be blank");
    }
}
