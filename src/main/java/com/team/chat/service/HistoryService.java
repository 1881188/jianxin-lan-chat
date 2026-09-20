package com.team.chat.service;

import com.team.chat.common.exception.DatabaseOperationException;
import com.team.chat.common.exception.GroupPermissionException;
import com.team.chat.common.model.MessageRecord;
import com.team.chat.repository.MessageRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Validates and pages persisted private/group history for authenticated server callers. */
public final class HistoryService {
    public static final int MAX_PAGE_SIZE = 100;

    private final MessageRepository messages;
    private final GroupService groups;

    public HistoryService(MessageRepository messages, GroupService groups) {
        this.messages = Objects.requireNonNull(messages, "messages");
        this.groups = Objects.requireNonNull(groups, "groups");
    }

    public HistoryPage privateHistory(
            String authenticatedUsername, String peerUsername, int limit,
            Long beforeTimestamp, String beforeMessageId)
            throws DatabaseOperationException {
        requireText(authenticatedUsername, "authenticatedUsername");
        requireText(peerUsername, "peerUsername");
        validatePage(limit, beforeTimestamp, beforeMessageId);
        return page(messages.findPrivateHistory(
                authenticatedUsername, peerUsername, limit + 1,
                beforeTimestamp, beforeMessageId), limit);
    }

    public HistoryPage groupHistory(
            String authenticatedUsername, long groupId, int limit,
            Long beforeTimestamp, String beforeMessageId)
            throws GroupPermissionException, DatabaseOperationException {
        requireText(authenticatedUsername, "authenticatedUsername");
        validatePage(limit, beforeTimestamp, beforeMessageId);
        groups.requireMemberUsernames(groupId, authenticatedUsername);
        return page(messages.findGroupHistory(
                groupId, limit + 1, beforeTimestamp, beforeMessageId), limit);
    }

    private static HistoryPage page(List<MessageRecord> fetched, int limit) {
        boolean hasMore = fetched.size() > limit;
        List<MessageRecord> result = new ArrayList<>(fetched);
        if (hasMore) result.remove(0);
        if (!hasMore) return new HistoryPage(result, false, null, null);
        MessageRecord earliest = result.get(0);
        return new HistoryPage(result, true, earliest.sentAt(), earliest.messageId());
    }

    private static void validatePage(
            int limit, Long beforeTimestamp, String beforeMessageId) {
        if (limit < 1 || limit > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("limit must be between 1 and " + MAX_PAGE_SIZE);
        }
        if ((beforeTimestamp == null) != (beforeMessageId == null)) {
            throw new IllegalArgumentException("cursor fields must both be present or absent");
        }
        if (beforeMessageId != null && beforeMessageId.isBlank()) {
            throw new IllegalArgumentException("beforeMessageId must not be blank");
        }
    }

    private static void requireText(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank()) throw new IllegalArgumentException(field + " must not be blank");
    }
}
