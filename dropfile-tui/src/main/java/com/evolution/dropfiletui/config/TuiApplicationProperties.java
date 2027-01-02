package com.evolution.dropfiletui.config;

import jakarta.annotation.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.file.Path;

/** The settings of the program. */
@Component
public class TuiApplicationProperties {

    /** null: not started by the launcher */
    @Nullable
    public final Path applicationHome;

    public final Path daemonSecretsDirectory;

    public final Path daemonInstallationSeedDirectory;

    public final String daemonHost;

    public final int daemonPort;

    public final long daemonClientHttpRequestTimeoutMillis;

    @Autowired
    public TuiApplicationProperties(
            @Value("#{systemProperties['dropfile.home']}") @Nullable Path applicationHome,
            @Value("${dropfile.daemon.daemon-secrets.directory}") Path daemonSecretsDirectory,
            @Value("${dropfile.daemon.installation-seed.directory}") Path daemonInstallationSeedDirectory,
            @Value("${dropfile.daemon.host}") String daemonHost,
            @Value("${dropfile.daemon.port}") int daemonPort,
            @Value("${dropfile.tui.daemon.client.http.request-timeout-millis}") long daemonClientHttpRequestTimeoutMillis) {
        this.applicationHome = applicationHome;
        this.daemonSecretsDirectory = daemonSecretsDirectory;
        this.daemonInstallationSeedDirectory = daemonInstallationSeedDirectory;
        this.daemonHost = daemonHost;
        this.daemonPort = daemonPort;
        this.daemonClientHttpRequestTimeoutMillis = daemonClientHttpRequestTimeoutMillis;
    }
}
