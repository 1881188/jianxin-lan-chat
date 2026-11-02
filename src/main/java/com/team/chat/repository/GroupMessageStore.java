package com.team.chat.repository;

import com.team.chat.common.exception.*;
import com.team.chat.common.model.GroupMessage;
import java.util.List;

/** Atomic group admission: member authorization, message insert and recipient snapshot.
 * The returned immutable snapshot belongs to the committed send, not the later wire write.
 */
@FunctionalInterface
public interface GroupMessageStore {
    List<String> saveForMember(GroupMessage authenticated) throws DatabaseOperationException, GroupPermissionException;
}
