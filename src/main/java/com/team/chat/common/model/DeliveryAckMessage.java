package com.team.chat.common.model;

import com.team.chat.common.protocol.MessageType;
import java.util.HashSet;

/** Acknowledge only rows successfully accepted by the recipient's application model. */
public final class DeliveryAckMessage extends ChatMessage {
    private static final long serialVersionUID = 1L;
    public static final int MAX_ACKS = 50;
    private final long[] sequences;
    public DeliveryAckMessage(String sender, long[] sequences) {
        super(MessageType.DELIVERY_ACK, sender);
        this.sequences = sequences.clone(); validateFields();
    }
    public static void validateSequences(long[] sequences, boolean allowEmpty) {
        if (sequences == null || sequences.length > MAX_ACKS || (!allowEmpty && sequences.length == 0))
            throw new IllegalArgumentException("Invalid acknowledgement count");
        var unique = new HashSet<Long>();
        for (long sequence : sequences)
            if (sequence <= 0 || !unique.add(sequence)) throw new IllegalArgumentException("Invalid/duplicate acknowledgement");
    }
    public void validateFields() { validateSequences(sequences, false); }
    public long[] getSequences() { return sequences.clone(); }
}
