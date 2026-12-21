package com.evolution.dropfilecli.command.quickshare;

import com.evolution.dropfile.common.dto.ApiQuickShareLsResponseDTO;
import com.evolution.dropfilecli.command.AbstractCommandHttpHandler;
import com.fasterxml.jackson.core.type.TypeReference;
import org.springframework.stereotype.Component;
import picocli.CommandLine;

import java.io.File;
import java.net.http.HttpResponse;

@Component
@CommandLine.Command(
        name = "add",
        description = "Add a new file to quickshare",
        customSynopsis = "dropf quickshare add <file> [options]",
        parameterListHeading = "%nRequired parameters:%n",
        optionListHeading = "%nOptional parameters:%n"
)
public class QuickShareAddCommand extends AbstractCommandHttpHandler<ApiQuickShareLsResponseDTO> {

    @CommandLine.Spec
    private CommandLine.Model.CommandSpec spec;

    @CommandLine.Parameters(index = "0", description = "File path")
    private File file;

    @CommandLine.Option(
            names = {"--secret"},
            arity = "0..1",
            interactive = true,
            echo = true,
            prompt = "Secret password: ",
            description = "Secret password. Without a value, the password is asked for"
    )
    private String secret;

    @CommandLine.Option(
            names = {"--single-use"},
            arity = "0..1",
            defaultValue = "true",
            fallbackValue = "true",
            description = "Single use"
    )
    private boolean singleUse;

    @CommandLine.Option(
            names = {"--secure"},
            arity = "0..1",
            defaultValue = "true",
            fallbackValue = "true",
            description = "Encrypt the file with a password. " +
                    "If 'true' (default), packs it into a password-protected archive. " +
                    "If 'false', shares the file as-is (unprotected)"
    )
    private boolean secure;

    @CommandLine.Option(
            names = {"--qrcode"},
            arity = "0..1",
            defaultValue = "true",
            fallbackValue = "true",
            description = "Receive QRCode"
    )
    private boolean qrCode;

    @Override
    public HttpResponse<byte[]> execute() throws Exception {
        if (secret != null && secret.isBlank()) {
            throw new IllegalArgumentException("Secret password cannot be empty");
        }
        return daemonClient.quickShareAdd(file.toPath().toAbsolutePath().normalize().toString(), singleUse, secure, secret);
    }

    @Override
    protected TypeReference<ApiQuickShareLsResponseDTO> getTypeReference() {
        return new TypeReference<ApiQuickShareLsResponseDTO>() {
        };
    }

    @Override
    protected void print(ApiQuickShareLsResponseDTO object) throws Exception {
        if (qrCode) {
            QuickShareShowCommand.printQRCode(object);
        } else {
            super.print(object);
        }
    }
}
