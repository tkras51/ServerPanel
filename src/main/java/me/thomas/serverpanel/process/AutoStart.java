package me.thomas.serverpanel.process;

import me.thomas.serverpanel.server.ServerInstance;
import me.thomas.serverpanel.server.ServerRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Component
@Order(100)
public class AutoStart implements ApplicationRunner {

    private static final Logger LOG = LoggerFactory.getLogger(AutoStart.class);

    private final ServerRepository servers;
    private final ProcessManager processManager;

    public AutoStart(ServerRepository servers, ProcessManager processManager) {
        this.servers = servers;
        this.processManager = processManager;
    }

    @Override
    public void run(ApplicationArguments args) {
        for (ServerInstance instance : servers.findAutoStart()) {
            try {
                processManager.start(instance);
                LOG.info("autostart_started name={}", instance.name());
            } catch (RuntimeException exception) {
                LOG.warn("autostart_failed name={} reason={}", instance.name(), exception.getMessage());
            }
        }
    }
}
