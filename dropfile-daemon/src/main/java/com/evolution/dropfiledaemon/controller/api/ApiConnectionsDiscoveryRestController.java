package com.evolution.dropfiledaemon.controller.api;

import com.evolution.dropfile.common.dto.ApiConnectionsDiscoveryLsResponseDTO;
import com.evolution.dropfiledaemon.facade.ApiConnectionsDiscoveryFacade;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RequiredArgsConstructor
@RestController
@RequestMapping("/api/connections/discovery")
public class ApiConnectionsDiscoveryRestController {

    private final ApiConnectionsDiscoveryFacade apiFacade;

    @GetMapping("/ls")
    public List<ApiConnectionsDiscoveryLsResponseDTO> ls() {
        return apiFacade.ls();
    }
}
