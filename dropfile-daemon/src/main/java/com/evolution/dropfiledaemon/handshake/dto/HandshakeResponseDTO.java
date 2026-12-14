package com.evolution.dropfiledaemon.handshake.dto;

import java.util.Objects;
import java.util.UUID;

public record HandshakeResponseDTO(byte[] payload,
                                   byte[] nonce,
                                   byte[] signature) {

    public HandshakeResponseDTO {
        Objects.requireNonNull(payload, "payload must not be null");
        Objects.requireNonNull(nonce, "nonce must not be null");
        Objects.requireNonNull(signature, "signature must not be null");
    }

    public record Payload(UUID requestId,
                          NodeKeys nodeKeys,
                          byte[] serverSalt,
                          byte[] publicKeyRSA,
                          byte[] publicKeyDH) {

        public Payload {
            Objects.requireNonNull(requestId, "requestId must not be null");
            Objects.requireNonNull(nodeKeys, "nodeKeys must not be null");
            Objects.requireNonNull(serverSalt, "serverSalt must not be null");
            Objects.requireNonNull(publicKeyRSA, "publicKeyRSA must not be null");
            Objects.requireNonNull(publicKeyDH, "publicKeyDH must not be null");
        }
    }

    public record NodeKeys(byte[] nodeKeysPayload,
                           byte[] signature) {
        public NodeKeys {
            Objects.requireNonNull(nodeKeysPayload, "nodeKeysPayload must not be null");
            Objects.requireNonNull(signature, "signature must not be null");
        }
    }

    /**
     * Signed by the node identity key. Besides the node public key it carries the per-exchange values that bind it to
     * this handshake: the server's per-peer RSA public key (which signs the whole response payload) and the client's
     * DH public key from the request (fresh for every handshake).
     */
    public record NodeKeysPayload(byte[] publicKey,
                                  byte[] serverPublicKeyRSA,
                                  byte[] clientPublicKeyDH) {
        public NodeKeysPayload {
            Objects.requireNonNull(publicKey, "publicKey must not be null");
            Objects.requireNonNull(serverPublicKeyRSA, "serverPublicKeyRSA must not be null");
            Objects.requireNonNull(clientPublicKeyDH, "clientPublicKeyDH must not be null");
        }
    }
}
