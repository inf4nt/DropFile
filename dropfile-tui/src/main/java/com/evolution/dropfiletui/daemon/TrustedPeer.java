package com.evolution.dropfiletui.daemon;

import com.evolution.dropfile.common.dto.HandshakeApiTrustOutResponseDTO;

import java.util.List;

/**
 * A peer this machine connected to, with all its addresses, the one seen last first.
 * Current is the peer that was updated last: the daemon chooses it the same way.
 */
public record TrustedPeer(String fingerprint, boolean current, List<HandshakeApiTrustOutResponseDTO> addresses) {

    public HandshakeApiTrustOutResponseDTO latest() {
        return addresses.getFirst();
    }

    public String address() {
        return latest().address().toString();
    }
}
