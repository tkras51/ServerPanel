package me.thomas.serverpanel;

import me.thomas.serverpanel.config.AppProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@EnableConfigurationProperties(AppProperties.class)
public class ServerPanelApplication {

    public static void main(String[] args) {
        SpringApplication.run(ServerPanelApplication.class, args);
    }
}
