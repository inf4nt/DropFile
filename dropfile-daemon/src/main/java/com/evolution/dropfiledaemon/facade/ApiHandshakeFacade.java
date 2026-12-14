package com.evolution.dropfiledaemon.facade;

import com.evolution.dropfile.common.CommonUtils;
import com.evolution.dropfile.common.CriteriaEnvelope;
import com.evolution.dropfile.common.LockableOperation;
import com.evolution.dropfile.common.ThrowableUtils;
import com.evolution.dropfile.common.crypto.CryptoECDH;
import com.evolution.dropfile.common.crypto.CryptoRSA;
import com.evolution.dropfile.common.crypto.CryptoTunnel;
import com.evolution.dropfile.common.crypto.SecureEnvelope;
import com.evolution.dropfile.common.dto.ApiHandshakeExtendCurrentRequestDTO;
import com.evolution.dropfile.common.dto.ApiHandshakeExtendRequestDTO;
import com.evolution.dropfile.common.dto.ApiHandshakeRequestDTO;
import com.evolution.dropfile.common.dto.HandshakeApiTrustOutResponseDTO;
import com.evolution.dropfiledaemon.concurent.ConcurrentTaskService;
import com.evolution.dropfiledaemon.crypto.CryptoDomainSeparationConstants;
import com.evolution.dropfiledaemon.discovery.store.DiscoveryPeerStore;
import com.evolution.dropfiledaemon.handshake.client.HandshakeClient;
import com.evolution.dropfiledaemon.handshake.dto.*;
import com.evolution.dropfiledaemon.handshake.store.api.HandshakeSessionOutStore;
import com.evolution.dropfiledaemon.handshake.store.api.HandshakeTrustedOutStore;
import com.evolution.dropfiledaemon.service.AccessKeyService;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@RequiredArgsConstructor
@Slf4j
@Component
public class ApiHandshakeFacade {

    // TODO add env var
    private static final Duration READINESS_CALL_TIMEOUT = Duration.ofSeconds(10);

    private final HandshakeClient handshakeClient;

    private final CryptoTunnel cryptoTunnel;

    private final ObjectMapper objectMapper;

    private final AccessKeyService accessKeyService;

    private final HandshakeTrustedOutStore handshakeTrustedOutStore;

    private final HandshakeSessionOutStore handshakeSessionOutStore;

    private final DiscoveryPeerStore discoveryPeerStore;

    private final LockableOperation lockableOperationHandshakeTrustedOutStore;

    private final ConcurrentTaskService concurrentTaskService;

    public void handshakeExtendCurrent(ApiHandshakeExtendCurrentRequestDTO requestDTO) throws ExecutionException {
        URI addressURI = CommonUtils.toURI(requestDTO.address());
        String fingerprint = handshakeTrustedOutStore.getRequiredLastUpdated().getKey();
        handshakeExtend(fingerprint, addressURI);
    }

    public void handshakeExtend(ApiHandshakeExtendRequestDTO requestDTO) throws ExecutionException {
        URI addressURI = CommonUtils.toURI(requestDTO.address());
        String fingerprint = handshakeTrustedOutStore.getRequiredByCriteriaKey(requestDTO.fingerprint())
                .getKey();
        handshakeExtend(fingerprint, addressURI);
    }

    public void handshake(ApiHandshakeRequestDTO requestDTO) {
        try {
            URI addressURI = CommonUtils.toURI(requestDTO.address());

            KeyPair rsaKeyPair = CryptoRSA.generateKeyPair();
            KeyPair dhKeyPair = CryptoECDH.generateKeyPair();

            UUID requestId = UUID.randomUUID();
            byte[] clientSalt = CommonUtils.nonce16();
            HandshakeRequestDTO.Payload requestPayload = new HandshakeRequestDTO.Payload(
                    requestId,
                    clientSalt,
                    rsaKeyPair.getPublic().getEncoded(),
                    dhKeyPair.getPublic().getEncoded(),
                    System.currentTimeMillis()
            );
            byte[] requestPayloadByteArray = objectMapper.writeValueAsBytes(requestPayload);

            String rawSecret = requestDTO.secret();
            String accessSecretKeyId = accessKeyService.getId(rawSecret);

            SecretKey secretHandshakeClientKey = cryptoTunnel.deriveSecretKey(
                    rawSecret.getBytes(StandardCharsets.UTF_8),
                    CryptoDomainSeparationConstants.HANDSHAKE_SECRET_CLIENT
            );
            SecureEnvelope secureEnvelope = cryptoTunnel.encrypt(
                    requestPayloadByteArray,
                    accessSecretKeyId.getBytes(StandardCharsets.UTF_8),
                    secretHandshakeClientKey
            );

            byte[] signature = CryptoRSA.sign(
                    CryptoDomainSeparationConstants.HANDSHAKE_REQUEST,
                    requestPayloadByteArray,
                    rsaKeyPair.getPrivate()
            );

            HandshakeRequestDTO handshakeRequestDTO = new HandshakeRequestDTO(
                    accessSecretKeyId,
                    secureEnvelope.payload(),
                    secureEnvelope.nonce(),
                    signature
            );

            HandshakeResponseDTO handshakeResponseDTO = handshakeClient
                    .handshake(addressURI, handshakeRequestDTO);

            SecretKey secretHandshakeServerKey = cryptoTunnel.deriveSecretKey(
                    rawSecret.getBytes(StandardCharsets.UTF_8),
                    CryptoDomainSeparationConstants.HANDSHAKE_SECRET_SERVER
            );
            byte[] decryptResponsePayload = cryptoTunnel.decrypt(
                    handshakeResponseDTO.payload(),
                    handshakeResponseDTO.nonce(),
                    accessSecretKeyId.getBytes(StandardCharsets.UTF_8),
                    secretHandshakeServerKey
            );

            HandshakeResponseDTO.Payload responsePayload = objectMapper.readValue(
                    decryptResponsePayload,
                    HandshakeResponseDTO.Payload.class
            );

            CryptoRSA.verify(
                    CryptoDomainSeparationConstants.HANDSHAKE_RESPONSE,
                    decryptResponsePayload,
                    handshakeResponseDTO.signature(),
                    CryptoRSA.getPublicKey(responsePayload.publicKeyRSA())
            );

            HandshakeResponseDTO.NodeKeys nodeKeys = responsePayload.nodeKeys();
            HandshakeResponseDTO.NodeKeysPayload nodeKeysPayload = objectMapper.readValue(
                    nodeKeys.nodeKeysPayload(),
                    HandshakeResponseDTO.NodeKeysPayload.class
            );
            CryptoRSA.verify(
                    CryptoDomainSeparationConstants.HANDSHAKE_NODE_KEYS_REQUEST_RESPONSE,
                    nodeKeys.nodeKeysPayload(),
                    nodeKeys.signature(),
                    CryptoRSA.getPublicKey(nodeKeysPayload.publicKey())
            );

            if (!requestId.equals(responsePayload.requestId())) {
                throw new SecurityException("Handshake response id mismatch! Expected %s, got %s"
                        .formatted(requestId, responsePayload.requestId()));
            }

            // The node keys must belong to this exchange: the node identity key vouches for the server's
            // per-peer RSA key (it signs the whole response) and for our own DH key from the request.
            if (!MessageDigest.isEqual(nodeKeysPayload.serverPublicKeyRSA(), responsePayload.publicKeyRSA())) {
                throw new SecurityException("Node keys are not bound to the server RSA key of this handshake");
            }
            if (!MessageDigest.isEqual(nodeKeysPayload.clientPublicKeyDH(), dhKeyPair.getPublic().getEncoded())) {
                throw new SecurityException("Node keys are not bound to the client DH key of this handshake");
            }

            byte[] sessionRawKey = CryptoECDH.getSecretKey(
                    CryptoECDH.getPrivateKey(dhKeyPair.getPrivate().getEncoded()),
                    CryptoECDH.getPublicKey(responsePayload.publicKeyDH())
            );

            byte[] salt = CommonUtils.salt(clientSalt, responsePayload.serverSalt());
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

            String remoteFingerprint = CommonUtils.getFingerprint(responsePayload.publicKeyRSA());
            lockableOperationHandshakeTrustedOutStore.executeWithKeyLock(remoteFingerprint, () -> {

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
                handshakeSessionOutStore.save(remoteFingerprint, () -> new HandshakeSessionOutStore.SessionOut(
                        secretTunnelClientKey.getEncoded(),
                        secretTunnelServerKey.getEncoded(),
                        sessionId
                ));

                handshakeTrustedOutStore.insert(remoteFingerprint, () -> {
                    Instant now = Instant.now();
                    return new HandshakeTrustedOutStore.TrustedOut(
                            new HandshakeTrustedOutStore.HandshakeKeys(
                                    rsaKeyPair.getPublic().getEncoded(),
                                    rsaKeyPair.getPrivate().getEncoded(),
                                    responsePayload.publicKeyRSA()
                            ),
                            new HandshakeTrustedOutStore.NodeKeys(
                                    nodeKeysPayload.publicKey()
                            ),
                            List.of(new HandshakeTrustedOutStore.AddressEnvelope(addressURI, now)),
                            sessionId,
                            now,
                            now,
                            now
                    );
                });
            });
        } catch (Exception e) {
            throw ThrowableUtils.rethrowRuntimeException(e);
        }
    }

    public void systemHandshakeExtend(String fingerprint, URI addressURI) throws ExecutionException {
        handshakeExtend(fingerprint, addressURI, true);
    }

    public void handshakeExtend(String fingerprint, URI addressURI) throws ExecutionException {
        handshakeExtend(fingerprint, addressURI, false);
    }

    private void handshakeExtend(String fingerprint, URI addressURI, boolean systemHandshake) throws ExecutionException {
        lockableOperationHandshakeTrustedOutStore.executeWithKeyLock(fingerprint, () -> {
            HandshakeTrustedOutStore.TrustedOut trustedOut = handshakeTrustedOutStore.getRequired(fingerprint).getValue();

            KeyPair dhKeyPair = CryptoECDH.generateKeyPair();

            UUID sessionRequestId = UUID.randomUUID();
            byte[] clientSalt = CommonUtils.nonce16();

            HandshakeSessionRequestDTO.Payload sessionPayloadRequest = new HandshakeSessionRequestDTO.Payload(
                    sessionRequestId,
                    clientSalt,
                    dhKeyPair.getPublic().getEncoded(),
                    System.currentTimeMillis()
            );
            byte[] sessionPayloadRequestBytes = objectMapper.writeValueAsBytes(sessionPayloadRequest);
            byte[] signature = CryptoRSA.sign(
                    CryptoDomainSeparationConstants.HANDSHAKE_EXTEND_REQUEST,
                    sessionPayloadRequestBytes,
                    CryptoRSA.getPrivateKey(trustedOut.handshake().privateRSA())
            );

            HandshakeSessionRequestDTO sessionRequest = new HandshakeSessionRequestDTO(
                    CommonUtils.getFingerprint(trustedOut.handshake().publicRSA()),
                    sessionPayloadRequestBytes,
                    signature
            );
            HandshakeSessionResponseDTO sessionResponse = handshakeClient.handshakeSession(addressURI, sessionRequest);

            HandshakeSessionResponseDTO.Payload sessionResponsePayload = objectMapper.readValue(
                    sessionResponse.payload(),
                    HandshakeSessionResponseDTO.Payload.class
            );

            String remoteFingerprint = sessionResponse.fingerprint();
            matchFingerprint(remoteFingerprint, CryptoRSA.getPublicKey(trustedOut.handshake().remoteRSA()));
            CryptoRSA.verify(
                    CryptoDomainSeparationConstants.HANDSHAKE_EXTEND_RESPONSE,
                    sessionResponse.payload(),
                    sessionResponse.signature(),
                    CryptoRSA.getPublicKey(trustedOut.handshake().remoteRSA())
            );

            if (!sessionRequestId.equals(sessionResponsePayload.requestId())) {
                throw new SecurityException("Session response sessionId mismatch! Expected %s, got %s"
                        .formatted(sessionRequestId, sessionResponsePayload.requestId()));
            }

            byte[] sessionRawKey = CryptoECDH.getSecretKey(
                    CryptoECDH.getPrivateKey(dhKeyPair.getPrivate().getEncoded()),
                    CryptoECDH.getPublicKey(sessionResponsePayload.publicKeyDH())
            );

            byte[] salt = CommonUtils.salt(clientSalt, sessionResponsePayload.serverSalt());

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

            CommonUtils.validateInterrupted();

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
            handshakeSessionOutStore.save(remoteFingerprint, () -> new HandshakeSessionOutStore.SessionOut(
                    secretTunnelClientKey.getEncoded(),
                    secretTunnelServerKey.getEncoded(),
                    sessionRequestId
            ));

            handshakeTrustedOutStore.update(remoteFingerprint, value -> {
                Instant now = Instant.now();

                List<HandshakeTrustedOutStore.AddressEnvelope> addressEnvelopes = new ArrayList<>(value.addressEnvelopes());
                addressEnvelopes.removeIf(it -> it.address().equals(addressURI));
                addressEnvelopes.add(new HandshakeTrustedOutStore.AddressEnvelope(addressURI, now));

                HandshakeTrustedOutStore.TrustedOut trustedOutNew = value
                        .withSessionId(sessionRequestId)
                        .withAddressEnvelopes(List.copyOf(addressEnvelopes));
                if (systemHandshake) {
                    trustedOutNew = trustedOutNew.withSystemUpdated(now);
                } else {
                    trustedOutNew = trustedOutNew.withUpdated(now);
                }
                return trustedOutNew;
            });
        });
    }

    public void handshakeReconnectCurrent() throws ExecutionException {
        String fingerprint = handshakeTrustedOutStore.getRequiredLastUpdated().getKey();
        handshakeReconnectFingerprint(fingerprint);
    }

    public void handshakeReconnectFingerprint(CriteriaEnvelope criteriaEnvelope) throws ExecutionException {
        String fingerprint = handshakeTrustedOutStore.getRequiredByCriteriaKey(criteriaEnvelope)
                .getKey();
        handshakeReconnectFingerprint(fingerprint);
    }

    public void handshakeReconnectFingerprint(String fingerprint) throws ExecutionException {
        URI address = getAvailableHandshakeAddress(fingerprint);
        handshakeExtend(fingerprint, address);
    }

    public void disconnect(CriteriaEnvelope fingerprintCriteria) throws ExecutionException {
        String fingerprint = handshakeTrustedOutStore.getRequiredByCriteriaKey(fingerprintCriteria).getKey();
        disconnectByFingerprint(fingerprint);
    }

    private void disconnectByFingerprint(String fingerprint) throws ExecutionException {
        lockableOperationHandshakeTrustedOutStore.executeWithKeyLock(fingerprint, () -> {
            handshakeTrustedOutStore.remove(fingerprint);
        });
    }

    public void disconnectCurrent() throws ExecutionException {
        String fingerprint = handshakeTrustedOutStore.getRequiredLastUpdated().getKey();
        disconnectByFingerprint(fingerprint);
    }

    public void disconnectAll() throws ExecutionException {
        lockableOperationHandshakeTrustedOutStore.executeWithGlobalLock(() -> handshakeTrustedOutStore.removeAll());
    }

    public List<HandshakeApiTrustOutResponseDTO> getTrustOut() {
        Map<String, HandshakeTrustedOutStore.TrustedOut> trusts = handshakeTrustedOutStore.getAll();
        return mapToHandshakeApiTrustOutResponseDTOList(trusts);
    }

    public HandshakeApiTrustOutResponseDTO getLatestTrustOut() {
        Map.Entry<String, HandshakeTrustedOutStore.TrustedOut> lastHandshake = handshakeTrustedOutStore.getRequiredLastUpdated();
        HandshakeTrustedOutStore.AddressEnvelope addressEnvelope = lastHandshake.getValue()
                .addressEnvelopes()
                .stream()
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException(
                        "No trusted out address found for fingerprint " + lastHandshake.getKey()
                ));
        return mapToHandshakeApiTrustOutResponseDTO(
                lastHandshake.getKey(),
                lastHandshake.getValue(),
                addressEnvelope
        );
    }

    public URI getAvailableHandshakeAddress(String fingerprint) throws ExecutionException {
        HandshakeTrustedOutStore.TrustedOut trustedOut = handshakeTrustedOutStore.getRequired(fingerprint).getValue();

        List<URI> handshakeAddresses = trustedOut.addressEnvelopes()
                .stream()
                .sorted((o1, o2) -> o2.lastSeen().compareTo(o1.lastSeen()))
                .map(it -> it.address())
                .toList();

        String remoteNodeFingerprint = CommonUtils.getFingerprint(trustedOut.remoteNodeKeys().publicKey());

        Set<URI> discoveryAddresses = discoveryPeerStore.get(remoteNodeFingerprint)
                .stream()
                .map(it -> it.getValue())
                .map(it -> it.address())
                .flatMap(it -> it.stream())
                .collect(Collectors.toSet());

        Set<URI> addresses = Stream.concat(handshakeAddresses.stream(), discoveryAddresses.stream())
                .collect(Collectors.toSet());

        List<Callable<URI>> callables = addresses
                .stream()
                .map(address -> (Callable<URI>) () -> {
                    UUID requestId = UUID.randomUUID();
                    long timestamp = Instant.now().toEpochMilli();
                    HandshakeReadinessRequestDTO.Payload readinessRequestPayload = new HandshakeReadinessRequestDTO.Payload(
                            requestId, timestamp);
                    byte[] payload = objectMapper.writeValueAsBytes(readinessRequestPayload);
                    byte[] signature = CryptoRSA.sign(
                            CryptoDomainSeparationConstants.HANDSHAKE_READINESS_REQUEST,
                            payload,
                            CryptoRSA.getPrivateKey(trustedOut.handshake().privateRSA())
                    );
                    HandshakeReadinessRequestDTO readinessRequest = new HandshakeReadinessRequestDTO(
                            CommonUtils.getFingerprint(trustedOut.handshake().publicRSA()), payload, signature);

                    HandshakeReadinessResponseDTO readinessResponse = handshakeClient.handshakeReadiness(address, readinessRequest);

                    matchFingerprint(readinessResponse.fingerprint(), CryptoRSA.getPublicKey(trustedOut.handshake().remoteRSA()));
                    CryptoRSA.verify(
                            CryptoDomainSeparationConstants.HANDSHAKE_READINESS_RESPONSE,
                            readinessResponse.payload(),
                            readinessResponse.signature(),
                            CryptoRSA.getPublicKey(trustedOut.handshake().remoteRSA())
                    );
                    HandshakeReadinessResponseDTO.Payload readinessResponsePayload = objectMapper.readValue(readinessResponse.payload(),
                            HandshakeReadinessResponseDTO.Payload.class);

                    if (!requestId.equals(readinessResponsePayload.requestId())) {
                        throw new SecurityException("ReadinessResponse requestId mismatch! Expected %s Actual %s"
                                .formatted(requestId, readinessResponsePayload.requestId()));
                    }

                    return address;
                })
                .toList();

        return concurrentTaskService.invokeAny(callables, READINESS_CALL_TIMEOUT);
    }

    private List<HandshakeApiTrustOutResponseDTO> mapToHandshakeApiTrustOutResponseDTOList(Map<String, HandshakeTrustedOutStore.TrustedOut> trusts) {
        return trusts.entrySet().stream()
                .flatMap(entry -> {
                    String remoteFingerprint = entry.getKey();
                    HandshakeTrustedOutStore.TrustedOut trustedOut = entry.getValue();
                    return trustedOut.addressEnvelopes().stream()
                            .map(addressEnvelope -> mapToHandshakeApiTrustOutResponseDTO(
                                    remoteFingerprint,
                                    trustedOut,
                                    addressEnvelope
                            ));
                })
                .toList();
    }

    private HandshakeApiTrustOutResponseDTO mapToHandshakeApiTrustOutResponseDTO(String remoteFingerprint,
                                                                                 HandshakeTrustedOutStore.TrustedOut trustedOut,
                                                                                 HandshakeTrustedOutStore.AddressEnvelope addressEnvelope) {
        UUID sessionId = handshakeSessionOutStore
                .get(remoteFingerprint)
                .map(it -> it.getValue())
                .filter(it -> it.sessionId().equals(trustedOut.sessionId()))
                .map(it -> it.sessionId())
                .orElse(null);

        return new HandshakeApiTrustOutResponseDTO(
                remoteFingerprint,
                CommonUtils.getFingerprint(trustedOut.remoteNodeKeys().publicKey()),
                CommonUtils.getFingerprint(trustedOut.handshake().publicRSA()),
                sessionId,
                addressEnvelope.address(),
                addressEnvelope.lastSeen(),
                trustedOut.created(),
                trustedOut.systemUpdated(),
                trustedOut.updated()
        );
    }

    private void matchFingerprint(String actualFingerprint, PublicKey publicKey) {
        String fingerprintExpected = CommonUtils.getFingerprint(publicKey.getEncoded());
        if (!fingerprintExpected.equals(actualFingerprint)) {
            throw new SecurityException(String.format(
                    "Fingerprint mismatch. Actual %s vs Expected %s", actualFingerprint, fingerprintExpected
            ));
        }
    }
}
