package com.evolution.dropfiledaemon.handshake.store.api;

import com.evolution.dropfile.store.framework.KeyValueStore;
import lombok.With;

import java.net.URI;
import java.time.Instant;
import java.util.*;

public interface HandshakeTrustedOutStore extends KeyValueStore<HandshakeTrustedOutStore.TrustedOut> {

    @With
    record TrustedOut(HandshakeKeys handshake,
                      NodeKeys remoteNodeKeys,
                      List<AddressEnvelope> addressEnvelopes,
                      UUID sessionId,
                      Instant created,
                      Instant systemUpdated,
                      Instant updated) {
        public TrustedOut {
            Objects.requireNonNull(addressEnvelopes);
            Objects.requireNonNull(handshake);
            Objects.requireNonNull(remoteNodeKeys);
            Objects.requireNonNull(sessionId);
            Objects.requireNonNull(created);
            Objects.requireNonNull(systemUpdated);
            Objects.requireNonNull(updated);
            addressEnvelopes.forEach(Objects::requireNonNull);
        }

        @Override
        public List<AddressEnvelope> addressEnvelopes() {
            return addressEnvelopes.stream()
                    .sorted((o1, o2) -> o2.lastSeen.compareTo(o1.lastSeen))
                    .toList();
        }
    }

    record NodeKeys(byte[] publicKey) {
        public NodeKeys {
            Objects.requireNonNull(publicKey);
        }
    }

    record HandshakeKeys(byte[] publicRSA,
                         byte[] privateRSA,
                         byte[] remoteRSA) {
        public HandshakeKeys {
            Objects.requireNonNull(publicRSA);
            Objects.requireNonNull(privateRSA);
            Objects.requireNonNull(remoteRSA);
        }
    }

    record AddressEnvelope(URI address,
                           Instant lastSeen) {
        public AddressEnvelope {
            Objects.requireNonNull(address);
            Objects.requireNonNull(lastSeen);
        }
    }

    default Map.Entry<String, TrustedOut> getRequiredLastUpdated() {
        return getAll().entrySet()
                .stream()
                .max(Comparator.comparing(o -> o.getValue().updated()))
                .orElseThrow(() -> new NoSuchElementException(errorMessage("No trusted out last updated found. The store is empty")));
    }
}
