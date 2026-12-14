package com.evolution.dropfiledaemon.handshake;

import com.evolution.dropfile.common.CommonUtils;
import com.evolution.dropfile.common.CriteriaEnvelope;
import com.evolution.dropfile.common.LockableOperation;
import com.evolution.dropfile.common.crypto.CryptoECDH;
import com.evolution.dropfile.common.crypto.CryptoRSA;
import com.evolution.dropfile.common.crypto.CryptoTunnel;
import com.evolution.dropfile.common.crypto.SecureEnvelope;
import com.evolution.dropfile.common.dto.HandshakeApiTrustInResponseDTO;
import com.evolution.dropfile.store.access.AccessKey;
import com.evolution.dropfile.store.access.AccessKeyStore;
import com.evolution.dropfile.store.identity.NodeIdentityStore;
import com.evolution.dropfiledaemon.crypto.CryptoDomainSeparationConstants;
import com.evolution.dropfiledaemon.handshake.dto.HandshakeReadinessRequestDTO;
import com.evolution.dropfiledaemon.handshake.dto.HandshakeReadinessResponseDTO;
import com.evolution.dropfiledaemon.handshake.dto.HandshakeRequestDTO;
import com.evolution.dropfiledaemon.handshake.dto.HandshakeResponseDTO;
import com.evolution.dropfiledaemon.handshake.dto.HandshakeSessionRequestDTO;
import com.evolution.dropfiledaemon.handshake.dto.HandshakeSessionResponseDTO;
import com.evolution.dropfiledaemon.handshake.store.api.HandshakeSessionInStore;
import com.evolution.dropfiledaemon.handshake.store.api.HandshakeTrustedInStore;
import com.evolution.dropfiledaemon.service.AccessKeyService;
import com.evolution.dropfiledaemon.service.ReplyAttackGuard;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;

@RequiredArgsConstructor
@Slf4j
@Component
public class HandshakeFacade {

    private final CryptoTunnel cryptoTunnel;

    private final ObjectMapper objectMapper;

    private final NodeIdentityStore nodeIdentityStore;

    private final AccessKeyService accessKeyService;

    private final AccessKeyStore accessKeyStore;

    private final LockableOperation lockableOperationHandshakeTrustedInStore;

    private final HandshakeTrustedInStore handshakeTrustedInStore;

    private final HandshakeSessionInStore handshakeSessionInStore;

    private final ReplyAttackGuard replyAttackGuard;

    public HandshakeResponseDTO handshake(HandshakeRequestDTO requestDTO) throws GeneralSecurityException, IOException, ExecutionException {
        String accessKeyId = requestDTO.accessKeyId();

        AccessKey accessKey = accessKeyStore.remove(accessKeyId);
        if (accessKey == null) {
            throw new SecurityException("Access key %s not found or already consumed".formatted(accessKeyId));
        }
        if (accessKeyService.isAccessKeyExpired(accessKey)) {
            throw new SecurityException("Access key %s already expired".formatted(accessKeyId));
        }

        String rawSecret = accessKey.key();
        byte[] rawSecretBytes = rawSecret.getBytes(StandardCharsets.UTF_8);
        byte[] aad = accessKeyId.getBytes(StandardCharsets.UTF_8);

        SecretKey secretHandshakeClientKey = cryptoTunnel.deriveSecretKey(
                rawSecretBytes,
                CryptoDomainSeparationConstants.HANDSHAKE_SECRET_CLIENT
        );
        SecretKey secretHandshakeServerKey = cryptoTunnel.deriveSecretKey(
                rawSecretBytes,
                CryptoDomainSeparationConstants.HANDSHAKE_SECRET_SERVER
        );

        byte[] decryptMessage = cryptoTunnel.decrypt(
                requestDTO.payload(),
                requestDTO.nonce(),
                aad,
                secretHandshakeClientKey
        );

        HandshakeRequestDTO.Payload requestPayload = objectMapper
                .readValue(decryptMessage, HandshakeRequestDTO.Payload.class);

        CryptoRSA.verify(
                CryptoDomainSeparationConstants.HANDSHAKE_REQUEST,
                decryptMessage,
                requestDTO.signature(),
                CryptoRSA.getPublicKey(requestPayload.publicKeyRSA())
        );
        replyAttackGuard.handshakeRequest(requestPayload);

        KeyPair rsaKeyPair = CryptoRSA.generateKeyPair();
        KeyPair dhKeyPair = CryptoECDH.generateKeyPair();

        byte[] serverSalt = CommonUtils.nonce16();

        HandshakeResponseDTO.NodeKeysPayload nodeKeysPayload = new HandshakeResponseDTO.NodeKeysPayload(
                nodeIdentityStore.getRequired().publicKey(),
                rsaKeyPair.getPublic().getEncoded(),
                requestPayload.publicKeyDH()
        );
        byte[] nodeKeysPayloadBytes = objectMapper.writeValueAsBytes(nodeKeysPayload);
        HandshakeResponseDTO.NodeKeys nodeKeys = new HandshakeResponseDTO.NodeKeys(
                nodeKeysPayloadBytes,
                CryptoRSA.sign(
                        CryptoDomainSeparationConstants.HANDSHAKE_NODE_KEYS_REQUEST_RESPONSE,
                        nodeKeysPayloadBytes,
                        CryptoRSA.getPrivateKey(nodeIdentityStore.getRequired().privateKey()
                ))
        );

        HandshakeResponseDTO.Payload responsePayload = new HandshakeResponseDTO.Payload(
                requestPayload.requestId(),
                nodeKeys,
                serverSalt,
                rsaKeyPair.getPublic().getEncoded(),
                dhKeyPair.getPublic().getEncoded()
        );
        byte[] responsePayloadByteArray = objectMapper.writeValueAsBytes(responsePayload);

        byte[] signature = CryptoRSA.sign(
                CryptoDomainSeparationConstants.HANDSHAKE_RESPONSE,
                responsePayloadByteArray,
                CryptoRSA.getPrivateKey(rsaKeyPair.getPrivate().getEncoded())
        );

        SecureEnvelope secureEnvelope = cryptoTunnel.encrypt(
                responsePayloadByteArray,
                aad,
                secretHandshakeServerKey
        );

        HandshakeResponseDTO handshakeResponseDTO = new HandshakeResponseDTO(
                secureEnvelope.payload(),
                secureEnvelope.nonce(),
                signature
        );

        byte[] publicKeyRSA = requestPayload.publicKeyRSA();
        String remoteFingerprint = CommonUtils.getFingerprint(publicKeyRSA);

        return lockableOperationHandshakeTrustedInStore.executeWithKeyLock(remoteFingerprint, () -> {
            byte[] publicKeyDH = requestPayload.publicKeyDH();

            byte[] sessionRawKey = CryptoECDH.getSecretKey(
                    CryptoECDH.getPrivateKey(dhKeyPair.getPrivate().getEncoded()),
                    CryptoECDH.getPublicKey(publicKeyDH)
            );

            byte[] salt = CommonUtils.salt(requestPayload.clientSalt(), serverSalt);
            SecretKey secretTunnelClientKey = cryptoTunnel.deriveSecretKey(
                    sessionRawKey,
                    CryptoDomainSeparationConstants.TUNNEL_SECRET_CLIENT,
                    salt
            );
            SecretKey secretTunnelServerKey = cryptoTunnel.deriveSecretKey(
                    sessionRawKey,
                    CryptoDomainSeparationConstants.TUNNEL_SECRET_SERVER,
                    salt
            );

            UUID sessionId = UUID.randomUUID();

            // Order matters: persist session first, then advance TrustedOut (sessionId + updated).
            //
            // These two stores are not updated atomically. If we bumped TrustedOut.updated/sessionId
            // first and then failed to save SessionOut, getRequiredLastUpdated() would pick this peer
            // as "current" (newest updated) while session keys/sessionId would not match TrustedOut.
            // isSessionOrInvalidExpired() would treat that as invalid, but the damaged peer would still
            // look like the latest connection.
            //
            // Session → TrustedOut is safer: a failure after session save leaves an orphan SessionOut
            // (or a sessionId mismatch). TrustedOut.updated is not advanced, so last-updated stays
            // on a consistent peer; mismatch is detected via sessionId and triggers reconnect.
            // Do not invert this order without an atomic dual-write or compensating rollback.
            handshakeSessionInStore.save(remoteFingerprint, () -> new HandshakeSessionInStore.SessionIn(
                    secretTunnelClientKey.getEncoded(),
                    secretTunnelServerKey.getEncoded(),
                    sessionId
            ));

            handshakeTrustedInStore.save(
                    remoteFingerprint,
                    () -> {
                        Instant now = Instant.now();
                        return new HandshakeTrustedInStore.TrustedIn(
                                new HandshakeTrustedInStore.HandshakeKeys(
                                        rsaKeyPair.getPublic().getEncoded(),
                                        rsaKeyPair.getPrivate().getEncoded(),
                                        publicKeyRSA
                                ),
                                sessionId,
                                now,
                                now
                        );
                    }
            );

            return handshakeResponseDTO;
        });
    }

    public HandshakeSessionResponseDTO handshakeSession(HandshakeSessionRequestDTO sessionDTO)
            throws GeneralSecurityException, ExecutionException, IOException {
        String fingerprint = sessionDTO.fingerprint();

        HandshakeTrustedInStore.TrustedIn trustedIn = handshakeTrustedInStore.getRequired(fingerprint).getValue();

        byte[] sessionPayloadDTOBytes = sessionDTO.payload();
        HandshakeSessionRequestDTO.Payload sessionPayloadRequest = objectMapper.readValue(
                sessionPayloadDTOBytes, HandshakeSessionRequestDTO.Payload.class
        );

        CryptoRSA.verify(
                CryptoDomainSeparationConstants.HANDSHAKE_EXTEND_REQUEST,
                sessionPayloadDTOBytes,
                sessionDTO.signature(),
                CryptoRSA.getPublicKey(trustedIn.handshake().remoteRSA())
        );

        replyAttackGuard.sessionRequest(sessionPayloadRequest);

        return lockableOperationHandshakeTrustedInStore.executeWithKeyLock(fingerprint, () -> {
            HandshakeTrustedInStore.TrustedIn currentTrustedIn = handshakeTrustedInStore.getRequired(fingerprint).getValue();

            KeyPair dhKeyPair = CryptoECDH.generateKeyPair();
            byte[] serverSalt = CommonUtils.nonce16();

            HandshakeSessionResponseDTO.Payload sessionPayloadResponse = new HandshakeSessionResponseDTO.Payload(
                    sessionPayloadRequest.requestId(),
                    serverSalt,
                    dhKeyPair.getPublic().getEncoded()
            );
            byte[] sessionPayloadResponseBytes = objectMapper.writeValueAsBytes(sessionPayloadResponse);
            byte[] signature = CryptoRSA.sign(
                    CryptoDomainSeparationConstants.HANDSHAKE_EXTEND_RESPONSE,
                    sessionPayloadResponseBytes,
                    CryptoRSA.getPrivateKey(currentTrustedIn.handshake().privateRSA())
            );

            byte[] sessionRawKey = CryptoECDH.getSecretKey(
                    CryptoECDH.getPrivateKey(dhKeyPair.getPrivate().getEncoded()),
                    CryptoECDH.getPublicKey(sessionPayloadRequest.publicKeyDH())
            );

            byte[] salt = CommonUtils.salt(sessionPayloadRequest.clientSalt(), serverSalt);
            SecretKey secretTunnelClientKey = cryptoTunnel.deriveSecretKey(
                    sessionRawKey,
                    CryptoDomainSeparationConstants.TUNNEL_SECRET_CLIENT,
                    salt
            );
            SecretKey secretTunnelServerKey = cryptoTunnel.deriveSecretKey(
                    sessionRawKey,
                    CryptoDomainSeparationConstants.TUNNEL_SECRET_SERVER,
                    salt
            );

            HandshakeSessionResponseDTO sessionResponse = new HandshakeSessionResponseDTO(
                    CommonUtils.getFingerprint(currentTrustedIn.handshake().publicRSA()),
                    sessionPayloadResponseBytes,
                    signature
            );

            UUID requestId = sessionPayloadRequest.requestId();

            // Order matters: persist session first, then advance TrustedOut (sessionId + updated).
            //
            // These two stores are not updated atomically. If we bumped TrustedOut.updated/sessionId
            // first and then failed to save SessionOut, getRequiredLastUpdated() would pick this peer
            // as "current" (newest updated) while session keys/sessionId would not match TrustedOut.
            // isSessionOrInvalidExpired() would treat that as invalid, but the damaged peer would still
            // look like the latest connection.
            //
            // Session → TrustedOut is safer: a failure after session save leaves an orphan SessionOut
            // (or a sessionId mismatch). TrustedOut.updated is not advanced, so last-updated stays
            // on a consistent peer; mismatch is detected via sessionId and triggers reconnect.
            // Do not invert this order without an atomic dual-write or compensating rollback.
            handshakeSessionInStore.save(fingerprint, () -> new HandshakeSessionInStore.SessionIn(
                    secretTunnelClientKey.getEncoded(),
                    secretTunnelServerKey.getEncoded(),
                    requestId
            ));

            handshakeTrustedInStore.update(fingerprint, value -> {
                Instant now = Instant.now();
                return value
                        .withUpdated(now)
                        .withSessionId(requestId);
            });

            return sessionResponse;
        });
    }

    public HandshakeReadinessResponseDTO handshakeReadiness(HandshakeReadinessRequestDTO requestDTO)
            throws GeneralSecurityException, IOException {
        String fingerprint = requestDTO.fingerprint();
        HandshakeTrustedInStore.TrustedIn trustedIn = handshakeTrustedInStore
                .getRequired(fingerprint)
                .getValue();

        HandshakeReadinessRequestDTO.Payload requestPayload = objectMapper.readValue(
                requestDTO.payload(),
                HandshakeReadinessRequestDTO.Payload.class
        );
        CryptoRSA.verify(
                CryptoDomainSeparationConstants.HANDSHAKE_READINESS_REQUEST,
                requestDTO.payload(),
                requestDTO.signature(),
                CryptoRSA.getPublicKey(trustedIn.handshake().remoteRSA())
        );
        replyAttackGuard.readinessRequest(fingerprint, requestPayload);

        HandshakeReadinessResponseDTO.Payload responsePayload =
                new HandshakeReadinessResponseDTO.Payload(requestPayload.requestId());
        byte[] responsePayloadBytes = objectMapper.writeValueAsBytes(responsePayload);
        byte[] signature = CryptoRSA.sign(
                CryptoDomainSeparationConstants.HANDSHAKE_READINESS_RESPONSE,
                responsePayloadBytes,
                CryptoRSA.getPrivateKey(trustedIn.handshake().privateRSA())
        );

        return new HandshakeReadinessResponseDTO(
                CommonUtils.getFingerprint(trustedIn.handshake().publicRSA()),
                responsePayloadBytes,
                signature
        );
    }

    public void revoke(CriteriaEnvelope fingerprintCriteria) throws ExecutionException {
        String fingerprint = handshakeTrustedInStore.getRequiredByCriteriaKey(fingerprintCriteria)
                .getKey();
        lockableOperationHandshakeTrustedInStore.executeWithKeyLock(fingerprint, () -> {
            handshakeTrustedInStore.remove(fingerprint);
        });
    }

    public void revokeAll() throws ExecutionException {
        lockableOperationHandshakeTrustedInStore.executeWithGlobalLock(() -> handshakeTrustedInStore.removeAll());
    }

    public List<HandshakeApiTrustInResponseDTO> getTrustIt() {
        Map<String, HandshakeTrustedInStore.TrustedIn> trusts = handshakeTrustedInStore.getAll();
        return mapToHandshakeApiTrustInResponseDTOList(trusts);
    }

    private List<HandshakeApiTrustInResponseDTO> mapToHandshakeApiTrustInResponseDTOList(Map<String, HandshakeTrustedInStore.TrustedIn> trusts) {
        return trusts.entrySet().stream()
                .map(entry -> {
                    String remoteFingerprint = entry.getKey();
                    HandshakeTrustedInStore.TrustedIn trustedIn = entry.getValue();
                    UUID sessionId = handshakeSessionInStore.get(remoteFingerprint)
                            .map(it -> it.getValue())
                            .filter(it -> it.sessionId().equals(trustedIn.sessionId()))
                            .map(it -> it.sessionId())
                            .orElse(null);

                    return new HandshakeApiTrustInResponseDTO(
                            remoteFingerprint,
                            CommonUtils.getFingerprint(trustedIn.handshake().publicRSA()),
                            sessionId,
                            trustedIn.created(),
                            trustedIn.updated()
                    );
                })
                .toList();
    }
}
