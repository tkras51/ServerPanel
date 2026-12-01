package me.thomas.serverpanel.monitor;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/system")
public class SystemController {

    private final SystemMonitor systemMonitor;

    public SystemController(SystemMonitor systemMonitor) {
        this.systemMonitor = systemMonitor;
    }

    @GetMapping
    public SystemMonitor.SystemInfo system() {
        return systemMonitor.snapshot();
    }
}
