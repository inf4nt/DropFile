package com.evolution.dropfilecli.command.connections.share;

import com.evolution.dropfile.common.dto.ApiConnectionsShareLsResponseDTO;
import com.evolution.dropfilecli.command.AbstractCommandHttpHandler;
import com.fasterxml.jackson.core.type.TypeReference;
import org.springframework.stereotype.Component;
import picocli.CommandLine;

import java.io.File;
import java.net.http.HttpResponse;

@Component
@CommandLine.Command(
        name = "add",
        description = "Add file as a shared file",
        customSynopsis = "dropf connections share add <file> [options]",
        parameterListHeading = "%nRequired parameters:%n",
        optionListHeading = "%nOptional parameters:%n"
)
public class ShareAddCommand extends AbstractCommandHttpHandler<ApiConnectionsShareLsResponseDTO> {

    @CommandLine.Parameters(index = "0", description = "File path")
    private File file;

    @CommandLine.Option(names = {"--alias"}, description = "Alias")
    private String alias;

    @CommandLine.Option(names = {"--timeout"}, description = "Operation timeout millis")
    private Long operationTimeout;

    @Override
    protected boolean confirmable() {
        return true;
    }

    @Override
    protected void printConfirmation() {
        System.out.println("Calculating SHA-256 checksum. Please, DO NOT turn off the screen and wait until it finishes");
        System.out.println("Large files may cause a request timeout if hashing takes too long. Pass '--timeout' (in milliseconds) to increase the limit");
        super.printConfirmation();
    }

    @Override
    public HttpResponse<byte[]> execute() throws Exception {
        String absolutePath = file.toPath().toAbsolutePath().normalize().toString();
        return daemonClient.connectionsShareAdd(absolutePath, alias, operationTimeout);
    }

    @Override
    protected TypeReference<ApiConnectionsShareLsResponseDTO> getTypeReference() {
        return new TypeReference<ApiConnectionsShareLsResponseDTO>() {
        };
    }
}
