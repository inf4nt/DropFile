package com.evolution.dropfiledaemon.handshake;

import com.evolution.dropfile.common.CommonUtils;
import com.evolution.dropfile.common.crypto.CryptoECDH;
import com.evolution.dropfile.common.crypto.CryptoRSA;
import com.evolution.dropfile.common.crypto.CryptoTunnel;
import com.evolution.dropfile.common.crypto.SecureEnvelope;
import com.evolution.dropfile.common.dto.ApiHandshakeRequestDTO;
import com.evolution.dropfiledaemon.DropFileDaemonApplication;
import com.evolution.dropfiledaemon.crypto.CryptoDomainSeparationConstants;
import com.evolution.dropfiledaemon.facade.ApiHandshakeFacade;
import com.evolution.dropfiledaemon.handshake.dto.HandshakeRequestDTO;
import com.evolution.dropfiledaemon.handshake.dto.HandshakeResponseDTO;
import com.evolution.dropfiledaemon.handshake.store.api.HandshakeSessionOutStore;
import com.evolution.dropfiledaemon.handshake.store.api.HandshakeTrustedOutStore;
import com.evolution.dropfiledaemon.service.AccessKeyService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import javax.crypto.SecretKey;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.KeyPair;
import java.util.UUID;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The client must accept the node keys of a handshake response only when they are bound to that exchange:
 * to the server's per-peer RSA key and to the client's DH key. A fake server with real cryptography
 * builds responses with deliberately wrong node keys.
 */
class HandshakeNodeKeysBindingTest {

    @TempDir
    private Path tempDirectory;

    private ConfigurableApplicationContext client;

    private HttpServer fakeServer;

    private volatile Tamper tamper;

    private CryptoTunnel cryptoTunnel;

    private ObjectMapper objectMapper;

    private String accessKeyId;

    private String accessKeyRaw;

    private KeyPair nodeKeyPair;

    @BeforeEach
    void before() throws Exception {
        nodeKeyPair = CryptoRSA.generateKeyPair();
        client = new SpringApplicationBuilder(DropFileDaemonApplication.class).run(
                "--server.port=0",
                "--spring.main.banner-mode=off",
                "--spring.lifecycle.timeout-per-shutdown-phase=0",
                "--dropfile.daemon.application-home.directory=" + tempDirectory.resolve("client"),
                "--dropfile.daemon.security.replay.max-future-drift-timeout=0"
        );
        cryptoTunnel = client.getBean(CryptoTunnel.class);
        objectMapper = client.getBean(ObjectMapper.class);
        AccessKeyService.KeyEnvelope accessKey = client.getBean(AccessKeyService.class).generate();
        accessKeyId = accessKey.id();
        accessKeyRaw = accessKey.key();

        fakeServer = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        fakeServer.createContext("/s/h", exchange -> {
            try {
                byte[] body = exchange.getRequestBody().readAllBytes();
                byte[] response = objectMapper.writeValueAsBytes(buildResponse(
                        objectMapper.readValue(body, HandshakeRequestDTO.class)
                ));
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, response.length);
                exchange.getResponseBody().write(response);
            } catch (Exception e) {
                exchange.sendResponseHeaders(404, -1);
            } finally {
                exchange.close();
            }
        });
        fakeServer.start();
    }

    @AfterEach
    void after() {
        if (fakeServer != null) {
            fakeServer.stop(0);
        }
        if (client != null) {
            client.close();
        }
    }

    @Test
    void acceptsNodeKeysBoundToTheExchange() {
        tamper = Tamper.NONE;

        handshake();

        HandshakeTrustedOutStore trustedOutStore = client.getBean(HandshakeTrustedOutStore.class);
        assertThat(trustedOutStore.getRequiredLastUpdated().getValue(), notNullValue());
    }

    @Test
    void rejectsNodeKeysBoundToAnotherServerRsaKey() {
        tamper = Tamper.OTHER_SERVER_RSA_KEY;

        assertRejected(SecurityException.class);
    }

    @Test
    void rejectsNodeKeysBoundToAnotherClientDhKey() {
        tamper = Tamper.OTHER_CLIENT_DH_KEY;

        assertRejected(SecurityException.class);
    }

    @Test
    void rejectsNodeKeysSignedByAnotherKeyThanTheOneInThePayload() {
        tamper = Tamper.SIGNED_BY_OTHER_KEY;

        assertRejected(RuntimeException.class);
    }

    private void assertRejected(Class<? extends RuntimeException> expected) {
        assertThrows(expected, this::handshake);

        HandshakeTrustedOutStore trustedOutStore = client.getBean(HandshakeTrustedOutStore.class);
        assertThat(trustedOutStore.getAll().isEmpty(), is(true));
        HandshakeSessionOutStore sessionOutStore = client.getBean(HandshakeSessionOutStore.class);
        assertThat(sessionOutStore.getAll().isEmpty(), is(true));
    }

    private void handshake() {
        client.getBean(ApiHandshakeFacade.class).handshake(new ApiHandshakeRequestDTO(
                "http://127.0.0.1:%d".formatted(fakeServer.getAddress().getPort()),
                accessKeyRaw
        ));
    }

    private HandshakeResponseDTO buildResponse(HandshakeRequestDTO requestDTO) throws Exception {
        byte[] aad = accessKeyId.getBytes(StandardCharsets.UTF_8);
        byte[] rawSecret = accessKeyRaw.getBytes(StandardCharsets.UTF_8);
        SecretKey clientKey = cryptoTunnel.deriveSecretKey(rawSecret, CryptoDomainSeparationConstants.HANDSHAKE_SECRET_CLIENT);
        SecretKey serverKey = cryptoTunnel.deriveSecretKey(rawSecret, CryptoDomainSeparationConstants.HANDSHAKE_SECRET_SERVER);

        HandshakeRequestDTO.Payload requestPayload = objectMapper.readValue(
                cryptoTunnel.decrypt(requestDTO.payload(), requestDTO.nonce(), aad, clientKey),
                HandshakeRequestDTO.Payload.class
        );

        KeyPair rsaKeyPair = CryptoRSA.generateKeyPair();
        KeyPair dhKeyPair = CryptoECDH.generateKeyPair();

        byte[] serverRsaInPassport = rsaKeyPair.getPublic().getEncoded();
        byte[] clientDhInPassport = requestPayload.publicKeyDH();
        KeyPair passportSigner = nodeKeyPair;
        if (tamper == Tamper.OTHER_SERVER_RSA_KEY) {
            serverRsaInPassport = CryptoRSA.generateKeyPair().getPublic().getEncoded();
        } else if (tamper == Tamper.OTHER_CLIENT_DH_KEY) {
            clientDhInPassport = CryptoECDH.generateKeyPair().getPublic().getEncoded();
        } else if (tamper == Tamper.SIGNED_BY_OTHER_KEY) {
            passportSigner = CryptoRSA.generateKeyPair();
        }

        byte[] nodeKeysPayloadBytes = objectMapper.writeValueAsBytes(new HandshakeResponseDTO.NodeKeysPayload(
                nodeKeyPair.getPublic().getEncoded(),
                serverRsaInPassport,
                clientDhInPassport
        ));
        HandshakeResponseDTO.NodeKeys nodeKeys = new HandshakeResponseDTO.NodeKeys(
                nodeKeysPayloadBytes,
                CryptoRSA.sign(
                        CryptoDomainSeparationConstants.HANDSHAKE_NODE_KEYS_REQUEST_RESPONSE,
                        nodeKeysPayloadBytes,
                        passportSigner.getPrivate()
                )
        );

        byte[] responsePayload = objectMapper.writeValueAsBytes(new HandshakeResponseDTO.Payload(
                requestPayload.requestId(),
                nodeKeys,
                CommonUtils.nonce16(),
                rsaKeyPair.getPublic().getEncoded(),
                dhKeyPair.getPublic().getEncoded()
        ));
        SecureEnvelope envelope = cryptoTunnel.encrypt(responsePayload, aad, serverKey);
        return new HandshakeResponseDTO(
                envelope.payload(),
                envelope.nonce(),
                CryptoRSA.sign(
                        CryptoDomainSeparationConstants.HANDSHAKE_RESPONSE,
                        responsePayload,
                        rsaKeyPair.getPrivate()
                )
        );
    }

    private enum Tamper {
        NONE,
        OTHER_SERVER_RSA_KEY,
        OTHER_CLIENT_DH_KEY,
        SIGNED_BY_OTHER_KEY
    }
}
