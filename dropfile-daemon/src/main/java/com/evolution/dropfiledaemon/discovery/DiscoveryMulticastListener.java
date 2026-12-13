package com.evolution.dropfiledaemon.discovery;

import com.evolution.dropfile.common.CommonUtils;
import com.evolution.dropfile.common.crypto.CryptoRSA;
import com.evolution.dropfile.store.identity.NodeIdentity;
import com.evolution.dropfile.store.identity.NodeIdentityStore;
import com.evolution.dropfiledaemon.bootstrap.DropFileDaemonBeforeApplicationReadyEvent;
import com.evolution.dropfiledaemon.crypto.CryptoDomainSeparationConstants;
import com.evolution.dropfiledaemon.discovery.store.DiscoveryPeer;
import com.evolution.dropfiledaemon.discovery.store.DiscoveryPeerStore;
import com.evolution.dropfiledaemon.handshake.store.api.HandshakeTrustedOutStore;
import com.evolution.dropfiledaemon.multicast.MulticastListener;
import com.evolution.dropfiledaemon.service.ReplyAttackGuard;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Slf4j
@Component
@RequiredArgsConstructor
public class DiscoveryMulticastListener {

    private static final String DISCOVERY_TOPIC = "discovery";

    private final HandshakeTrustedOutStore handshakeTrustedOutStore;

    private final DiscoveryPeerStore discoveryPeerStore;

    private final MulticastListener multicastListener;

    private final NodeIdentityStore nodeIdentityStore;

    private final ReplyAttackGuard replyAttackGuard;

    private final ObjectMapper objectMapper;

    @EventListener(DropFileDaemonBeforeApplicationReadyEvent.class)
    public void registerDiscoveryListener() {
        multicastListener.listener(DISCOVERY_TOPIC, bytes -> {
            try {
                DiscoveryMulticastMessage message = objectMapper.readValue(bytes, DiscoveryMulticastMessage.class);
                onMulticastReceived(message);
            } catch (Exception e) {
                log.debug("Multicast listener error {}", e.getMessage(), e);
            }
        });
    }

    private void onMulticastReceived(DiscoveryMulticastMessage message) throws IOException, GeneralSecurityException {
        String remoteFingerprint = message.fingerprint();
        NodeIdentity nodeIdentity = nodeIdentityStore.getRequired();
        String localFingerprint = CommonUtils.getFingerprint(nodeIdentity.publicKey());

        if (remoteFingerprint.equals(localFingerprint)) {
            CryptoRSA.verify(
                    CryptoDomainSeparationConstants.MULTICAST_DISCOVERY_REQUEST_RESPONSE,
                    message.payload(),
                    message.signature(),
                    CryptoRSA.getPublicKey(nodeIdentity.publicKey())
            );
            return;
        }

        List<HandshakeTrustedOutStore.TrustedOut> trustedOuts = handshakeTrustedOutStore.getAll()
                .values()
                .stream()
                .filter(trustedOut -> CommonUtils.getFingerprint(
                        trustedOut.remoteNodeKeys().publicKey()
                ).equals(remoteFingerprint))
                .toList();
        if (trustedOuts.isEmpty()) {
            return;
        }

        HandshakeTrustedOutStore.TrustedOut trustedOut = trustedOuts.getFirst();
        CryptoRSA.verify(
                CryptoDomainSeparationConstants.MULTICAST_DISCOVERY_REQUEST_RESPONSE,
                message.payload(),
                message.signature(),
                CryptoRSA.getPublicKey(trustedOut.remoteNodeKeys().publicKey())
        );

        DiscoveryMulticastMessage.DiscoveryMulticastMessagePayload payload = objectMapper.readValue(
                message.payload(),
                DiscoveryMulticastMessage.DiscoveryMulticastMessagePayload.class
        );
        replyAttackGuard.multicastDiscoveryRequest(remoteFingerprint, payload);

        discoveryPeerStore.save(remoteFingerprint, current -> {
            Set<URI> remoteNodeAddresses = payload.addresses();

            if (current.isPresent()) {
                DiscoveryPeer discoveryPeer = current.get();
                if (discoveryPeer.address().equals(remoteNodeAddresses)) {
                    return Optional.empty();
                }
            }
            return Optional.of(new DiscoveryPeer(remoteNodeAddresses, Instant.now()));
        });
    }
}
