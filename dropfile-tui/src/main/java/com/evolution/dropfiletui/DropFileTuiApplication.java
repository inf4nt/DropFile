package com.evolution.dropfiletui;

import com.evolution.dropfiletui.terminal.TerminalUi;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.ConfigurableApplicationContext;

@SpringBootApplication
public class DropFileTuiApplication {

    private static final String USAGE = """
            Usage: dropft [--help | --version]
            The terminal interface of DropFile. Everything else is done inside it.""";

    public static void main(String[] args) {
        System.exit(start(args));
    }

    static int start(String[] args) {
        if (args.length == 1 && args[0].equals("--version")) {
            String version = DropFileTuiApplication.class.getPackage().getImplementationVersion();
            System.out.println(version == null ? "development" : version);
            return 0;
        }
        if (args.length == 1 && args[0].equals("--help")) {
            System.out.println(USAGE);
            return 0;
        }
        if (args.length > 0) {
            System.err.println(USAGE);
            return 2;
        }
        return startUi();
    }

    private static int startUi() {
        SpringApplication application = new SpringApplication(DropFileTuiApplication.class);
        application.setBannerMode(Banner.Mode.OFF);
        try (ConfigurableApplicationContext context = application.run()) {
            return context.getBean(TerminalUi.class).run();
        } catch (SpringApplication.AbandonedRunException e) {
            // the Maven goal process-aot calls main and ends the start this way
            throw e;
        } catch (Exception | LinkageError e) {
            Throwable cause = e;
            while (cause.getCause() != null && cause.getCause() != cause) {
                cause = cause.getCause();
            }
            System.err.println("dropft cannot start: " + cause.getMessage());
            System.err.println("Settings: " + System.getProperty("spring.config.location", "the file inside the jar"));
            return 1;
        }
    }
}
