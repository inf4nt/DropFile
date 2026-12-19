package com.evolution.dropfiledaemon.tunnel.command.dto;

import com.evolution.dropfile.common.CommonUtils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ShareLsTunnelResponseTest {

    private static final String HASH = "a".repeat(64);

    @Test
    void honestResponsePasses() {
        assertDoesNotThrow(() -> new ShareLsTunnelResponse(CommonUtils.generateId(), "a.txt", HASH, 0, Instant.now()));
    }

    @Test
    void idWithAWrongShapeIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> response("../../x", HASH, 1, Instant.now()));
        assertThrows(IllegalArgumentException.class, () -> response("0123456789aB", HASH, 1, Instant.now()));
        assertThrows(IllegalArgumentException.class, () -> response(null, HASH, 1, Instant.now()));
    }

    @Test
    void hashThatIsNotLowercaseSha256HexIsRejected() {
        String id = CommonUtils.generateId();
        assertThrows(IllegalArgumentException.class, () -> response(id, "abc", 1, Instant.now()));
        assertThrows(IllegalArgumentException.class, () -> response(id, "A".repeat(64), 1, Instant.now()));
        assertThrows(IllegalArgumentException.class, () -> response(id, null, 1, Instant.now()));
    }

    @Test
    void negativeSizeAndMissingCreatedAreRejected() {
        String id = CommonUtils.generateId();
        assertThrows(IllegalArgumentException.class, () -> response(id, HASH, -1, Instant.now()));
        assertThrows(IllegalArgumentException.class, () -> response(id, HASH, 1, null));
    }

    @Test
    void hostileJsonIsRejectedWhileParsing() {
        ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        String json = """
                [{"id":"../../x","alias":"a.txt","hash":"abc","size":-1,"created":null}]
                """;

        assertThrows(JsonProcessingException.class,
                () -> objectMapper.readValue(json, new TypeReference<List<ShareLsTunnelResponse>>() {
                }));
    }

    private ShareLsTunnelResponse response(String id, String hash, long size, Instant created) {
        return new ShareLsTunnelResponse(id, "a.txt", hash, size, created);
    }
}
