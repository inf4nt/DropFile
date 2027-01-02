package com.evolution.dropfilecli.command.daemon;

import com.evolution.dropfile.common.concurrent.RetryExecutor;
import com.evolution.dropfile.store.secret.DaemonSecretStore;
import com.evolution.dropfilecli.client.DaemonClient;
import com.evolution.dropfilecli.command.AbstractCommandHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import picocli.CommandLine;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.ConnectException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.concurrent.ExecutionException;

@RequiredArgsConstructor
@Component
@CommandLine.Command(
        name = "start",
        description = "Daemon start",
        customSynopsis = "dropf daemon start",
        parameterListHeading = "%nRequired parameters:%n",
        optionListHeading = "%nOptional parameters:%n"
)
public class DaemonStartCommand extends AbstractCommandHandler {

    private static final int PING_ATTEMPTS = 20;

    private static final Duration PING_DELAY = Duration.ofSeconds(1);

    private static final Duration PING_TIMEOUT = Duration.ofSeconds(3);

    private final DaemonClient daemonClient;

    private final DaemonSecretStore daemonSecretStore;

    @Override
    public void handle() throws Exception {
        if (isDaemonRunning()) {
            System.out.println("Daemon is already running");
            return;
        }

        Path executable = getDaemonExecutablePath();

        if (Files.notExists(executable)) {
            throw new FileNotFoundException(
                    "Daemon start failed. Executable file not found: %s".formatted(executable.toAbsolutePath())
            );
        }

        execute(executable);
    }

    private boolean isDaemonRunning() throws IOException {
        if (!hasDaemonToken()) {
            return false;
        }
        try {
            return daemonClient.daemonPing().statusCode() == 200;
        } catch (ConnectException _) {
            return false;
        }
    }

    private boolean hasDaemonToken() {
        try {
            return daemonSecretStore.get().isPresent();
        } catch (Exception e) {
            throw new IllegalStateException(
                    "Daemon start failed. Cannot read the daemon token: %s".formatted(e.getMessage()), e
            );
        }
    }

    private Path getDaemonExecutablePath() {
        String executableName = isWindows() ? "dropfd.cmd" : "dropfd";
        return Paths.get(getApplicationHome(), "bin", executableName).toAbsolutePath().normalize();
    }

    private String getApplicationHome() {
        String appHome = System.getProperty("dropfile.home");
        if (appHome == null || appHome.isBlank()) {
            throw new IllegalStateException("System property 'dropfile.home' is not set");
        }
        return appHome;
    }

    private boolean isWindows() {
        return System.getProperty("os.name").toLowerCase().contains("windows");
    }

    private void execute(Path executablePath) throws IOException {
        System.out.println("Executing " + executablePath);
        ProcessBuilder pb = new ProcessBuilder(executablePath.toString());

        pb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        pb.redirectError(ProcessBuilder.Redirect.DISCARD);

        Process process = pb.start();

        if (isAnswering(process)) {
            System.out.println("Daemon started");
        } else if (!process.isAlive()) {
            throw new IllegalStateException(
                    "Daemon start failed. The process exited with code %d. See the logs in %s"
                            .formatted(process.exitValue(), Paths.get(getApplicationHome(), "logs"))
            );
        } else {
            throw new IllegalStateException("Daemon is not answering yet. Check it with $ dropf daemon status");
        }
    }

    private boolean isAnswering(Process process) {
        try {
            int statusCode = RetryExecutor.call(() -> daemonClient.daemonPing().statusCode())
                    .attempts(PING_ATTEMPTS)
                    .delay(PING_DELAY)
                    .callTimeout(PING_TIMEOUT)
                    .retryIf(it -> process.isAlive() && (it.exception() != null || it.result() != 200))
                    .run();
            return statusCode == 200;
        } catch (ExecutionException _) {
            return false;
        }
    }
}
