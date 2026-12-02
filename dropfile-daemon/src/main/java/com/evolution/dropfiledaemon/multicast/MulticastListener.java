package com.evolution.dropfiledaemon.multicast;

import com.evolution.dropfile.common.ThrowableUtils;
import com.evolution.dropfiledaemon.configuration.DaemonApplicationProperties;
import jakarta.annotation.Nullable;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.channels.AsynchronousCloseException;
import java.nio.channels.DatagramChannel;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.Collectors;

@RequiredArgsConstructor
@Slf4j
@Component
public class MulticastListener {

    private enum Status {
        PENDING,
        RUNNING,
        CLOSED
    }

    private static final int MULTICAST_SIZE = 1024;

    private final AtomicReference<Status> status = new AtomicReference<>(Status.PENDING);

    private final Map<String, List<Consumer<byte[]>>> consumers = new ConcurrentHashMap<>();

    private final DaemonApplicationProperties applicationProperties;

    @Nullable
    private DatagramChannel receiver;

    @Nullable
    private Thread receiverThread;

    public void start(InetAddress multicastGroup, List<NetworkInterface> networkInterfaces) {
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
            try {
                doStop();
            } finally {
                status.set(Status.CLOSED);
            }
        }
    }

    public void listener(String topic, Consumer<byte[]> consumer) {
        log.info("Added multicast topic listener: '{}'", topic);
        List<Consumer<byte[]>> topicConsumers = consumers.computeIfAbsent(
                topic,
                _ -> new CopyOnWriteArrayList<>()
        );
        topicConsumers.add(consumer);
    }

    private void doStart(InetAddress multicastGroup, List<NetworkInterface> networkInterfaces) {
        ensureOpen();
        if (networkInterfaces.isEmpty()) {
            throw new IllegalArgumentException("No network interfaces supplied");
        }

        if (!multicastGroup.isMulticastAddress()) {
            throw new IllegalArgumentException("Address is not multicast: " + multicastGroup);
        }

        synchronized (this) {
            ensureOpen();
            if (!status.compareAndSet(Status.PENDING, Status.RUNNING)) {
                throw new IllegalStateException("Already running");
            }

            try {
                DatagramChannel datagramChannel = DatagramChannel.open(StandardProtocolFamily.INET);
                this.receiver = datagramChannel;

                datagramChannel.setOption(StandardSocketOptions.SO_REUSEADDR, true);
                datagramChannel.bind(new InetSocketAddress(applicationProperties.daemonMulticastGroupPort));

                for (NetworkInterface networkInterface : networkInterfaces) {
                    datagramChannel.join(multicastGroup, networkInterface);
                    Set<String> hostAddresses = networkInterface.inetAddresses()
                            .map(it -> it.getHostAddress())
                            .collect(Collectors.toSet());
                    log.info("Multicast listener is running {} {} on interface {} {}",
                            applicationProperties.daemonMulticastGroupAddress,
                            applicationProperties.daemonMulticastGroupPort,
                            networkInterface.getDisplayName(),
                            hostAddresses
                    );
                }

                receiverThread = Thread.ofVirtual()
                        .name("multicast-listener")
                        .start(() -> receiveAnnouncements(datagramChannel, multicastGroup));
            } catch (Exception e) {
                try {
                    doStop();
                } catch (Exception doStopException) {
                    e.addSuppressed(doStopException);
                }
                throw ThrowableUtils.rethrowRuntimeException(e);
            }
        }
    }

    private void doStop() throws IOException {
        if (status.get() != Status.CLOSED) {
            status.set(Status.PENDING);
        }

        if (receiverThread != null) {
            receiverThread.interrupt();
        }

        if (receiver != null) {
            receiver.close();
        }
    }

    private void receiveAnnouncements(DatagramChannel receiver, InetAddress multicastGroup) {
        ByteBuffer buffer = ByteBuffer.allocate(MULTICAST_SIZE);

        try {
            while (receiver.isOpen() && !Thread.currentThread().isInterrupted()) {
                buffer.clear();
                receiver.receive(buffer);
                buffer.flip();

                try (DataInputStream dataInputStream = new DataInputStream(
                        new ByteArrayInputStream(
                                buffer.array(),
                                buffer.position(),
                                buffer.remaining()
                        ))) {

                    String topic = dataInputStream.readUTF();
                    byte[] message = dataInputStream.readAllBytes();

                    announcement(topic, message);
                } catch (IOException e) {
                    log.debug("Ignoring malformed multicast datagram from {}", multicastGroup, e);
                }
            }
        } catch (AsynchronousCloseException _) {

        } catch (IOException e) {
            log.error("Failed to receive multicast announcement for {}", multicastGroup, e);
        }
    }

    private void announcement(String topic, byte[] message) {
        List<Consumer<byte[]>> topicConsumers = consumers.get(topic);
        if (topicConsumers == null) {
            return;
        }

        for (Consumer<byte[]> topicConsumer : topicConsumers) {
            if (Thread.currentThread().isInterrupted()) {
                break;
            }
            try {
                topicConsumer.accept(message.clone());
            } catch (Exception e) {
                log.debug("Multicast consumer failed for topic {}", topic, e);
            }
        }
    }

    private void ensureOpen() {
        if (status.get() == Status.CLOSED) {
            throw new IllegalStateException();
        }
    }
}
