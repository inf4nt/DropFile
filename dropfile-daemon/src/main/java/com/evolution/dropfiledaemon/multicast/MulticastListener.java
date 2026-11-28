package com.evolution.dropfiledaemon.multicast;

import com.evolution.dropfiledaemon.bootstrap.DropFileDaemonApplicationReadyEvent;
import com.evolution.dropfiledaemon.configuration.DaemonApplicationProperties;
import com.evolution.dropfiledaemon.service.InetLocalAddressService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.ContextRefreshedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.channels.AsynchronousCloseException;
import java.nio.channels.DatagramChannel;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

@RequiredArgsConstructor
@Slf4j
@Component
public class MulticastListener {

    private static final int MULTICAST_SIZE = 1024;

    private final Map<String, List<Consumer<byte[]>>> consumers = new ConcurrentHashMap<>();

    private final InetLocalAddressService inetLocalAddressService;

    private final DaemonApplicationProperties applicationProperties;

    private Thread receiverThread;

    @EventListener(ContextRefreshedEvent.class)
    void postConstruct() throws Exception {
        if (!applicationProperties.daemonMulticastEnabled) {
            log.info("Multicast disabled. Listener not started");
            return;
        }

        List<NetworkInterface> networkInterfaces = inetLocalAddressService.getWifiNetworkInterfaces();
        if (networkInterfaces.isEmpty()) {
            log.info("Multicast listener not started. No Wi-Fi interfaces with multicast were found");
            return;
        }

        log.info("Initializing multicast listener");
        InetAddress multicastGroup = InetAddress.getByName(applicationProperties.daemonMulticastGroupAddress);
        if (!multicastGroup.isMulticastAddress()) {
            log.info("Multicast listener not started. Multicast address is not a multicast type {}", applicationProperties.daemonMulticastGroupAddress);
            return;
        }

        receiverThread = getMulticastListenerThread(multicastGroup, networkInterfaces);
    }

    @EventListener(DropFileDaemonApplicationReadyEvent.class)
    void bootstrap() {
        if (receiverThread != null) {
            receiverThread.start();
        }
    }

    @EventListener(ContextClosedEvent.class)
    void close() {
        if (receiverThread != null) {
            receiverThread.interrupt();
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

    private Thread getMulticastListenerThread(InetAddress multicastGroup, List<NetworkInterface> networkInterfaces) {
        return receiverThread = Thread.ofVirtual()
                .name("multicast-listener")
                .unstarted(() -> {
                    try (DatagramChannel receiver = DatagramChannel.open(StandardProtocolFamily.INET)) {
                        receiver.setOption(StandardSocketOptions.SO_REUSEADDR, true);
                        receiver.bind(new InetSocketAddress(applicationProperties.daemonMulticastGroupPort));

                        for (NetworkInterface networkInterface : networkInterfaces) {
                            receiver.join(multicastGroup, networkInterface);
                            log.info("Multicast listener is running {} {} on interface {}",
                                    applicationProperties.daemonMulticastGroupAddress,
                                    applicationProperties.daemonMulticastGroupPort,
                                    networkInterface.getDisplayName());
                        }
                        receiveAnnouncements(receiver, multicastGroup);
                    } catch (IOException e) {
                        throw new UncheckedIOException(e.getMessage(), e);
                    }
                });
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
            if (receiver.isOpen()) {
                log.error("Failed to receive multicast announcement for {}", multicastGroup, e);
            }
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
}
