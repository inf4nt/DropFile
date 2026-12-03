package com.evolution.dropfilecli.command.connections.discovery;

import com.evolution.dropfilecli.command.AbstractCommandHandler;
import org.springframework.stereotype.Component;
import picocli.CommandLine;

@Component
@CommandLine.Command(
        name = "discovery",
        description = "Discovery peers commands",
        subcommands = {
                DiscoveryLsCommand.class
        }
)
public class DiscoveryCommand extends AbstractCommandHandler {
}
