package com.evolution.dropfiledaemon.service;

import jakarta.annotation.Nullable;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.*;

@Slf4j
@Component
public class InetLocalAddressService {

    public ConnectionAddress getConnectionAddress() {
        Enumeration<NetworkInterface> interfaces;
        try {
            interfaces = NetworkInterface.getNetworkInterfaces();
        } catch (Exception e) {
            log.debug("Failed to get network interfaces {}", e.getMessage(), e);
            return new ConnectionAddress(List.of(), List.of());
        }

        List<AddressEnvelope> wifi = new ArrayList<>();
        List<AddressEnvelope> ethernet = new ArrayList<>();

        while (interfaces.hasMoreElements()) {
            NetworkInterface iface = interfaces.nextElement();
            try {
                if (!iface.isUp() || iface.isLoopback() || iface.isVirtual()) {
                    continue;
                }

                String name = iface.getName();
                String display = iface.getDisplayName();

                Enumeration<InetAddress> addresses = iface.getInetAddresses();

                while (addresses.hasMoreElements()) {
                    InetAddress addr = addresses.nextElement();

                    if (!(addr instanceof Inet4Address)) {
                        continue;
                    }
                    if (addr.isLoopbackAddress() || addr.isLinkLocalAddress()) {
                        continue;
                    }

                    String wifiMatch = getWifi(name, display);
                    if (wifiMatch != null) {
                        AddressEnvelope addressEnvelope = new AddressEnvelope(name, display, addr);
                        wifi.add(addressEnvelope);
                    }

                    String ethernetMatch = getEthernet(name, display);
                    if (ethernetMatch != null) {
                        AddressEnvelope addressEnvelope = new AddressEnvelope(name, display, addr);
                        ethernet.add(addressEnvelope);
                    }
                }
            } catch (Exception e) {
                log.debug("Failed to process network interface {}: {}", iface.getName(), e.getMessage(), e);
            }
        }

        return new ConnectionAddress(List.copyOf(wifi), List.copyOf(ethernet));
    }

    public List<NetworkInterface> getWifiNetworkInterfaces() {
        Collection<AddressEnvelope> wireless = getConnectionAddress().wireless();
        return wireless.stream()
                .map(it -> {
                    try {
                        return findNetworkInterface(it.name());
                    } catch (Exception _) {
                        return null;
                    }
                })
                .filter(Objects::nonNull)
                .distinct()
                .toList();
    }

    @Nullable
    public NetworkInterface findNetworkInterface(String interfaceName) throws IOException {
        Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
        while (interfaces.hasMoreElements()) {
            NetworkInterface networkInterface = interfaces.nextElement();

            boolean matches = interfaceName.equalsIgnoreCase(networkInterface.getName())
                    || interfaceName.equalsIgnoreCase(networkInterface.getDisplayName());

            if (!matches) {
                continue;
            }

            if (!networkInterface.isUp()) {
                continue;
            }

            if (!networkInterface.supportsMulticast()) {
                continue;
            }

            boolean hasIpv4 = networkInterface.inetAddresses().anyMatch(Inet4Address.class::isInstance);
            if (!hasIpv4) {
                continue;
            }

            return networkInterface;
        }
        return null;

    }

    private String getWifi(String name, String display) {
        name = name.toLowerCase();
        display = display.toLowerCase();

        if (display.contains("wi-fi")) {
            return "wifi";
        }
        if (display.contains("wifi")) {
            return "wifi";
        }
        if (display.contains("wlan")) {
            return "wlan";
        }
        if (display.contains("wireless")) {
            return "wireless";
        }
        if (name.contains("wlan")) {
            return "wlan";
        }
        if (name.contains("wl")) {
            return "wl";
        }
        return null;
    }

    private static String getEthernet(String name, String display) {
        name = name.toLowerCase();
        display = display.toLowerCase();

        if (display.contains("ethernet")) {
            return "ethernet";
        }
        if (display.contains("eth")) {
            return "eth";
        }
        if (name.contains("wlan")) {
            return "wlan";
        }
        if (name.contains("wl")) {
            return "wl";
        }
        return null;
    }

    public record AddressEnvelope(String name, String display, InetAddress inetAddress) {
    }

    public record ConnectionAddress(Collection<AddressEnvelope> wireless, Collection<AddressEnvelope> ethernet) {
    }
}
