package com.team.chat.repository;

import com.team.chat.common.exception.DatabaseOperationException;
import com.team.chat.common.model.FileRecord;
import com.team.chat.common.model.MessageRecord;
import java.util.Collection;
import java.util.List;

/** History methods return oldest-to-newest results, capped by a positive limit. */
public interface MessageRepository extends Repository<MessageRecord, String> {
    List<MessageRecord> findPrivateHistory(String userA, String userB, int limit)
            throws DatabaseOperationException;
    List<MessageRecord> findPrivateHistory(
            String userA, String userB, int limit, Long beforeTimestamp, String beforeMessageId)
            throws DatabaseOperationException;
    List<MessageRecord> findGroupHistory(long groupId, int limit)
            throws DatabaseOperationException;
    List<MessageRecord> findGroupHistory(
            long groupId, int limit, Long beforeTimestamp, String beforeMessageId)
            throws DatabaseOperationException;
    List<MessageRecord> findUnreadMessages(String username) throws DatabaseOperationException;
    void markDelivered(Collection<String> messageIds) throws DatabaseOperationException;
    void saveFileRecord(FileRecord file) throws DatabaseOperationException;
    void updateFileStatus(String transferId, String status) throws DatabaseOperationException;
}
