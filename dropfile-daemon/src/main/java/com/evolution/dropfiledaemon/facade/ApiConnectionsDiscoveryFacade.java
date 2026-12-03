package com.evolution.dropfiledaemon.facade;

import com.evolution.dropfile.common.dto.ApiConnectionsDiscoveryLsResponseDTO;
import com.evolution.dropfiledaemon.discovery.store.DiscoveryPeerStore;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@RequiredArgsConstructor
@Component
public class ApiConnectionsDiscoveryFacade {

    private final DiscoveryPeerStore discoveryPeerStore;

    public List<ApiConnectionsDiscoveryLsResponseDTO> ls() {
        return discoveryPeerStore.getAll()
                .entrySet()
                .stream()
                .map(entry -> new ApiConnectionsDiscoveryLsResponseDTO(
                        entry.getKey(),
                        entry.getValue().address(),
                        entry.getValue().created()
                ))
                .toList();
    }
}
