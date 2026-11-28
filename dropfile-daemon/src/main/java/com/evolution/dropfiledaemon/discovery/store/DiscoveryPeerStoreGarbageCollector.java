package com.evolution.dropfiledaemon.discovery.store;

import com.evolution.dropfile.common.CommonUtils;
import com.evolution.dropfile.common.Purgeable;
import com.evolution.dropfiledaemon.handshake.store.api.HandshakeTrustedOutStore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Component
@RequiredArgsConstructor
public class DiscoveryPeerStoreGarbageCollector implements Purgeable {

    private final HandshakeTrustedOutStore handshakeTrustedOutStore;

    private final DiscoveryPeerStore discoveryPeerStore;

    @Override
    public void purge() {
        Set<String> trustedFingerprints = handshakeTrustedOutStore.getAll().values()
                .stream()
                .map(trustedOut -> trustedOut.remoteNodeKeys().publicKey())
                .map(CommonUtils::getFingerprint)
                .collect(Collectors.toSet());

        Set<String> expiredKeys = discoveryPeerStore.getAll()
                .keySet()
                .stream()
                .filter(fingerprint -> !trustedFingerprints.contains(fingerprint))
                .collect(Collectors.toSet());

        if (!expiredKeys.isEmpty()) {
            log.info("Removing outdated multicast node fingerprints: {}", expiredKeys);
            discoveryPeerStore.remove(expiredKeys);
        }
    }
}
