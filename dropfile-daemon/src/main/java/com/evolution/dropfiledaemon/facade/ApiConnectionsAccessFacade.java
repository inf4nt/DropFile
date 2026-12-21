package com.evolution.dropfiledaemon.facade;

import com.evolution.dropfile.common.CommonUtils;
import com.evolution.dropfile.common.CriteriaEnvelope;
import com.evolution.dropfile.common.dto.ApiBatchOperationResult;
import com.evolution.dropfile.common.dto.ApiConnectionsAccessGenerateRequestDTO;
import com.evolution.dropfile.common.dto.ApiConnectionsAccessInfoResponseDTO;
import com.evolution.dropfile.store.access.AccessKey;
import com.evolution.dropfile.store.access.AccessKeyStore;
import com.evolution.dropfile.store.framework.KeyValueStore;
import com.evolution.dropfiledaemon.configuration.DaemonApplicationProperties;
import com.evolution.dropfiledaemon.service.AccessKeyService;
import com.evolution.dropfiledaemon.service.InetLocalAddressService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;
import org.springframework.util.ObjectUtils;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

@RequiredArgsConstructor
@Component
public class ApiConnectionsAccessFacade {

    private static final Duration ACCESS_TOKEN_TTL = Duration.ofMinutes(10);

    private final AccessKeyService accessKeyService;

    private final AccessKeyStore accessKeyStore;

    private final InetLocalAddressService inetLocalAddressService;

    private final DaemonApplicationProperties applicationProperties;

    public ApiConnectionsAccessInfoResponseDTO generate(ApiConnectionsAccessGenerateRequestDTO requestDTO) {
        AccessKeyService.KeyEnvelope keyEnvelope = accessKeyService.generate();

        AccessKey accessKey = accessKeyStore.save(
                keyEnvelope.id(),
                new AccessKey(keyEnvelope.key(), ACCESS_TOKEN_TTL, Instant.now())
        );

        return toAccessKeyInfoResponseDTO(keyEnvelope.id(), accessKey);
    }

    public List<ApiConnectionsAccessInfoResponseDTO> ls() {
        return accessKeyStore.getAll()
                .entrySet()
                .stream()
                .filter(it -> !accessKeyService.isAccessKeyExpired(it.getValue()))
                .map(it -> toAccessKeyInfoResponseDTO(it.getKey(), it.getValue()))
                .toList();
    }

    public ApiBatchOperationResult rm(Set<CriteriaEnvelope> accessIdCriteriaEnvelopes) {
        KeyValueStore.RemoveResult removeResult = accessKeyStore.removeByCriteria(accessIdCriteriaEnvelopes);
        return ApiBatchOperationResult.of(
                removeResult.removed(),
                removeResult.notFound(),
                removeResult.ambiguous()
        );
    }

    public ApiConnectionsAccessInfoResponseDTO show(CriteriaEnvelope accessKeyIdCriteriaEnvelope) {
        Map.Entry<String, AccessKey> accessKeyEntry = accessKeyStore.getRequiredByCriteriaKey(accessKeyIdCriteriaEnvelope);
        if (accessKeyService.isAccessKeyExpired(accessKeyEntry.getValue())) {
            throw new IllegalStateException("Access key %s already expired".formatted(accessKeyEntry.getKey()));
        }
        return toAccessKeyInfoResponseDTO(accessKeyEntry.getKey(), accessKeyEntry.getValue());
    }

    public void rmAll() {
        accessKeyStore.removeAll();
    }

    private ApiConnectionsAccessInfoResponseDTO toAccessKeyInfoResponseDTO(String id, AccessKey accessKey) {
        Set<String> connectionsConnectCommands = getConnectionsConnectCommands();
        return new ApiConnectionsAccessInfoResponseDTO(
                id,
                accessKey.key(),
                accessKey.ttl().toMillis(),
                accessKey.created().plus(accessKey.ttl()),
                connectionsConnectCommands,
                accessKey.created()
        );
    }

    private Set<String> getConnectionsConnectCommands() {
        Set<String> commands = new LinkedHashSet<>();
        if (StringUtils.hasText(applicationProperties.daemonExternalHost)) {
            String connectionCommand = getConnectionCommand(applicationProperties.daemonExternalHost);
            commands.add(connectionCommand);
        }

        InetLocalAddressService.ConnectionAddress connectionAddress = inetLocalAddressService.getConnectionAddress();

        if (!CollectionUtils.isEmpty(connectionAddress.wireless())) {
            List<String> wirelessCommands = buildConnectionsConnectCommand(connectionAddress.wireless());
            commands.addAll(wirelessCommands);
        } else {
            List<String> ethernetCommands = buildConnectionsConnectCommand(connectionAddress.ethernet());
            commands.addAll(ethernetCommands);
        }
        return commands;
    }

    private List<String> buildConnectionsConnectCommand(Collection<InetLocalAddressService.AddressEnvelope> addresses) {
        if (ObjectUtils.isEmpty(addresses)) {
            return Collections.emptyList();
        }

        return addresses.stream()
                .map(address -> {
                    String hostAddress = address.inetAddress().getHostAddress();
                    int serverPort = applicationProperties.serverPort;
                    URI daemonRootURI = CommonUtils.toURI(hostAddress, serverPort);
                    return getConnectionCommand(daemonRootURI.toString());
                })
                .toList();
    }

    private String getConnectionCommand(String daemonAddress) {
        // Without the key: a key on the command line is visible to other users in the process list (audit 5.3).
        return "dropf connections connect %s --secret".formatted(daemonAddress);
    }
}
