package com.team.chat.client.network;

import com.team.chat.common.protocol.ProtocolConstants;
import java.net.InetAddress;
import java.net.UnknownHostException;

/** Local discovery endpoint, not a second wire DTO. */
public record DiscoveryResponse(InetAddress address, int port) {
    public static DiscoveryResponse parse(String text) {
        String[] fields = text.split("\\|", -1);
        if (fields.length != 3 || !ProtocolConstants.DISCOVERY_RESPONSE_PREFIX.equals(fields[0])
                || !fields[2].matches("[0-9]{1,5}") || fields[1].isBlank()) {
            throw new IllegalArgumentException("Invalid discovery response");
        }
        // Only numeric addresses: do not trigger DNS lookups for arbitrary broadcast replies.
        String host = fields[1];
        if (!(host.matches("[0-9.]+") || (host.contains(":") && host.matches("[0-9a-fA-F:.%a-zA-Z0-9_-]+"))))
            throw new IllegalArgumentException("Expected numeric IP");
        int port = Integer.parseInt(fields[2]);
        if (port < 1 || port > 65535) throw new IllegalArgumentException("Invalid discovery port");
        try {
            InetAddress address = InetAddress.getByName(host);
            if (address.isAnyLocalAddress() || address.isMulticastAddress()) throw new IllegalArgumentException("Invalid target address");
            return new DiscoveryResponse(address, port);
        } catch (UnknownHostException e) { throw new IllegalArgumentException("Invalid discovery address", e); }
    }
}
