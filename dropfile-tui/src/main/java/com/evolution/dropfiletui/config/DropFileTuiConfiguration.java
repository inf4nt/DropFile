package com.evolution.dropfiletui.config;

import com.evolution.dropfiletui.app.BackgroundTasks;
import com.evolution.dropfiletui.app.MessageLine;
import com.evolution.dropfiletui.app.TuiApplication;
import com.evolution.dropfiletui.app.UiContext;
import com.evolution.dropfiletui.component.Focus;
import com.evolution.dropfiletui.component.ScreenStack;
import com.evolution.dropfiletui.file.LocalFiles;
import com.evolution.dropfile.client.DaemonClient;
import com.evolution.dropfile.client.DaemonClientSettings;
import com.evolution.dropfile.client.DaemonProbe;
import com.evolution.dropfile.client.DaemonSecretStoreFactory;
import com.evolution.dropfile.client.DaemonStarter;
import com.evolution.dropfile.store.secret.DaemonSecretStore;
import com.evolution.dropfiletui.daemon.DaemonApi;
import com.evolution.dropfiletui.screen.AccessScreen;
import com.evolution.dropfiletui.screen.BrowseScreen;
import com.evolution.dropfiletui.screen.DownloadScreen;
import com.evolution.dropfiletui.screen.DiscoveryScreen;
import com.evolution.dropfiletui.screen.TrafficScreen;
import com.evolution.dropfiletui.screen.TrustedInScreen;
import com.evolution.dropfiletui.screen.CurrentScreen;
import com.evolution.dropfiletui.screen.TrustedOutScreen;
import com.evolution.dropfiletui.screen.DaemonScreen;
import com.evolution.dropfiletui.screen.QuickShareScreen;
import com.evolution.dropfiletui.screen.DaemonStartScreen;
import com.evolution.dropfiletui.screen.Failures;
import com.evolution.dropfiletui.screen.MenuScreen;
import com.evolution.dropfiletui.screen.ShareAdds;
import com.evolution.dropfiletui.screen.ShareScreen;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.net.http.HttpClient;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Optional;

/** Creates the objects that live as long as the program. */
@Configuration
public class DropFileTuiConfiguration {

    @Bean
    public Clock clock() {
        return Clock.systemDefaultZone();
    }

    @Bean
    public LocalFiles localFiles() {
        return new LocalFiles(Path.of(System.getProperty("user.home")), System.getenv("TERMUX_VERSION") != null);
    }

    @Bean
    public BackgroundTasks backgroundTasks() {
        return new BackgroundTasks();
    }

    @Bean
    public Focus focus() {
        return new Focus();
    }

    @Bean
    public UiContext uiContext(Focus focus, BackgroundTasks backgroundTasks, Clock clock) {
        return new UiContext(new ScreenStack(focus), backgroundTasks, new MessageLine(clock));
    }

    @Bean(destroyMethod = "shutdownNow")
    public HttpClient httpClient() {
        return HttpClient.newHttpClient();
    }

    @Bean
    public ObjectMapper objectMapper() {
        return new ObjectMapper().registerModule(new JavaTimeModule());
    }

    @Bean
    public DaemonClientSettings daemonClientSettings(TuiApplicationProperties properties) {
        return new DaemonClientSettings(properties.daemonHost, properties.daemonPort,
                properties.daemonClientHttpRequestTimeoutMillis);
    }

    @Bean
    public DaemonSecretStore daemonSecretStore(TuiApplicationProperties properties, ObjectMapper objectMapper) {
        return DaemonSecretStoreFactory.create(properties.daemonSecretsDirectory,
                properties.daemonInstallationSeedDirectory, objectMapper);
    }

    @Bean
    public DaemonClient daemonClient(HttpClient httpClient, DaemonClientSettings settings,
                                     DaemonSecretStore daemonSecretStore, ObjectMapper objectMapper) {
        return new DaemonClient(httpClient, settings, daemonSecretStore, objectMapper);
    }

    @Bean
    public DaemonProbe daemonProbe(HttpClient httpClient, DaemonClientSettings settings,
                                   DaemonSecretStore daemonSecretStore, ObjectMapper objectMapper) {
        return new DaemonProbe(httpClient, settings, daemonSecretStore, objectMapper);
    }

    @Bean
    public Failures failures(UiContext uiContext, TuiApplicationProperties properties, DaemonProbe daemonProbe) {
        Optional<DaemonStarter> starter = Optional.ofNullable(properties.applicationHome)
                .map(home -> new DaemonStarter(home, System.getProperty("os.name").startsWith("Windows")));
        return new Failures(uiContext, () -> new DaemonStartScreen(uiContext, properties, daemonProbe, starter));
    }

    @Bean
    public DaemonApi daemonApi(DaemonClient daemonClient, ObjectMapper objectMapper) {
        return new DaemonApi(daemonClient, objectMapper);
    }

    @Bean
    public ShareAdds shareAdds(UiContext uiContext, DaemonApi daemonApi, Failures failures, Clock clock) {
        return new ShareAdds(uiContext, daemonApi, failures, clock);
    }

    @Bean
    public MenuScreen menuScreen(UiContext uiContext, DaemonProbe daemonProbe, Failures failures,
                                 LocalFiles localFiles, DaemonApi daemonApi, TuiApplicationProperties properties,
                                 ShareAdds shareAdds, Clock clock) {
        List<MenuScreen.Entry> entries = List.of(
                new MenuScreen.Entry("connections current", "the peer in use",
                        () -> new CurrentScreen(uiContext, daemonApi, failures)),
                new MenuScreen.Entry("connections trusted-out", "peers you connected to",
                        () -> new TrustedOutScreen(uiContext, daemonApi, failures)),
                new MenuScreen.Entry("connections trusted-in", "peers connected to you",
                        () -> new TrustedInScreen(uiContext, daemonApi, failures)),
                new MenuScreen.Entry("connections access", "keys for new connections",
                        () -> new AccessScreen(uiContext, daemonApi, failures, clock)),
                new MenuScreen.Entry("connections browse", "files of the peer in use",
                        () -> new BrowseScreen(uiContext, daemonApi, failures)),
                new MenuScreen.Entry("connections discovery", "known peers on the LAN",
                        () -> new DiscoveryScreen(uiContext, daemonApi, failures)),
                new MenuScreen.Entry("connections share", "files offered to peers",
                        () -> new ShareScreen(uiContext, daemonApi, failures, localFiles, shareAdds)),
                new MenuScreen.Entry("connections download", "downloads and progress",
                        () -> new DownloadScreen(uiContext, daemonApi, failures)),
                new MenuScreen.Entry("connections traffic", "speed per peer",
                        () -> new TrafficScreen(uiContext, daemonApi, failures)),
                new MenuScreen.Entry("quickshare", "links for any device",
                        () -> new QuickShareScreen(uiContext, daemonApi, failures, localFiles, clock)),
                new MenuScreen.Entry("daemon", "status, caches, shutdown",
                        () -> new DaemonScreen(uiContext, daemonApi, failures, properties)),
                new MenuScreen.Entry("daemon start", "start the daemon", failures::startScreen));
        return new MenuScreen(uiContext, daemonProbe, entries, failures);
    }

    @Bean
    public TuiApplication tuiApplication(UiContext uiContext, MenuScreen menuScreen, ShareAdds shareAdds,
                                         Clock clock) {
        return new TuiApplication(uiContext, menuScreen, shareAdds::unfinished, clock);
    }
}
