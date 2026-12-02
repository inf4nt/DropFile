package com.evolution.dropfiledaemon.multicast;

import com.evolution.dropfile.common.ThrowableUtils;
import com.evolution.dropfiledaemon.configuration.DaemonApplicationProperties;
import jakarta.annotation.Nullable;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.channels.DatagramChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

@RequiredArgsConstructor
@Slf4j
@Component
public class MulticastProducer {

    private static final int MULTICAST_TTL = 1;

    private static final int MULTICAST_SIZE = 1024;

    private final AtomicBoolean closed = new AtomicBoolean();

    private final DaemonApplicationProperties applicationProperties;

    @Nullable
    private List<DatagramChannel> senders;

    @Nullable
    private InetSocketAddress destination;

    public void start(InetAddress multicastGroup, List<NetworkInterface> networkInterfaces) throws IOException {
        ensureOpen();
        synchronized (this) {
            ensureOpen();
            doStart(multicastGroup, networkInterfaces);
        }
    }

    public void stop() throws IOException {
        ensureOpen();
        synchronized (this) {
            ensureOpen();
            doStop();
        }
    }

    public void close() throws IOException {
        synchronized (this) {
            closed.set(true);
            doStop();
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

        Exception exception = null;

        synchronized (this) {
            ensureOpen();

            if (senders == null) {
                throw new IllegalStateException("No senders found. Has not started yet?");
            }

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
                } catch (Exception e) {
                    if (exception == null) {
                        exception = e;
                    } else {
                        exception.addSuppressed(e);
                    }
                }
            }
        }

        if (exception != null) {
            throw ThrowableUtils.rethrowRuntimeException(exception);
        }
    }

    private void doStart(InetAddress multicastGroup, List<NetworkInterface> networkInterfaces) throws IOException {
        ensureOpen();

        if (networkInterfaces.isEmpty()) {
            throw new IllegalArgumentException("No network interfaces supplied");
        }

        if (!multicastGroup.isMulticastAddress()) {
            throw new IllegalArgumentException("Address is not multicast: " + multicastGroup);
        }

        synchronized (this) {
            ensureOpen();

            if (destination != null || senders != null) {
                throw new IllegalStateException("Already running");
            }

            destination = new InetSocketAddress(multicastGroup, applicationProperties.daemonMulticastGroupPort);
            senders = new ArrayList<>();

            for (NetworkInterface networkInterface : networkInterfaces) {
                try {
                    if (!networkInterface.isUp() || !networkInterface.supportsMulticast()) {
                        throw new IOException(
                                "Network interface is not available for multicast: " + networkInterface
                        );
                    }

                    DatagramChannel sender = DatagramChannel.open(StandardProtocolFamily.INET);
                    senders.add(sender);

                    sender.setOption(StandardSocketOptions.IP_MULTICAST_IF, networkInterface);
                    sender.setOption(StandardSocketOptions.IP_MULTICAST_TTL, MULTICAST_TTL);
                    sender.setOption(StandardSocketOptions.IP_MULTICAST_LOOP, true);

                    log.info("Multicast sender is running {} {} on interface {}",
                            applicationProperties.daemonMulticastGroupAddress,
                            applicationProperties.daemonMulticastGroupPort,
                            networkInterface.getDisplayName()
                    );
                } catch (Exception e) {
                    try {
                        doStop();
                    } catch (Exception doStopException) {
                        e.addSuppressed(doStopException);
                    }
                    log.error("Error constructing multicast sender {}", e.getMessage(), e);
                    throw e;
                }
            }
        }
    }

    private void doStop() throws IOException {
        IOException exception = null;
        if (!CollectionUtils.isEmpty(senders)) {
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
        }
        senders = null;
        destination = null;
        if (exception != null) {
            throw exception;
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
