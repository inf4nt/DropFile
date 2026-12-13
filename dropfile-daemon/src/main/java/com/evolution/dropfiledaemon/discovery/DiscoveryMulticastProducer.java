package com.evolution.dropfiledaemon.discovery;

import com.evolution.dropfile.common.CommonUtils;
import com.evolution.dropfile.common.ThrowableUtils;
import com.evolution.dropfile.common.crypto.CryptoRSA;
import com.evolution.dropfile.store.identity.NodeIdentity;
import com.evolution.dropfile.store.identity.NodeIdentityStore;
import com.evolution.dropfiledaemon.bootstrap.DropFileDaemonApplicationReadyEvent;
import com.evolution.dropfiledaemon.configuration.DaemonApplicationProperties;
import com.evolution.dropfiledaemon.crypto.CryptoDomainSeparationConstants;
import com.evolution.dropfiledaemon.multicast.MulticastProducer;
import com.evolution.dropfiledaemon.service.InetLocalAddressService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.Nullable;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Component
@RequiredArgsConstructor
public class DiscoveryMulticastProducer {

    private static final String DISCOVERY_TOPIC = "discovery";

    private static final Duration ANNOUNCEMENT_INTERVAL = Duration.ofSeconds(5);

    private final MulticastProducer multicastProducer;

    private final NodeIdentityStore nodeIdentityStore;

    private final DaemonApplicationProperties applicationProperties;

    private final InetLocalAddressService inetLocalAddressService;

    private final ObjectMapper objectMapper;

    private Thread discoverySenderThread;

    @EventListener(DropFileDaemonApplicationReadyEvent.class)
    public synchronized void bootstrap() {
        if (!applicationProperties.daemonMulticastEnabled) {
            return;
        }

        discoverySenderThread = Thread.ofVirtual()
                .name("discovery-sender-processor")
                .start(this::sendAnnouncements);
    }

    @EventListener(ContextClosedEvent.class)
    public synchronized void close() {
        Thread thread = discoverySenderThread;
        if (thread != null) {
            thread.interrupt();
        }
    }

    private void sendAnnouncements() {
        log.info("Discovery sender is running");

        while (!Thread.currentThread().isInterrupted()) {
            try {
                byte[] announcement = getAnnouncement();
                if (announcement != null) {
                    multicastProducer.send(DISCOVERY_TOPIC, announcement);
                }
            } catch (Exception e) {
                log.debug("Discovery sending error {}", e.getMessage(), e);
            }

            try {
                Thread.sleep(ANNOUNCEMENT_INTERVAL);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    @Nullable
    private byte[] getAnnouncement() throws IOException {
        NodeIdentity nodeIdentity = nodeIdentityStore.getRequired();

        Collection<InetLocalAddressService.AddressEnvelope> wireless =
                inetLocalAddressService.getConnectionAddress().wireless();
        Set<URI> addresses = wireless.stream()
                .map(addressEnvelope -> {
                    InetAddress inetAddress = addressEnvelope.inetAddress();
                    return CommonUtils.toURI(inetAddress.getHostAddress(), applicationProperties.serverPort);
                })
                .collect(Collectors.toSet());

        if (addresses.isEmpty()) {
            return null;
        }

        DiscoveryMulticastMessage.DiscoveryMulticastMessagePayload payload =
                new DiscoveryMulticastMessage.DiscoveryMulticastMessagePayload(
                        UUID.randomUUID(),
                        addresses,
                        Instant.now().toEpochMilli()
                );
        byte[] payloadBytes = objectMapper.writeValueAsBytes(payload);

        try {
            DiscoveryMulticastMessage message = new DiscoveryMulticastMessage(
                    CommonUtils.getFingerprint(nodeIdentity.publicKey()),
                    payloadBytes,
                    CryptoRSA.sign(
                            CryptoDomainSeparationConstants.MULTICAST_DISCOVERY_REQUEST_RESPONSE,
                            payloadBytes,
                            CryptoRSA.getPrivateKey(nodeIdentity.privateKey())
                    )
            );
            return objectMapper.writeValueAsBytes(message);
        } catch (GeneralSecurityException e) {
            throw ThrowableUtils.rethrowRuntimeException(e);
        }
    }
}
