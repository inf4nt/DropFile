package com.evolution.dropfiledaemon.discovery;

import com.evolution.dropfile.common.CommonUtils;
import com.evolution.dropfile.common.Purgeable;
import com.evolution.dropfile.common.ThrowableUtils;
import com.evolution.dropfile.common.crypto.CryptoRSA;
import com.evolution.dropfile.store.secret.DaemonSecret;
import com.evolution.dropfile.store.secret.DaemonSecretStore;
import com.evolution.dropfiledaemon.bootstrap.DropFileDaemonApplicationReadyEvent;
import com.evolution.dropfiledaemon.configuration.DaemonApplicationProperties;
import com.evolution.dropfiledaemon.discovery.store.DiscoveryPeer;
import com.evolution.dropfiledaemon.discovery.store.DiscoveryPeerStore;
import com.evolution.dropfiledaemon.handshake.store.api.HandshakeTrustedOutStore;
import com.evolution.dropfiledaemon.multicast.MulticastListener;
import com.evolution.dropfiledaemon.multicast.MulticastMessage;
import com.evolution.dropfiledaemon.multicast.MulticastProducer;
import com.evolution.dropfiledaemon.service.InetLocalAddressService;
import com.evolution.dropfiledaemon.service.ReplyAttackGuard;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.net.InetAddress;
import java.net.URI;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

// TODO add rate limiter
@Slf4j
@Component
@RequiredArgsConstructor
public class DiscoveryMulticastProcessor implements Purgeable {

    private static final String DISCOVERY_TOPIC = "discovery";

    private final HandshakeTrustedOutStore handshakeTrustedOutStore;

    private final DiscoveryPeerStore discoveryPeerStore;

    private final MulticastListener multicastListener;

    private final MulticastProducer multicastProducer;

    private final DaemonSecretStore daemonSecretStore;

    private final DaemonApplicationProperties applicationProperties;

    private final InetLocalAddressService inetLocalAddressService;

    private final ReplyAttackGuard replyAttackGuard;

    private final ObjectMapper objectMapper;

    private volatile Thread discoverySenderThread;

    @EventListener(DropFileDaemonApplicationReadyEvent.class)
    void bootstrap() {
        if (!applicationProperties.daemonMulticastEnabled) {
            return;
        }

        multicastListener.listener(DISCOVERY_TOPIC, bytes -> {
            try {
                MulticastMessage multicastMessage = objectMapper.readValue(bytes, MulticastMessage.class);
                onMulticastReceived(multicastMessage);
            } catch (Exception e) {
                log.info("Multicast listener error {}", e.getMessage(), e);
            }
        });

        discoverySenderThread = Thread.ofVirtual().name("discovery-sender-processor")
                .start(() -> {
                    log.info("Discovery sender is running");

                    while (!Thread.currentThread().isInterrupted()) {
                        try {
                            byte[] announcement = getAnnouncement();
                            multicastProducer.send(DISCOVERY_TOPIC, announcement);
                        } catch (Exception e) {
                            log.error("Discovery sending error {}", e.getMessage(), e);
                        }
                        try {
                            Thread.sleep(5000);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                    }
                });
    }

    @EventListener(ContextClosedEvent.class)
    void close() {
        Thread thread = discoverySenderThread;
        if (thread != null) {
            thread.interrupt();
        }
    }

    @Override
    public void purge() {
        Set<String> remoteNodeKeys = handshakeTrustedOutStore.getAll().values()
                .stream()
                .map(it -> it.remoteNodeKeys().publicKey())
                .map(it -> CommonUtils.getFingerprint(it))
                .collect(Collectors.toSet());

        Set<String> expiredKeys = discoveryPeerStore.getAll()
                .keySet()
                .stream()
                .filter(fingerprint -> !remoteNodeKeys.contains(fingerprint))
                .collect(Collectors.toSet());

        if (!expiredKeys.isEmpty()) {
            log.info("Removing outdated multicast fingerprints: {}", expiredKeys);
            discoveryPeerStore.remove(expiredKeys);
        }
    }

    private void onMulticastReceived(MulticastMessage multicastMessage) throws GeneralSecurityException {
        String nodeRemoteFingerprint = multicastMessage.fingerprint();
        DaemonSecret daemonSecret = daemonSecretStore.getRequired();

        String currentNodeFingerprint = CommonUtils.getFingerprint(daemonSecret.publicKey());
        if (nodeRemoteFingerprint.equals(currentNodeFingerprint)) {
            CryptoRSA.verify(
                    multicastMessage.payload(),
                    multicastMessage.signature(),
                    CryptoRSA.getPublicKey(daemonSecret.publicKey())
            );
            return;
        }

        List<HandshakeTrustedOutStore.TrustedOut> trustedOuts = handshakeTrustedOutStore.getAll()
                .values()
                .stream()
                .filter(it -> {
                    String fingerprint = CommonUtils.getFingerprint(it.remoteNodeKeys().publicKey());
                    return fingerprint.equals(nodeRemoteFingerprint);
                })
                .toList();

        if (trustedOuts.isEmpty()) {
            return;
        }

        HandshakeTrustedOutStore.TrustedOut first = trustedOuts.getFirst();
        CryptoRSA.verify(
                multicastMessage.payload(),
                multicastMessage.signature(),
                CryptoRSA.getPublicKey(first.remoteNodeKeys().publicKey())
        );

        MulticastMessage.MulticastMessagePayload multicastMessagePayload = objectMapper.readValue(
                multicastMessage.payload(),
                MulticastMessage.MulticastMessagePayload.class
        );

        replyAttackGuard.multicastDiscoveryRequest(nodeRemoteFingerprint, multicastMessagePayload);
        Instant receivedAt = Instant.now();

        discoveryPeerStore.save(
                nodeRemoteFingerprint,
                new DiscoveryPeer(multicastMessagePayload.addresses(), receivedAt)
        );
    }

    private byte[] getAnnouncement() {
        DaemonSecret daemonSecret = daemonSecretStore.getRequired();

        Collection<InetLocalAddressService.AddressEnvelope> wireless = inetLocalAddressService.getConnectionAddress().wireless();
        Set<URI> addresses = wireless.stream()
                .map(addressEnvelope -> {
                    InetAddress inetAddress = addressEnvelope.inetAddress();
                    String hostAddress = inetAddress.getHostAddress();
                    return CommonUtils.toURI(hostAddress, applicationProperties.serverPort);
                })
                .collect(Collectors.toSet());

        MulticastMessage.MulticastMessagePayload multicastMessagePayload = new MulticastMessage.MulticastMessagePayload(
                UUID.randomUUID(),
                addresses,
                Instant.now().toEpochMilli()
        );

        byte[] multicastMessagePayloadBytes = objectMapper.writeValueAsBytes(multicastMessagePayload);

        MulticastMessage multicastMessage;
        try {
            multicastMessage = new MulticastMessage(
                    CommonUtils.getFingerprint(daemonSecret.publicKey()),
                    multicastMessagePayloadBytes,
                    CryptoRSA.sign(multicastMessagePayloadBytes, CryptoRSA.getPrivateKey(daemonSecret.privateKey()))
            );
        } catch (GeneralSecurityException e) {
            throw ThrowableUtils.rethrowRuntimeException(e);
        }

        return objectMapper.writeValueAsBytes(multicastMessage);
    }
}
