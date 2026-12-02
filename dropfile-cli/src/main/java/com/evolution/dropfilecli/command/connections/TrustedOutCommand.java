package com.evolution.dropfilecli.command.connections;

import com.evolution.dropfile.common.dto.HandshakeApiTrustOutResponseDTO;
import com.evolution.dropfilecli.command.AbstractCommandHttpHandler;
import com.fasterxml.jackson.core.type.TypeReference;
import org.springframework.stereotype.Component;
import picocli.CommandLine;

import java.net.URI;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Component
@CommandLine.Command(
        name = "trusted-out",
        aliases = {"out", "o"},
        description = "Retrieve trusted-out connections",
        customSynopsis = "dropf connections trusted-out",
        parameterListHeading = "%nRequired parameters:%n",
        optionListHeading = "%nOptional parameters:%n"
)
public class TrustedOutCommand extends AbstractCommandHttpHandler<List<HandshakeApiTrustOutResponseDTO>> {

    @Override
    public HttpResponse<byte[]> execute() throws Exception {
        return daemonClient.getTrustOut();
    }

    @Override
    protected TypeReference<List<HandshakeApiTrustOutResponseDTO>> getTypeReference() {
        return new TypeReference<List<HandshakeApiTrustOutResponseDTO>>() {
        };
    }

    @Override
    protected void printTable(List<HandshakeApiTrustOutResponseDTO> handshakeApiTrustOutResponseDTOList) {
        List<TrustOutRow> rows = handshakeApiTrustOutResponseDTOList.stream()
                .flatMap(dto -> dto.addressEnvelopes().stream()
                        .map(addressEnvelope -> new TrustOutRow(
                                dto.remoteFingerprint(),
                                dto.publicRSA(),
                                dto.remotePublicRSA(),
                                dto.nodeRSA(),
                                dto.sessionId(),
                                addressEnvelope.address(),
                                addressEnvelope.lastSeen(),
                                dto.created(),
                                dto.systemUpdated(),
                                dto.updated()
                        ))
                )
                .toList();
        super.doPrintTable(rows);
    }

    private record TrustOutRow(String remoteFingerprint,
                               String publicRSA,
                               String remotePublicRSA,
                               String nodeRSA,
                               UUID sessionId,
                               URI address,
                               Instant lastSeen,
                               Instant created,
                               Instant systemUpdated,
                               Instant updated) {
    }
}
