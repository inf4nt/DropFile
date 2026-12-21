package com.evolution.dropfiledaemon.controller;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.filter.FormContentFilter;
import org.springframework.web.multipart.MultipartResolver;

import java.nio.file.Path;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.emptyArray;

/**
 * Finding 8.1: {@code FormContentFilter} and the multipart resolver are Spring Boot auto-configuration that reads
 * a whole PUT/PATCH/DELETE form body, or a multipart body, into memory before any DropFile filter runs -- including
 * the body-size cap in {@code WatchdogRequestBodyLimiterFilter}. No endpoint takes a form or multipart body, so both
 * are disabled in {@code application.properties}; these tests pin that down at the Spring context level, so a
 * reintroduced default (for example by an unrelated Spring Boot upgrade) is caught immediately.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class FormContentAndMultipartDisabledIntegrationTest {

    @TempDir
    private static Path tempDirectory;

    @DynamicPropertySource
    static void configureTemporaryDirectory(DynamicPropertyRegistry registry) {
        registry.add("dropfile.daemon.application-home.directory", () -> tempDirectory.toString());
    }

    @Autowired
    private ApplicationContext applicationContext;

    @Test
    void formContentFilterIsNotRegistered() {
        assertThat(
                "a form-encoded PUT/PATCH/DELETE body must not be read before the DropFile filters run",
                applicationContext.getBeanNamesForType(FormContentFilter.class),
                emptyArray()
        );
    }

    @Test
    void multipartResolverIsNotRegistered() {
        assertThat(
                "a multipart body must not be parsed before the DropFile filters run",
                applicationContext.getBeanNamesForType(MultipartResolver.class),
                emptyArray()
        );
    }
}
