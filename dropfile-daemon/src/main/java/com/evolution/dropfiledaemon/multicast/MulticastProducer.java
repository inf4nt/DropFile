package com.evolution.dropfiledaemon.multicast;

import com.evolution.dropfiledaemon.configuration.DaemonApplicationProperties;
import com.evolution.dropfiledaemon.service.InetLocalAddressService;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.ContextRefreshedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.channels.DatagramChannel;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

@RequiredArgsConstructor
@Slf4j
@Component
public class MulticastProducer {

    private static final int MULTICAST_TTL = 1;

    private static final int MULTICAST_SIZE = 1024;

    private final AtomicBoolean closed = new AtomicBoolean();

    private final List<DatagramChannel> senders = new CopyOnWriteArrayList<>();

    private final List<NetworkInterface> networkInterfaces = new CopyOnWriteArrayList<>();

    private final InetLocalAddressService inetLocalAddressService;

    private final DaemonApplicationProperties applicationProperties;

    private InetSocketAddress destination;

    @PostConstruct
    void init() throws IOException {
        ensureOpen();
        synchronized (this) {
            ensureOpen();

            if (!applicationProperties.daemonMulticastEnabled) {
                log.info("Multicast disabled. Producer not started");
                return;
            }

            List<NetworkInterface> networkInterfaces = inetLocalAddressService.getWifiNetworkInterfaces();
            if (networkInterfaces.isEmpty()) {
                log.info("Multicast producer not started. No Wi-Fi interfaces were found");
                return;
            }

            InetAddress multicastGroup = InetAddress.getByName(applicationProperties.daemonMulticastGroupAddress);
            if (!multicastGroup.isMulticastAddress()) {
                log.info("Multicast producer not started. Multicast address is not a multicast type {}", applicationProperties.daemonMulticastGroupAddress);
                return;
            }

            this.networkInterfaces.addAll(networkInterfaces);
            this.destination = new InetSocketAddress(multicastGroup, applicationProperties.daemonMulticastGroupPort);
        }
    }

    @EventListener(ContextClosedEvent.class)
    void close() throws IOException {
        if (closed.get()) {
            return;
        }

        synchronized (this) {
            if (closed.compareAndSet(false, true)) {
                IOException exception = null;
                for (DatagramChannel sender : senders) {
                    try {
                        sender.close();
                    } catch (IOException e) {
                        if (exception == null) {
                            exception = e;
                        } else {
                            exception.addSuppressed(e);
                        }
                    }
                }
                if (exception != null) {
                    throw exception;
                }
            }
        }
    }

    @EventListener(ContextRefreshedEvent.class)
    void bootstrap() throws IOException {
        ensureOpen();
        synchronized (this) {
            ensureOpen();

            if (networkInterfaces.isEmpty()) {
                return;
            }

            for (NetworkInterface networkInterface : networkInterfaces) {
                try {
                    DatagramChannel sender = DatagramChannel.open(StandardProtocolFamily.INET);
                    sender.setOption(StandardSocketOptions.IP_MULTICAST_IF, networkInterface);
                    sender.setOption(StandardSocketOptions.IP_MULTICAST_TTL, MULTICAST_TTL);
                    sender.setOption(StandardSocketOptions.IP_MULTICAST_LOOP, true);

                    log.info("Multicast sender is running {} {} on interface {}",
                            applicationProperties.daemonMulticastGroupAddress,
                            applicationProperties.daemonMulticastGroupPort,
                            networkInterface.getDisplayName()
                    );

                    senders.add(sender);
                } catch (Exception e) {
                    log.error("Error constructing multicast sender {}", e.getMessage(), e);
                    close();
                    break;
                }
            }
        }
    }

    public void send(String topic, byte[] message) {
        ensureOpen();

        if (!StringUtils.hasText(topic)) {
            throw new IllegalArgumentException();
        }

        if (message == null || message.length == 0) {
            throw new IllegalArgumentException();
        }

        if (message.length > MULTICAST_SIZE) {
            throw new IllegalArgumentException(
                    "Multicast message exceeds maximum size: %s/%s"
                            .formatted(message.length, MULTICAST_SIZE)
            );
        }

        byte[] datagramPayload = toDatagramPayload(topic, message);
        if (datagramPayload.length > MULTICAST_SIZE) {
            throw new IllegalArgumentException(
                    "Multicast datagram exceeds maximum size: %s/%s"
                            .formatted(datagramPayload.length, MULTICAST_SIZE)
            );
        }

        IOException exception = null;

        for (DatagramChannel sender : senders) {
            if (Thread.currentThread().isInterrupted()) {
                break;
            }
            try {
                NetworkInterface networkInterface = sender.getOption(StandardSocketOptions.IP_MULTICAST_IF);
                if (!networkInterface.isUp()) {
                    throw new IllegalStateException("NetworkInterface is down " + networkInterface);
                }

                int sent = sender.send(ByteBuffer.wrap(datagramPayload), destination);
                if (sent != datagramPayload.length) {
                    throw new IOException(
                            "Incomplete multicast topic %s datagram payload send %s/%s".formatted(
                                    topic, sent, datagramPayload.length
                            )
                    );
                }
            } catch (IOException e) {
                if (exception == null) {
                    exception = e;
                } else {
                    exception.addSuppressed(e);
                }
            }
        }

        if (exception != null) {
            throw new UncheckedIOException(exception.getMessage(), exception);
        }
    }

    private byte[] toDatagramPayload(String topic, byte[] message) {
        try (ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
             DataOutputStream dataOutputStream = new DataOutputStream(byteArrayOutputStream)) {
            dataOutputStream.writeUTF(topic);
            dataOutputStream.write(message);
            return byteArrayOutputStream.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void ensureOpen() {
        if (closed.get()) {
            throw new IllegalStateException();
        }
    }
}
