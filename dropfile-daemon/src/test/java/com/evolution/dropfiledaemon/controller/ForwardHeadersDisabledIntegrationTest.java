package com.evolution.dropfiledaemon.controller;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

/**
 * The daemon trusts {@code getRemoteAddr()} for the loopback check of {@code /api/*}. On a cloud platform Spring Boot
 * would install {@code RemoteIpValve} on its own and let {@code X-Forwarded-For} rewrite that address,
 * unless {@code server.forward-headers-strategy} is set. The property of the daemon sets it to {@code none}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ForwardHeadersDisabledIntegrationTest extends ForwardHeadersStrategyTestSupport {

    @Test
    void remoteIpValveIsNotInstalledOnKubernetes() {
        assertThat(remoteIpValveInstalled(), is(false));
    }
}
