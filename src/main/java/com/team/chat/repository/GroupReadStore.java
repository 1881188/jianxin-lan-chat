package com.team.chat.repository;

import com.team.chat.common.exception.*;
import com.team.chat.common.model.GroupSummary;
import java.util.List;

/** Per-member viewing position, independent of message delivery acknowledgement. */
public interface GroupReadStore {
    List<GroupSummary> enrich(String username,List<GroupSummary> groups)throws DatabaseOperationException;
    void markRead(String username,long groupId,long throughSequence)throws DatabaseOperationException,GroupPermissionException;
}
