package com.team.chat.repository;

import com.team.chat.common.exception.*;
import com.team.chat.common.model.*;
import java.util.List;

/** Stage-two contract for B. All methods commit before returning and never perform socket I/O.
 * See docs/offline-delivery-contract.md for migration, idempotency and membership boundaries.
 */
public interface DeliveryStore {
    /** Save private message and recipient row atomically, even when recipient is offline. */
    DeliveryItem savePrivate(PrivateMessage authenticated) throws DatabaseOperationException;
    /** Authorize sender, save message and snapshot recipient rows (excluding sender) in ONE write transaction. */
    List<DeliveryItem> saveGroup(GroupMessage authenticated) throws DatabaseOperationException, GroupPermissionException;
    /** Query only username's unacknowledged, currently authorized rows; through=0 captures a finite watermark. */
    DeliveryPage pending(String username, int limit, long afterSequence, long throughSequence) throws DatabaseOperationException;
    /** Idempotent; return only username's authorized matching rows, including already acknowledged rows. */
    List<DeliveryItem> acknowledge(String username, long[] sequences) throws DatabaseOperationException;
}
