package com.evolution.dropfiledaemon.security;

import com.evolution.dropfiledaemon.activity.ActivityTracker;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.UUID;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GlobalOncePerRequestFilterTest {

    private static final String ANY_API_PREFIXED_PATH = "/api/does-not-need-to-exist";

    private static final String PEER_PATH = "/s/t";

    private static final String LOOPBACK_V4 = "127.0.0.1";

    private static final String LAN_ADDRESS = "192.168.1.20";

    private TokenService tokenService;

    private ActivityTracker activityTracker;

    private GlobalOncePerRequestFilter underTest;

    private UUID validToken;

    @BeforeEach
    void before() {
        tokenService = Mockito.mock(TokenService.class);
        activityTracker = Mockito.mock(ActivityTracker.class);
        underTest = new GlobalOncePerRequestFilter(tokenService, activityTracker);

        validToken = UUID.randomUUID();
        when(tokenService.extractToken(any())).thenReturn(validToken);
        when(tokenService.isValid(validToken)).thenReturn(true);
    }

    @ParameterizedTest
    @ValueSource(strings = {"127.0.0.1", "127.0.0.2", "::1", "0:0:0:0:0:0:0:1", "::ffff:127.0.0.1"})
    void api_loopbackAddressAndValidToken_passesToChain(String remoteAddr) throws Exception {
        MockHttpServletRequest request = request(ANY_API_PREFIXED_PATH, remoteAddr);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        underTest.doFilter(request, response, chain);

        assertThat(chain.getRequest(), is(notNullValue()));
        assertThat(response.getStatus(), is(HttpServletResponse.SC_OK));
        verify(activityTracker).markApiRequest(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {LAN_ADDRESS, "10.0.0.1", "172.17.0.1", "8.8.8.8", "2001:db8::1", "fe80::1%eth0"})
    void api_nonLoopbackAddressAndValidToken_returns404AndSkipsTokenAndActivity(String remoteAddr) throws Exception {
        MockHttpServletRequest request = request(ANY_API_PREFIXED_PATH, remoteAddr);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        underTest.doFilter(request, response, chain);

        assertRejected(response, chain);
        // R2: the address is checked before the token; R3: a rejected request must not count as activity.
        verify(tokenService, never()).extractToken(any());
        verify(tokenService, never()).isValid(any());
        verify(activityTracker, never()).markApiRequest(any());
        verify(activityTracker, never()).requestStarted();
    }

    @Test
    void api_hostHeaderIsLoopbackButSourceIsNot_returns404() throws Exception {
        MockHttpServletRequest request = request(ANY_API_PREFIXED_PATH, LAN_ADDRESS);
        request.addHeader("Host", LOOPBACK_V4);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        underTest.doFilter(request, response, chain);

        assertRejected(response, chain);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "not-an-ip", "1.2.3", "999.1.1.1.1", "::1/128"})
    void api_blankOrUnparsableAddress_returns404(String remoteAddr) throws Exception {
        MockHttpServletRequest request = request(ANY_API_PREFIXED_PATH, remoteAddr);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        underTest.doFilter(request, response, chain);

        // InetAddress.getByName("") returns the loopback address, so a blank source must be rejected explicitly.
        assertRejected(response, chain);
    }

    @Test
    void api_nullAddress_returns404() throws Exception {
        MockHttpServletRequest request = request(ANY_API_PREFIXED_PATH, null);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        underTest.doFilter(request, response, chain);

        assertRejected(response, chain);
    }

    @Test
    void api_loopbackAddressAndInvalidToken_returns404() throws Exception {
        when(tokenService.isValid(any())).thenReturn(false);
        MockHttpServletRequest request = request(ANY_API_PREFIXED_PATH, LOOPBACK_V4);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        underTest.doFilter(request, response, chain);

        assertRejected(response, chain);
        verify(activityTracker, never()).markApiRequest(any());
    }

    @Test
    void api_loopbackAddressAndMissingToken_returns404() throws Exception {
        when(tokenService.extractToken(any())).thenReturn(null);
        when(tokenService.isValid(null)).thenReturn(false);
        MockHttpServletRequest request = request(ANY_API_PREFIXED_PATH, LOOPBACK_V4);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        underTest.doFilter(request, response, chain);

        assertRejected(response, chain);
    }

    @ParameterizedTest
    @ValueSource(strings = {LAN_ADDRESS, "8.8.8.8", "2001:db8::1", LOOPBACK_V4})
    void peerPlane_anyAddress_isNotAffectedByTheAddressCheck(String remoteAddr) throws Exception {
        MockHttpServletRequest request = request(PEER_PATH, remoteAddr);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        underTest.doFilter(request, response, chain);

        assertThat(chain.getRequest(), is(notNullValue()));
        assertThat(response.getStatus(), is(HttpServletResponse.SC_OK));
        verify(tokenService, never()).extractToken(any());
    }

    private static MockHttpServletRequest request(String path, String remoteAddr) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        request.setServletPath(path);
        request.setRemoteAddr(remoteAddr);
        return request;
    }

    private static void assertRejected(MockHttpServletResponse response, MockFilterChain chain) throws Exception {
        assertThat(response.getStatus(), is(HttpServletResponse.SC_NOT_FOUND));
        assertThat(response.getContentAsString(), is(""));
        assertThat(chain.getRequest(), is(nullValue()));
    }
}
