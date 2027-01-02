package com.evolution.dropfiletui.screen;

import com.evolution.dropfile.common.dto.HandshakeApiTrustOutResponseDTO;
import com.evolution.dropfiletui.component.DetailsView;
import com.evolution.dropfiletui.daemon.TrustedPeer;
import com.evolution.dropfiletui.text.Times;

import java.util.ArrayList;
import java.util.List;

/** How a trusted peer is named and described, for the two sections that show one. */
class PeerViews {

    /** The address seen last, and how many others there are. */
    String name(TrustedPeer peer) {
        int others = peer.addresses().size() - 1;
        return others == 0 ? peer.address() : peer.address() + " +" + others;
    }

    List<DetailsView.Part> parts(TrustedPeer peer) {
        List<DetailsView.Part> parts = new ArrayList<>();
        peer.addresses().forEach(row -> {
            parts.add(new DetailsView.Value("Address", row.address().toString()));
            parts.add(new DetailsView.Value("Last seen", Times.exact(row.lastSeen())));
        });
        HandshakeApiTrustOutResponseDTO latest = peer.latest();
        parts.add(new DetailsView.Value("Current", peer.current() ? "yes" : "no"));
        parts.add(new DetailsView.Value("Session",
                latest.sessionId() == null ? "none" : latest.sessionId().toString()));
        parts.add(new DetailsView.Value("Fingerprint", peer.fingerprint()));
        parts.add(new DetailsView.Value("Node fingerprint", latest.remoteNodeFp()));
        parts.add(new DetailsView.Value("Own fingerprint", latest.currentFp()));
        parts.add(new DetailsView.Value("Connected", Times.exact(latest.created())));
        parts.add(new DetailsView.Value("Updated", Times.exact(latest.updated())));
        return parts;
    }
}
