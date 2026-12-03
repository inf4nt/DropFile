package com.evolution.dropfilecli.command.connections.discovery;

import com.evolution.dropfile.common.dto.ApiConnectionsDiscoveryLsResponseDTO;
import com.evolution.dropfilecli.command.AbstractCommandHttpHandler;
import com.fasterxml.jackson.core.type.TypeReference;
import org.springframework.stereotype.Component;
import picocli.CommandLine;

import java.net.http.HttpResponse;
import java.util.List;

@Component
@CommandLine.Command(
        name = "ls",
        description = "Retrieve discovery peers",
        customSynopsis = "dropf connections discovery ls [options]"
)
public class DiscoveryLsCommand extends AbstractCommandHttpHandler<List<ApiConnectionsDiscoveryLsResponseDTO>> {

    @Override
    public HttpResponse<byte[]> execute() throws Exception {
        return daemonClient.connectionsDiscoveryLs();
    }

    @Override
    protected TypeReference<List<ApiConnectionsDiscoveryLsResponseDTO>> getTypeReference() {
        return new TypeReference<>() {
        };
    }
}
