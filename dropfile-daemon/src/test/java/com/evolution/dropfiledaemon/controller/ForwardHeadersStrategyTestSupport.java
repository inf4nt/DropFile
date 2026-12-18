package com.evolution.dropfiledaemon.controller;

import org.apache.catalina.Valve;
import org.apache.catalina.valves.RemoteIpValve;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.tomcat.TomcatWebServer;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.nio.file.Path;
import java.util.Arrays;

/**
 * Shared setup for the tests of {@code server.forward-headers-strategy}: a real Tomcat on a random port,
 * Kubernetes enforced as the cloud platform, and a way to ask Tomcat whether {@link RemoteIpValve} is installed.
 */
abstract class ForwardHeadersStrategyTestSupport {

    @TempDir
    private static Path tempDirectory;

    @Autowired
    private ApplicationContext applicationContext;

    @DynamicPropertySource
    static void configureCommonProperties(DynamicPropertyRegistry registry) {
        registry.add("dropfile.daemon.application-home.directory", () -> tempDirectory.toString());
        // Spring Boot detects Kubernetes from environment variables in a real pod; here the platform is enforced.
        registry.add("spring.main.cloud-platform", () -> "kubernetes");
    }

    protected boolean remoteIpValveInstalled() {
        TomcatWebServer webServer = (TomcatWebServer) ((WebServerApplicationContext) applicationContext).getWebServer();
        Valve[] valves = webServer.getTomcat().getEngine().getPipeline().getValves();
        return Arrays.stream(valves).anyMatch(RemoteIpValve.class::isInstance);
    }
}
