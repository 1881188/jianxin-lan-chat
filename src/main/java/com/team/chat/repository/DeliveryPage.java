package com.team.chat.repository;

import com.team.chat.common.model.DeliveryItem;
import java.util.List;

/** B's immutable snapshot page. A validates row ownership and response shape before sending. */
public record DeliveryPage(long throughSequence, List<DeliveryItem> items, boolean hasMore) {
    public DeliveryPage { items = List.copyOf(items); }
}
