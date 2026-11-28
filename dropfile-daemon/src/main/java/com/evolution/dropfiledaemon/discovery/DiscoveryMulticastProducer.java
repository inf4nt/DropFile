package com.evolution.dropfiledaemon.discovery;

import com.evolution.dropfile.common.CommonUtils;
import com.evolution.dropfile.common.ThrowableUtils;
import com.evolution.dropfile.common.crypto.CryptoRSA;
import com.evolution.dropfile.store.secret.DaemonSecret;
import com.evolution.dropfile.store.secret.DaemonSecretStore;
import com.evolution.dropfiledaemon.bootstrap.DropFileDaemonApplicationReadyEvent;
import com.evolution.dropfiledaemon.configuration.DaemonApplicationProperties;
import com.evolution.dropfiledaemon.multicast.MulticastProducer;
import com.evolution.dropfiledaemon.service.InetLocalAddressService;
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
import java.util.Collection;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Component
@RequiredArgsConstructor
public class DiscoveryMulticastProducer {

    private static final String DISCOVERY_TOPIC = "discovery";

    private static final long ANNOUNCEMENT_INTERVAL_MILLIS = 5000;

    private final MulticastProducer multicastProducer;

    private final DaemonSecretStore daemonSecretStore;

    private final DaemonApplicationProperties applicationProperties;

    private final InetLocalAddressService inetLocalAddressService;

    private final ObjectMapper objectMapper;

    private volatile Thread discoverySenderThread;

    @EventListener(DropFileDaemonApplicationReadyEvent.class)
    void bootstrap() {
        if (!applicationProperties.daemonMulticastEnabled) {
            return;
        }

        discoverySenderThread = Thread.ofVirtual()
                .name("discovery-sender-processor")
                .start(this::sendAnnouncements);
    }

    @EventListener(ContextClosedEvent.class)
    void close() {
        Thread thread = discoverySenderThread;
        if (thread != null) {
            thread.interrupt();
        }
    }

    private void sendAnnouncements() {
        log.info("Discovery sender is running");

        while (!Thread.currentThread().isInterrupted()) {
            try {
                multicastProducer.send(DISCOVERY_TOPIC, getAnnouncement());
            } catch (Exception e) {
                log.error("Discovery sending error {}", e.getMessage(), e);
            }

            try {
                Thread.sleep(ANNOUNCEMENT_INTERVAL_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private byte[] getAnnouncement() {
        DaemonSecret daemonSecret = daemonSecretStore.getRequired();

        Collection<InetLocalAddressService.AddressEnvelope> wireless =
                inetLocalAddressService.getConnectionAddress().wireless();
        Set<URI> addresses = wireless.stream()
                .map(addressEnvelope -> {
                    InetAddress inetAddress = addressEnvelope.inetAddress();
                    return CommonUtils.toURI(inetAddress.getHostAddress(), applicationProperties.serverPort);
                })
                .collect(Collectors.toSet());

        DiscoveryMulticastMessage.DiscoveryMulticastMessagePayload payload =
                new DiscoveryMulticastMessage.DiscoveryMulticastMessagePayload(
                        UUID.randomUUID(),
                        addresses,
                        Instant.now().toEpochMilli()
                );
        byte[] payloadBytes = objectMapper.writeValueAsBytes(payload);

        try {
            DiscoveryMulticastMessage message = new DiscoveryMulticastMessage(
                    CommonUtils.getFingerprint(daemonSecret.publicKey()),
                    payloadBytes,
                    CryptoRSA.sign(
                            payloadBytes,
                            CryptoRSA.getPrivateKey(daemonSecret.privateKey())
                    )
            );
            return objectMapper.writeValueAsBytes(message);
        } catch (GeneralSecurityException e) {
            throw ThrowableUtils.rethrowRuntimeException(e);
        }
    }
}
