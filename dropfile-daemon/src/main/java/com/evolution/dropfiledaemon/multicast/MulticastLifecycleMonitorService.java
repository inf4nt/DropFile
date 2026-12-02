package com.evolution.dropfiledaemon.multicast;

import com.evolution.dropfile.common.CommonUtils;
import com.evolution.dropfiledaemon.bootstrap.DropFileDaemonBeforeApplicationReadyEvent;
import com.evolution.dropfiledaemon.configuration.DaemonApplicationProperties;
import com.evolution.dropfiledaemon.service.InetLocalAddressService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

@Slf4j
@RequiredArgsConstructor
@Component
public class MulticastLifecycleMonitorService {

    // TODO add env var
    private static final Duration REFRESH_WATCHING_INTERVAL = Duration.ofSeconds(5);

    private final AtomicBoolean closed = new AtomicBoolean();

    private final DaemonApplicationProperties applicationProperties;

    private final InetLocalAddressService inetLocalAddressService;

    private final MulticastProducer multicastProducer;

    private final MulticastListener multicastListener;

    private InetAddress multicastGroup;

    private List<NetworkInterface> multicastNetworkInterfaces;

    private Thread monitorThread;

    @EventListener(DropFileDaemonBeforeApplicationReadyEvent.class)
    public synchronized void multicastProducerListenerStartup() {
        if (!applicationProperties.daemonMulticastEnabled) {
            log.info("Multicast disabled. Lifecycle manager has not started");
            return;
        }

        try {
            networkInterfacesMonitor();
        } catch (Exception e) {
            log.debug("Multicast lifecycle error {}", e.getMessage(), e);
        }

        monitorThread = Thread.ofVirtual()
                .name("multicast-lifecycle-monitor")
                .start(() -> {
                    while (!closed.get() && !Thread.currentThread().isInterrupted()) {
                        synchronized (this) {
                            if (closed.get()) {
                                break;
                            }

                            try {
                                networkInterfacesMonitor();
                            } catch (Exception e) {
                                log.debug("Multicast lifecycle error {}", e.getMessage(), e);
                            }
                        }

                        try {
                            Thread.sleep(REFRESH_WATCHING_INTERVAL);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            break;
                        }
                    }
                });
    }

    @EventListener(ContextClosedEvent.class)
    public synchronized void close() throws IOException {
        closed.set(true);
        CommonUtils.executeChain(
                List.of(
                        () -> {
                            if (monitorThread != null) {
                                monitorThread.interrupt();
                            }
                        },
                        () -> multicastProducer.close(),
                        () -> multicastListener.close()
                ),
                throwable -> new IOException("Multicast close error", throwable)
        );
    }

    private void networkInterfacesMonitor() throws IOException {
        InetAddress multicastGroup;
        List<NetworkInterface> multicastNetworkInterfaces;

        try {
            multicastGroup = getMulticastGroup();
            multicastNetworkInterfaces = getMulticastNetworkInterfaces();
        } catch (IOException | RuntimeException e) {
            this.multicastGroup = null;
            this.multicastNetworkInterfaces = null;
            try {
                doStop();
            } catch (Exception doStopException) {
                e.addSuppressed(doStopException);
            }
            throw e;
        }

        if (!multicastGroup.equals(this.multicastGroup)
                || !multicastNetworkInterfaces.equals(this.multicastNetworkInterfaces)) {
            log.info("Multicast offline. Configuring");
            doStop();
            try {
                doStart(multicastGroup, multicastNetworkInterfaces);
            } catch (IOException | RuntimeException e) {
                try {
                    doStop();
                } catch (Exception doStopException) {
                    e.addSuppressed(doStopException);
                }
                throw e;
            }
            log.info("Multicast online");

            this.multicastGroup = multicastGroup;
            this.multicastNetworkInterfaces = multicastNetworkInterfaces;
        }
    }

    private void doStart(InetAddress multicastGroup, List<NetworkInterface> multicastNetworkInterfaces) throws IOException {
        multicastListener.start(multicastGroup, multicastNetworkInterfaces);
        multicastProducer.start(multicastGroup, multicastNetworkInterfaces);
    }

    private void doStop() throws IOException {
        CommonUtils.executeChain(
                List.of(
                        () -> multicastProducer.stop(),
                        () -> multicastListener.stop()
                ),
                throwable -> new IOException("Multicast stop error", throwable)
        );
    }

    private List<NetworkInterface> getMulticastNetworkInterfaces() throws IOException {
        List<NetworkInterface> wifiNetworkInterfaces = inetLocalAddressService.getWifiNetworkInterfaces();
        if (wifiNetworkInterfaces.isEmpty()) {
            throw new IOException("No WIFI interfaces were found");
        }
        return wifiNetworkInterfaces;
    }

    private InetAddress getMulticastGroup() throws IOException {
        InetAddress inetAddress = InetAddress.getByName(applicationProperties.daemonMulticastGroupAddress);
        if (!inetAddress.isMulticastAddress()) {
            throw new IOException("Multicast address %s is not a multicast type".formatted(applicationProperties.daemonMulticastGroupAddress));
        }
        return inetAddress;
    }
}
