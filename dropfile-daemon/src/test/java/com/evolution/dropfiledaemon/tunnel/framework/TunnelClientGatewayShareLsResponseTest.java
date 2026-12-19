package com.evolution.dropfiledaemon.tunnel.framework;

import com.evolution.dropfile.common.CommonUtils;
import com.evolution.dropfiledaemon.service.SafePathResolverHelper;
import com.evolution.dropfiledaemon.tunnel.command.dto.ShareLsTunnelResponse;
import com.evolution.dropfiledaemon.tunnel.framework.client.TunnelClientRefreshableSessionDecorator;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

class TunnelClientGatewayShareLsResponseTest {

    private static final String HASH = "a".repeat(64);

    private TunnelClientGateway underTest;

    @BeforeEach
    void before() {
        SafePathResolverHelper helper = Mockito.mock(SafePathResolverHelper.class);
        when(helper.sanitizeFilename(anyString())).thenAnswer(invocation -> {
            String name = invocation.getArgument(0);
            if (name.isBlank()) {
                throw new IllegalArgumentException("empty");
            }
            return name.replaceAll("[\\p{C}\\\\/:*?\"<>|]", "_");
        });
        underTest = new TunnelClientGateway(
                new ObjectMapper(),
                Mockito.mock(TunnelClientRefreshableSessionDecorator.class),
                helper
        );
    }

    @Test
    void honestResponsePasses() {
        assertDoesNotThrow(() -> underTest.validateShareLsResponse(List.of(entry("report.pdf"))));
        assertDoesNotThrow(() -> underTest.validateShareLsResponse(List.of()));
    }

    @Test
    void nullResponseIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> underTest.validateShareLsResponse(null));
    }

    @Test
    void aliasWithControlCharactersOrSeparatorsIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> underTest.validateShareLsResponse(List.of(entry("\u001b]52;c;x\u0007report.pdf"))));
        assertThrows(IllegalArgumentException.class,
                () -> underTest.validateShareLsResponse(List.of(entry("a/b.txt"))));
        assertThrows(IllegalArgumentException.class,
                () -> underTest.validateShareLsResponse(List.of(entry(" "))));
    }

    @Test
    void oneBadEntryAmongGoodOnesRejectsTheResponse() {
        List<ShareLsTunnelResponse> response = List.of(entry("ok.txt"), entry("bad/name.txt"));

        assertThrows(IllegalArgumentException.class, () -> underTest.validateShareLsResponse(response));
    }

    private ShareLsTunnelResponse entry(String alias) {
        return new ShareLsTunnelResponse(CommonUtils.generateId(), alias, HASH, 1, Instant.now());
    }
}
