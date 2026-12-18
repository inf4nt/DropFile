package com.evolution.dropfiledaemon.controller;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

/**
 * Control case for {@link ForwardHeadersDisabledIntegrationTest}: with the property unset, Spring Boot installs
 * {@code RemoteIpValve} on Kubernetes. If this test fails, the other one no longer proves anything.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "server.forward-headers-strategy="
)
class ForwardHeadersUnsetIntegrationTest extends ForwardHeadersStrategyTestSupport {

    @Test
    void remoteIpValveIsInstalledOnKubernetesWhenThePropertyIsUnset() {
        assertThat(remoteIpValveInstalled(), is(true));
    }
}
